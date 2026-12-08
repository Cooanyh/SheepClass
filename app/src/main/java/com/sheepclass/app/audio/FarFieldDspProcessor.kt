package com.sheepclass.app.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

data class DspConfig(
    val maxGain: Float = 10.0f,
    val noiseGateRms: Float = 15.0f,
    val targetRms: Float = 3500.0f,
    val speechClarityBoost: Boolean = true
)

data class DspMetrics(
    val inputRms: Float = 0f,
    val outputRms: Float = 0f,
    val currentGain: Float = 1f
)

/**
 * Pure Kotlin far-field DSP pipeline:
 * 1. 80Hz first-order high-pass filter (removes AC hum & desk vibration)
 * 2. Silence noise-floor protection + adaptive RMS AGC with smooth inter-frame/intra-frame gain interpolation
 * 3. Soft limiter (prevents clipping distortion on coughs / desk knocks)
 * 4. Exposes real-time normalized audio level via StateFlow<Float> for waveform visualization
 */
class FarFieldDspProcessor(
    initialConfig: DspConfig = DspConfig(),
    sampleRate: Int = PcmUtils.SAMPLE_RATE
) {
    @Volatile
    private var config: DspConfig = initialConfig

    private val highPassAlpha: Double = 1.0 / (1.0 + 2.0 * PI * HIGH_PASS_CUTOFF_HZ / sampleRate)

    private var prevInput = 0.0
    private var prevOutput = 0.0
    private var prevPreEmphasisInput = 0.0
    private var currentGain = 1.0
    private var smoothedLevel = 0.0f

    private val _audioLevelFlow = MutableStateFlow(0.0f)
    val audioLevelFlow: StateFlow<Float> = _audioLevelFlow.asStateFlow()

    private val _metricsFlow = MutableStateFlow(DspMetrics())
    val metricsFlow: StateFlow<DspMetrics> = _metricsFlow.asStateFlow()

    fun updateConfig(newConfig: DspConfig) {
        config = newConfig.copy(
            maxGain = newConfig.maxGain.coerceIn(1.0f, 20.0f),
            noiseGateRms = newConfig.noiseGateRms.coerceIn(5.0f, 500.0f),
            targetRms = newConfig.targetRms.coerceIn(500.0f, 12000.0f)
        )
    }

    fun currentConfig(): DspConfig = config

    fun reset() {
        prevInput = 0.0
        prevOutput = 0.0
        prevPreEmphasisInput = 0.0
        currentGain = 1.0
        smoothedLevel = 0.0f
        _audioLevelFlow.value = 0.0f
        _metricsFlow.value = DspMetrics()
    }

    fun processFrame(input: ShortArray): ShortArray {
        if (input.isEmpty()) return input
        val hpFrame = applyHighPassOnly(input)
        return applyGainAndLimit(hpFrame, isSpeech = true)
    }

    /**
     * Stage 1 (pre-VAD): 80Hz high-pass filter + optional clarity pre-emphasis without gain amplification.
     * Keeps room noise uninflated so Silero VAD is not false-triggered.
     */
    fun applyHighPassOnly(input: ShortArray): ShortArray {
        if (input.isEmpty()) return input
        val cfg = config
        val n = input.size
        val output = ShortArray(n)

        for (i in 0 until n) {
            val x = input[i].toDouble()
            val y = highPassAlpha * (prevOutput + x - prevInput)
            prevInput = x
            prevOutput = y
            val conditioned = if (cfg.speechClarityBoost) {
                val pre = (y - PRE_EMPHASIS_COEFF * prevPreEmphasisInput) * PRE_EMPHASIS_NORM
                prevPreEmphasisInput = y
                pre
            } else {
                prevPreEmphasisInput = y
                y
            }
            output[i] = conditioned.roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return output
    }

    /**
     * Stage 2 (post-VAD): adaptive RMS gain + soft limiter on voiced frames.
     * When isSpeech is false, relaxes gain smoothly toward 1.0 and updates waveform metrics without amplifying noise.
     */
    fun applyGainAndLimit(hpFrame: ShortArray, isSpeech: Boolean): ShortArray {
        if (hpFrame.isEmpty()) return hpFrame
        val cfg = config
        val n = hpFrame.size

        var sumSquares = 0.0
        for (i in 0 until n) {
            val s = hpFrame[i].toDouble()
            sumSquares += s * s
        }
        val inputRms = sqrt(sumSquares / n)

        if (!isSpeech) {
            val nextGain = currentGain + GAIN_ATTACK_ALPHA * (1.0 - currentGain)
            currentGain = nextGain
            updateAudioLevel(inputRms)
            _metricsFlow.value = DspMetrics(
                inputRms = inputRms.toFloat(),
                outputRms = inputRms.toFloat(),
                currentGain = currentGain.toFloat()
            )
            return hpFrame
        }

        val maxGainDouble = cfg.maxGain.coerceIn(1.0f, 20.0f).toDouble()
        val fullTargetGain = (cfg.targetRms.toDouble() / inputRms.coerceAtLeast(1.0)).coerceIn(0.5, maxGainDouble)
        val gateFloor = cfg.noiseGateRms.toDouble() * 0.6

        val desiredGain = when {
            inputRms <= gateFloor -> 1.0
            inputRms < cfg.noiseGateRms.toDouble() -> {
                val t = (inputRms - gateFloor) / (cfg.noiseGateRms.toDouble() - gateFloor).coerceAtLeast(1e-6)
                1.0 + t * (fullTargetGain - 1.0)
            }
            else -> fullTargetGain
        }

        // Fast attack when attenuating loud peaks, smooth release when boosting far-field speech
        val envelopeAlpha = if (desiredGain < currentGain) GAIN_ATTACK_ALPHA else GAIN_RELEASE_ALPHA
        val nextGain = currentGain + envelopeAlpha * (desiredGain - currentGain)

        val output = ShortArray(n)
        var outSumSquares = 0.0

        for (i in 0 until n) {
            val t = i.toDouble() / n
            val sampleGain = currentGain + (nextGain - currentGain) * t
            val amplified = hpFrame[i].toDouble() * sampleGain
            val limited = softLimit(amplified)
            outSumSquares += limited * limited
            output[i] = limited.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        currentGain = nextGain

        val outputRms = sqrt(outSumSquares / n)
        updateAudioLevel(outputRms)
        _metricsFlow.value = DspMetrics(
            inputRms = inputRms.toFloat(),
            outputRms = outputRms.toFloat(),
            currentGain = currentGain.toFloat()
        )

        return output
    }

    private fun softLimit(sample: Double): Double {
        val absVal = abs(sample)
        if (absVal <= SOFT_LIMIT_THRESHOLD) {
            return sample
        }
        val headroom = SOFT_LIMIT_CEILING - SOFT_LIMIT_THRESHOLD
        val compressed = SOFT_LIMIT_THRESHOLD + headroom * tanh((absVal - SOFT_LIMIT_THRESHOLD) / headroom)
        return sign(sample) * compressed
    }

    private fun updateAudioLevel(rms: Double) {
        val normalized = if (rms <= LEVEL_FLOOR_RMS) {
            0.0f
        } else {
            val logRatio = ln(rms / LEVEL_FLOOR_RMS) / ln(LEVEL_CEILING_RMS / LEVEL_FLOOR_RMS)
            logRatio.toFloat().coerceIn(0.0f, 1.0f)
        }
        val smoothAlpha = if (normalized > smoothedLevel) 0.55f else 0.25f
        smoothedLevel += smoothAlpha * (normalized - smoothedLevel)
        _audioLevelFlow.value = smoothedLevel.coerceIn(0.0f, 1.0f)
    }

    companion object {
        private const val HIGH_PASS_CUTOFF_HZ = 80.0
        private const val PRE_EMPHASIS_COEFF = 0.32
        private const val PRE_EMPHASIS_NORM = 1.38
        private const val GAIN_ATTACK_ALPHA = 0.35
        private const val GAIN_RELEASE_ALPHA = 0.40
        private const val SOFT_LIMIT_THRESHOLD = 26_000.0
        private const val SOFT_LIMIT_CEILING = 32_000.0
        private const val LEVEL_FLOOR_RMS = 15.0
        private const val LEVEL_CEILING_RMS = 9_000.0
    }
}
