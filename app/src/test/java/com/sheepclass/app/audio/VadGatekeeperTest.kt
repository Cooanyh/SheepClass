package com.sheepclass.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VadGatekeeperTest {

    private class FakeSpeechDetector : SpeechDetector {
        var nextIsSpeech: Boolean = false
        var closed: Boolean = false

        override fun isSpeech(frame: ShortArray): Boolean = nextIsSpeech

        override fun close() {
            closed = true
        }
    }

    private fun taggedFrame(tag: Short): ShortArray {
        return ShortArray(PcmUtils.FRAME_SAMPLES) { tag }
    }

    @Test
    fun silenceCaches10PreRollFramesAndFlushesInChronologicalOrderOnSpeechTrigger() {
        val detector = FakeSpeechDetector()
        val gate = VadGatekeeper(detector = detector, preRollFrames = 10)

        detector.nextIsSpeech = false
        for (tag in 1..15) {
            val res = gate.processFrame(taggedFrame(tag.toShort()))
            assertTrue(res.framesToSend.isEmpty())
            assertFalse(res.isSpeechActive)
            assertFalse(res.speechJustStarted)
            assertFalse(res.speechJustEnded)
        }

        // Frame 16 triggers speech -> should emit buffered 6..15 followed by 16
        detector.nextIsSpeech = true
        val triggerRes = gate.processFrame(taggedFrame(16))
        assertTrue(triggerRes.isSpeechActive)
        assertTrue(triggerRes.speechJustStarted)
        assertFalse(triggerRes.speechJustEnded)
        assertEquals(11, triggerRes.framesToSend.size)
        val emittedTags = triggerRes.framesToSend.map { it[0].toInt() }
        assertEquals((6..16).toList(), emittedTags)

        // Frame 17 continues speech
        val contRes = gate.processFrame(taggedFrame(17))
        assertTrue(contRes.isSpeechActive)
        assertFalse(contRes.speechJustStarted)
        assertEquals(listOf(17), contRes.framesToSend.map { it[0].toInt() })

        // Frame 18 transitions back to silence
        detector.nextIsSpeech = false
        val endRes = gate.processFrame(taggedFrame(18))
        assertFalse(endRes.isSpeechActive)
        assertTrue(endRes.speechJustEnded)
        assertTrue(endRes.framesToSend.isEmpty())

        gate.close()
        assertTrue(detector.closed)
    }

    @Test
    fun disablingVadPassesFramesImmediately() {
        val detector = FakeSpeechDetector().apply { nextIsSpeech = false }
        val gate = VadGatekeeper(detector = detector, preRollFrames = 10)
        gate.vadEnabled = false

        val res = gate.processFrame(taggedFrame(42))
        assertTrue(res.isSpeechActive)
        assertEquals(listOf(42), res.framesToSend.map { it[0].toInt() })
    }

    @Test
    fun energyFallbackTriggersAndFlushesPreRollEvenWhenSileroReturnsFalse() {
        val detector = FakeSpeechDetector().apply { nextIsSpeech = false }
        val gate = VadGatekeeper(detector = detector, preRollFrames = 5, energyFallbackRms = 180.0)

        for (tag in 1..6) {
            val res = gate.processFrame(taggedFrame(tag.toShort()))
            assertTrue(res.framesToSend.isEmpty())
            assertFalse(res.isSpeechActive)
        }

        // Quiet speech amplified by DSP to RMS 300 >= 180 should trigger even if Silero returns false
        val voiced = gate.processFrame(taggedFrame(300))
        assertTrue(voiced.isSpeechActive)
        assertTrue(voiced.speechJustStarted)
        assertEquals(listOf(2, 3, 4, 5, 6, 300), voiced.framesToSend.map { it[0].toInt() })
    }
}
