package com.sheepclass.app.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UtteranceTrackerTest {

    @Test
    fun cumulativeSnapshotsDeduplicateFinalizedAndUpdateDraft() {
        val tracker = UtteranceTracker()
        tracker.onNewConnectionEpoch(1L)

        // Frame 1: draft only
        val r1 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "今天讲", start_time = 100, end_time = 500, definite = false)
                )
            ),
            isLastPackage = false
        )
        assertTrue(r1.finalizedUtterances.isEmpty())
        assertEquals("今天讲", r1.activeDraftText)

        // Frame 2: index 0 finalized, index 1 draft
        val r2 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "今天讲动态规划。", start_time = 100, end_time = 1200, definite = true),
                    VolcUtterance(text = "大家翻到", start_time = 1300, end_time = 1800, definite = false)
                )
            ),
            isLastPackage = false
        )
        assertEquals(listOf("今天讲动态规划。"), r2.finalizedUtterances.map { it.text })
        assertEquals("大家翻到", r2.activeDraftText)

        // Frame 3: index 0 still in cumulative list, index 1 becomes definite
        val r3 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "今天讲动态规划。", start_time = 100, end_time = 1200, definite = true),
                    VolcUtterance(text = "大家翻到第三页。", start_time = 1300, end_time = 2500, definite = true)
                )
            ),
            isLastPackage = false
        )
        assertEquals(listOf("大家翻到第三页。"), r3.finalizedUtterances.map { it.text })
        assertEquals("", r3.activeDraftText)

        // Reconnect epoch 2: index 0 on new epoch should be emitted cleanly
        tracker.onNewConnectionEpoch(2L)
        val r4 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "接着看状态转移方程。", start_time = 50, end_time = 900, definite = true)
                )
            ),
            isLastPackage = false
        )
        assertEquals(listOf("接着看状态转移方程。"), r4.finalizedUtterances.map { it.text })
    }

    @Test
    fun lastPackagePromotesRemainingDraftToFinal() {
        val tracker = UtteranceTracker()
        tracker.onNewConnectionEpoch(1L)

        val res = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "下课前把作业提交一下", start_time = 200, end_time = 1600, definite = false)
                )
            ),
            isLastPackage = true
        )
        assertEquals(listOf("下课前把作业提交一下"), res.finalizedUtterances.map { it.text })
        assertEquals("", res.activeDraftText)
    }

    @Test
    fun secondPassOrAppendedClauseUpdatesExistingDefiniteUtteranceInsteadOfDropping() {
        val tracker = UtteranceTracker()
        tracker.onNewConnectionEpoch(1L)

        val r1 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "大家看黑板", start_time = 1000, end_time = 2100, definite = true)
                )
            ),
            isLastPackage = false
        )
        assertEquals(1, r1.finalizedUtterances.size)
        assertFalse(r1.finalizedUtterances[0].isUpdate)
        val firstKey = r1.finalizedUtterances[0].utteranceKey

        // Speaker adds a trailing clause / second-pass rescoring updates the same utterance
        val r2 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "大家看黑板，注意这个公式的边界条件", start_time = 1020, end_time = 3400, definite = true)
                )
            ),
            isLastPackage = false
        )
        assertEquals(1, r2.finalizedUtterances.size)
        assertTrue(r2.finalizedUtterances[0].isUpdate)
        assertEquals(firstKey, r2.finalizedUtterances[0].utteranceKey)
        assertEquals("大家看黑板，注意这个公式的边界条件", r2.finalizedUtterances[0].text)
    }

    @Test
    fun slidingWindowResettingArrayIndexDoesNotDropNewUtterance() {
        val tracker = UtteranceTracker()
        tracker.onNewConnectionEpoch(1L)

        val r1 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "第一句话。", start_time = 100, end_time = 900, definite = true)
                )
            ),
            isLastPackage = false
        )
        assertEquals(1, r1.finalizedUtterances.size)

        // Server drops old utterance from snapshot and places new sentence at index 0
        val r2 = tracker.processResponse(
            VolcAsrResult(
                utterances = listOf(
                    VolcUtterance(text = "第二句补充的话。", start_time = 1500, end_time = 2600, definite = true)
                )
            ),
            isLastPackage = false
        )
        assertEquals(1, r2.finalizedUtterances.size)
        assertFalse(r2.finalizedUtterances[0].isUpdate)
        assertEquals("第二句补充的话。", r2.finalizedUtterances[0].text)
    }
}
