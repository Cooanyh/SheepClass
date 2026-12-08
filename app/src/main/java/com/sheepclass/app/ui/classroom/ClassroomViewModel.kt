package com.sheepclass.app.ui.classroom

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sheepclass.app.AppContainer
import com.sheepclass.app.ClassroomSessionController
import com.sheepclass.app.SessionRuntimeState
import com.sheepclass.app.audio.DspMetrics
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.ClassroomSessionEntity
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.HotwordExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ClassroomUiState(
    val runtime: SessionRuntimeState = SessionRuntimeState(),
    val audioLevel: Float = 0f,
    val dspMetrics: DspMetrics = DspMetrics(),
    val session: ClassroomSessionEntity? = null,
    val hotwords: List<String> = emptyList(),
    val segments: List<TranscriptSegmentEntity> = emptyList(),
    val teacherQuestions: List<TeacherQuestionEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val importedNotice: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ClassroomViewModel(
    private val controller: ClassroomSessionController,
    private val classroomRepository: ClassroomRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val importedNoticeFlow = MutableStateFlow<String?>(null)

    private val sessionIdFlow = controller.runtimeState
        .map { it.sessionId }
        .distinctUntilChanged()

    private val currentSessionFlow = sessionIdFlow.flatMapLatest { id ->
        if (id > 0L) classroomRepository.observeSession(id) else flowOf(null)
    }

    private val segmentsFlow = sessionIdFlow.flatMapLatest { id ->
        if (id > 0L) classroomRepository.observeSegments(id) else flowOf(emptyList())
    }

    private val questionsFlow = sessionIdFlow.flatMapLatest { id ->
        if (id > 0L) classroomRepository.observeTeacherQuestions(id) else flowOf(emptyList())
    }

    val uiState: StateFlow<ClassroomUiState> = combine(
        controller.runtimeState,
        controller.audioLevelFlow,
        controller.dspMetricsFlow,
        currentSessionFlow,
        segmentsFlow,
        questionsFlow,
        settingsRepository.settingsFlow,
        importedNoticeFlow
    ) { args ->
        val runtime = args[0] as SessionRuntimeState
        val level = args[1] as Float
        val dspMetrics = args[2] as DspMetrics
        val session = args[3] as ClassroomSessionEntity?
        @Suppress("UNCHECKED_CAST")
        val segments = args[4] as List<TranscriptSegmentEntity>
        @Suppress("UNCHECKED_CAST")
        val questions = args[5] as List<TeacherQuestionEntity>
        val settings = args[6] as AppSettings
        val notice = args[7] as String?

        val hotwords = session?.let { classroomRepository.decodeHotwords(it.hotwordsJson) } ?: emptyList()
        ClassroomUiState(
            runtime = runtime,
            audioLevel = level,
            dspMetrics = dspMetrics,
            session = session,
            hotwords = hotwords,
            segments = segments,
            teacherQuestions = questions,
            settings = settings,
            importedNotice = notice
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ClassroomUiState()
    )

    fun startRecording() {
        viewModelScope.launch {
            controller.startRecording()
        }
    }

    fun pauseRecording() {
        viewModelScope.launch {
            controller.pauseRecording()
        }
    }

    fun resumeRecording() {
        viewModelScope.launch {
            controller.resumeRecording()
        }
    }

    fun stopAndEndSession() {
        viewModelScope.launch {
            controller.stopAndEndSession()
        }
    }

    fun startNewSession() {
        viewModelScope.launch {
            controller.startNewSession()
        }
    }

    fun resumeHistoricalSession(sessionId: Long, onReady: () -> Unit) {
        viewModelScope.launch {
            val ok = controller.resumeHistoricalSession(sessionId)
            if (ok) {
                onReady()
            }
        }
    }

    fun renameSession(title: String) {
        viewModelScope.launch {
            controller.updateCurrentSessionTitle(title)
        }
    }

    fun saveContext(outlineText: String, hotwords: List<String>) {
        viewModelScope.launch {
            controller.updateCurrentSessionContext(outlineText, hotwords)
        }
    }

    fun extractHotwords(outlineText: String): List<String> {
        return HotwordExtractor.extract(outlineText)
    }

    fun toggleStar(segment: TranscriptSegmentEntity) {
        viewModelScope.launch {
            classroomRepository.toggleStarred(segment.id, segment.isStarred)
        }
    }

    fun clearError() {
        controller.clearError()
    }

    fun dismissActiveQuestion() {
        controller.dismissActiveQuestion()
    }

    fun clearPostClassReadyNotice() {
        controller.clearPostClassReadyNotice()
    }

    fun requestRecentCatchup() {
        controller.requestRecentCatchup()
    }

    fun dismissCatchup() {
        controller.dismissCatchup()
    }

    fun applyQuickTag(tag: String) {
        controller.applyQuickTag(tag)
    }

    fun updateSegmentTag(segmentId: Long, tag: String) {
        controller.updateSegmentTag(segmentId, tag)
    }

    fun clearNotice() {
        importedNoticeFlow.value = null
    }

    suspend fun readOutlineTextFromUri(contentResolver: ContentResolver, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
            }.getOrNull()
        }

    fun setNotice(message: String) {
        importedNoticeFlow.value = message
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ClassroomViewModel(
                controller = container.sessionController,
                classroomRepository = container.classroomRepository,
                settingsRepository = container.settingsRepository
            ) as T
        }
    }
}
