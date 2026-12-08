package com.sheepclass.app.llm

import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class QuestionRadarDetectorTest {

    @Test
    fun triggersOnLongNoisyQuestionMixedWithClassroomChatter() {
        val noisyLongQuestion =
            "大家先安静一下，把课本翻到第42页，下课后课代表记得把昨天布置的作业收齐交到我办公室。" +
                "好我们看黑板上这个副热带高压带图，刚才讲了海陆热力性质差异，那如果今年夏天副热带高压位置偏北偏强，" +
                "它会导致我国南北方出现什么样的旱涝格局"
        assertEquals(
            QuestionTriggerDecision.TRIGGER_NOW,
            QuestionRadarDetector.evaluateCandidate(noisyLongQuestion, noisyLongQuestion)
        )
    }

    @Test
    fun ignoresPureClassroomLogisticsAndChatter() {
        val pureLogistics = listOf(
            "后面同学听得清吗",
            "大家安静一下，翻到第42页",
            "昨天作业交了吗",
            "讲到这里大家都听懂了吗？",
            "屏幕上的字看得清吗"
        )
        for (phrase in pureLogistics) {
            assertEquals(
                "Should ignore pure logistics: $phrase",
                QuestionTriggerDecision.IGNORE,
                QuestionRadarDetector.evaluateCandidate(phrase, phrase)
            )
        }
    }

    @Test
    fun detectsImplicitChoiceHypotheticalAndEnglishQuestions() {
        val cases = listOf(
            "这个化学反应过程是吸热还是放热",
            "请同学复述一下热力学第二定律的克劳修斯表述",
            "假设温度升高一倍而压强保持不变，气体体积会发生怎样的变化",
            "What is the time complexity of merge sort"
        )
        for (c in cases) {
            assertEquals(
                "Should trigger on: $c",
                QuestionTriggerDecision.TRIGGER_NOW,
                QuestionRadarDetector.evaluateCandidate(c, c)
            )
        }
    }

    @Test
    fun debouncesIncompleteHalfSentenceEndingInConjunction() {
        val half = "假设一个物体在光滑斜面上而且"
        assertEquals(
            QuestionTriggerDecision.DEBOUNCE_WAIT,
            QuestionRadarDetector.evaluateCandidate(half, half)
        )
    }

    @Test
    fun deduplicatesShortFollowUpAgainstLongNoisyQuestion() {
        val longQuestion =
            "大家安静一下翻到第42页，如果今年夏天副热带高压位置偏北偏强，它会导致我国南北方出现什么样的旱涝格局呢"
        val shortFollowUp = "告诉我我国南北方出现什么样的旱涝格局"
        assertTrue(QuestionDeduplicator.isSemanticallyDuplicate(shortFollowUp, longQuestion))
        assertFalse(
            QuestionDeduplicator.isSemanticallyDuplicate(
                "拉格朗日乘数法的几何意义是什么",
                longQuestion
            )
        )
    }

    @Test
    fun consecutiveDistinctMathQuestionsAreNotBlockedAsDuplicates() {
        val q1 = "那你告诉我，这个洛必达法则是什么东西？"
        val q2 = "那你提到极限，这个极限又是啥？"
        val q3 = "那你告诉我，极限是什么？"
        val q4 = "极限并不是无穷，对无穷和极限的关系进行解释吧？"

        assertFalse(QuestionDeduplicator.isSemanticallyDuplicate(q2, q1))
        assertFalse(QuestionDeduplicator.isSemanticallyDuplicate(q3, q1))
        assertFalse(QuestionDeduplicator.isSemanticallyDuplicate(q4, q1))
        assertFalse(QuestionDeduplicator.isSemanticallyDuplicate(q4, q3))

        assertEquals(QuestionTriggerDecision.TRIGGER_NOW, QuestionRadarDetector.evaluateCandidate(q2, q2))
        assertEquals(QuestionTriggerDecision.TRIGGER_NOW, QuestionRadarDetector.evaluateCandidate(q3, q3))
        assertEquals(QuestionTriggerDecision.TRIGGER_NOW, QuestionRadarDetector.evaluateCandidate(q4, q4))
    }

    @Test
    fun softCueTriggersWhenTwoStageEnabledAndFiltersLogistics() {
        val implicitPrompt = "同学把黑板上这个公式的条件和结论"
        assertEquals(
            QuestionTriggerDecision.IGNORE,
            QuestionRadarDetector.evaluateCandidate(implicitPrompt, implicitPrompt, allowSoftCues = false)
        )
        assertEquals(
            QuestionTriggerDecision.TRIGGER_NOW,
            QuestionRadarDetector.evaluateCandidate(implicitPrompt, implicitPrompt, allowSoftCues = true)
        )
        assertEquals(
            QuestionTriggerDecision.IGNORE,
            QuestionRadarDetector.evaluateCandidate("翻到第42页", "翻到第42页", allowSoftCues = true)
        )
    }

    @Test
    fun twoStageClassifyAndAnswerRoutesToRefineThenAssistant() = runBlocking {
        val server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"choices":[{"message":{"role":"assistant","content":"{\"isQuestion\":true,\"question\":\"极限的定义是什么？\"}"}}]}""")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"choices":[{"message":{"role":"assistant","content":"{\"isQuestion\":true,\"question\":\"极限的定义是什么？\",\"shortAnswer\":\"当自变量无限趋近某值时函数值无限趋近的固定常数。\",\"detailedAnswer\":\"用 ε-δ 语言严格刻画。\"}"}}]}""")
            )

            val baseUrl = server.url("/v1").toString()
            val settings = AppSettings(
                llmEnabled = true,
                llmBaseUrl = baseUrl,
                llmApiKey = "assistant-key",
                llmModel = "deepseek-chat",
                refineLlmSeparate = true,
                refineLlmBaseUrl = baseUrl,
                refineLlmApiKey = "refine-free-key",
                refineLlmModel = "Qwen/Qwen2.5-7B-Instruct"
            )
            val assistant = ClassroomAiAssistant(client)

            val gate = assistant.classifyTeacherQuestionFast(
                settings = settings,
                outlineAndHotwords = "高等数学、极限",
                recentContextSentences = listOf("今天讲微积分基础"),
                candidateSentence = "大家说一下这个极限的概念"
            )
            assertTrue(gate != null && gate.isQuestion)
            assertEquals("极限的定义是什么？", gate!!.question)

            val answer = assistant.answerDetectedQuestion(
                settings = settings,
                outlineAndHotwords = "高等数学、极限",
                recentContextSentences = listOf("今天讲微积分基础"),
                cleanedQuestion = gate.question
            )
            assertTrue(answer != null && answer.isQuestion)
            assertTrue(answer!!.shortAnswer.contains("趋近"))

            val req1 = server.takeRequest()
            assertEquals("Bearer refine-free-key", req1.getHeader("Authorization"))
            val req2 = server.takeRequest()
            assertEquals("Bearer assistant-key", req2.getHeader("Authorization"))
        } finally {
            client.dispatcher.executorService.shutdown()
            runCatching { server.shutdown() }
        }
    }
}
