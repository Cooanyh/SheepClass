package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmUtils
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.AsrAuthMode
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
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class AsrConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

sealed interface AsrClientEvent {
    data class FrameReceived(
        val epoch: Long,
        val frame: VolcServerFrame.FullResponse
    ) : AsrClientEvent

    data class ErrorOccurred(
        val code: Int,
        val message: String,
        val fatal: Boolean
    ) : AsrClientEvent
}

/**
 * Thread-safe bounded byte queue that preserves up to 5 seconds (160,000 bytes)
 * of unsent 16kHz 16-bit mono PCM audio during WebSocket disconnections.
 */
class AudioPendingBuffer(
    private val maxBytes: Int = MAX_AUDIO_QUEUE_BYTES
) {
    private val queue = ArrayDeque<ByteArray>()
    private var totalBytes = 0

    @Synchronized
    fun enqueue(chunk: ByteArray) {
        if (chunk.isEmpty()) return
        if (chunk.size >= maxBytes) {
            queue.clear()
            val tail = chunk.copyOfRange(chunk.size - maxBytes, chunk.size)
            queue.addLast(tail)
            totalBytes = tail.size
            return
        }
        queue.addLast(chunk)
        totalBytes += chunk.size
        while (totalBytes > maxBytes && queue.isNotEmpty()) {
            val dropped = queue.removeFirst()
            totalBytes -= dropped.size
        }
    }

    @Synchronized
    fun drainAll(): List<ByteArray> {
        if (queue.isEmpty()) return emptyList()
        val out = ArrayList<ByteArray>(queue.size)
        while (queue.isNotEmpty()) {
            out.add(queue.removeFirst())
        }
        totalBytes = 0
        return out
    }

    @Synchronized
    fun currentByteCount(): Int = totalBytes

    @Synchronized
    fun clear() {
        queue.clear()
        totalBytes = 0
    }

    companion object {
        const val MAX_AUDIO_QUEUE_BYTES = PcmUtils.BYTES_PER_SECOND * 5 // 5 seconds = 160,000 bytes
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VolcAsrClient(
    private val okHttpClient: OkHttpClient
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val pendingAudioBuffer = AudioPendingBuffer()
    private val epochCounter = AtomicLong(0L)
    private val manuallyClosed = AtomicBoolean(true)
    private val finishingStream = AtomicBoolean(false)

    private val _connectionState = MutableStateFlow(AsrConnectionState.DISCONNECTED)
    val connectionState: StateFlow<AsrConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<AsrClientEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<AsrClientEvent> = _events.asSharedFlow()

    @Volatile
    private var currentSettings: AppSettings? = null
    @Volatile
    private var currentHotwords: List<String> = emptyList()
    @Volatile
    private var currentUid: String = "sheepclass-android"

    private val socketLock = Any()
    private var activeWebSocket: WebSocket? = null
    private var readyToSendAudio: Boolean = false
    private var activeEpoch: Long = 0L
    private var reconnectJob: Job? = null
    private var reconnectAttempt: Int = 0

    fun connect(
        settings: AppSettings,
        hotwords: List<String>,
        uid: String = "sheepclass-android"
    ) {
        if (!settings.hasValidAsrCredentials()) {
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrClientEvent.ErrorOccurred(
                        code = -1,
                        message = "请先在设置页配置火山引擎 ASR 鉴权密钥",
                        fatal = true
                    )
                )
            }
            return
        }

        currentSettings = settings
        currentHotwords = hotwords
        currentUid = uid
        manuallyClosed.set(false)
        finishingStream.set(false)
        reconnectJob?.cancel()
        reconnectAttempt = 0

        openSocketInternal(isReconnect = false)
    }

    fun sendAudioChunk(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return

        ioScope.launch(sendDispatcher) {
            if (manuallyClosed.get()) return@launch
            val ws: WebSocket?
            val canSend: Boolean
            synchronized(socketLock) {
                ws = activeWebSocket
                canSend = readyToSendAudio && ws != null
                if (!canSend) {
                    pendingAudioBuffer.enqueue(pcmBytes)
                }
            }

            if (canSend && ws != null) {
                val frame = VolcBinaryProtocol.packAudioChunk(pcmBytes, isLast = false)
                val enqueued = runCatching { ws.send(ByteString.of(*frame)) }.getOrDefault(false)
                if (!enqueued) {
                    synchronized(socketLock) {
                        readyToSendAudio = false
                        pendingAudioBuffer.enqueue(pcmBytes)
                    }
                    scheduleReconnect("WebSocket 发送队列已满或连接断开")
                }
            }
        }
    }

    suspend fun finishAndClose(waitForLastMs: Long = 1200L) = withContext(sendDispatcher) {
        manuallyClosed.set(true)
        finishingStream.set(true)
        reconnectJob?.cancel()

        val ws: WebSocket?
        val canSend: Boolean
        synchronized(socketLock) {
            ws = activeWebSocket
            canSend = readyToSendAudio && ws != null
        }

        if (canSend && ws != null) {
            val buffered = pendingAudioBuffer.drainAll()
            for (chunk in buffered) {
                val frame = VolcBinaryProtocol.packAudioChunk(chunk, isLast = false)
                runCatching { ws.send(ByteString.of(*frame)) }
            }
            val lastFrame = VolcBinaryProtocol.packAudioChunk(ByteArray(0), isLast = true)
            runCatching { ws.send(ByteString.of(*lastFrame)) }
            delay(waitForLastMs.coerceIn(100L, 2500L))
        }

        closeImmediately()
    }

    fun closeImmediately() {
        manuallyClosed.set(true)
        finishingStream.set(false)
        reconnectJob?.cancel()
        pendingAudioBuffer.clear()

        val wsToClose: WebSocket?
        synchronized(socketLock) {
            wsToClose = activeWebSocket
            activeWebSocket = null
            readyToSendAudio = false
        }
        runCatching { wsToClose?.close(1000, "Session ended") }
        _connectionState.value = AsrConnectionState.DISCONNECTED
    }

    fun pendingBufferedBytes(): Int = pendingAudioBuffer.currentByteCount()

    private fun openSocketInternal(isReconnect: Boolean) {
        val settings = currentSettings ?: return
        val endpoint = settings.asrEndpoint.trim().ifBlank { AppSettings.DEFAULT_ASR_ENDPOINT }
        val resourceId = settings.asrResourceId.trim().ifBlank { AppSettings.DEFAULT_ASR_RESOURCE_ID }
        val connectId = UUID.randomUUID().toString()
        val epoch = epochCounter.incrementAndGet()

        val requestBuilder = try {
            Request.Builder()
                .url(endpoint)
                .header("X-Api-Resource-Id", resourceId)
                .header("X-Api-Connect-Id", connectId)
        } catch (t: Throwable) {
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrClientEvent.ErrorOccurred(
                        code = -2,
                        message = "ASR WebSocket 地址无效: ${t.message}",
                        fatal = true
                    )
                )
            }
            return
        }

        when (settings.authMode) {
            AsrAuthMode.SINGLE_KEY -> {
                requestBuilder.header("X-Api-Key", settings.asrApiKey.trim())
            }
            AsrAuthMode.LEGACY_DUAL_KEY -> {
                requestBuilder.header("X-Api-App-Key", settings.asrAppKey.trim())
                requestBuilder.header("X-Api-Access-Key", settings.asrAccessKey.trim())
            }
        }

        synchronized(socketLock) {
            runCatching { activeWebSocket?.cancel() }
            activeWebSocket = null
            readyToSendAudio = false
            activeEpoch = epoch
        }

        _connectionState.value = if (isReconnect) {
            AsrConnectionState.RECONNECTING
        } else {
            AsrConnectionState.CONNECTING
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (manuallyClosed.get()) {
                    webSocket.close(1000, "Closed before open")
                    return
                }
                ioScope.launch(sendDispatcher) {
                    val initJson = VolcRequestFactory.buildFullClientRequestJson(
                        uid = currentUid,
                        enableNonstream = settings.asrEnableNonstream,
                        endpoint = endpoint,
                        hotwords = currentHotwords
                    )
                    val initFrame = VolcBinaryProtocol.packFullClientRequest(initJson)
                    val initOk = runCatching { webSocket.send(ByteString.of(*initFrame)) }
                        .getOrDefault(false)

                    if (!initOk) {
                        scheduleReconnect("发送初始化帧失败")
                        return@launch
                    }

                    // Drain buffered audio accumulated during connect/reconnect window
                    val buffered = pendingAudioBuffer.drainAll()
                    for (chunk in buffered) {
                        val audioFrame = VolcBinaryProtocol.packAudioChunk(chunk, isLast = false)
                        val sent = runCatching { webSocket.send(ByteString.of(*audioFrame)) }
                            .getOrDefault(false)
                        if (!sent) {
                            pendingAudioBuffer.enqueue(chunk)
                            scheduleReconnect("补发离线缓存音频失败")
                            return@launch
                        }
                    }

                    synchronized(socketLock) {
                        if (activeWebSocket === webSocket) {
                            readyToSendAudio = true
                            reconnectAttempt = 0
                        }
                    }
                    _connectionState.value = AsrConnectionState.CONNECTED
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                ioScope.launch {
                    val parsed = runCatching {
                        VolcBinaryProtocol.parseServerMessage(bytes.toByteArray())
                    }.getOrElse { err ->
                        _events.emit(
                            AsrClientEvent.ErrorOccurred(
                                code = -3,
                                message = "服务端协议解包失败: ${err.message}",
                                fatal = false
                            )
                        )
                        return@launch
                    }

                    when (parsed) {
                        is VolcServerFrame.FullResponse -> {
                            val code = parsed.payload.code ?: 0
                            if (code != 0) {
                                val msg = parsed.payload.message ?: "ASR 返回错误码 $code"
                                _events.emit(
                                    AsrClientEvent.ErrorOccurred(
                                        code = code,
                                        message = msg,
                                        fatal = isAuthErrorCode(code)
                                    )
                                )
                            } else {
                                _events.emit(
                                    AsrClientEvent.FrameReceived(
                                        epoch = epoch,
                                        frame = parsed
                                    )
                                )
                            }
                        }

                        is VolcServerFrame.ServerError -> {
                            val fatal = isAuthErrorCode(parsed.errorCode)
                            if (fatal) {
                                manuallyClosed.set(true)
                                _connectionState.value = AsrConnectionState.ERROR
                            }
                            _events.emit(
                                AsrClientEvent.ErrorOccurred(
                                    code = parsed.errorCode,
                                    message = "服务端错误 (${parsed.errorCode}): ${parsed.message}",
                                    fatal = fatal
                                )
                            )
                        }

                        is VolcServerFrame.Unknown -> Unit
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
                val logId = response?.header("X-Tt-Logid")?.takeIf { it.isNotBlank() }
                val isAuthFailure = httpCode == 401 || httpCode == 403
                val detail = buildString {
                    append(t.message ?: "网络连接失败")
                    if (httpCode != null) append(" (HTTP $httpCode)")
                    if (logId != null) append(" [logid=$logId]")
                }
                handleSocketTerminated(webSocket, detail, isAuthFailure = isAuthFailure)
            }
        }

        val ws = okHttpClient.newWebSocket(requestBuilder.build(), listener)
        synchronized(socketLock) {
            activeWebSocket = ws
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
                readyToSendAudio = false
            }
        }
        if (!wasActive) return

        if (manuallyClosed.get() || finishingStream.get()) {
            _connectionState.value = AsrConnectionState.DISCONNECTED
            return
        }

        if (isAuthFailure) {
            manuallyClosed.set(true)
            _connectionState.value = AsrConnectionState.ERROR
            ioScope.launch {
                _events.emit(
                    AsrClientEvent.ErrorOccurred(
                        code = 401,
                        message = "ASR 鉴权失败，请检查设置页密钥与 Resource-Id：$reason",
                        fatal = true
                    )
                )
            }
            return
        }

        scheduleReconnect(reason)
    }

    private fun scheduleReconnect(reason: String) {
        if (manuallyClosed.get() || finishingStream.get()) return
        if (reconnectJob?.isActive == true) return

        reconnectJob = ioScope.launch {
            _connectionState.value = AsrConnectionState.RECONNECTING
            val backoffMs = when (reconnectAttempt) {
                0 -> 300L
                1 -> 1000L
                2 -> 2500L
                else -> 4000L
            }
            reconnectAttempt++
            val backoffLabel = if (backoffMs < 1000L) "${backoffMs}ms" else "${backoffMs / 1000}s"
            _events.emit(
                AsrClientEvent.ErrorOccurred(
                    code = 0,
                    message = "ASR 连接中断，$backoffLabel 后自动重连：$reason",
                    fatal = false
                )
            )
            delay(backoffMs)
            if (!manuallyClosed.get() && !finishingStream.get()) {
                openSocketInternal(isReconnect = true)
            }
        }
    }

    private fun isAuthErrorCode(code: Int): Boolean {
        return code == 401 || code == 403 || code in 45000000..45000999
    }
}
