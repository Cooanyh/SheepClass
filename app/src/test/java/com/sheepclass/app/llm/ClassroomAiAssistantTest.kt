package com.sheepclass.app.llm

import com.sheepclass.app.data.db.SessionChatMessageEntity
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ClassroomAiAssistantTest {

    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var assistant: ClassroomAiAssistant

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        assistant = ClassroomAiAssistant(okHttpClient)
    }

    @After
    fun tearDown() {
        okHttpClient.dispatcher.executorService.shutdown()
        runCatching { server.shutdown() }
    }

    @Test
    fun looksLikeTeacherQuestionDistinguishesQuestionsFromStatements() {
        assertTrue(assistant.looksLikeTeacherQuestion("大家想想，为什么梯度下降需要设置学习率？"))
        assertTrue(assistant.looksLikeTeacherQuestion("请问正则化和过拟合之间有什么区别"))
        assertTrue(assistant.looksLikeTeacherQuestion("谁来回答一下特征值和特征向量的关系"))
        assertFalse(assistant.looksLikeTeacherQuestion("好"))
        assertFalse(assistant.looksLikeTeacherQuestion("下面我们接着看教材第三章第一节的内容。"))
    }

    @Test
    fun analyzeTeacherQuestionParsesFencedJsonResponse() = runBlocking {
        val innerJson = """{"isQuestion": true, "question": "为什么梯度下降需要设置学习率？", "shortAnswer": "学习率控制每次参数更新步长，过大震荡发散，过小收敛太慢。", "detailedAnswer": "- 步长过大：越过极小值点导致震荡\n- 步长过小：迭代次数过多"}"""
        val escapedInner = innerJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        val body = """{"choices":[{"message":{"role":"assistant","content":"```json\n$escapedInner\n```"}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val settings = AppSettings(
            llmEnabled = true,
            llmBaseUrl = server.url("/api/v3").toString(),
            llmApiKey = "ark-key-test",
            llmModel = "glm-4-7"
        )

        val result = assistant.analyzeTeacherQuestion(
            settings = settings,
            outlineAndHotwords = "机器学习：梯度下降、学习率",
            recentContextSentences = listOf("今天我们看优化算法。"),
            candidateSentence = "大家想想为什么梯度下降需要设置学习率？"
        )

        assertNotNull(result)
        assertTrue(result!!.isQuestion)
        assertEquals("学习率控制每次参数更新步长，过大震荡发散，过小收敛太慢。", result.shortAnswer)
        assertTrue(result.detailedAnswer.contains("步长过大"))
    }

    @Test
    fun parseMindMapDecodesNestedTreeWithFences() {
        val raw = """
            ```json
            {
              "title": "机器学习优化",
              "children": [
                {
                  "title": "梯度下降",
                  "children": [
                    {"title": "学习率步长", "children": []},
                    {"title": "动量法", "children": []}
                  ]
                },
                {
                  "title": "正则化",
                  "children": [
                    {"title": "L1 稀疏性", "children": []}
                  ]
                }
              ]
            }
            ```
        """.trimIndent()

        val root = assistant.parseMindMap(raw)
        assertNotNull(root)
        assertEquals("机器学习优化", root!!.title)
        assertEquals(2, root.children.size)
        assertEquals("梯度下降", root.children[0].title)
        assertEquals(2, root.children[0].children.size)
        assertEquals("L1 稀疏性", root.children[1].children[0].title)
    }

    @Test
    fun askCourseQuestionSendsSessionContextAndHistory() = runBlocking {
        val body = """{"choices":[{"message":{"role":"assistant","content":"L1 正则化会产生稀疏解，便于特征选择。"}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val settings = AppSettings(
            llmEnabled = true,
            llmBaseUrl = server.url("/api/v3").toString(),
            llmApiKey = "ark-key-test",
            llmModel = "glm-4-7"
        )
        val history = listOf(
            SessionChatMessageEntity(sessionId = 1L, role = "user", content = "今天讲了什么？"),
            SessionChatMessageEntity(sessionId = 1L, role = "assistant", content = "主要讲了 L1 和 L2 正则化。")
        )

        val reply = assistant.askCourseQuestion(
            settings = settings,
            sessionTitle = "机器学习导论",
            outlineAndHotwords = "关键词：正则化",
            classReport = "## 核心主旨\n正则化防止过拟合",
            transcriptText = "L1 正则化会让部分权重变为零。",
            history = history,
            userQuestion = "L1 有什么特点？"
        )

        val recorded = server.takeRequest()
        val sent = recorded.body.readUtf8()
        assertTrue(sent.contains("机器学习导论"))
        assertTrue(sent.contains("今天讲了什么？"))
        assertTrue(sent.contains("L1 有什么特点？"))
        assertEquals("L1 正则化会产生稀疏解，便于特征选择。", reply)
    }

    @Test
    fun summarizeRecentCatchupParsesThreeBulletPoints() = runBlocking {
        val body = """{"choices":[{"message":{"role":"assistant","content":"[\"梯度下降通过负梯度方向迭代更新参数。\",\"学习率决定每次更新的步长大小。\",\"下周三前提交实验一代码报告。\"]"}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val settings = AppSettings(
            llmEnabled = true,
            llmBaseUrl = server.url("/api/v3").toString(),
            llmApiKey = "ark-key-test",
            llmModel = "glm-4-7"
        )

        val points = assistant.summarizeRecentCatchup(
            settings = settings,
            outlineAndHotwords = "关键词：梯度下降、学习率",
            recentSentences = listOf("我们用梯度下降更新权重", "学习率不能太大", "实验一报告下周三交")
        )

        assertNotNull(points)
        assertEquals(3, points!!.size)
        assertTrue(points[0].contains("梯度下降"))
        assertTrue(points[2].contains("实验一"))
    }

    @Test
    fun generateFlashcardsParsesCardArray() = runBlocking {
        val inner = """[{"front":"什么是过拟合？","back":"模型在训练集表现极好但在测试集泛化性能下降。","tag":"考点"},{"front":"L1 正则化的作用？","back":"产生稀疏权重矩阵，有助于特征选择。","tag":"概念"}]"""
        val escaped = inner.replace("\"", "\\\"")
        val body = """{"choices":[{"message":{"role":"assistant","content":"$escaped"}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val settings = AppSettings(
            llmEnabled = true,
            llmBaseUrl = server.url("/api/v3").toString(),
            llmApiKey = "ark-key-test",
            llmModel = "glm-4-7"
        )

        val cards = assistant.generateFlashcards(
            settings = settings,
            sessionTitle = "机器学习",
            outlineAndHotwords = "过拟合、正则化",
            transcriptText = "今天讲了过拟合和 L1 正则化。"
        )

        assertNotNull(cards)
        assertEquals(2, cards!!.size)
        assertEquals("什么是过拟合？", cards[0].front)
        assertEquals("考点", cards[0].tag)
    }
}
