package com.sheepclass.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean

data class AudioEffectStatus(
    val noiseSuppressorAvailable: Boolean = false,
    val noiseSuppressorEnabled: Boolean = false,
    val automaticGainControlAvailable: Boolean = false,
    val automaticGainControlEnabled: Boolean = false
)

/**
 * Low-level far-field audio capture engine.
 * Strictly uses AudioRecord + MediaRecorder.AudioSource.VOICE_COMMUNICATION
 * at 16kHz / MONO / PCM 16-bit, reading 512-short (32ms) frames aligned with Silero VAD.
 */
class AudioCaptureEngine {

    private val running = AtomicBoolean(false)
    @Volatile
    private var audioRecord: AudioRecord? = null
    @Volatile
    private var noiseSuppressor: NoiseSuppressor? = null
    @Volatile
    private var automaticGainControl: AutomaticGainControl? = null
    @Volatile
    private var captureThread: Thread? = null

    val isCapturing: Boolean
        get() = running.get()

    @SuppressLint("MissingPermission")
    fun start(
        enableHardwareNs: Boolean = false,
        onFrame: (ShortArray) -> Unit,
        onEffectsReady: (AudioEffectStatus) -> Unit = {},
        onError: (Throwable) -> Unit
    ) {
        if (!running.compareAndSet(false, true)) return

        val minBufSize = AudioRecord.getMinBufferSize(
            PcmUtils.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufSize <= 0) {
            running.set(false)
            onError(IllegalStateException("设备不支持 16kHz 单声道 PCM 录音 (minBufferSize=$minBufSize)"))
            return
        }

        val bufferSizeBytes = maxOf(minBufSize * 2, PcmUtils.FRAME_BYTES * 8)

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                PcmUtils.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
        } catch (t: Throwable) {
            running.set(false)
            onError(t)
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            running.set(false)
            onError(IllegalStateException("AudioRecord 初始化失败 (state=${record.state})"))
            return
        }

        audioRecord = record
        val effectStatus = attachHardwareEffects(record.audioSessionId, enableHardwareNs)
        onEffectsReady(effectStatus)

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("AudioRecord 启动录音失败 (recordingState=${record.recordingState})")
                }

                val frameBuffer = ShortArray(PcmUtils.FRAME_SAMPLES)
                var filled = 0

                while (running.get()) {
                    val readCount = record.read(
                        frameBuffer,
                        filled,
                        PcmUtils.FRAME_SAMPLES - filled,
                        AudioRecord.READ_BLOCKING
                    )
                    if (readCount > 0) {
                        filled += readCount
                        if (filled == PcmUtils.FRAME_SAMPLES) {
                            onFrame(frameBuffer.copyOf())
                            filled = 0
                        }
                    } else if (readCount < 0) {
                        if (running.get()) {
                            throw IllegalStateException("AudioRecord 读取异常: code=$readCount")
                        }
                        break
                    }
                }
            } catch (t: Throwable) {
                if (running.get()) {
                    onError(t)
                }
            } finally {
                releaseInternal()
                running.set(false)
            }
        }, "SheepClass-AudioCapture")

        captureThread = thread
        thread.start()
    }

    fun stop() {
        running.set(false)
        val currentRecord = audioRecord
        if (currentRecord != null) {
            runCatching {
                if (currentRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    currentRecord.stop()
                }
            }
        }
        val thread = captureThread
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(600) }
        }
        captureThread = null
        releaseInternal()
    }

    private fun attachHardwareEffects(
        audioSessionId: Int,
        enableHardwareNs: Boolean
    ): AudioEffectStatus {
        var nsAvailable = false
        var nsEnabled = false
        var agcAvailable = false
        var agcEnabled = false

        runCatching {
            nsAvailable = NoiseSuppressor.isAvailable()
            if (nsAvailable && enableHardwareNs) {
                val ns = NoiseSuppressor.create(audioSessionId)
                if (ns != null) {
                    ns.enabled = true
                    nsEnabled = ns.enabled
                    noiseSuppressor = ns
                }
            }
        }

        runCatching {
            agcAvailable = AutomaticGainControl.isAvailable()
            if (agcAvailable) {
                val agc = AutomaticGainControl.create(audioSessionId)
                if (agc != null) {
                    agc.enabled = true
                    agcEnabled = agc.enabled
                    automaticGainControl = agc
                }
            }
        }

        return AudioEffectStatus(
            noiseSuppressorAvailable = nsAvailable,
            noiseSuppressorEnabled = nsEnabled,
            automaticGainControlAvailable = agcAvailable,
            automaticGainControlEnabled = agcEnabled
        )
    }

    @Synchronized
    private fun releaseInternal() {
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null

        runCatching { automaticGainControl?.release() }
        automaticGainControl = null

        val record = audioRecord
        audioRecord = null
        if (record != null) {
            runCatching {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record.release() }
        }
    }
}
