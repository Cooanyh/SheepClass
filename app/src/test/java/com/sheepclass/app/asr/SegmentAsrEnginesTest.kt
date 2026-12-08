package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.AsrEngineType
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SegmentAsrEnginesTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        client.dispatcher.executorService.shutdown()
        runCatching { server.shutdown() }
    }

    @Test
    fun openAiSegmentEngineUploadsWavStripsSenseVoiceTagsAndEmitsBilled() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"text":"<|zh|><|NEUTRAL|><|Speech|><|woitn|>今天学习拉格朗日乘数法。"}""")
        )

        val engine = OpenAiAudioSegmentAsrEngine(client)
        val collected = ArrayList<AsrEngineEvent>()
        val collectJob = launch {
            engine.events.take(3).toList(collected)
        }

        val settings = AppSettings(
            asrEngineType = AsrEngineType.OPENAI_AUDIO_SEGMENT,
            asrOpenAiBaseUrl = server.url("/v1").toString(),
            asrOpenAiApiKey = "sk-test",
            asrOpenAiModel = "FunAudioLLM/SenseVoiceSmall"
        )
        engine.start(settings, hotwords = listOf("拉格朗日"), uid = "test")

        val frame = ShortArray(PcmUtils.FRAME_SAMPLES) { 1200 }
        for (i in 1..30) {
            engine.onAudioFrame(
                VadGateResult(listOf(frame), isSpeechActive = true, speechJustStarted = i == 1, speechJustEnded = false),
                listOf(frame),
                i * 32L
            )
        }
        engine.onAudioFrame(
            VadGateResult(emptyList(), isSpeechActive = false, speechJustStarted = false, speechJustEnded = true),
            emptyList(),
            1000L
        )
        engine.finishAndClose(2000L)
        collectJob.join()

        val req = server.takeRequest()
        assertEquals("/v1/audio/transcriptions", req.path)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        assertTrue(req.body.readUtf8().contains("RIFF"))

        val finalized = collected.filterIsInstance<AsrEngineEvent.UtteranceFinalized>().first()
        assertEquals("今天学习拉格朗日乘数法。", finalized.utterances.first().text)
        val billed = collected.filterIsInstance<AsrEngineEvent.AudioBilled>().first()
        assertEquals(960L, billed.durationMs)
    }

    @Test
    fun dashScopeQwenSegmentEngineSendsBase64WavDataUriAndHotwords() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"content":"特征值和特征向量。"}}]}""")
        )

        val engine = DashScopeQwenSegmentAsrEngine(client)
        val collected = ArrayList<AsrEngineEvent>()
        val collectJob = launch {
            engine.events.take(3).toList(collected)
        }

        val settings = AppSettings(
            asrEngineType = AsrEngineType.DASHSCOPE_QWEN_SEGMENT,
            asrDashScopeBaseUrl = server.url("/compatible-mode/v1").toString(),
            asrDashScopeApiKey = "ds-key",
            asrDashScopeSegmentModel = "qwen3-asr-flash"
        )
        engine.start(settings, hotwords = listOf("特征值", "特征向量"), uid = "test")

        val frame = ShortArray(PcmUtils.FRAME_SAMPLES) { 1200 }
        for (i in 1..30) {
            engine.onAudioFrame(
                VadGateResult(listOf(frame), isSpeechActive = true, speechJustStarted = i == 1, speechJustEnded = false),
                listOf(frame),
                i * 32L
            )
        }
        engine.onAudioFrame(
            VadGateResult(emptyList(), isSpeechActive = false, speechJustStarted = false, speechJustEnded = true),
            emptyList(),
            1000L
        )
        engine.finishAndClose(2000L)
        collectJob.join()

        val req = server.takeRequest()
        assertEquals("/compatible-mode/v1/chat/completions", req.path)
        assertEquals("Bearer ds-key", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("data:audio/wav;base64,"))
        assertTrue(body.contains("特征值、特征向量"))

        val finalized = collected.filterIsInstance<AsrEngineEvent.UtteranceFinalized>().first()
        assertEquals("特征值和特征向量。", finalized.utterances.first().text)
    }
}
