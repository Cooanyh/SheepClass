package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmPacketAccumulator
import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Alibaba Cloud DashScope Realtime WebSocket ASR engine.
 * Supports BOTH:
 * 1. `qwen3-asr-flash-realtime` (default): OpenAI-Realtime-style JSON protocol on
 *    `/api-ws/v1/realtime?model=qwen3-asr-flash-realtime` with `session.update` (hotwords + server_vad),
 *    Base64 `input_audio_buffer.append`, live interim drafts (`text + stash`), and `completed` finalization.
 * 2. `paraformer-realtime-v2`: DashScope inference duplex protocol (`run-task`, binary PCM, `result-generated`).
 * Both include transparent idle-silence auto-disconnect and accurate billed audio tracking.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DashScopeRealtimeAsrEngine(
    private val wsClient: OkHttpClient
) : AsrEngine {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val packetAccumulator = PcmPacketAccumulator(targetFramesPerPacket = 2)
    private val pendingAudioBuffer = AudioPendingBuffer()
    private val manuallyClosed = AtomicBoolean(true)
    private val standbyIdle = AtomicBoolean(false)
    private val finishingStream = AtomicBoolean(false)
    private val epochCounter = AtomicLong(0L)
    private val billedBytesSinceReport = AtomicLong(0L)

    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    @Volatile
    private var currentHotwords: List<String> = emptyList()
    @Volatile
    private var lastSpeechActivityMs: Long = 0L
    @Volatile
    private var lastElapsedMs: Long = 0L
    @Volatile
    private var sentenceCounter: Long = 0L

    private val socketLock = Any()
    private var activeWebSocket: WebSocket? = null
    private var taskStarted: Boolean = false
    private var activeTaskId: String = ""
    private var activeEpoch: Long = 0L
    private var activeIsQwenRealtime: Boolean = true
    private var reconnectJob: Job? = null
    private var reconnectAttempt: Int = 0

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
        manuallyClosed.set(false)
        standbyIdle.set(false)
        finishingStream.set(false)
        reconnectJob?.cancel()
        reconnectAttempt = 0
        billedBytesSinceReport.set(0L)
        packetAccumulator.reset()
        pendingAudioBuffer.clear()
        lastElapsedMs = 0L
        lastSpeechActivityMs = System.currentTimeMillis()
        openSocketInternal(isReconnect = false)
    }

    override fun onAudioFrame(
        vadResult: VadGateResult,
        boostedFrames: List<ShortArray>,
        currentElapsedMs: Long
    ) {
        if (manuallyClosed.get()) return
        lastElapsedMs = currentElapsedMs
        val now = System.currentTimeMillis()

        if (boostedFrames.isNotEmpty()) {
            lastSpeechActivityMs = now
            if (standbyIdle.compareAndSet(true, false)) {
                ioScope.launch(sendDispatcher) {
                    if (!manuallyClosed.get()) {
                        openSocketInternal(isReconnect = false)
                    }
                }
            }
            for (frame in boostedFrames) {
                val packet = packetAccumulator.append(frame)
                if (packet != null) {
                    sendPcmChunk(packet)
                }
            }
            if (vadResult.speechJustStarted || vadResult.speechJustEnded) {
                packetAccumulator.flush()?.let { sendPcmChunk(it) }
            }
            return
        }

        if (vadResult.speechJustEnded) {
            packetAccumulator.flush()?.let { sendPcmChunk(it) }
        }

        val idleSec = currentSettings.asrIdleDisconnectSec
        if (idleSec > 0 && !standbyIdle.get() && !vadResult.isSpeechActive) {
            if (now - lastSpeechActivityMs >= idleSec * 1000L) {
                enterIdleStandby()
            }
        }
    }

    override suspend fun finishAndClose(waitForLastMs: Long) = withContext(sendDispatcher) {
        manuallyClosed.set(true)
        standbyIdle.set(false)
        finishingStream.set(true)
        reconnectJob?.cancel()
        packetAccumulator.flush()?.let { sendPcmChunkInternal(it) }

        val ws: WebSocket?
        val taskId: String
        val isQwen: Boolean
        val canFinish: Boolean
        synchronized(socketLock) {
            ws = activeWebSocket
            taskId = activeTaskId
            isQwen = activeIsQwenRealtime
            canFinish = taskStarted && ws != null
        }
        if (canFinish && ws != null) {
            if (isQwen) {
                // server_vad mode auto-commits; only send session.finish to avoid empty-buffer commit error
                runCatching { ws.send(buildQwenFinishJson()) }
            } else if (taskId.isNotEmpty()) {
                runCatching { ws.send(buildFinishTaskJson(taskId)) }
            }
            delay(waitForLastMs.coerceIn(100L, 2000L))
        }
        flushBilledAudio()
        closeSocketOnly()
        _events.emit(AsrEngineEvent.DraftUpdated(""))
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    override fun closeImmediately() {
        manuallyClosed.set(true)
        standbyIdle.set(false)
        finishingStream.set(false)
        reconnectJob?.cancel()
        packetAccumulator.reset()
        pendingAudioBuffer.clear()
        flushBilledAudio()
        closeSocketOnly()
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    private fun enterIdleStandby() {
        if (!standbyIdle.compareAndSet(false, true)) return
        ioScope.launch(sendDispatcher) {
            packetAccumulator.flush()?.let { sendPcmChunkInternal(it) }
            val ws: WebSocket?
            val taskId: String
            val isQwen: Boolean
            synchronized(socketLock) {
                ws = activeWebSocket
                taskId = activeTaskId
                isQwen = activeIsQwenRealtime
            }
            if (ws != null) {
                if (isQwen) {
                    runCatching { ws.send(buildQwenFinishJson()) }
                } else if (taskId.isNotEmpty()) {
                    runCatching { ws.send(buildFinishTaskJson(taskId)) }
                }
                delay(400L)
            }
            flushBilledAudio()
            closeSocketOnly()
            _events.emit(AsrEngineEvent.DraftUpdated(""))
            if (!manuallyClosed.get()) {
                _connectionState.value = AsrConnectionState.CONNECTED
            }
        }
    }

    private fun sendPcmChunk(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        ioScope.launch(sendDispatcher) {
            if (manuallyClosed.get()) return@launch
            sendPcmChunkInternal(pcmBytes)
        }
    }

    private fun sendPcmChunkInternal(pcmBytes: ByteArray) {
        val ws: WebSocket?
        val canSend: Boolean
        val isQwen: Boolean
        synchronized(socketLock) {
            ws = activeWebSocket
            canSend = taskStarted && ws != null
            isQwen = activeIsQwenRealtime
            if (!canSend) {
                pendingAudioBuffer.enqueue(pcmBytes)
            }
        }
        if (canSend && ws != null) {
            val sent = sendAudioPacket(ws, isQwen, pcmBytes)
            if (sent) {
                billedBytesSinceReport.addAndGet(pcmBytes.size.toLong())
            } else {
                synchronized(socketLock) {
                    taskStarted = false
                    pendingAudioBuffer.enqueue(pcmBytes)
                }
                scheduleReconnect("百炼 WebSocket 发送失败")
            }
        }
    }

    private fun sendAudioPacket(ws: WebSocket, isQwen: Boolean, pcmBytes: ByteArray): Boolean {
        return if (isQwen) {
            runCatching { ws.send(buildQwenAudioAppendJson(pcmBytes)) }.getOrDefault(false)
        } else {
            runCatching { ws.send(ByteString.of(*pcmBytes)) }.getOrDefault(false)
        }
    }

    private fun flushBilledAudio() {
        val bytes = billedBytesSinceReport.getAndSet(0L)
        if (bytes <= 0L) return
        val durationMs = (bytes * 1000L) / PcmUtils.BYTES_PER_SECOND
        if (durationMs > 0L) {
            val settings = currentSettings
            ioScope.launch {
                _events.emit(
                    AsrEngineEvent.AudioBilled(
                        durationMs = durationMs,
                        providerId = settings.activeAsrProviderId(),
                        modelName = settings.activeAsrModelLabel()
                    )
                )
            }
        }
    }

    private fun openSocketInternal(isReconnect: Boolean) {
        val settings = currentSettings
        val model = settings.asrDashScopeRealtimeModel.trim()
            .ifBlank { AppSettings.DEFAULT_DASHSCOPE_REALTIME_MODEL }
        val isQwen = isQwenRealtimeModel(model)
        val wsUrl = resolveRealtimeWsUrl(settings.asrDashScopeWsUrl, model)
        val apiKey = settings.asrDashScopeApiKey.trim()
        val taskId = UUID.randomUUID().toString().replace("-", "")
        val epoch = epochCounter.incrementAndGet()

        val request = runCatching {
            Request.Builder()
                .url(wsUrl)
                .header("Authorization", "Bearer $apiKey")
                .apply {
                    if (isQwen) {
                        header("OpenAI-Beta", "realtime=v1")
                    } else {
                        header("X-DashScope-DataInspection", "enable")
                    }
                }
                .build()
        }.getOrElse { err ->
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -2,
                        message = "百炼 WebSocket 地址无效：${err.message}",
                        fatal = true
                    )
                )
            }
            return
        }

        synchronized(socketLock) {
            runCatching { activeWebSocket?.cancel() }
            activeWebSocket = null
            taskStarted = false
            activeTaskId = taskId
            activeEpoch = epoch
            activeIsQwenRealtime = isQwen
        }

        _connectionState.value = if (isReconnect) {
            AsrConnectionState.RECONNECTING
        } else {
            AsrConnectionState.CONNECTING
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (manuallyClosed.get() || standbyIdle.get()) {
                    webSocket.close(1000, "Closed before open")
                    return
                }
                ioScope.launch(sendDispatcher) {
                    val initJson = if (isQwen) {
                        buildQwenSessionUpdateJson(currentHotwords)
                    } else {
                        buildRunTaskJson(taskId = taskId, model = model)
                    }
                    val sent = runCatching { webSocket.send(initJson) }.getOrDefault(false)
                    if (!sent) {
                        scheduleReconnect("发送百炼初始化指令失败")
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                ioScope.launch {
                    if (isQwen) {
                        handleQwenServerMessage(webSocket, epoch, text)
                    } else {
                        handleParaformerServerMessage(webSocket, epoch, text)
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleSocketTerminated(webSocket, "连接关闭 ($code): $reason", isAuthFailure = false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val httpCode = response?.code
                val isAuth = httpCode == 401 || httpCode == 403
                val detail = buildString {
                    append(t.message ?: "网络连接失败")
                    if (httpCode != null) append(" (HTTP $httpCode)")
                }
                handleSocketTerminated(webSocket, detail, isAuthFailure = isAuth)
            }
        }

        val ws = wsClient.newWebSocket(request, listener)
        synchronized(socketLock) {
            activeWebSocket = ws
        }
    }

    private suspend fun handleQwenServerMessage(
        webSocket: WebSocket,
        epoch: Long,
        rawText: String
    ) {
        val root = runCatching { json.parseToJsonElement(rawText).jsonObject }.getOrNull() ?: return
        val eventType = root["type"]?.jsonPrimitive?.contentOrNull ?: return

        when (eventType) {
            "session.created", "session.updated" -> {
                val alreadyStarted = synchronized(socketLock) {
                    activeWebSocket === webSocket && taskStarted
                }
                if (!alreadyStarted) {
                    markTaskStartedAndDrain(webSocket, isQwen = true)
                }
            }

            "conversation.item.input_audio_transcription.text" -> {
                val confirmed = root["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val stash = root["stash"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val draft = (confirmed + stash).trim()
                if (draft.isNotEmpty()) {
                    _events.emit(AsrEngineEvent.DraftUpdated(draft))
                }
            }

            "conversation.item.input_audio_transcription.completed" -> {
                val transcript = root["transcript"]?.jsonPrimitive?.contentOrNull
                    ?: root["text"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                val clean = transcript.trim()
                _events.emit(AsrEngineEvent.DraftUpdated(""))
                if (clean.isNotEmpty()) {
                    val seq = ++sentenceCounter
                    val ts = lastElapsedMs
                    _events.emit(
                        AsrEngineEvent.UtteranceFinalized(
                            listOf(
                                FinalizedUtterance(
                                    utteranceKey = "ds-qwen-$epoch-$seq",
                                    text = clean,
                                    startTimeMs = ts,
                                    endTimeMs = ts,
                                    isUpdate = false
                                )
                            )
                        )
                    )
                }
            }

            "error" -> {
                val errObj = root["error"]?.jsonObject
                val errCode = errObj?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
                val errMsg = errObj?.get("message")?.jsonPrimitive?.contentOrNull ?: "百炼 Qwen3 实时识别异常"
                val benignCommitError = finishingStream.get() ||
                    standbyIdle.get() ||
                    manuallyClosed.get() ||
                    errMsg.contains("committing input audio buffer", ignoreCase = true)
                if (benignCommitError) return

                val fatal = errCode.contains("InvalidApiKey", ignoreCase = true) ||
                    errCode.contains("Unauthorized", ignoreCase = true)
                if (fatal) {
                    manuallyClosed.set(true)
                    _connectionState.value = AsrConnectionState.ERROR
                }
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = -1,
                        message = "百炼 Qwen3 错误：$errMsg",
                        fatal = fatal
                    )
                )
            }
        }
    }

    private suspend fun handleParaformerServerMessage(
        webSocket: WebSocket,
        epoch: Long,
        rawText: String
    ) {
        val root = runCatching { json.parseToJsonElement(rawText).jsonObject }.getOrNull() ?: return
        val header = root["header"]?.jsonObject ?: return
        val event = header["event"]?.jsonPrimitive?.content ?: return

        when (event) {
            "task-started" -> {
                markTaskStartedAndDrain(webSocket, isQwen = false)
            }

            "result-generated" -> {
                val sentenceObj = root["payload"]?.jsonObject
                    ?.get("output")?.jsonObject
                    ?.get("sentence")?.jsonObject ?: return
                val text = sentenceObj["text"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (text.isEmpty()) return
                val isEnd = sentenceObj["sentence_end"]?.jsonPrimitive?.booleanOrNull == true
                val startMs = sentenceObj["begin_time"]?.jsonPrimitive?.longOrNull
                    ?: sentenceObj["start_time"]?.jsonPrimitive?.longOrNull
                    ?: 0L
                val endMs = sentenceObj["end_time"]?.jsonPrimitive?.longOrNull ?: startMs

                if (isEnd) {
                    val seq = ++sentenceCounter
                    _events.emit(AsrEngineEvent.DraftUpdated(""))
                    _events.emit(
                        AsrEngineEvent.UtteranceFinalized(
                            listOf(
                                FinalizedUtterance(
                                    utteranceKey = "ds-$epoch-$seq",
                                    text = text,
                                    startTimeMs = startMs,
                                    endTimeMs = maxOf(startMs, endMs),
                                    isUpdate = false
                                )
                            )
                        )
                    )
                } else {
                    _events.emit(AsrEngineEvent.DraftUpdated(text))
                }
            }

            "task-failed" -> {
                val errCode = header["error_code"]?.jsonPrimitive?.intOrNull
                    ?: header["status_code"]?.jsonPrimitive?.intOrNull
                    ?: -1
                val errMsg = header["error_message"]?.jsonPrimitive?.content
                    ?: header["message"]?.jsonPrimitive?.content
                    ?: "百炼识别异常"
                val fatal = errCode == 401 || errCode == 403 ||
                    errMsg.contains("InvalidApiKey", ignoreCase = true)
                if (fatal) {
                    manuallyClosed.set(true)
                    _connectionState.value = AsrConnectionState.ERROR
                }
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = errCode,
                        message = "百炼流式错误 ($errCode)：$errMsg",
                        fatal = fatal
                    )
                )
            }
        }
    }

    private fun markTaskStartedAndDrain(webSocket: WebSocket, isQwen: Boolean) {
        ioScope.launch(sendDispatcher) {
            val buffered = pendingAudioBuffer.drainAll()
            for (chunk in buffered) {
                val sent = sendAudioPacket(webSocket, isQwen, chunk)
                if (sent) {
                    billedBytesSinceReport.addAndGet(chunk.size.toLong())
                } else {
                    pendingAudioBuffer.enqueue(chunk)
                    scheduleReconnect("补发离线缓存音频失败")
                    return@launch
                }
            }
            synchronized(socketLock) {
                if (activeWebSocket === webSocket) {
                    taskStarted = true
                    reconnectAttempt = 0
                }
            }
            _connectionState.value = AsrConnectionState.CONNECTED
        }
    }

    private fun handleSocketTerminated(
        webSocket: WebSocket,
        reason: String,
        isAuthFailure: Boolean
    ) {
        val wasActive: Boolean
        synchronized(socketLock) {
            wasActive = (activeWebSocket === webSocket)
            if (wasActive) {
                activeWebSocket = null
                taskStarted = false
            }
        }
        if (!wasActive) return

        flushBilledAudio()
        if (manuallyClosed.get() || finishingStream.get() || standbyIdle.get()) {
            if (!standbyIdle.get()) {
                _connectionState.value = AsrConnectionState.DISCONNECTED
            }
            return
        }

        if (isAuthFailure) {
            manuallyClosed.set(true)
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrEngineEvent.ErrorOccurred(
                        code = 401,
                        message = "百炼 ASR 鉴权失败，请检查 API Key：$reason",
                        fatal = true
                    )
                )
            }
            return
        }

        scheduleReconnect(reason)
    }

    private fun scheduleReconnect(reason: String) {
        if (manuallyClosed.get() || finishingStream.get() || standbyIdle.get()) return
        if (reconnectJob?.isActive == true) return

        reconnectJob = ioScope.launch {
            _connectionState.value = AsrConnectionState.RECONNECTING
            val backoffMs = when (reconnectAttempt) {
                0 -> 300L
                1 -> 1000L
                else -> 2500L
            }
            reconnectAttempt++
            _events.emit(
                AsrEngineEvent.ErrorOccurred(
                    code = 0,
                    message = "百炼连接中断，自动重连中：$reason",
                    fatal = false
                )
            )
            delay(backoffMs)
            if (!manuallyClosed.get() && !finishingStream.get() && !standbyIdle.get()) {
                openSocketInternal(isReconnect = true)
            }
        }
    }

    private fun closeSocketOnly() {
        val wsToClose: WebSocket?
        synchronized(socketLock) {
            wsToClose = activeWebSocket
            activeWebSocket = null
            taskStarted = false
        }
        runCatching { wsToClose?.close(1000, "Session ended") }
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        internal fun isQwenRealtimeModel(model: String): Boolean {
            return model.trim().contains("qwen", ignoreCase = true)
        }

        internal fun resolveRealtimeWsUrl(configuredUrl: String, model: String): String {
            val trimmed = configuredUrl.trim()
            if (isQwenRealtimeModel(model)) {
                val base = if (trimmed.isBlank() ||
                    trimmed.contains("/api-ws/v1/inference", ignoreCase = true)
                ) {
                    AppSettings.DEFAULT_DASHSCOPE_QWEN_REALTIME_WS_URL
                } else {
                    trimmed
                }
                return if (base.contains("model=", ignoreCase = true)) {
                    base
                } else if (base.contains("?")) {
                    "$base&model=$model"
                } else {
                    "$base?model=$model"
                }
            }
            return trimmed.ifBlank { AppSettings.DEFAULT_DASHSCOPE_WS_URL }
        }

        internal fun buildQwenSessionUpdateJson(hotwords: List<String>): String {
            val hotwordText = hotwords.take(50).joinToString("、")
            val obj = buildJsonObject {
                put("event_id", "evt_${UUID.randomUUID().toString().take(8)}")
                put("type", "session.update")
                putJsonObject("session") {
                    put("modalities", buildJsonArray { add(JsonPrimitive("text")) })
                    put("input_audio_format", "pcm")
                    put("sample_rate", PcmUtils.SAMPLE_RATE)
                    putJsonObject("input_audio_transcription") {
                        put("language", "zh")
                        if (hotwordText.isNotEmpty()) {
                            putJsonObject("corpus") {
                                put("text", hotwordText)
                            }
                        }
                    }
                    putJsonObject("turn_detection") {
                        put("type", "server_vad")
                        put("threshold", 0.2)
                        put("silence_duration_ms", 400)
                    }
                }
            }
            return json.encodeToString(JsonObject.serializer(), obj)
        }

        internal fun buildQwenAudioAppendJson(pcmBytes: ByteArray): String {
            val base64 = Base64.getEncoder().encodeToString(pcmBytes)
            val obj = buildJsonObject {
                put("event_id", "evt_${UUID.randomUUID().toString().take(8)}")
                put("type", "input_audio_buffer.append")
                put("audio", base64)
            }
            return json.encodeToString(JsonObject.serializer(), obj)
        }

        internal fun buildQwenCommitJson(): String {
            return """{"type":"input_audio_buffer.commit"}"""
        }

        internal fun buildQwenFinishJson(): String {
            return """{"type":"session.finish"}"""
        }

        internal fun buildRunTaskJson(taskId: String, model: String): String {
            val obj = buildJsonObject {
                putJsonObject("header") {
                    put("action", "run-task")
                    put("task_id", taskId)
                    put("streaming", "duplex")
                }
                putJsonObject("payload") {
                    put("task_group", "audio")
                    put("task", "asr")
                    put("function", "recognition")
                    put("model", model)
                    putJsonObject("input") {}
                    putJsonObject("parameters") {
                        put("format", "pcm")
                        put("sample_rate", PcmUtils.SAMPLE_RATE)
                        put(
                            "language_hints",
                            buildJsonArray {
                                add(JsonPrimitive("zh"))
                                add(JsonPrimitive("en"))
                            }
                        )
                    }
                }
            }
            return json.encodeToString(JsonObject.serializer(), obj)
        }

        internal fun buildFinishTaskJson(taskId: String): String {
            val obj = buildJsonObject {
                putJsonObject("header") {
                    put("action", "finish-task")
                    put("task_id", taskId)
                    put("streaming", "duplex")
                }
                putJsonObject("payload") {}
            }
            return json.encodeToString(JsonObject.serializer(), obj)
        }
    }
}
