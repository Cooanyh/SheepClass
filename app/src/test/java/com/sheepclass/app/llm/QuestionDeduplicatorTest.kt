package com.sheepclass.app.llm

import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionDeduplicatorTest {

    @Test
    fun detectsRepeatedTeacherQuestionsWithClassroomFraming() {
        val first = "什么是热带季风系统啊？"
        val emphasis = "那么我们再次强调，什么是热带季风系统啊？"
        val callStudent = "这位同学来回答，告诉我们什么是热带季风系统啊。"

        assertTrue(QuestionDeduplicator.isSemanticallyDuplicate(emphasis, first))
        assertTrue(QuestionDeduplicator.isSemanticallyDuplicate(callStudent, first))
        assertFalse(
            QuestionDeduplicator.isSemanticallyDuplicate(
                "拉格朗日乘数法的几何意义是什么？",
                first
            )
        )
    }

    @Test
    fun recentQuestionWindowPrunesExpiredAndTracksActive() {
        val window = RecentQuestionWindow(windowMs = 60_000L)
        window.record("什么是热带季风系统？", nowMs = 1_000L)

        assertTrue(window.isDuplicate("我们再次强调，什么是热带季风系统啊", nowMs = 30_000L))
        // Expired after 60s
        assertFalse(window.isDuplicate("什么是热带季风系统？", nowMs = 70_000L))
    }

    @Test
    fun slidingWindowCatchesSplitQuestionsAcrossSegments() {
        val assistant = ClassroomAiAssistant(OkHttpClient())
        val part1 = "同学们想一想，影响我国东部降水的主要"
        val part2 = "热带季风系统是什么。"
        val merged = part1 + part2

        assertFalse(assistant.looksLikeTeacherQuestion(part1))
        assertTrue(assistant.looksLikeTeacherQuestion(merged))
    }
}
