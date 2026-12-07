package com.sheepclass.app

import android.content.Context
import com.sheepclass.app.asr.AsrClientEvent
import com.sheepclass.app.asr.AsrConnectionState
import com.sheepclass.app.asr.FinalizedUtterance
import com.sheepclass.app.asr.UtteranceTracker
import com.sheepclass.app.asr.VolcAsrClient
import com.sheepclass.app.audio.AudioCaptureEngine
import com.sheepclass.app.audio.AudioEffectStatus
import com.sheepclass.app.audio.DspConfig
import com.sheepclass.app.audio.FarFieldDspProcessor
import com.sheepclass.app.audio.PcmPacketAccumulator
import com.sheepclass.app.audio.RecordingForegroundService
import com.sheepclass.app.audio.SileroSpeechDetector
import com.sheepclass.app.audio.VadGatekeeper
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.ClassroomSessionEntity
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.TranscriptRefiner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

enum class RecordingState {
    IDLE,
    RECORDING,
    PAUSED
}

data class SessionRuntimeState(
    val sessionId: Long = 0L,
    val sessionTitle: String = "绵羊课堂",
    val isSessionEnded: Boolean = false,
    val recordingState: RecordingState = RecordingState.IDLE,
    val connectionState: AsrConnectionState = AsrConnectionState.DISCONNECTED,
    val elapsedMs: Long = 0L,
    val draftText: String = "",
    val isSpeechActive: Boolean = false,
    val audioEffectStatus: AudioEffectStatus = AudioEffectStatus(),
    val errorMessage: String? = null,
    val refiningCount: Int = 0
) {
    val isRecording: Boolean get() = recordingState == RecordingState.RECORDING
    val isPaused: Boolean get() = recordingState == RecordingState.PAUSED
    val isIdle: Boolean get() = recordingState == RecordingState.IDLE
}

