package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
private data class OpenAiTranscriptionResponse(
    val text: String = ""
)

@Serializable
private data class OpenAiErrorEnvelope(
    val error: OpenAiErrorDetail? = null
)

@Serializable
private data class OpenAiErrorDetail(
    val message: String = ""
)

/**
 * Segment-based ASR engine compatible with OpenAI `/v1/audio/transcriptions`
 * (SiliconFlow TeleSpeechASR / SenseVoiceSmall, Groq Whisper v3 Turbo, self-hosted Faster-Whisper/FunASR).
 */
class OpenAiAudioSegmentAsrEngine(
    private val httpClient: OkHttpClient
) : AsrEngine {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val segmenter = SmartAudioSegmenter(
        minSegmentMs = 700L,
        softMaxMs = 4_000L,
        hardMaxMs = 5_500L,
        overlapFrames = 8
    )
    private val uploadSemaphore = Semaphore(3)
    private val orderMutex = Mutex()
    private val pendingResults = TreeMap<Long, OrderedResult>()
    private var nextEmitSeq = 1L
    private var activeUploads = 0
    private val activeJobs = ArrayList<Job>()
    private val stopped = AtomicBoolean(true)
    private val previewInFlight = AtomicBoolean(false)

    @Volatile
    private var lastPreviewDurationMs: Long = 0L

    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    @Volatile
    private var currentHotwords: List<String> = emptyList()
    @Volatile
    private var lastElapsedMs: Long = 0L

    private val _connectionState = MutableStateFlow(AsrConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<AsrConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<AsrEngineEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<AsrEngineEvent> = _events.asSharedFlow()

    override fun start(settings: AppSettings, hotwords: List<String>, uid: String) {
        if (!settings.hasValidAsrCredentials()) {
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -1,
                        message = "请先在「设置」中配置切片转写 API 密钥或本地服务地址",
                        fatal = true
                    )
                )
            }
            return
        }
        currentSettings = settings
        currentHotwords = hotwords
        lastElapsedMs = 0L
        lastPreviewDurationMs = 0L
        previewInFlight.set(false)
        segmenter.reset()
        synchronized(activeJobs) { activeJobs.clear() }
        ioScope.launch {
            orderMutex.withLock {
                pendingResults.clear()
                nextEmitSeq = 1L
                activeUploads = 0
            }
        }
        stopped.set(false)
        _connectionState.value = AsrConnectionState.CONNECTED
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
            lastPreviewDurationMs = 0L
            enqueueSegmentUpload(segment)
        }
        if (vadResult.speechJustEnded) {
            lastPreviewDurationMs = 0L
            return
        }
        // Incremental live draft preview for zero-cost endpoints (SiliconFlow free / local self-hosted)
        if (segments.isEmpty() &&
            boostedFrames.isNotEmpty() &&
            currentSettings.effectiveAsrPricePerMinuteCny() == 0.0f
        ) {
            val curMs = segmenter.currentDurationMs()
            if (curMs >= PREVIEW_START_MS &&
                curMs - lastPreviewDurationMs >= PREVIEW_INTERVAL_MS &&
                previewInFlight.compareAndSet(false, true)
            ) {
                val pcmSnapshot = segmenter.snapshotCurrentPcmBytes()
                if (pcmSnapshot != null) {
                    lastPreviewDurationMs = curMs
                    enqueuePreviewUpload(pcmSnapshot)
                } else {
                    previewInFlight.set(false)
                }
            }
        }
    }

    override suspend fun finishAndClose(waitForLastMs: Long) {
        stopped.set(true)
        val tail = segmenter.flush(lastElapsedMs)
        if (tail != null) {
            enqueueSegmentUpload(tail)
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
        segmenter.reset()
        synchronized(activeJobs) {
            activeJobs.forEach { it.cancel() }
            activeJobs.clear()
        }
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    private fun enqueuePreviewUpload(pcmBytes: ByteArray) {
        val settings = currentSettings
        val hotwords = currentHotwords
        ioScope.launch {
            try {
                if (stopped.get()) return@launch
                val text = uploadSemaphore.withPermit {
                    transcribePcm(
                        settings = settings,
                        hotwords = hotwords,
                        pcmBytes = pcmBytes,
                        fileName = "preview.wav",
                        silentErrors = true
                    )
                }
                if (!stopped.get() && !text.isNullOrBlank()) {
                    val clean = cleanTranscriptText(text)
                    if (clean.isNotEmpty()) {
                        _events.emit(AsrEngineEvent.DraftUpdated(clean))
                    }
                }
            } finally {
                previewInFlight.set(false)
            }
        }
    }

    private fun enqueueSegmentUpload(segment: AudioSegment) {
        val settings = currentSettings
        val hotwords = currentHotwords
        val job = ioScope.launch {
            orderMutex.withLock {
                activeUploads++
            }

            val text = try {
                uploadSemaphore.withPermit {
                    transcribePcm(
                        settings = settings,
                        hotwords = hotwords,
                        pcmBytes = segment.pcmBytes,
                        fileName = "segment_${segment.seq}.wav",
                        silentErrors = false
                    )
                }
            } finally {
                orderMutex.withLock {
                    activeUploads = (activeUploads - 1).coerceAtLeast(0)
                }
            }

            if (text != null) {
                _events.emit(
                    AsrEngineEvent.AudioBilled(
                        durationMs = segment.durationMs,
                        providerId = settings.activeAsrProviderId(),
                        modelName = settings.activeAsrModelLabel()
                    )
                )
            }

            val toEmit = ArrayList<FinalizedUtterance>()
            var remainingUploads: Int
            orderMutex.withLock {
                pendingResults[segment.seq] = OrderedResult(segment, text.orEmpty())
                while (true) {
                    val next = pendingResults[nextEmitSeq] ?: break
                    pendingResults.remove(nextEmitSeq)
                    nextEmitSeq++
                    val clean = cleanTranscriptText(next.text)
                    if (clean.isNotEmpty()) {
                        toEmit.add(
                            FinalizedUtterance(
                                utteranceKey = "seg-${next.segment.seq}",
                                text = clean,
                                startTimeMs = next.segment.startTimeMs,
                                endTimeMs = next.segment.endTimeMs,
                                isUpdate = false
                            )
                        )
                    }
                }
                remainingUploads = activeUploads
            }

            if (toEmit.isNotEmpty()) {
                _events.emit(AsrEngineEvent.UtteranceFinalized(toEmit))
            }
            if (remainingUploads == 0) {
                _events.emit(AsrEngineEvent.DraftUpdated(""))
            }
        }

        synchronized(activeJobs) {
            activeJobs.removeAll { it.isCompleted }
            activeJobs.add(job)
        }
    }

    private suspend fun transcribePcm(
        settings: AppSettings,
        hotwords: List<String>,
        pcmBytes: ByteArray,
        fileName: String,
        silentErrors: Boolean
    ): String? {
        val url = buildTranscriptionsUrl(settings.asrOpenAiBaseUrl)
        val wavBytes = PcmUtils.encodePcm16MonoToWav(pcmBytes)
        val model = settings.asrOpenAiModel.trim()

        val bodyBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("response_format", "json")
            .addFormDataPart(
                "file",
                fileName,
                wavBytes.toRequestBody(WAV_MEDIA_TYPE)
            )

        if (hotwords.isNotEmpty() && model.contains("whisper", ignoreCase = true)) {
            val prompt = "课程专业术语：" + hotwords.take(40).joinToString("、")
            bodyBuilder.addFormDataPart("prompt", prompt)
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyBuilder.build())
        val apiKey = settings.asrOpenAiApiKey.trim()
        if (apiKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        val request = runCatching { reqBuilder.build() }.getOrElse { err ->
            if (!silentErrors) {
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -2,
                        message = "语音接口地址无效：${err.message}",
                        fatal = true
                    )
                )
            }
            return null
        }

        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (!silentErrors) {
                        val apiMsg = runCatching {
                            json.decodeFromString<OpenAiErrorEnvelope>(rawBody).error?.message
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        val fatal = response.code == 401 || response.code == 403
                        _events.emit(
                            AsrEngineEvent.ErrorOccurred(
                                code = response.code,
                                message = "切片转写失败 (${response.code})：${apiMsg ?: rawBody.take(120)}",
                                fatal = fatal
                            )
                        )
                    }
                    null
                } else {
                    val parsed = runCatching {
                        json.decodeFromString<OpenAiTranscriptionResponse>(rawBody).text
                    }.getOrElse { rawBody }
                    parsed
                }
            }
        } catch (t: Throwable) {
            if (!silentErrors) {
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -3,
                        message = "切片转写网络异常：${t.message}",
                        fatal = false
                    )
                )
            }
            null
        }
    }

    private data class OrderedResult(
        val segment: AudioSegment,
        val text: String
    )

    companion object {
        private const val PREVIEW_START_MS = 2_200L
        private const val PREVIEW_INTERVAL_MS = 2_000L
        private val WAV_MEDIA_TYPE = "audio/wav".toMediaType()
        private val SENSEVOICE_TAG_REGEX = Regex("<\\|[^|]+\\|>")
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun cleanTranscriptText(raw: String): String {
            return SENSEVOICE_TAG_REGEX.replace(raw, "").trim()
        }

        fun buildTranscriptionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/audio/transcriptions", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/audio/transcriptions"
            }
        }
    }
}
