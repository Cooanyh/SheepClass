package com.sheepclass.app.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class FarFieldDspProcessorTest {

    private fun generateSineFrame(
        freqHz: Double,
        amplitude: Double,
        frameIndex: Int,
        sampleRate: Int = PcmUtils.SAMPLE_RATE
    ): ShortArray {
        val out = ShortArray(PcmUtils.FRAME_SAMPLES)
        val startSample = frameIndex * PcmUtils.FRAME_SAMPLES
        for (i in out.indices) {
            val t = (startSample + i).toDouble() / sampleRate
            out[i] = (amplitude * sin(2.0 * PI * freqHz * t))
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private fun computeRms(samples: ShortArray): Double {
        var sum = 0.0
        for (s in samples) {
            val d = s.toDouble()
            sum += d * d
        }
        return sqrt(sum / samples.size)
    }

    @Test
    fun highPassFilterAttenuatesLowFrequencyHumComparedToSpeechBand() {
        val lowHumDsp = FarFieldDspProcessor(
            DspConfig(maxGain = 1.0f, noiseGateRms = 10f, targetRms = 3500f)
        )
        val speechBandDsp = FarFieldDspProcessor(
            DspConfig(maxGain = 1.0f, noiseGateRms = 10f, targetRms = 3500f)
        )

        var lowOut = ShortArray(0)
        var speechOut = ShortArray(0)
        for (i in 0 until 25) {
            lowOut = lowHumDsp.processFrame(generateSineFrame(freqHz = 45.0, amplitude = 4000.0, frameIndex = i))
            speechOut = speechBandDsp.processFrame(generateSineFrame(freqHz = 1000.0, amplitude = 4000.0, frameIndex = i))
        }

        val lowRms = computeRms(lowOut)
        val speechRms = computeRms(speechOut)
        assertTrue(
            "Expected 45Hz hum ($lowRms) to be strongly attenuated vs 1000Hz speech ($speechRms)",
            lowRms < speechRms * 0.65
        )
    }

    @Test
    fun silenceBelowNoiseGateIsNotAmplified() {
        val dsp = FarFieldDspProcessor(
            DspConfig(maxGain = 8.0f, noiseGateRms = 50.0f, targetRms = 3500.0f)
        )

        var lastOut = ShortArray(0)
        for (i in 0 until 15) {
            val quietFanNoise = generateSineFrame(freqHz = 400.0, amplitude = 20.0, frameIndex = i)
            lastOut = dsp.processFrame(quietFanNoise)
        }

        val outputRms = computeRms(lastOut)
        assertTrue(
            "Quiet noise below gate should remain near unity gain (outputRms=$outputRms)",
            outputRms < 30.0
        )
        assertTrue(
            "Audio level flow should stay near zero during silence (level=${dsp.audioLevelFlow.value})",
            dsp.audioLevelFlow.value < 0.1f
        )
    }

    @Test
    fun farFieldQuietSpeechIsBoostedWithinMaxGainLimit() {
        val maxGain = 6.0f
        val dsp = FarFieldDspProcessor(
            DspConfig(maxGain = maxGain, noiseGateRms = 50.0f, targetRms = 3500.0f)
        )

        var lastInputRms = 0.0
        var lastOutputRms = 0.0
        for (i in 0 until 30) {
            val quietSpeech = generateSineFrame(freqHz = 800.0, amplitude = 350.0, frameIndex = i)
            lastInputRms = computeRms(quietSpeech)
            val out = dsp.processFrame(quietSpeech)
            lastOutputRms = computeRms(out)
        }

        val ratio = lastOutputRms / lastInputRms
        assertTrue("Expected boosted RMS ratio > 4.0, got $ratio", ratio > 4.0)
        assertTrue("Expected gain not to exceed maxGain ($maxGain), got $ratio", ratio <= maxGain + 0.2)
        assertTrue("Expected audioLevelFlow in (0.3, 1.0], got ${dsp.audioLevelFlow.value}", dsp.audioLevelFlow.value in 0.3f..1.0f)
    }

    @Test
    fun suddenLoudImpulseIsSoftLimitedWithoutOverflow() {
        val dsp = FarFieldDspProcessor(
            DspConfig(maxGain = 10.0f, noiseGateRms = 50.0f, targetRms = 3500.0f)
        )

        // Ramp gain up on quiet far-field speech first
        for (i in 0 until 25) {
            dsp.processFrame(generateSineFrame(freqHz = 700.0, amplitude = 300.0, frameIndex = i))
        }

        // Sudden desk knock / cough at huge amplitude
        val loudBurst = ShortArray(PcmUtils.FRAME_SAMPLES) { idx ->
            if (idx % 2 == 0) 30_000 else -30_000
        }
        val out = dsp.processFrame(loudBurst)

        for (sample in out) {
            assertTrue("Soft limiter must cap peaks cleanly below 32767 (got $sample)", abs(sample.toInt()) <= 32_100)
        }
    }

    @Test
    fun veryQuietSpeechRampsUpQuicklyAbove12xAndUpdatesMetricsFlow() {
        val dsp = FarFieldDspProcessor(
            DspConfig(maxGain = 20.0f, noiseGateRms = 15.0f, targetRms = 3500.0f)
        )

        var gainAfter3Frames = 1.0f
        for (i in 0 until 15) {
            dsp.processFrame(generateSineFrame(freqHz = 750.0, amplitude = 60.0, frameIndex = i))
            if (i == 2) {
                gainAfter3Frames = dsp.metricsFlow.value.currentGain
            }
        }

        val metrics = dsp.metricsFlow.value
        assertTrue("Expected rapid gain ramp within 3 frames (> 10x), got $gainAfter3Frames", gainAfter3Frames > 10.0f)
        assertTrue("Expected steady-state gain > 14x up to 20x, got ${metrics.currentGain}", metrics.currentGain > 14.0f && metrics.currentGain <= 20.0f)
        assertTrue("Expected inputRms > 30, got ${metrics.inputRms}", metrics.inputRms > 30.0f)
        assertTrue("Expected outputRms > 500, got ${metrics.outputRms}", metrics.outputRms > 500.0f)
    }

    @Test
    fun speechClarityBoostEmphasizesHighFrequencyConsonantsOverLowMids() {
        val lowMidDsp = FarFieldDspProcessor(
            DspConfig(maxGain = 1.0f, noiseGateRms = 10f, targetRms = 3500f, speechClarityBoost = true)
        )
        val highConsonantDsp = FarFieldDspProcessor(
            DspConfig(maxGain = 1.0f, noiseGateRms = 10f, targetRms = 3500f, speechClarityBoost = true)
        )

        var lowOut = ShortArray(0)
        var highOut = ShortArray(0)
        for (i in 0 until 20) {
            lowOut = lowMidDsp.processFrame(generateSineFrame(freqHz = 500.0, amplitude = 2000.0, frameIndex = i))
            highOut = highConsonantDsp.processFrame(generateSineFrame(freqHz = 4000.0, amplitude = 2000.0, frameIndex = i))
        }

        val lowRms = computeRms(lowOut)
        val highRms = computeRms(highOut)
        assertTrue(
            "Expected 4000Hz consonant band ($highRms) to be boosted relative to 500Hz ($lowRms)",
            highRms > lowRms * 1.25
        )
    }
}
