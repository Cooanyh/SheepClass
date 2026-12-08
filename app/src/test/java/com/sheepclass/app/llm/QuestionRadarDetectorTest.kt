package com.sheepclass.app.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
