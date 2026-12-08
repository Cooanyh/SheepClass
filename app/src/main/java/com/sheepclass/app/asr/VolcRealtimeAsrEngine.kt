package com.sheepclass.app.asr

import com.sheepclass.app.audio.PcmPacketAccumulator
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
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Volcengine V3 bidirectional streaming ASR engine wrapping [VolcAsrClient] and [UtteranceTracker],
 * enhanced with idle-silence auto-disconnect and accurate billed audio duration tracking.
 */
class VolcRealtimeAsrEngine(
    wsClient: OkHttpClient
) : AsrEngine {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val volcAsrClient = VolcAsrClient(wsClient)
    private val utteranceTracker = UtteranceTracker()
    private val packetAccumulator = PcmPacketAccumulator(targetFramesPerPacket = 1)
    private val manuallyClosed = AtomicBoolean(true)
    private val standbyIdle = AtomicBoolean(false)
    private val billedBytesSinceReport = AtomicLong(0L)

    @Volatile
    private var currentSettings: AppSettings = AppSettings()
    @Volatile
    private var currentHotwords: List<String> = emptyList()
    @Volatile
    private var currentUid: String = "sheepclass-android"
    @Volatile
    private var lastProcessedEpoch: Long = -1L
    @Volatile
    private var lastSpeechActivityMs: Long = 0L

    private var eventForwardJob: Job? = null
    private var stateForwardJob: Job? = null

    private val _connectionState = MutableStateFlow(AsrConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<AsrConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<AsrEngineEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<AsrEngineEvent> = _events.asSharedFlow()

    init {
        stateForwardJob = ioScope.launch {
            volcAsrClient.connectionState.collect { state ->
                if (standbyIdle.get() && !manuallyClosed.get() && state == AsrConnectionState.DISCONNECTED) {
                    _connectionState.value = AsrConnectionState.CONNECTED
                } else {
                    _connectionState.value = state
                }
            }
        }
        eventForwardJob = ioScope.launch {
            volcAsrClient.events.collect { event ->
                when (event) {
                    is AsrClientEvent.ErrorOccurred -> {
                        if (!standbyIdle.get()) {
                            _events.emit(
                                AsrEngineEvent.ErrorOccurred(
                                    code = event.code,
                                    message = event.message,
                                    fatal = event.fatal
                                )
                            )
                        }
                    }

                    is AsrClientEvent.FrameReceived -> {
                        if (event.epoch != lastProcessedEpoch) {
                            lastProcessedEpoch = event.epoch
                            utteranceTracker.onNewConnectionEpoch(event.epoch)
                        }
                        val update = utteranceTracker.processResponse(
                            result = event.frame.payload.result,
                            isLastPackage = event.frame.isLastPackage
                        )
                        _events.emit(AsrEngineEvent.DraftUpdated(update.activeDraftText))
                        if (update.finalizedUtterances.isNotEmpty()) {
                            _events.emit(AsrEngineEvent.UtteranceFinalized(update.finalizedUtterances))
                        }
                    }
                }
            }
        }
    }

    override fun start(settings: AppSettings, hotwords: List<String>, uid: String) {
        currentSettings = settings
        currentHotwords = hotwords
        currentUid = uid
        manuallyClosed.set(false)
        standbyIdle.set(false)
        lastProcessedEpoch = -1L
        billedBytesSinceReport.set(0L)
        utteranceTracker.resetAll()
        packetAccumulator.reset()
        lastSpeechActivityMs = System.currentTimeMillis()
        volcAsrClient.connect(settings = settings, hotwords = hotwords, uid = uid)
    }

    override fun onAudioFrame(
        vadResult: VadGateResult,
        boostedFrames: List<ShortArray>,
        currentElapsedMs: Long
    ) {
        if (manuallyClosed.get()) return
        val now = System.currentTimeMillis()

        if (boostedFrames.isNotEmpty()) {
            lastSpeechActivityMs = now
            if (standbyIdle.compareAndSet(true, false)) {
                volcAsrClient.connect(
                    settings = currentSettings,
                    hotwords = currentHotwords,
                    uid = currentUid
                )
            }
            for (frame in boostedFrames) {
                val packet = packetAccumulator.append(frame)
                if (packet != null) {
                    billedBytesSinceReport.addAndGet(packet.size.toLong())
                    volcAsrClient.sendAudioChunk(packet)
                }
            }
            if (vadResult.speechJustStarted || vadResult.speechJustEnded) {
                packetAccumulator.flush()?.let { packet ->
                    billedBytesSinceReport.addAndGet(packet.size.toLong())
                    volcAsrClient.sendAudioChunk(packet)
                }
            }
            return
        }

        if (vadResult.speechJustEnded) {
            packetAccumulator.flush()?.let { packet ->
                billedBytesSinceReport.addAndGet(packet.size.toLong())
                volcAsrClient.sendAudioChunk(packet)
            }
        }

        val idleSec = currentSettings.asrIdleDisconnectSec
        if (idleSec > 0 && !standbyIdle.get() && !vadResult.isSpeechActive) {
            if (now - lastSpeechActivityMs >= idleSec * 1000L) {
                enterIdleStandby()
            }
        }
    }

    override suspend fun finishAndClose(waitForLastMs: Long) {
        manuallyClosed.set(true)
        standbyIdle.set(false)
        packetAccumulator.flush()?.let { packet ->
            billedBytesSinceReport.addAndGet(packet.size.toLong())
            volcAsrClient.sendAudioChunk(packet)
        }
        volcAsrClient.finishAndClose(waitForLastMs = waitForLastMs)
        flushRemainingDraft()
        flushBilledAudio()
    }

    override fun closeImmediately() {
        manuallyClosed.set(true)
        standbyIdle.set(false)
        packetAccumulator.reset()
        volcAsrClient.closeImmediately()
        flushBilledAudio()
    }

    private fun enterIdleStandby() {
        if (!standbyIdle.compareAndSet(false, true)) return
        ioScope.launch {
            packetAccumulator.flush()?.let { packet ->
                billedBytesSinceReport.addAndGet(packet.size.toLong())
                volcAsrClient.sendAudioChunk(packet)
            }
            volcAsrClient.finishAndClose(waitForLastMs = 600L)
            flushRemainingDraft()
            flushBilledAudio()
            if (!manuallyClosed.get()) {
                _connectionState.value = AsrConnectionState.CONNECTED
            }
        }
    }

    private suspend fun flushRemainingDraft() {
        val remaining = utteranceTracker.flushPendingDraft()
        _events.emit(AsrEngineEvent.DraftUpdated(""))
        if (remaining.isNotEmpty()) {
            _events.emit(AsrEngineEvent.UtteranceFinalized(remaining))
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
}
