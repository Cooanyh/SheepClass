package com.sheepclass.app.asr

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device offline ASR engine powered by Sherpa-ONNX SenseVoice-Small (Int8).
 * Zero network cost, zero API keys, and automatically releases native model memory on stop/pause.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalOfflineAsrEngine(
    private val localModelManager: LocalModelManager
) : AsrEngine {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val decodeDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val segmenter = SmartAudioSegmenter()
    private val activeJobs = ArrayList<Job>()
    private val stopped = AtomicBoolean(true)

    @Volatile
    private var recognizer: OfflineRecognizer? = null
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
        segmenter.reset()
        synchronized(activeJobs) { activeJobs.clear() }
        stopped.set(false)
        _connectionState.value = AsrConnectionState.CONNECTING

        ioScope.launch(decodeDispatcher) {
            val initOk = runCatching { ensureRecognizer() }.isSuccess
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
        val segments = segmenter.onVadFrames(vadResult, boostedFrames, currentElapsedMs)
        for (segment in segments) {
            enqueueDecode(segment)
        }
    }

    override suspend fun finishAndClose(waitForLastMs: Long) {
        stopped.set(true)
        val tail = segmenter.flush(lastElapsedMs)
        if (tail != null) {
            enqueueDecode(tail)
        }
        val jobsSnapshot = synchronized(activeJobs) { activeJobs.toList() }
        if (jobsSnapshot.isNotEmpty()) {
            withTimeoutOrNull(maxOf(waitForLastMs, 4000L)) {
                jobsSnapshot.forEach { it.join() }
            }
        }
        withContext(decodeDispatcher) {
            releaseRecognizer()
        }
        _events.emit(AsrEngineEvent.DraftUpdated(""))
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    override fun closeImmediately() {
        stopped.set(true)
        segmenter.reset()
        synchronized(activeJobs) {
            activeJobs.forEach { it.cancel() }
            activeJobs.clear()
        }
        ioScope.launch(decodeDispatcher) {
            releaseRecognizer()
        }
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    private fun ensureRecognizer(): OfflineRecognizer {
        recognizer?.let { return it }
        val senseVoiceConfig = OfflineSenseVoiceModelConfig(
            model = localModelManager.modelFile.absolutePath,
            language = "auto",
            useInverseTextNormalization = true
        )
        val modelConfig = OfflineModelConfig(
            senseVoice = senseVoiceConfig,
            tokens = localModelManager.tokensFile.absolutePath,
            numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
            debug = false
        )
        val config = OfflineRecognizerConfig(modelConfig = modelConfig)
        return OfflineRecognizer(assetManager = null, config = config).also {
            recognizer = it
        }
    }

    private fun releaseRecognizer() {
        runCatching { recognizer?.release() }
        recognizer = null
    }

    private fun enqueueDecode(segment: AudioSegment) {
        val settings = currentSettings
        val job = ioScope.launch(decodeDispatcher) {
            _events.emit(AsrEngineEvent.DraftUpdated("本地模型正在识别第 ${segment.seq} 段…"))
            val text = runCatching {
                val rec = ensureRecognizer()
                val samples = pcm16LeBytesToNormalizedFloats(segment.pcmBytes)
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

    companion object {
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
