package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class DashScopeRealtimeProtocolTest {

    private lateinit var server: MockWebServer
    private lateinit var wsClient: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        wsClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        wsClient.dispatcher.executorService.shutdown()
        runCatching { server.shutdown() }
    }

    @Test
    fun resolvesQwenRealtimeUrlAndBuildsSessionUpdateWithHotwords() {
        val url = DashScopeRealtimeAsrEngine.resolveRealtimeWsUrl(
            configuredUrl = AppSettings.DEFAULT_DASHSCOPE_WS_URL,
            model = "qwen3-asr-flash-realtime"
        )
        assertEquals(
            "wss://dashscope.aliyuncs.com/api-ws/v1/realtime?model=qwen3-asr-flash-realtime",
            url
        )

        val paraUrl = DashScopeRealtimeAsrEngine.resolveRealtimeWsUrl(
            configuredUrl = AppSettings.DEFAULT_DASHSCOPE_WS_URL,
            model = "paraformer-realtime-v2"
        )
        assertEquals(AppSettings.DEFAULT_DASHSCOPE_WS_URL, paraUrl)

        val sessionJson = DashScopeRealtimeAsrEngine.buildQwenSessionUpdateJson(listOf("热带季风", "拉格朗日"))
        assertTrue(sessionJson.contains("session.update"))
        assertTrue(sessionJson.contains("server_vad"))
        assertTrue(sessionJson.contains("热带季风、拉格朗日"))
    }

    @Test
    fun qwenRealtimeStreamsLiveDraftStashAndFinalCompletedTranscript() = runBlocking {
        val gotSessionUpdate = CompletableDeferred<String>()
        val gotAudioAppend = CompletableDeferred<String>()
        var serverWs: WebSocket? = null

        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    serverWs = webSocket
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("session.update")) {
                        gotSessionUpdate.complete(text)
                        webSocket.send("""{"type":"session.updated"}""")
                    } else if (text.contains("input_audio_buffer.append")) {
                        gotAudioAppend.complete(text)
                    }
                }
            })
        )

        val engine = DashScopeRealtimeAsrEngine(wsClient)
        val draftDeferred = CompletableDeferred<String>()
        val finalDeferred = CompletableDeferred<String>()

        val draftJob = launch {
            val ev = engine.events.filterIsInstance<AsrEngineEvent.DraftUpdated>()
                .first { it.text.isNotEmpty() }
            draftDeferred.complete(ev.text)
        }
        val finalJob = launch {
            val ev = engine.events.filterIsInstance<AsrEngineEvent.UtteranceFinalized>().first()
            finalDeferred.complete(ev.utterances.first().text)
        }

        val wsUrl = server.url("/api-ws/v1/realtime").toString().replaceFirst("http", "ws")
        val settings = AppSettings(
            asrEngineType = AsrEngineType.DASHSCOPE_REALTIME,
            asrDashScopeApiKey = "sk-ds-test",
            asrDashScopeWsUrl = wsUrl,
            asrDashScopeRealtimeModel = "qwen3-asr-flash-realtime"
        )
        engine.start(settings, hotwords = listOf("热带季风"), uid = "test")

        val initMsg = withTimeout(5_000) { gotSessionUpdate.await() }
        assertTrue(initMsg.contains("热带季风"))

        val frame = ShortArray(PcmUtils.FRAME_SAMPLES) { 900 }
        engine.onAudioFrame(
            VadGateResult(listOf(frame, frame), isSpeechActive = true, speechJustStarted = true, speechJustEnded = false),
            listOf(frame, frame),
            64L
        )
        val appendMsg = withTimeout(5_000) { gotAudioAppend.await() }
        assertTrue(appendMsg.contains("input_audio_buffer.append"))

        // Server sends live interim draft (`text` + `stash`)
        serverWs!!.send("""{"type":"conversation.item.input_audio_transcription.text","text":"什么是","stash":"热带季风"}""")
        assertEquals("什么是热带季风", withTimeout(5_000) { draftDeferred.await() })

        // Server sends final completed transcript
        serverWs!!.send("""{"type":"conversation.item.input_audio_transcription.completed","transcript":"什么是热带季风系统？"}""")
        assertEquals("什么是热带季风系统？", withTimeout(5_000) { finalDeferred.await() })

        engine.closeImmediately()
        draftJob.cancel()
        finalJob.cancel()
    }
}
