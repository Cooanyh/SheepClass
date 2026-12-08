package com.sheepclass.app.audio

import android.content.Context
import com.konovalov.vad.silero.Vad
import com.konovalov.vad.silero.VadSilero
import com.konovalov.vad.silero.config.FrameSize
import com.konovalov.vad.silero.config.Mode
import com.konovalov.vad.silero.config.SampleRate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import kotlin.math.sqrt

interface SpeechDetector : Closeable {
    fun isSpeech(frame: ShortArray): Boolean
}

class SileroSpeechDetector(context: Context) : SpeechDetector {

    private val vad: VadSilero = Vad.builder()
        .setContext(context.applicationContext)
        .setSampleRate(SampleRate.SAMPLE_RATE_16K)
        .setFrameSize(FrameSize.FRAME_SIZE_512)
        .setMode(Mode.NORMAL)
        .setSilenceDurationMs(SILENCE_DURATION_MS)
        .setSpeechDurationMs(SPEECH_DURATION_MS)
        .build()

    override fun isSpeech(frame: ShortArray): Boolean {
        return vad.isSpeech(frame)
    }

    override fun close() {
        runCatching { vad.close() }
    }

    companion object {
        const val SILENCE_DURATION_MS = 450
        const val SPEECH_DURATION_MS = 32
    }
}

data class VadGateResult(
    val framesToSend: List<ShortArray>,
    val isSpeechActive: Boolean,
    val speechJustStarted: Boolean,
    val speechJustEnded: Boolean
)

/**
 * Acoustic VAD gatekeeper with a 320ms (10 x 32ms) circular pre-roll buffer.
 * Ensures the first syllables of a teacher's sentence are never clipped when VAD triggers.
 */
class VadGatekeeper(
    private val detector: SpeechDetector,
    private val preRollFrames: Int = DEFAULT_PRE_ROLL_FRAMES,
    private val energyFallbackRms: Double = DEFAULT_ENERGY_FALLBACK_RMS
) : Closeable {

    private val ringBuffer = ArrayDeque<ShortArray>(preRollFrames)
    private var inSpeech = false
    private var energyHangoverRemaining = 0

    @Volatile
    var vadEnabled: Boolean = true

    private val _isSpeechActive = MutableStateFlow(false)
    val isSpeechActive: StateFlow<Boolean> = _isSpeechActive.asStateFlow()

    @Synchronized
    fun processFrame(frame: ShortArray): VadGateResult {
        val frameCopy = frame.copyOf()

        if (!vadEnabled) {
            ringBuffer.clear()
            val started = !inSpeech
            inSpeech = true
            _isSpeechActive.value = true
            return VadGateResult(
                framesToSend = listOf(frameCopy),
                isSpeechActive = true,
                speechJustStarted = started,
                speechJustEnded = false
            )
        }

        val frameRms = computeRms(frameCopy)
        val sileroSpeech = detector.isSpeech(frameCopy)
        val energySpeech = energyFallbackRms > 0.0 && frameRms >= energyFallbackRms
        if (energySpeech) {
            energyHangoverRemaining = DEFAULT_HANGOVER_FRAMES
        } else if (energyHangoverRemaining > 0) {
            energyHangoverRemaining--
        }
        val speechDetected = sileroSpeech || energySpeech || (energyHangoverRemaining > 0)

        return when {
            !inSpeech && speechDetected -> {
                val flushed = ArrayList<ShortArray>(ringBuffer.size + 1)
                while (ringBuffer.isNotEmpty()) {
                    flushed.add(ringBuffer.removeFirst())
                }
                flushed.add(frameCopy)
                inSpeech = true
                _isSpeechActive.value = true
                VadGateResult(
                    framesToSend = flushed,
                    isSpeechActive = true,
                    speechJustStarted = true,
                    speechJustEnded = false
                )
            }

            inSpeech && speechDetected -> {
                VadGateResult(
                    framesToSend = listOf(frameCopy),
                    isSpeechActive = true,
                    speechJustStarted = false,
                    speechJustEnded = false
                )
            }

            inSpeech && !speechDetected -> {
                inSpeech = false
                _isSpeechActive.value = false
                pushPreRoll(frameCopy)
                VadGateResult(
                    framesToSend = emptyList(),
                    isSpeechActive = false,
                    speechJustStarted = false,
                    speechJustEnded = true
                )
            }

            else -> {
                _isSpeechActive.value = false
                pushPreRoll(frameCopy)
                VadGateResult(
                    framesToSend = emptyList(),
                    isSpeechActive = false,
                    speechJustStarted = false,
                    speechJustEnded = false
                )
            }
        }
    }

    @Synchronized
    fun reset() {
        ringBuffer.clear()
        inSpeech = false
        energyHangoverRemaining = 0
        _isSpeechActive.value = false
    }

    override fun close() {
        reset()
        detector.close()
    }

    private fun pushPreRoll(frame: ShortArray) {
        if (preRollFrames <= 0) return
        while (ringBuffer.size >= preRollFrames) {
            ringBuffer.removeFirst()
        }
        ringBuffer.addLast(frame)
    }

    private fun computeRms(frame: ShortArray): Double {
        if (frame.isEmpty()) return 0.0
        var sum = 0.0
        for (sample in frame) {
            val d = sample.toDouble()
            sum += d * d
        }
        return sqrt(sum / frame.size)
    }

    companion object {
        const val DEFAULT_PRE_ROLL_FRAMES = 10 // 10 * 32ms = 320ms
        const val DEFAULT_ENERGY_FALLBACK_RMS = 180.0
        const val DEFAULT_HANGOVER_FRAMES = 10 // 10 * 32ms = 320ms
    }
}
