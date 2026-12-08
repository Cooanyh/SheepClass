package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * High-performance pseudo-streaming on-device ASR engine powered by Sherpa-ONNX SenseVoice-Small (Int8).
 * - Reuses cached [LocalModelManager.getOrCreateRecognizer] for instant start/resume.
 * - Emits live rolling draft previews every ~640ms while speaking (with backpressure so stale previews never queue).
 * - Finalizes in 5.5–7s short windows (avoiding O(N^2) attention slowdown) with 256ms overlap on forced cuts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalOfflineAsrEngine(
    private val localModelManager: LocalModelManager
) : AsrEngine {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val decodeDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val frameLock = Any()
    private val activeFrames = ArrayList<ShortArray>()
    private val activeJobs = ArrayList<Job>()
    private val stopped = AtomicBoolean(true)
    private val previewInFlight = AtomicBoolean(false)

    private var seqCounter = 0L
    private var segmentStartMs = 0L
    private var framesSinceLastPreview = 0

    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    @Volatile
    private var lastElapsedMs: Long = 0L

    private val _connectionState = MutableStateFlow(AsrConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<AsrConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<AsrEngineEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<AsrEngineEvent> = _events.asSharedFlow()

    override fun start(settings: AppSettings, hotwords: List<String>, uid: String) {
        if (!localModelManager.isModelReady()) {
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -10,
                        message = "请先在「设置 -> 语音转写」中下载本地离线模型",
                        fatal = true
                    )
                )
            }
            return
        }

        currentSettings = settings
        lastElapsedMs = 0L
        synchronized(frameLock) {
            activeFrames.clear()
            seqCounter = 0L
            segmentStartMs = 0L
            framesSinceLastPreview = 0
        }
        synchronized(activeJobs) { activeJobs.clear() }
        previewInFlight.set(false)
        stopped.set(false)
        _connectionState.value = AsrConnectionState.CONNECTING

        ioScope.launch(decodeDispatcher) {
            val initOk = runCatching { localModelManager.getOrCreateRecognizer() }.isSuccess
            if (initOk && !stopped.get()) {
                _connectionState.value = AsrConnectionState.CONNECTED
            } else if (!initOk) {
                _connectionState.value = AsrConnectionState.ERROR
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -11,
                        message = "本地离线模型加载失败，请检查模型文件或设备内存",
                        fatal = true
                    )
                )
            }
        }
    }

    override fun onAudioFrame(
        vadResult: VadGateResult,
        boostedFrames: List<ShortArray>,
        currentElapsedMs: Long
    ) {
        if (stopped.get()) return
        lastElapsedMs = currentElapsedMs

        var previewSamples: FloatArray? = null
        val finalizedSegments = ArrayList<AudioSegment>(1)

        synchronized(frameLock) {
            if (boostedFrames.isNotEmpty()) {
                if (activeFrames.isEmpty()) {
                    val preRollMs = boostedFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
                    segmentStartMs = (currentElapsedMs - preRollMs).coerceAtLeast(0L)
                }
                for (frame in boostedFrames) {
                    activeFrames.add(frame.copyOf())
                    framesSinceLastPreview++
                    val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
                    if (durationMs >= HARD_MAX_MS ||
                        (durationMs >= SOFT_MAX_MS && computeRms(frame) <= VALLEY_RMS_THRESHOLD)
                    ) {
                        finalizedSegments.add(buildSegmentLocked(currentElapsedMs, keepOverlap = true))
                        framesSinceLastPreview = 0
                    }
                }

                if (finalizedSegments.isEmpty() &&
                    framesSinceLastPreview >= PREVIEW_STEP_FRAMES &&
                    activeFrames.size >= MIN_PREVIEW_FRAMES &&
                    previewInFlight.compareAndSet(false, true)
                ) {
                    framesSinceLastPreview = 0
                    previewSamples = framesToNormalizedFloats(activeFrames)
                }
            }

            if (vadResult.speechJustEnded && activeFrames.isNotEmpty()) {
                val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
                if (durationMs >= MIN_FINAL_MS) {
                    finalizedSegments.add(buildSegmentLocked(currentElapsedMs, keepOverlap = false))
                } else {
                    activeFrames.clear()
                }
                framesSinceLastPreview = 0
            }
        }

        if (previewSamples != null && finalizedSegments.isEmpty()) {
            enqueuePreviewDecode(previewSamples!!)
        }
        for (segment in finalizedSegments) {
            enqueueFinalDecode(segment)
        }
    }

    override suspend fun finishAndClose(waitForLastMs: Long) {
        stopped.set(true)
        val tailSegment = synchronized(frameLock) {
            if (activeFrames.isEmpty()) {
                null
            } else {
                val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
                if (durationMs >= MIN_FLUSH_MS) {
                    buildSegmentLocked(lastElapsedMs, keepOverlap = false)
                } else {
                    activeFrames.clear()
                    null
                }
            }
        }
        if (tailSegment != null) {
            enqueueFinalDecode(tailSegment)
        }
        val jobsSnapshot = synchronized(activeJobs) { activeJobs.toList() }
        if (jobsSnapshot.isNotEmpty()) {
            withTimeoutOrNull(maxOf(waitForLastMs, 4000L)) {
                jobsSnapshot.forEach { it.join() }
            }
        }
        _events.emit(AsrEngineEvent.DraftUpdated(""))
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    override fun closeImmediately() {
        stopped.set(true)
        synchronized(frameLock) {
            activeFrames.clear()
            framesSinceLastPreview = 0
        }
        synchronized(activeJobs) {
            activeJobs.forEach { it.cancel() }
            activeJobs.clear()
        }
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    private fun enqueuePreviewDecode(samples: FloatArray) {
        ioScope.launch(decodeDispatcher) {
            try {
                if (stopped.get()) return@launch
                val text = decodeFloatSamples(samples)
                if (!stopped.get() && !text.isNullOrEmpty()) {
                    _events.emit(AsrEngineEvent.DraftUpdated(text))
                }
            } finally {
                previewInFlight.set(false)
            }
        }
    }

    private fun enqueueFinalDecode(segment: AudioSegment) {
        val settings = currentSettings
        val job = ioScope.launch(decodeDispatcher) {
            val samples = pcm16LeBytesToNormalizedFloats(segment.pcmBytes)
            val text = decodeFloatSamples(samples)
            if (!text.isNullOrEmpty()) {
                _events.emit(
                    AsrEngineEvent.UtteranceFinalized(
                        listOf(
                            FinalizedUtterance(
                                utteranceKey = "local-seg-${segment.seq}",
                                text = text,
                                startTimeMs = segment.startTimeMs,
                                endTimeMs = segment.endTimeMs,
                                isUpdate = false
                            )
                        )
                    )
                )
            }
            _events.emit(
                AsrEngineEvent.AudioBilled(
                    durationMs = segment.durationMs,
                    providerId = settings.activeAsrProviderId(),
                    modelName = settings.activeAsrModelLabel()
                )
            )
            _events.emit(AsrEngineEvent.DraftUpdated(""))
        }

        synchronized(activeJobs) {
            activeJobs.removeAll { it.isCompleted }
            activeJobs.add(job)
        }
    }

    private fun decodeFloatSamples(samples: FloatArray): String? {
        return runCatching {
            val rec = localModelManager.getOrCreateRecognizer()
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(samples, PcmUtils.SAMPLE_RATE)
                rec.decode(stream)
                val raw = rec.getResult(stream).text
                OpenAiAudioSegmentAsrEngine.cleanTranscriptText(raw)
            } finally {
                stream.release()
            }
        }.getOrNull()
    }

    private fun buildSegmentLocked(
        currentElapsedMs: Long,
        keepOverlap: Boolean
    ): AudioSegment {
        val seq = ++seqCounter
        val durationMs = activeFrames.size.toLong() * PcmUtils.FRAME_DURATION_MS
        val endMs = maxOf(segmentStartMs + durationMs, currentElapsedMs)

        val totalSamples = activeFrames.sumOf { it.size }
        val pcmBytes = ByteArray(totalSamples * 2)
        var offset = 0
        for (frame in activeFrames) {
            for (s in frame) {
                val v = s.toInt()
                pcmBytes[offset++] = (v and 0xFF).toByte()
                pcmBytes[offset++] = ((v ushr 8) and 0xFF).toByte()
            }
        }

        val overlapTail = if (keepOverlap && OVERLAP_FRAMES > 0) {
            activeFrames.takeLast(minOf(OVERLAP_FRAMES, activeFrames.size)).map { it.copyOf() }
        } else {
            emptyList()
        }

        val segment = AudioSegment(
            seq = seq,
            pcmBytes = pcmBytes,
            startTimeMs = segmentStartMs,
            endTimeMs = endMs,
            durationMs = durationMs
        )

        activeFrames.clear()
        if (overlapTail.isNotEmpty()) {
            activeFrames.addAll(overlapTail)
            val overlapMs = overlapTail.size.toLong() * PcmUtils.FRAME_DURATION_MS
            segmentStartMs = (endMs - overlapMs).coerceAtLeast(0L)
        } else {
            segmentStartMs = endMs
        }
        return segment
    }

    private fun framesToNormalizedFloats(frames: List<ShortArray>): FloatArray {
        val total = frames.sumOf { it.size }
        val out = FloatArray(total)
        var idx = 0
        for (frame in frames) {
            for (s in frame) {
                out[idx++] = s / 32768.0f
            }
        }
        return out
    }

    private fun computeRms(frame: ShortArray): Double {
        if (frame.isEmpty()) return 0.0
        var sum = 0.0
        for (s in frame) {
            val d = s.toDouble()
            sum += d * d
        }
        return sqrt(sum / frame.size)
    }

    companion object {
        private const val PREVIEW_STEP_FRAMES = 20 // ~640ms
        private const val MIN_PREVIEW_FRAMES = 15 // ~480ms
        private const val MIN_FINAL_MS = 640L
        private const val MIN_FLUSH_MS = 256L
        private const val SOFT_MAX_MS = 5_500L
        private const val HARD_MAX_MS = 7_000L
        private const val OVERLAP_FRAMES = 8 // 256ms
        private const val VALLEY_RMS_THRESHOLD = 450.0

        internal fun pcm16LeBytesToNormalizedFloats(pcmBytes: ByteArray): FloatArray {
            val sampleCount = pcmBytes.size / 2
            val out = FloatArray(sampleCount)
            for (i in 0 until sampleCount) {
                val low = pcmBytes[i * 2].toInt() and 0xFF
                val high = pcmBytes[i * 2 + 1].toInt()
                val sample = ((high shl 8) or low).toShort()
                out[i] = sample / 32768.0f
            }
            return out
        }
    }
}
