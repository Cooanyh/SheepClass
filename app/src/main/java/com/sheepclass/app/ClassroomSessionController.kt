package com.sheepclass.app

import android.content.Context
import com.sheepclass.app.asr.AsrConnectionState
import com.sheepclass.app.asr.AsrEngine
import com.sheepclass.app.asr.AsrEngineEvent
import com.sheepclass.app.asr.AsrEngineFactory
import com.sheepclass.app.asr.FinalizedUtterance
import com.sheepclass.app.asr.LocalModelManager
import com.sheepclass.app.audio.AudioCaptureEngine
import com.sheepclass.app.audio.AudioEffectStatus
import com.sheepclass.app.audio.DspConfig
import com.sheepclass.app.audio.DspMetrics
import com.sheepclass.app.audio.FarFieldDspProcessor
import com.sheepclass.app.audio.RecordingForegroundService
import com.sheepclass.app.audio.SileroSpeechDetector
import com.sheepclass.app.audio.VadGatekeeper
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.UsageCostTracker
import com.sheepclass.app.data.db.ClassroomSessionEntity
import com.sheepclass.app.data.db.SegmentTag
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.AsrEngineType
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.ClassroomAiAssistant
import com.sheepclass.app.llm.QuestionRadarDetector
import com.sheepclass.app.llm.QuestionTriggerDecision
import com.sheepclass.app.llm.RecentQuestionWindow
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
    val latestFinalText: String = "",
    val isSpeechActive: Boolean = false,
    val audioEffectStatus: AudioEffectStatus = AudioEffectStatus(),
    val errorMessage: String? = null,
    val refiningCount: Int = 0,
    val activeTeacherQuestion: TeacherQuestionEntity? = null,
    val isAnalyzingQuestion: Boolean = false,
    val isGeneratingPostClass: Boolean = false,
    val postClassReadySessionId: Long? = null,
    val catchupPoints: List<String> = emptyList(),
    val isGeneratingCatchup: Boolean = false,
    val pendingQuickTag: String = ""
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
    private val classroomAiAssistant: ClassroomAiAssistant,
    private val okHttpClient: OkHttpClient,
    private val httpOkHttpClient: OkHttpClient = okHttpClient,
    private val usageCostTracker: UsageCostTracker? = null,
    private val localModelManager: LocalModelManager? = null
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val frameDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val lifecycleMutex = Mutex()

    private val audioCaptureEngine = AudioCaptureEngine()
    val dspProcessor = FarFieldDspProcessor()

    @Volatile
    private var activeAsrEngine: AsrEngine? = null
    private var engineStateJob: Job? = null
    private var engineEventsJob: Job? = null

    @Volatile
    private var vadGatekeeper: VadGatekeeper? = null

    private var frameChannel: Channel<ShortArray>? = null
    private var frameWorkerJob: Job? = null
    private var timerJob: Job? = null

    @Volatile
    private var latestSettings: AppSettings = AppSettings()

    private var reconnectTimeOffsetMs: Long = 0L
    private var recordingSegmentStartElapsedMs: Long = 0L
    private val pendingRefineBuffer = ArrayList<TranscriptSegmentEntity>()
    private var previousFinalTextForRefine: String? = null
    private var pendingRefineFlushJob: Job? = null
    private val refineBufferMutex = Mutex()
    private val checkedQuestionKeys = HashSet<String>()
    private val recentContextSentences = ArrayDeque<String>(8)
    private val recentTimedUtterances = ArrayDeque<Pair<Long, String>>(6)
    private val recentCandidateWindow = RecentQuestionWindow(windowMs = 15_000L)
    private val answeredQuestionWindow = RecentQuestionWindow()
    private var pendingQuestionDebounceJob: Job? = null
    private var lastSoftCueTriggerMs: Long = 0L

    private val _runtimeState = MutableStateFlow(SessionRuntimeState())
    val runtimeState: StateFlow<SessionRuntimeState> = _runtimeState.asStateFlow()

    val audioLevelFlow: StateFlow<Float> = dspProcessor.audioLevelFlow
    val dspMetricsFlow: StateFlow<DspMetrics> = dspProcessor.metricsFlow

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
                        targetRms = settings.dspTargetRms,
                        speechClarityBoost = settings.speechClarityBoost
                    )
                )
                vadGatekeeper?.vadEnabled = settings.vadEnabled
            }
        }
    }

    suspend fun startRecording() = lifecycleMutex.withLock {
        val current = _runtimeState.value
        if (current.isRecording) return@withLock

        val settings = settingsRepository.getCurrentSettings()
        latestSettings = settings

        if (settings.asrEngineType == AsrEngineType.LOCAL_OFFLINE && localModelManager?.isModelReady() != true) {
            _runtimeState.update {
                it.copy(errorMessage = "请先在「设置 -> 语音转写」中下载本地离线模型")
            }
            return@withLock
        }

        if (!settings.hasValidAsrCredentials()) {
            _runtimeState.update {
                it.copy(errorMessage = "请先在右上角「设置」中配置「${settings.asrEngineType.shortName}」密钥或服务地址")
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
            reconnectTimeOffsetMs = session.durationMs
            refineBufferMutex.withLock {
                pendingRefineFlushJob?.cancel()
                pendingRefineFlushJob = null
                pendingRefineBuffer.clear()
                previousFinalTextForRefine = null
            }
            checkedQuestionKeys.clear()
            recentContextSentences.clear()
            recentTimedUtterances.clear()
            recentCandidateWindow.clear()
            answeredQuestionWindow.clear()
            pendingQuestionDebounceJob?.cancel()
            pendingQuestionDebounceJob = null
            lastSoftCueTriggerMs = 0L
        } else {
            reconnectTimeOffsetMs = _runtimeState.value.elapsedMs
        }

        val hotwords = classroomRepository.decodeHotwords(session.hotwordsJson)
        dspProcessor.reset()
        dspProcessor.updateConfig(
            DspConfig(
                maxGain = settings.dspMaxGain,
                noiseGateRms = settings.dspNoiseGateRms,
                targetRms = settings.dspTargetRms,
                speechClarityBoost = settings.speechClarityBoost
            )
        )

        val gate = ensureVadGatekeeper(settings.vadEnabled)
        gate.reset()

        _runtimeState.update {
            it.copy(
                recordingState = RecordingState.RECORDING,
                errorMessage = null
            )
        }
        recordingSegmentStartElapsedMs = _runtimeState.value.elapsedMs

        val engine = recreateAsrEngine(settings)
        engine.start(
            settings = settings,
            hotwords = hotwords,
            uid = "sheepclass-${session.id}"
        )

        startFrameWorker(gate)
        startTimerLoop(session.id)

        audioCaptureEngine.start(
            enableHardwareNs = settings.hardwareNsEnabled,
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
        activeAsrEngine?.finishAndClose(waitForLastMs = 800L)
        _runtimeState.update { it.copy(draftText = "") }

        val elapsed = _runtimeState.value.elapsedMs
        recordingSegmentStartElapsedMs = elapsed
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
            activeAsrEngine?.finishAndClose(waitForLastMs = 1200L)
            _runtimeState.update { it.copy(draftText = "") }
        } else {
            activeAsrEngine?.closeImmediately()
        }

        val sessionId = _runtimeState.value.sessionId
        val elapsed = _runtimeState.value.elapsedMs
        recordingSegmentStartElapsedMs = elapsed
        if (sessionId > 0L) {
            classroomRepository.updateDurationAndState(
                sessionId = sessionId,
                durationMs = elapsed,
                isEnded = true
            )
            flushPendingRefinementBatch(sessionId)
            launchPostClassSummaryIfEnabled(sessionId)
        }
        localModelManager?.releaseCachedRecognizer()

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
        reconnectTimeOffsetMs = 0L
        refineBufferMutex.withLock {
            pendingRefineBuffer.clear()
            previousFinalTextForRefine = null
        }
        checkedQuestionKeys.clear()
        recentContextSentences.clear()
        val session = classroomRepository.createNewSession()
        setCurrentSessionState(session)
    }

    suspend fun resumeHistoricalSession(sessionId: Long): Boolean = lifecycleMutex.withLock {
        if (_runtimeState.value.recordingState != RecordingState.IDLE) {
            return@withLock false
        }
        val session = classroomRepository.getSessionById(sessionId) ?: return@withLock false
        if (session.isEnded) {
            classroomRepository.updateDurationAndState(
                sessionId = sessionId,
                durationMs = session.durationMs,
                isEnded = false
            )
        }
        reconnectTimeOffsetMs = session.durationMs
        refineBufferMutex.withLock {
            pendingRefineFlushJob?.cancel()
            pendingRefineFlushJob = null
            pendingRefineBuffer.clear()
            previousFinalTextForRefine = null
        }
        checkedQuestionKeys.clear()
        recentContextSentences.clear()
        setCurrentSessionState(session.copy(isEnded = false))
        true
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

    fun dismissActiveQuestion() {
        val q = _runtimeState.value.activeTeacherQuestion
        _runtimeState.update { it.copy(activeTeacherQuestion = null) }
        if (q != null) {
            ioScope.launch {
                classroomRepository.dismissTeacherQuestion(q.id)
            }
        }
    }

    fun clearPostClassReadyNotice() {
        _runtimeState.update { it.copy(postClassReadySessionId = null) }
    }

    fun dismissCatchup() {
        _runtimeState.update { it.copy(catchupPoints = emptyList()) }
    }

    fun requestRecentCatchup() {
        val settings = latestSettings
        if (!settings.hasValidLlmCredentials()) {
            _runtimeState.update { it.copy(errorMessage = "请先在「设置」中填入 AI 助教密钥，才能使用走神速览") }
            return
        }
        val sessionId = _runtimeState.value.sessionId
        if (sessionId <= 0L || _runtimeState.value.isGeneratingCatchup) return

        ioScope.launch {
            _runtimeState.update { it.copy(isGeneratingCatchup = true) }
            try {
                val segments = classroomRepository.getSegmentsOnce(sessionId)
                val recent = segments.takeLast(12).map { it.displayText }.toMutableList()
                val draft = _runtimeState.value.draftText.trim()
                if (draft.isNotEmpty()) {
                    recent.add(draft)
                }
                if (recent.isEmpty()) {
                    _runtimeState.update { it.copy(errorMessage = "当前还没有讲课内容，稍等老师开口后再试") }
                    return@launch
                }
                val session = classroomRepository.getSessionById(sessionId)
                val contextText = if (session != null) {
                    buildSessionContextText(
                        hotwords = classroomRepository.decodeHotwords(session.hotwordsJson),
                        outlineText = session.outlineText
                    )
                } else {
                    ""
                }
                val points = classroomAiAssistant.summarizeRecentCatchup(
                    settings = settings,
                    outlineAndHotwords = contextText,
                    recentSentences = recent
                )
                if (points.isNullOrEmpty()) {
                    _runtimeState.update {
                        it.copy(
                            errorMessage = "速览总结失败：${classroomAiAssistant.lastErrorMessage ?: "请检查网络或 AI 助教密钥"}"
                        )
                    }
                } else {
                    _runtimeState.update { it.copy(catchupPoints = points) }
                }
            } finally {
                _runtimeState.update { it.copy(isGeneratingCatchup = false) }
            }
        }
    }

    fun applyQuickTag(tag: String) {
        val sessionId = _runtimeState.value.sessionId
        if (sessionId <= 0L) return
        val hasDraft = _runtimeState.value.draftText.isNotBlank()
        if (hasDraft) {
            val nextPending = if (_runtimeState.value.pendingQuickTag == tag) SegmentTag.NONE else tag
            _runtimeState.update { it.copy(pendingQuickTag = nextPending) }
            return
        }
        ioScope.launch {
            val segments = classroomRepository.getSegmentsOnce(sessionId)
            val lastSeg = segments.lastOrNull()
            if (lastSeg != null) {
                val newTag = if (lastSeg.tag == tag) SegmentTag.NONE else tag
                classroomRepository.updateSegmentTag(lastSeg.id, newTag)
            } else {
                val nextPending = if (_runtimeState.value.pendingQuickTag == tag) SegmentTag.NONE else tag
                _runtimeState.update { it.copy(pendingQuickTag = nextPending) }
            }
        }
    }

    fun updateSegmentTag(segmentId: Long, tag: String) {
        ioScope.launch {
            classroomRepository.updateSegmentTag(segmentId, tag)
        }
    }

    fun updateSegmentText(segmentId: Long, newText: String) {
        ioScope.launch {
            classroomRepository.updateSegmentText(segmentId, newText)
        }
    }

    fun deleteSegment(segmentId: Long) {
        ioScope.launch {
            classroomRepository.deleteSegment(segmentId)
        }
    }

    fun release() {
        ioScope.launch {
            lifecycleMutex.withLock {
                stopCapturePipelineLocked()
                releaseAsrEngine()
                localModelManager?.releaseCachedRecognizer()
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
                latestFinalText = "",
                isSpeechActive = false,
                errorMessage = null,
                activeTeacherQuestion = null,
                isAnalyzingQuestion = false,
                isGeneratingPostClass = false,
                postClassReadySessionId = null,
                catchupPoints = emptyList(),
                isGeneratingCatchup = false,
                pendingQuickTag = ""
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
        return VadGatekeeper(
            detector = detector,
            energyFallbackRms = 0.0
        ).also {
            it.vadEnabled = vadEnabled
            vadGatekeeper = it
        }
    }

    private fun recreateAsrEngine(settings: AppSettings): AsrEngine {
        releaseAsrEngine()
        val engine = AsrEngineFactory.create(
            engineType = settings.asrEngineType,
            wsOkHttpClient = okHttpClient,
            httpOkHttpClient = httpOkHttpClient,
            localModelManager = localModelManager
        )
        activeAsrEngine = engine
        engineStateJob = ioScope.launch {
            engine.connectionState.collect { connState ->
                _runtimeState.update { it.copy(connectionState = connState) }
            }
        }
        engineEventsJob = ioScope.launch {
            engine.events.collect { event ->
                handleAsrEngineEvent(event)
            }
        }
        return engine
    }

    private fun releaseAsrEngine() {
        engineStateJob?.cancel()
        engineStateJob = null
        engineEventsJob?.cancel()
        engineEventsJob = null
        activeAsrEngine?.closeImmediately()
        activeAsrEngine = null
    }

    private fun startFrameWorker(gate: VadGatekeeper) {
        frameWorkerJob?.cancel()
        val channel = Channel<ShortArray>(capacity = 256)
        frameChannel = channel

        frameWorkerJob = ioScope.launch(frameDispatcher) {
            for (rawFrame in channel) {
                // Stage 1: 80Hz HPF only before VAD so room noise is not inflated
                val hpFrame = dspProcessor.applyHighPassOnly(rawFrame)
                val result = gate.processFrame(hpFrame)
                _runtimeState.update { it.copy(isSpeechActive = result.isSpeechActive) }

                // Stage 2: Apply adaptive RMS gain + soft limiter only on voiced frames
                val boostedFrames = if (result.framesToSend.isEmpty()) {
                    dspProcessor.applyGainAndLimit(hpFrame, isSpeech = false)
                    emptyList()
                } else {
                    result.framesToSend.map { frame ->
                        dspProcessor.applyGainAndLimit(frame, isSpeech = true)
                    }
                }

                activeAsrEngine?.onAudioFrame(
                    vadResult = result,
                    boostedFrames = boostedFrames,
                    currentElapsedMs = _runtimeState.value.elapsedMs
                )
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
        dspProcessor.reset()
        vadGatekeeper?.reset()
    }

    private suspend fun handleAsrEngineEvent(event: AsrEngineEvent) {
        when (event) {
            is AsrEngineEvent.ErrorOccurred -> {
                _runtimeState.update { it.copy(errorMessage = event.message) }
            }

            is AsrEngineEvent.DraftUpdated -> {
                _runtimeState.update { it.copy(draftText = event.text) }
            }

            is AsrEngineEvent.UtteranceFinalized -> {
                if (event.utterances.isNotEmpty()) {
                    persistFinalizedUtterances(event.utterances)
                }
            }

            is AsrEngineEvent.AudioBilled -> {
                val sessionId = _runtimeState.value.sessionId
                if (sessionId > 0L && event.durationMs > 0L) {
                    usageCostTracker?.recordAsrUsage(
                        sessionId = sessionId,
                        sessionTitle = _runtimeState.value.sessionTitle,
                        durationMs = event.durationMs,
                        settings = latestSettings,
                        providerIdOverride = event.providerId,
                        modelNameOverride = event.modelName
                    )
                }
            }
        }
    }

    private suspend fun persistFinalizedUtterances(utterances: List<FinalizedUtterance>) {
        val sessionId = _runtimeState.value.sessionId
        if (sessionId <= 0L) return

        val baseOffset = reconnectTimeOffsetMs
        for (utt in utterances) {
            val startMs = (baseOffset + utt.startTimeMs).coerceAtLeast(0L)
            val endMs = maxOf(startMs, baseOffset + utt.endTimeMs)
            val pendingTag = _runtimeState.value.pendingQuickTag
            if (pendingTag.isNotEmpty() && !utt.isUpdate) {
                _runtimeState.update { it.copy(pendingQuickTag = "") }
            }
            val saved = classroomRepository.upsertFinalSegment(
                sessionId = sessionId,
                utteranceKey = utt.utteranceKey,
                rawText = utt.text,
                startTimeMs = startMs,
                endTimeMs = endMs,
                initialTag = if (!utt.isUpdate) pendingTag else SegmentTag.NONE
            )
            _runtimeState.update { it.copy(latestFinalText = utt.text) }

            var batchToRefine: List<TranscriptSegmentEntity>? = null
            var prevContext: String? = null

            if (!TranscriptRefiner.isTrivialFiller(utt.text)) {
                val targetBatchSize = latestSettings.refineBatchSize.coerceIn(2, 12)
                refineBufferMutex.withLock {
                    val existingIdx = pendingRefineBuffer.indexOfFirst { it.id == saved.id }
                    if (existingIdx >= 0) {
                        pendingRefineBuffer[existingIdx] = saved
                    } else {
                        pendingRefineBuffer.add(saved)
                    }
                    pendingRefineFlushJob?.cancel()
                    pendingRefineFlushJob = null
                    if (pendingRefineBuffer.size >= targetBatchSize) {
                        batchToRefine = pendingRefineBuffer.toList()
                        prevContext = previousFinalTextForRefine
                        previousFinalTextForRefine = pendingRefineBuffer.last().rawText
                        pendingRefineBuffer.clear()
                    } else if (latestSettings.hasValidRefineLlmCredentials()) {
                        pendingRefineFlushJob = ioScope.launch {
                            delay(REFINE_IDLE_FLUSH_DELAY_MS)
                            flushPendingRefinementBatch(sessionId)
                        }
                    }
                }
            }

            batchToRefine?.let { batch ->
                launchRefineJob(sessionId, batch, prevContext)
            }

            val nowMs = System.currentTimeMillis()
            while (recentTimedUtterances.isNotEmpty() && nowMs - recentTimedUtterances.first().first > QUESTION_SLIDING_WINDOW_MS) {
                recentTimedUtterances.removeFirst()
            }
            val slidingCandidate = buildString {
                recentTimedUtterances.takeLast(4).forEach { (_, prev) ->
                    append(prev.trim())
                }
                append(utt.text.trim())
            }.trim()

            val useTwoStageGate = latestSettings.refineLlmSeparate &&
                latestSettings.hasValidRefineLlmCredentials() &&
                latestSettings.hasValidLlmCredentials()

            if (latestSettings.autoDetectTeacherQuestion &&
                (latestSettings.hasValidLlmCredentials() || latestSettings.hasValidRefineLlmCredentials()) &&
                checkedQuestionKeys.add("${utt.utteranceKey}:${utt.text}")
            ) {
                val hasStrongSignal = QuestionRadarDetector.hasQuestionSignal(utt.text) ||
                    QuestionRadarDetector.hasQuestionSignal(slidingCandidate)
                val softCueCooldownOk = nowMs - lastSoftCueTriggerMs >= SOFT_CUE_COOLDOWN_MS
                val decision = QuestionRadarDetector.evaluateCandidate(
                    latestUtterance = utt.text,
                    slidingWindowText = slidingCandidate,
                    allowSoftCues = useTwoStageGate && softCueCooldownOk
                )
                if (decision != QuestionTriggerDecision.IGNORE) {
                    if (!hasStrongSignal) {
                        lastSoftCueTriggerMs = nowMs
                    }
                    val targetCandidate = if (QuestionRadarDetector.hasQuestionSignal(utt.text)) {
                        // Current utterance is already a self-contained question; don't glue earlier answered questions onto it
                        utt.text
                    } else if (slidingCandidate.length > utt.text.length) {
                        slidingCandidate
                    } else {
                        utt.text
                    }
                    val contextSnapshot = recentContextSentences.toList()
                    pendingQuestionDebounceJob?.cancel()
                    if (decision == QuestionTriggerDecision.DEBOUNCE_WAIT) {
                        pendingQuestionDebounceJob = ioScope.launch {
                            delay(QUESTION_DEBOUNCE_MS)
                            tryTriggerQuestionRadar(
                                sessionId = sessionId,
                                utteranceKey = utt.utteranceKey,
                                rawUtterance = utt.text,
                                targetCandidate = targetCandidate,
                                startMs = startMs,
                                contextSnapshot = contextSnapshot,
                                nowMs = System.currentTimeMillis()
                            )
                        }
                    } else {
                        pendingQuestionDebounceJob = null
                        tryTriggerQuestionRadar(
                            sessionId = sessionId,
                            utteranceKey = utt.utteranceKey,
                            rawUtterance = utt.text,
                            targetCandidate = targetCandidate,
                            startMs = startMs,
                            contextSnapshot = contextSnapshot,
                            nowMs = nowMs
                        )
                    }
                }
            }
            while (recentTimedUtterances.size >= 6) {
                recentTimedUtterances.removeFirst()
            }
            recentTimedUtterances.addLast(nowMs to utt.text)
            while (recentContextSentences.size >= 8) {
                recentContextSentences.removeFirst()
            }
            recentContextSentences.addLast(utt.text)
        }
    }

    private suspend fun flushPendingRefinementBatch(sessionId: Long) {
        var batch: List<TranscriptSegmentEntity> = emptyList()
        var prevContext: String? = null
        refineBufferMutex.withLock {
            pendingRefineFlushJob?.cancel()
            pendingRefineFlushJob = null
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

    private fun tryTriggerQuestionRadar(
        sessionId: Long,
        utteranceKey: String,
        rawUtterance: String,
        targetCandidate: String,
        startMs: Long,
        contextSnapshot: List<String>,
        nowMs: Long
    ) {
        val isDup = recentCandidateWindow.isDuplicate(rawUtterance, nowMs) ||
            recentCandidateWindow.isDuplicate(targetCandidate, nowMs) ||
            answeredQuestionWindow.isDuplicate(rawUtterance, nowMs) ||
            answeredQuestionWindow.isDuplicate(targetCandidate, nowMs)

        if (!isDup) {
            recentCandidateWindow.record(targetCandidate, nowMs)
            // Clear sliding stitch buffer so an answered question never bleeds into the next question
            recentTimedUtterances.clear()
            val recentlyAnsweredSnapshot = answeredQuestionWindow.recentTexts(nowMs)
            launchQuestionRadarJob(
                sessionId = sessionId,
                utteranceKey = utteranceKey,
                candidateSentence = targetCandidate,
                timestampMs = startMs,
                recentContext = contextSnapshot,
                recentlyAnswered = recentlyAnsweredSnapshot
            )
        }
    }

    private fun launchQuestionRadarJob(
        sessionId: Long,
        utteranceKey: String,
        candidateSentence: String,
        timestampMs: Long,
        recentContext: List<String>,
        recentlyAnswered: List<String> = emptyList()
    ) {
        val settings = latestSettings
        if (!settings.hasValidLlmCredentials() && !settings.hasValidRefineLlmCredentials()) return

        ioScope.launch {
            _runtimeState.update { it.copy(isAnalyzingQuestion = true) }
            try {
                val session = classroomRepository.getSessionById(sessionId) ?: return@launch
                val contextText = buildSessionContextText(
                    hotwords = classroomRepository.decodeHotwords(session.hotwordsJson),
                    outlineText = session.outlineText
                )
                val useTwoStageGate = settings.refineLlmSeparate &&
                    settings.hasValidRefineLlmCredentials() &&
                    settings.hasValidLlmCredentials()

                val analysis = if (useTwoStageGate) {
                    val gate = classroomAiAssistant.classifyTeacherQuestionFast(
                        settings = settings,
                        outlineAndHotwords = contextText,
                        recentContextSentences = recentContext,
                        candidateSentence = candidateSentence,
                        recentlyAnsweredQuestions = recentlyAnswered
                    )
                    if (gate == null || !gate.isQuestion) {
                        recentCandidateWindow.remove(candidateSentence)
                        return@launch
                    }
                    val cleanedQuestion = gate.question.ifBlank { candidateSentence }
                    val nowCheckMs = System.currentTimeMillis()
                    if (answeredQuestionWindow.isDuplicate(cleanedQuestion, nowCheckMs)) {
                        return@launch
                    }
                    classroomAiAssistant.answerDetectedQuestion(
                        settings = settings,
                        outlineAndHotwords = contextText,
                        recentContextSentences = recentContext,
                        cleanedQuestion = cleanedQuestion
                    )
                } else {
                    classroomAiAssistant.analyzeTeacherQuestion(
                        settings = settings,
                        outlineAndHotwords = contextText,
                        recentContextSentences = recentContext,
                        candidateSentence = candidateSentence,
                        recentlyAnsweredQuestions = recentlyAnswered
                    )
                }

                if (analysis == null) {
                    recentCandidateWindow.remove(candidateSentence)
                    return@launch
                }

                if (analysis.isQuestion && analysis.shortAnswer.isNotBlank()) {
                    val finalQuestionText = analysis.question.ifBlank { candidateSentence }
                    val nowMs = System.currentTimeMillis()
                    if (answeredQuestionWindow.isDuplicate(finalQuestionText, nowMs)) {
                        return@launch
                    }
                    answeredQuestionWindow.record(finalQuestionText, nowMs)
                    val savedQuestion = classroomRepository.addTeacherQuestion(
                        sessionId = sessionId,
                        utteranceKey = utteranceKey,
                        questionText = finalQuestionText,
                        shortAnswer = analysis.shortAnswer.trim(),
                        detailedAnswer = analysis.detailedAnswer.trim(),
                        timestampMs = timestampMs
                    )
                    _runtimeState.update { it.copy(activeTeacherQuestion = savedQuestion) }
                } else {
                    recentCandidateWindow.remove(candidateSentence)
                }
            } finally {
                _runtimeState.update { it.copy(isAnalyzingQuestion = false) }
            }
        }
    }

    private fun launchPostClassSummaryIfEnabled(sessionId: Long) {
        val settings = latestSettings
        if (!settings.autoPostClassSummary || !settings.hasValidLlmCredentials()) return

        ioScope.launch {
            val segments = classroomRepository.getSegmentsOnce(sessionId)
            if (segments.isEmpty()) return@launch
            _runtimeState.update { it.copy(isGeneratingPostClass = true) }
            try {
                val session = classroomRepository.getSessionById(sessionId) ?: return@launch
                val questions = classroomRepository.getTeacherQuestionsOnce(sessionId)
                val contextText = buildSessionContextText(
                    hotwords = classroomRepository.decodeHotwords(session.hotwordsJson),
                    outlineText = session.outlineText
                )
                val artifacts = classroomAiAssistant.generatePostClassArtifacts(
                    settings = settings,
                    sessionTitle = session.title,
                    outlineAndHotwords = contextText,
                    segments = segments,
                    questions = questions,
                    existingPolishedFullText = session.polishedFullText,
                    existingClassReportMarkdown = session.classReportMarkdown,
                    existingMindMapJson = session.mindMapJson
                ) ?: return@launch

                classroomRepository.saveSessionAiArtifacts(
                    sessionId = sessionId,
                    polishedFullText = artifacts.polishedFullText.ifBlank { session.polishedFullText },
                    classReportMarkdown = artifacts.classReportMarkdown.ifBlank { session.classReportMarkdown },
                    mindMapJson = artifacts.mindMapJson.ifBlank { session.mindMapJson }
                )
                _runtimeState.update { it.copy(postClassReadySessionId = sessionId) }
            } finally {
                _runtimeState.update { it.copy(isGeneratingPostClass = false) }
            }
        }
    }

    private fun buildSessionContextText(hotwords: List<String>, outlineText: String): String {
        return buildString {
            if (hotwords.isNotEmpty()) {
                append("关键词：")
                append(hotwords.joinToString("、"))
                append('\n')
            }
            if (outlineText.isNotBlank()) {
                append(outlineText.trim())
            }
        }
    }

    private fun launchRefineJob(
        sessionId: Long,
        batch: List<TranscriptSegmentEntity>,
        previousText: String?
    ) {
        val settings = latestSettings
        if (!settings.hasValidRefineLlmCredentials()) return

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

    companion object {
        private const val REFINE_IDLE_FLUSH_DELAY_MS = 15_000L
        private const val QUESTION_SLIDING_WINDOW_MS = 35_000L
        private const val QUESTION_DEBOUNCE_MS = 1_200L
        private const val SOFT_CUE_COOLDOWN_MS = 4_000L
    }
}
