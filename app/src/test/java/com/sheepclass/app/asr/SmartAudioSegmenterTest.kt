package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartAudioSegmenterTest {

    private fun voicedFrame(amplitude: Short = 1500): ShortArray =
        ShortArray(PcmUtils.FRAME_SAMPLES) { amplitude }

    @Test
    fun dropsShortNoiseBurstsAndEmitsNormalSpeechSegment() {
        val segmenter = SmartAudioSegmenter(minSegmentMs = 800L)

        // 10 frames = 320ms (< 800ms) followed by speechJustEnded -> dropped
        for (i in 1..10) {
            val res = VadGateResult(listOf(voicedFrame()), isSpeechActive = true, speechJustStarted = i == 1, speechJustEnded = false)
            assertTrue(segmenter.onVadFrames(res, res.framesToSend, i * 32L).isEmpty())
        }
        val shortEnd = VadGateResult(emptyList(), isSpeechActive = false, speechJustStarted = false, speechJustEnded = true)
        assertTrue(segmenter.onVadFrames(shortEnd, emptyList(), 352L).isEmpty())

        // 30 frames = 960ms (>= 800ms) followed by speechJustEnded -> emitted
        for (i in 1..30) {
            val res = VadGateResult(listOf(voicedFrame()), isSpeechActive = true, speechJustStarted = i == 1, speechJustEnded = false)
            assertTrue(segmenter.onVadFrames(res, res.framesToSend, 1000L + i * 32L).isEmpty())
        }
        val longEnd = VadGateResult(emptyList(), isSpeechActive = false, speechJustStarted = false, speechJustEnded = true)
        val emitted = segmenter.onVadFrames(longEnd, emptyList(), 2000L)
        assertEquals(1, emitted.size)
        assertEquals(1L, emitted[0].seq)
        assertEquals(960L, emitted[0].durationMs)
    }

    @Test
    fun softCutsContinuousSpeechAroundSoftMaxWithOverlap() {
        val segmenter = SmartAudioSegmenter(
            minSegmentMs = 800L,
            softMaxMs = 10_000L,
            hardMaxMs = 12_000L,
            overlapFrames = 10,
            valleyRmsThreshold = 450.0
        )

        val emittedAll = ArrayList<AudioSegment>()
        // Feed 350 frames (11,200ms) of loud speech, with a valley at frame 320 (10,240ms)
        for (i in 1..350) {
            val amp: Short = if (i == 320) 200 else 1800
            val res = VadGateResult(listOf(voicedFrame(amp)), isSpeechActive = true, speechJustStarted = i == 1, speechJustEnded = false)
            emittedAll.addAll(segmenter.onVadFrames(res, res.framesToSend, i * 32L))
        }

        assertEquals(1, emittedAll.size)
        assertEquals(10_240L, emittedAll[0].durationMs)

        // Flush remaining 30 frames + 10 overlap frames = 40 frames (1280ms)
        val flushed = segmenter.flush(12_000L)
        assertTrue(flushed != null)
        assertEquals(40 * 32L, flushed!!.durationMs)
    }
}
