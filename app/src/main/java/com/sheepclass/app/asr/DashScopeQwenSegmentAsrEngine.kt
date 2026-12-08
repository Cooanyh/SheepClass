package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.llm.TranscriptRefiner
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
private data class DashScopeChatResponse(
    val choices: List<DashScopeChoice> = emptyList()
)

@Serializable
private data class DashScopeChoice(
    val message: DashScopeMessage? = null
)

@Serializable
private data class DashScopeMessage(
    val content: String? = null
)

/**
 * Segment-based ASR engine for Alibaba Cloud DashScope `qwen3-asr-flash`
 * using OpenAI-compatible `/chat/completions` with Base64 WAV Data URI + hotword context.
 */
class DashScopeQwenSegmentAsrEngine(
    private val httpClient: OkHttpClient
) : AsrEngine {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val segmenter = SmartAudioSegmenter(
        minSegmentMs = 700L,
        softMaxMs = 5_000L,
        hardMaxMs = 7_000L,
        overlapFrames = 8
    )
    private val uploadSemaphore = Semaphore(2)
    private val orderMutex = Mutex()
    private val pendingResults = TreeMap<Long, OrderedResult>()
    private var nextEmitSeq = 1L
    private var activeUploads = 0
    private val activeJobs = ArrayList<Job>()
    private val stopped = AtomicBoolean(true)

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
                        message = "请先在「设置」中配置阿里云百炼 API Key",
                        fatal = true
                    )
                )
            }
            return
        }
        currentSettings = settings
        currentHotwords = hotwords
        lastElapsedMs = 0L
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
            enqueueSegmentUpload(segment)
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

    private fun enqueueSegmentUpload(segment: AudioSegment) {
        val settings = currentSettings
        val hotwords = currentHotwords
        val job = ioScope.launch {
            orderMutex.withLock {
                activeUploads++
            }
            _events.emit(AsrEngineEvent.DraftUpdated("百炼正在识别第 ${segment.seq} 段…"))

            val text = try {
                uploadSemaphore.withPermit {
                    transcribeSegment(settings, hotwords, segment)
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
                    val clean = next.text.trim()
                    if (clean.isNotEmpty()) {
                        toEmit.add(
                            FinalizedUtterance(
                                utteranceKey = "qwen-seg-${next.segment.seq}",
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

    private suspend fun transcribeSegment(
        settings: AppSettings,
        hotwords: List<String>,
        segment: AudioSegment
    ): String? {
        val url = TranscriptRefiner.buildChatCompletionsUrl(settings.asrDashScopeBaseUrl)
        val wavBytes = PcmUtils.encodePcm16MonoToWav(segment.pcmBytes)
        val base64Audio = Base64.getEncoder().encodeToString(wavBytes)
        val dataUri = "data:audio/wav;base64,$base64Audio"
        val model = settings.asrDashScopeSegmentModel.trim()
            .ifBlank { AppSettings.DEFAULT_DASHSCOPE_SEGMENT_MODEL }

        val payloadJson = buildRequestPayload(model, dataUri, hotwords)
        val request = runCatching {
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${settings.asrDashScopeApiKey.trim()}")
                .header("Content-Type", "application/json")
                .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }.getOrElse { err ->
            _events.emit(
                AsrEngineEvent.ErrorOccurred(
                    code = -2,
                    message = "百炼接口地址无效：${err.message}",
                    fatal = true
                )
            )
            return null
        }

        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val fatal = response.code == 401 || response.code == 403
                    _events.emit(
                        AsrEngineEvent.ErrorOccurred(
                            code = response.code,
                            message = "百炼 Qwen3-ASR 失败 (${response.code})：${rawBody.take(140)}",
                            fatal = fatal
                        )
                    )
                    null
                } else {
                    runCatching {
                        json.decodeFromString<DashScopeChatResponse>(rawBody)
                            .choices.firstOrNull()?.message?.content.orEmpty()
                    }.getOrNull()
                }
            }
        } catch (t: Throwable) {
            _events.emit(
                AsrEngineEvent.ErrorOccurred(
                    code = -3,
                    message = "百炼 Qwen3-ASR 网络异常：${t.message}",
                    fatal = false
                )
            )
            null
        }
    }

    internal fun buildRequestPayload(
        model: String,
        dataUri: String,
        hotwords: List<String>
    ): String {
        val messagesArray = buildJsonArray {
            if (hotwords.isNotEmpty()) {
                add(
                    buildJsonObject {
                        put("role", "system")
                        put("content", "课堂专业术语参考：" + hotwords.take(50).joinToString("、"))
                    }
                )
            }
            add(
                buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        JsonArray(
                            listOf(
                                buildJsonObject {
                                    put("type", "input_audio")
                                    putJsonObject("input_audio") {
                                        put("data", dataUri)
                                    }
                                }
                            )
                        )
                    )
                }
            )
        }

        val root = JsonObject(
            mapOf(
                "model" to JsonPrimitive(model),
                "messages" to messagesArray,
                "stream" to JsonPrimitive(false),
                "asr_options" to buildJsonObject {
                    put("enable_itn", true)
                }
            )
        )
        return json.encodeToString(root)
    }

    private data class OrderedResult(
        val segment: AudioSegment,
        val text: String
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }
}