@OptIn(ExperimentalCoroutinesApi::class)
class ClassroomSessionController(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val classroomRepository: ClassroomRepository,
    private val transcriptRefiner: TranscriptRefiner,
    okHttpClient: OkHttpClient
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val frameDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val lifecycleMutex = Mutex()

    private val audioCaptureEngine = AudioCaptureEngine()
    val dspProcessor = FarFieldDspProcessor()
    private val packetAccumulator = PcmPacketAccumulator(targetFramesPerPacket = 4)
    private val asrClient = VolcAsrClient(okHttpClient)
    private val utteranceTracker = UtteranceTracker()

    @Volatile
    private var vadGatekeeper: VadGatekeeper? = null

    private var frameChannel: Channel<ShortArray>? = null
    private var frameWorkerJob: Job? = null
    private var timerJob: Job? = null

    @Volatile
    private var latestSettings: AppSettings = AppSettings()

    private var lastProcessedEpoch: Long = -1L
    private var reconnectTimeOffsetMs: Long = 0L
    private val pendingRefineBuffer = ArrayList<TranscriptSegmentEntity>()
    private var previousFinalTextForRefine: String? = null
    private val refineBufferMutex = Mutex()

    private val _runtimeState = MutableStateFlow(SessionRuntimeState())
    val runtimeState: StateFlow<SessionRuntimeState> = _runtimeState.asStateFlow()

    val audioLevelFlow: StateFlow<Float> = dspProcessor.audioLevelFlow

    init {
        ioScope.launch {
            lifecycleMutex.withLock {
                if (_runtimeState.value.sessionId == 0L) {
                    val session = classroomRepository.getOrCreateActiveSession()
                    setCurrentSessionState(session)
                }
            }
        }

        ioScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                latestSettings = settings
                dspProcessor.updateConfig(
                    DspConfig(
                        maxGain = settings.dspMaxGain,
                        noiseGateRms = settings.dspNoiseGateRms,
                        targetRms = settings.dspTargetRms
                    )
                )
                vadGatekeeper?.vadEnabled = settings.vadEnabled
            }
        }

        ioScope.launch {
            asrClient.connectionState.collect { connState ->
                _runtimeState.update { it.copy(connectionState = connState) }
            }
        }

        ioScope.launch {
            asrClient.events.collect { event ->
                handleAsrEvent(event)
            }
        }
    }

    suspend fun startRecording() = lifecycleMutex.withLock {
        val current = _runtimeState.value
        if (current.isRecording) return@withLock

        val settings = settingsRepository.getCurrentSettings()
        latestSettings = settings

        if (!settings.hasValidAsrCredentials()) {
            _runtimeState.update {
                it.copy(errorMessage = "请先在右上角「设置」中配置火山引擎 ASR 鉴权密钥")
            }
            return@withLock
        }

        var session = current.sessionId.takeIf { it > 0L }?.let {
            classroomRepository.getSessionById(it)
        }
        if (session == null || session.isEnded) {
            session = classroomRepository.createNewSession()
            setCurrentSessionState(session)
        }

        if (current.isIdle) {
            utteranceTracker.resetAll()
            lastProcessedEpoch = -1L
            reconnectTimeOffsetMs = session.durationMs
            refineBufferMutex.withLock {
                pendingRefineBuffer.clear()
                previousFinalTextForRefine = null
            }
        } else {
            reconnectTimeOffsetMs = _runtimeState.value.elapsedMs
        }

        val hotwords = classroomRepository.decodeHotwords(session.hotwordsJson)
        dspProcessor.reset()
        dspProcessor.updateConfig(
            DspConfig(
                maxGain = settings.dspMaxGain,
                noiseGateRms = settings.dspNoiseGateRms,
                targetRms = settings.dspTargetRms
            )
        )
        packetAccumulator.reset()

        val gate = ensureVadGatekeeper(settings.vadEnabled)
        gate.reset()

        _runtimeState.update {
            it.copy(
                recordingState = RecordingState.RECORDING,
                errorMessage = null
            )
        }

        asrClient.connect(
            settings = settings,
            hotwords = hotwords,
            uid = "sheepclass-${session.id}"
        )

        startFrameWorker(gate)
        startTimerLoop(session.id)

        audioCaptureEngine.start(
            onFrame = { frame ->
                frameChannel?.trySend(frame)
            },
            onEffectsReady = { effects ->
                _runtimeState.update { it.copy(audioEffectStatus = effects) }
            },
            onError = { err ->
                ioScope.launch {
                    _runtimeState.update {
                        it.copy(errorMessage = "麦克风采集异常：${err.message}")
                    }
                    pauseRecording()
                }
            }
        )

        RecordingForegroundService.startOrUpdate(
            context = appContext,
            title = session.title,
            isPaused = false
        )
    }

    suspend fun pauseRecording() = lifecycleMutex.withLock {
        val current = _runtimeState.value
        if (!current.isRecording) return@withLock

        stopCapturePipelineLocked()
        asrClient.finishAndClose(waitForLastMs = 800L)
        flushRemainingDraftLocked()

        val elapsed = _runtimeState.value.elapsedMs
        if (current.sessionId > 0L) {
            classroomRepository.updateDurationAndState(
                sessionId = current.sessionId,
                durationMs = elapsed,
                isEnded = false
            )
        }

        _runtimeState.update {
            it.copy(
                recordingState = RecordingState.PAUSED,
                isSpeechActive = false
            )
        }

        RecordingForegroundService.startOrUpdate(
            context = appContext,
            title = _runtimeState.value.sessionTitle,
            isPaused = true
        )
    }

    suspend fun resumeRecording() {
        startRecording()
    }

    suspend fun stopAndEndSession() = lifecycleMutex.withLock {
        val current = _runtimeState.value
        stopCapturePipelineLocked()

        if (current.recordingState != RecordingState.IDLE) {
            asrClient.finishAndClose(waitForLastMs = 1200L)
            flushRemainingDraftLocked()
        } else {
            asrClient.closeImmediately()
        }

        val sessionId = _runtimeState.value.sessionId
        val elapsed = _runtimeState.value.elapsedMs
        if (sessionId > 0L) {
            classroomRepository.updateDurationAndState(
                sessionId = sessionId,
                durationMs = elapsed,
                isEnded = true
            )
            flushPendingRefinementBatch(sessionId)
        }

        _runtimeState.update {
            it.copy(
                recordingState = RecordingState.IDLE,
                isSessionEnded = true,
                isSpeechActive = false,
                draftText = ""
            )
        }

        RecordingForegroundService.stop(appContext)
    }

    suspend fun startNewSession() = lifecycleMutex.withLock {
        if (_runtimeState.value.recordingState != RecordingState.IDLE) {
            return@withLock
        }
        utteranceTracker.resetAll()
        lastProcessedEpoch = -1L
        reconnectTimeOffsetMs = 0L
        refineBufferMutex.withLock {
            pendingRefineBuffer.clear()
            previousFinalTextForRefine = null
        }
        val session = classroomRepository.createNewSession()
        setCurrentSessionState(session)
    }

    suspend fun updateCurrentSessionTitle(newTitle: String) {
        val sessionId = _runtimeState.value.sessionId
        if (sessionId <= 0L) return
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        classroomRepository.updateTitle(sessionId, clean)
        _runtimeState.update { it.copy(sessionTitle = clean) }
        if (_runtimeState.value.recordingState != RecordingState.IDLE) {
            RecordingForegroundService.startOrUpdate(
                context = appContext,
                title = clean,
                isPaused = _runtimeState.value.isPaused
            )
        }
    }

    suspend fun updateCurrentSessionContext(outlineText: String, hotwords: List<String>) {
        val sessionId = _runtimeState.value.sessionId
        if (sessionId <= 0L) return
        classroomRepository.updateContext(sessionId, outlineText, hotwords)
    }

    fun clearError() {
        _runtimeState.update { it.copy(errorMessage = null) }
    }

    fun release() {
        ioScope.launch {
            lifecycleMutex.withLock {
                stopCapturePipelineLocked()
                asrClient.closeImmediately()
                vadGatekeeper?.close()
                vadGatekeeper = null
                RecordingForegroundService.stop(appContext)
            }
        }
    }

    private fun setCurrentSessionState(session: ClassroomSessionEntity) {
        _runtimeState.update {
            it.copy(
                sessionId = session.id,
                sessionTitle = session.title,
                isSessionEnded = session.isEnded,
                recordingState = RecordingState.IDLE,
                elapsedMs = session.durationMs,
                draftText = "",
                isSpeechActive = false,
                errorMessage = null
            )
        }
    }

    private fun ensureVadGatekeeper(vadEnabled: Boolean): VadGatekeeper {
        val existing = vadGatekeeper
        if (existing != null) {
            existing.vadEnabled = vadEnabled
            return existing
        }
        val detector = SileroSpeechDetector(appContext)
        return VadGatekeeper(detector = detector).also {
            it.vadEnabled = vadEnabled
            vadGatekeeper = it
        }
    }

    private fun startFrameWorker(gate: VadGatekeeper) {
        frameWorkerJob?.cancel()
        val channel = Channel<ShortArray>(capacity = 256)
        frameChannel = channel

        frameWorkerJob = ioScope.launch(frameDispatcher) {
            for (rawFrame in channel) {
                val enhanced = dspProcessor.processFrame(rawFrame)
                val result = gate.processFrame(enhanced)
                _runtimeState.update { it.copy(isSpeechActive = result.isSpeechActive) }

                for (voicedFrame in result.framesToSend) {
                    val packet = packetAccumulator.append(voicedFrame)
                    if (packet != null) {
                        asrClient.sendAudioChunk(packet)
                    }
                }

                if (result.speechJustEnded) {
                    val tailPacket = packetAccumulator.flush()
                    if (tailPacket != null) {
                        asrClient.sendAudioChunk(tailPacket)
                    }
                }
            }
        }
    }

    private fun startTimerLoop(sessionId: Long) {
        timerJob?.cancel()
        timerJob = ioScope.launch {
            var persistTick = 0
            while (isActive && _runtimeState.value.isRecording) {
                delay(500L)
                if (!_runtimeState.value.isRecording) break
                val newElapsed = _runtimeState.value.elapsedMs + 500L
                _runtimeState.update { it.copy(elapsedMs = newElapsed) }
                persistTick++
                if (persistTick % 10 == 0) {
                    classroomRepository.updateDurationAndState(
                        sessionId = sessionId,
                        durationMs = newElapsed,
                        isEnded = false
                    )
                }
            }
        }
    }

    private fun stopCapturePipelineLocked() {
        timerJob?.cancel()
        timerJob = null
        audioCaptureEngine.stop()
        frameChannel?.close()
        frameChannel = null
        frameWorkerJob?.cancel()
        frameWorkerJob = null

        val remainingPacket = packetAccumulator.flush()
        if (remainingPacket != null) {
            asrClient.sendAudioChunk(remainingPacket)
        }
        dspProcessor.reset()
        vadGatekeeper?.reset()
    }

    private suspend fun handleAsrEvent(event: AsrClientEvent) {
        when (event) {
            is AsrClientEvent.ErrorOccurred -> {
                _runtimeState.update { it.copy(errorMessage = event.message) }
            }

            is AsrClientEvent.FrameReceived -> {
                if (event.epoch != lastProcessedEpoch) {
                    if (lastProcessedEpoch != -1L) {
                        reconnectTimeOffsetMs = _runtimeState.value.elapsedMs
                    }
                    lastProcessedEpoch = event.epoch
                    utteranceTracker.onNewConnectionEpoch(event.epoch)
                }

                val update = utteranceTracker.processResponse(
                    result = event.frame.payload.result,
                    isLastPackage = event.frame.isLastPackage
                )
                _runtimeState.update { it.copy(draftText = update.activeDraftText) }

                if (update.finalizedUtterances.isNotEmpty()) {
                    persistFinalizedUtterances(update.finalizedUtterances)
                }
            }
        }
    }

    private suspend fun flushRemainingDraftLocked() {
        val remaining = utteranceTracker.flushPendingDraft()
        _runtimeState.update { it.copy(draftText = "") }
        if (remaining.isNotEmpty()) {
            persistFinalizedUtterances(remaining)
        }
    }

    private suspend fun persistFinalizedUtterances(utterances: List<FinalizedUtterance>) {
        val sessionId = _runtimeState.value.sessionId
        if (sessionId <= 0L) return

        val baseOffset = reconnectTimeOffsetMs
        for (utt in utterances) {
            val startMs = (baseOffset + utt.startTimeMs).coerceAtLeast(0L)
            val endMs = maxOf(startMs, baseOffset + utt.endTimeMs)
            val saved = classroomRepository.appendFinalSegment(
                sessionId = sessionId,
                utteranceKey = utt.utteranceKey,
                rawText = utt.text,
                startTimeMs = startMs,
                endTimeMs = endMs
            )

            var batchToRefine: List<TranscriptSegmentEntity>? = null
            var prevContext: String? = null

            refineBufferMutex.withLock {
                pendingRefineBuffer.add(saved)
                if (pendingRefineBuffer.size >= TranscriptRefiner.BATCH_SIZE) {
                    batchToRefine = pendingRefineBuffer.toList()
                    prevContext = previousFinalTextForRefine
                    previousFinalTextForRefine = pendingRefineBuffer.last().rawText
                    pendingRefineBuffer.clear()
                }
            }

            batchToRefine?.let { batch ->
                launchRefineJob(sessionId, batch, prevContext)
            }
        }
    }

    private suspend fun flushPendingRefinementBatch(sessionId: Long) {
        var batch: List<TranscriptSegmentEntity> = emptyList()
        var prevContext: String? = null
        refineBufferMutex.withLock {
            if (pendingRefineBuffer.isNotEmpty()) {
                batch = pendingRefineBuffer.toList()
                prevContext = previousFinalTextForRefine
                previousFinalTextForRefine = pendingRefineBuffer.last().rawText
                pendingRefineBuffer.clear()
            }
        }
        if (batch.isNotEmpty()) {
            launchRefineJob(sessionId, batch, prevContext)
        }
    }

    private fun launchRefineJob(
        sessionId: Long,
        batch: List<TranscriptSegmentEntity>,
        previousText: String?
    ) {
        val settings = latestSettings
        if (!settings.hasValidLlmCredentials()) return

        ioScope.launch {
            _runtimeState.update { it.copy(refiningCount = it.refiningCount + 1) }
            try {
                val session = classroomRepository.getSessionById(sessionId) ?: return@launch
                val hotwords = classroomRepository.decodeHotwords(session.hotwordsJson)
                val contextText = buildString {
                    if (hotwords.isNotEmpty()) {
                        append("关键词：")
                        append(hotwords.joinToString("、"))
                        append('\n')
                    }
                    if (session.outlineText.isNotBlank()) {
                        append(session.outlineText.trim())
                    }
                }

                val refinedList = transcriptRefiner.refineBatch(
                    settings = settings,
                    outlineAndHotwords = contextText,
                    previousFinalText = previousText,
                    sentencesToRefine = batch.map { it.rawText }
                ) ?: return@launch

                batch.forEachIndexed { idx, segment ->
                    val refined = refinedList.getOrNull(idx)?.trim()
                    if (!refined.isNullOrEmpty()) {
                        classroomRepository.applyRefinement(segment.id, refined)
                    }
                }
            } finally {
                _runtimeState.update { it.copy(refiningCount = (it.refiningCount - 1).coerceAtLeast(0)) }
            }
        }
    }
}
