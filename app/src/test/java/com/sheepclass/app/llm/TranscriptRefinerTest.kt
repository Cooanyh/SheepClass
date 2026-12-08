package com.sheepclass.app.llm

import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class TranscriptRefinerTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        okHttpClient.dispatcher.executorService.shutdown()
        runCatching { server.shutdown() }
    }

    @Test
    fun refineBatchTruncatesContextTo500CharsAndParsesFencedJsonArray() = runBlocking {
        val responseBody = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "```json\n[\"我们先看拉格朗日乘数法。\", \"把约束条件代入目标函数。\", \"然后求偏导数令其为零。\"]\n```"
                  }
                }
              ]
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(responseBody))

        val baseUrl = server.url("/api/v3").toString()
        val settings = AppSettings(
            llmEnabled = true,
            refineLlmSeparate = false,
            llmBaseUrl = baseUrl,
            llmApiKey = "ark-key-xyz",
            llmModel = "glm-4-7"
        )

        val longOutline = "拉格朗日乘数法".repeat(80) + "TAIL_SHOULD_NOT_APPEAR"
        val refiner = TranscriptRefiner(okHttpClient)

        val refined = refiner.refineBatch(
            settings = settings,
            outlineAndHotwords = longOutline,
            previousFinalText = "上节课讲了无约束极值问题。",
            sentencesToRefine = listOf(
                "我们先看拉格朗日层数法。",
                "把约束条件带入目标函数。",
                "然后求偏导数令其为零。"
            )
        )

        val recorded = server.takeRequest()
        assertEquals("/api/v3/chat/completions", recorded.path)
        assertEquals("Bearer ark-key-xyz", recorded.getHeader("Authorization"))
        val sentJson = recorded.body.readUtf8()
        assertTrue(sentJson.contains("glm-4-7"))
        assertTrue(sentJson.contains("上节课讲了无约束极值问题。"))
        assertFalse("Context must be truncated to <= 500 chars", sentJson.contains("TAIL_SHOULD_NOT_APPEAR"))

        assertEquals(
            listOf(
                "我们先看拉格朗日乘数法。",
                "把约束条件代入目标函数。",
                "然后求偏导数令其为零。"
            ),
            refined
        )
    }

    @Test
    fun returnsNullOnMismatchedCountOrServerFailure() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"[\"只有一句\"]"}}]}""")
        )
        server.enqueue(MockResponse().setResponseCode(500).setBody("internal error"))

        val settings = AppSettings(
            llmEnabled = true,
            refineLlmSeparate = false,
            llmBaseUrl = server.url("/api/v3").toString(),
            llmApiKey = "ark-key-xyz",
            llmModel = "glm-4-7"
        )
        val refiner = TranscriptRefiner(okHttpClient)

        val r1 = refiner.refineBatch(settings, "", null, listOf("句1", "句2", "句3"))
        assertNull(r1)

        val r2 = refiner.refineBatch(settings, "", null, listOf("句1", "句2", "句3"))
        assertNull(r2)
    }

    @Test
    fun separateRefineLlmUsesDedicatedCredentialsAndSkipsTrivialFillers() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"[\"线性代数特征值。\",\"求矩阵的秩。\"]"}}]}""")
        )
        val settings = AppSettings(
            llmEnabled = true,
            llmBaseUrl = "https://unused-assistant.example.com/v1",
            llmApiKey = "assistant-key",
            llmModel = "expensive-model",
            refineLlmSeparate = true,
            refineLlmBaseUrl = server.url("/v1").toString(),
            refineLlmApiKey = "cheap-refine-key",
            refineLlmModel = "Qwen/Qwen2.5-7B-Instruct"
        )
        val refiner = TranscriptRefiner(okHttpClient)
        val refined = refiner.refineBatch(
            settings = settings,
            outlineAndHotwords = "特征值、矩阵的秩",
            previousFinalText = null,
            sentencesToRefine = listOf("线性代数特真值。", "求矩阵的至。")
        )
        val recorded = server.takeRequest()
        assertEquals("Bearer cheap-refine-key", recorded.getHeader("Authorization"))
        assertTrue(recorded.body.readUtf8().contains("Qwen/Qwen2.5-7B-Instruct"))
        assertEquals(listOf("线性代数特征值。", "求矩阵的秩。"), refined)

        assertTrue(TranscriptRefiner.isTrivialFiller("嗯。"))
        assertTrue(TranscriptRefiner.isTrivialFiller("好的，对！"))
        assertFalse(TranscriptRefiner.isTrivialFiller("今天我们讲特征值。"))
    }
}
