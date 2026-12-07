package com.sheepclass.app.asr

import org.junit.Assert.assertEquals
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
}
