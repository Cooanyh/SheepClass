package com.sheepclass.app.asr

import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.AsrAuthMode
import com.sheepclass.app.data.prefs.AsrEngineType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class VolcAsrClientTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        okHttpClient.dispatcher.executorService.shutdown()
        runCatching { server.shutdown() }
    }

    @Test
    fun singleKeyAuthSendsHeadersAndExchangesBinaryFrames() = runBlocking {
        val capturedHeaders = CompletableDeferred<okhttp3.Headers>()
        val receivedFrames = CopyOnWriteArrayList<ByteArray>()
        val gotFullInit = CompletableDeferred<Unit>()
        val gotAudioChunk = CompletableDeferred<Unit>()
        val gotLastChunk = CompletableDeferred<Unit>()
        var serverWs: WebSocket? = null

        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    serverWs = webSocket
                    capturedHeaders.complete(response.request.headers)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val raw = bytes.toByteArray()
                    receivedFrames.add(raw)
                    when (raw[1]) {
                        0x10.toByte() -> gotFullInit.complete(Unit)
                        0x20.toByte() -> gotAudioChunk.complete(Unit)
                        0x22.toByte() -> gotLastChunk.complete(Unit)
                    }
                }
            })
        )

        val wsUrl = server.url("/api/v3/sauc/bigmodel_async").toString().replaceFirst("http", "ws")
        val client = VolcAsrClient(okHttpClient)

        val firstEventDeferred = CompletableDeferred<AsrClientEvent.FrameReceived>()
        val collectJob = launch {
            val ev = client.events.filterIsInstance<AsrClientEvent.FrameReceived>().first()
            firstEventDeferred.complete(ev)
        }

        client.connect(
            settings = AppSettings(
                asrEngineType = AsrEngineType.VOLC_REALTIME,
                authMode = AsrAuthMode.SINGLE_KEY,
                asrEndpoint = wsUrl,
                asrResourceId = "volc.seedasr.sauc.duration",
                asrApiKey = "test-single-key-123"
            ),
            hotwords = listOf("线性代数", "特征值")
        )

        withTimeout(5_000) {
            gotFullInit.await()
        }

        val headers = capturedHeaders.await()
        assertEquals("test-single-key-123", headers["X-Api-Key"])
        assertEquals("volc.seedasr.sauc.duration", headers["X-Api-Resource-Id"])
        assertTrue(!headers["X-Api-Connect-Id"].isNullOrBlank())
        assertNull(headers["X-Api-App-Key"])

        // Client sends audio chunk
        client.sendAudioChunk(byteArrayOf(10, 20, 30, 40))
        withTimeout(5_000) { gotAudioChunk.await() }

        // Server replies with compressed Server Full Response
        val respJson = """{"result":{"utterances":[{"text":"矩阵的特征值","start_time":0,"end_time":800,"definite":true}]}}"""
        val gz = VolcBinaryProtocol.gzipCompress(respJson.toByteArray(Charsets.UTF_8))
        val buf = ByteBuffer.allocate(12 + gz.size).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x11.toByte())
        buf.put(0x91.toByte())
        buf.put(0x11.toByte())
        buf.put(0x00.toByte())
        buf.putInt(1)
        buf.putInt(gz.size)
        buf.put(gz)
        serverWs!!.send(ByteString.of(*buf.array()))

        val receivedEvent = withTimeout(5_000) { firstEventDeferred.await() }
        assertEquals("矩阵的特征值", receivedEvent.frame.payload.result!!.utterances[0].text)

        client.finishAndClose(waitForLastMs = 200L)
        withTimeout(5_000) { gotLastChunk.await() }
        collectJob.cancel()
    }

    @Test
    fun legacyDualKeyAuthSendsAppKeyAndAccessKeyHeaders() = runBlocking {
        val capturedHeaders = CompletableDeferred<okhttp3.Headers>()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    capturedHeaders.complete(response.request.headers)
                }
            })
        )

        val wsUrl = server.url("/api/v3/sauc/bigmodel").toString().replaceFirst("http", "ws")
        val client = VolcAsrClient(okHttpClient)
        client.connect(
            settings = AppSettings(
                asrEngineType = AsrEngineType.VOLC_REALTIME,
                authMode = AsrAuthMode.LEGACY_DUAL_KEY,
                asrEndpoint = wsUrl,
                asrResourceId = "volc.bigasr.sauc.duration",
                asrAppKey = "app-999",
                asrAccessKey = "access-secret"
            ),
            hotwords = emptyList()
        )

        val headers = withTimeout(5_000) { capturedHeaders.await() }
        assertEquals("app-999", headers["X-Api-App-Key"])
        assertEquals("access-secret", headers["X-Api-Access-Key"])
        assertEquals("volc.bigasr.sauc.duration", headers["X-Api-Resource-Id"])
        assertNull(headers["X-Api-Key"])
        client.closeImmediately()
    }

    @Test
    fun audioPendingBufferCapsAtFiveSecondsEvictingOldestChunks() {
        val buffer = AudioPendingBuffer(maxBytes = 100)
        buffer.enqueue(ByteArray(40) { 1 })
        buffer.enqueue(ByteArray(40) { 2 })
        buffer.enqueue(ByteArray(40) { 3 })

        assertEquals(80, buffer.currentByteCount())
        val drained = buffer.drainAll()
        assertEquals(2, drained.size)
        assertEquals(2.toByte(), drained[0][0])
        assertEquals(3.toByte(), drained[1][0])
    }
}
