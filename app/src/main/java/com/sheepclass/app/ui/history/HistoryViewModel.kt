package com.sheepclass.app.ui.history

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sheepclass.app.AppContainer
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.ClassroomSessionEntity
import com.sheepclass.app.data.db.SessionChatMessageEntity
import com.sheepclass.app.data.db.SessionSummaryRow
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.ClassroomAiAssistant
import com.sheepclass.app.llm.MindMapNode
import com.sheepclass.app.llm.StudyFlashcard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    private val classroomRepository: ClassroomRepository,
    private val settingsRepository: SettingsRepository,
    private val classroomAiAssistant: ClassroomAiAssistant
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isGeneratingArtifacts = MutableStateFlow(false)
    val isGeneratingArtifacts: StateFlow<Boolean> = _isGeneratingArtifacts.asStateFlow()

    private val _isSendingChat = MutableStateFlow(false)
    val isSendingChat: StateFlow<Boolean> = _isSendingChat.asStateFlow()

    private val _isGeneratingFlashcards = MutableStateFlow(false)
    val isGeneratingFlashcards: StateFlow<Boolean> = _isGeneratingFlashcards.asStateFlow()

    private val _aiStatusMessage = MutableStateFlow<String?>(null)
    val aiStatusMessage: StateFlow<String?> = _aiStatusMessage.asStateFlow()

    val sessions: StateFlow<List<SessionSummaryRow>> = _searchQuery
        .flatMapLatest { query ->
            classroomRepository.observeSessionSummaries(query)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearAiStatusMessage() {
        _aiStatusMessage.value = null
    }

    fun observeSession(sessionId: Long): Flow<ClassroomSessionEntity?> =
        classroomRepository.observeSession(sessionId)

    fun observeSegments(sessionId: Long): Flow<List<TranscriptSegmentEntity>> =
        classroomRepository.observeSegments(sessionId)

    fun observeTeacherQuestions(sessionId: Long): Flow<List<TeacherQuestionEntity>> =
        classroomRepository.observeTeacherQuestions(sessionId)

    fun observeChatMessages(sessionId: Long): Flow<List<SessionChatMessageEntity>> =
        classroomRepository.observeChatMessages(sessionId)

    fun parseMindMap(json: String): MindMapNode? =
        classroomAiAssistant.parseMindMap(json)

    fun parseFlashcards(json: String): List<StudyFlashcard> =
        classroomAiAssistant.parseFlashcards(json)

    fun generateFlashcards(sessionId: Long) {
        if (_isGeneratingFlashcards.value) return
        viewModelScope.launch {
            val settings = settingsRepository.getCurrentSettings()
            if (!settings.hasValidLlmCredentials()) {
                _aiStatusMessage.value = "请先在「设置」中填入 AI 助教密钥"
                return@launch
            }
            val session = classroomRepository.getSessionById(sessionId) ?: return@launch
            val segments = classroomRepository.getSegmentsOnce(sessionId)
            val transcriptText = if (session.polishedFullText.isNotBlank()) {
                session.polishedFullText
            } else {
                segments.joinToString("\n") { it.displayText }
            }
            if (transcriptText.isBlank()) {
                _aiStatusMessage.value = "当前课堂暂无内容，无法生成闪卡"
                return@launch
            }

            _isGeneratingFlashcards.value = true
            _aiStatusMessage.value = null
            try {
                val cards = classroomAiAssistant.generateFlashcards(
                    settings = settings,
                    sessionTitle = session.title,
                    outlineAndHotwords = buildSessionContextText(session),
                    transcriptText = transcriptText
                )
                if (cards.isNullOrEmpty()) {
                    _aiStatusMessage.value = "生成闪卡失败，请检查网络或 AI 助教密钥"
                } else {
                    classroomRepository.saveSessionFlashcards(
                        sessionId = sessionId,
                        flashcardsJson = classroomAiAssistant.encodeFlashcards(cards)
                    )
                }
            } finally {
                _isGeneratingFlashcards.value = false
            }
        }
    }

    fun toggleStar(segment: TranscriptSegmentEntity) {
        viewModelScope.launch {
            classroomRepository.toggleStarred(segment.id, segment.isStarred)
        }
    }

    fun updateSegmentTag(segmentId: Long, tag: String) {
        viewModelScope.launch {
            classroomRepository.updateSegmentTag(segmentId, tag)
        }
    }

    fun updateSegmentText(segmentId: Long, newText: String) {
        viewModelScope.launch {
            classroomRepository.updateSegmentText(segmentId, newText)
        }
    }

    fun deleteSegment(segmentId: Long) {
        viewModelScope.launch {
            classroomRepository.deleteSegment(segmentId)
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            classroomRepository.deleteSession(sessionId)
        }
    }

    fun generatePostClassArtifacts(sessionId: Long) {
        if (_isGeneratingArtifacts.value) return
        viewModelScope.launch {
            val settings = settingsRepository.getCurrentSettings()
            if (!settings.hasValidLlmCredentials()) {
                _aiStatusMessage.value = "请先在「设置」中填入 AI 助教密钥"
                return@launch
            }
            val session = classroomRepository.getSessionById(sessionId) ?: return@launch
            val segments = classroomRepository.getSegmentsOnce(sessionId)
            if (segments.isEmpty()) {
                _aiStatusMessage.value = "当前课堂暂无字幕，无法整理"
                return@launch
            }

            _isGeneratingArtifacts.value = true
            _aiStatusMessage.value = null
            try {
                val questions = classroomRepository.getTeacherQuestionsOnce(sessionId)
                val contextText = buildSessionContextText(session)
                val artifacts = classroomAiAssistant.generatePostClassArtifacts(
                    settings = settings,
                    sessionTitle = session.title,
                    outlineAndHotwords = contextText,
                    segments = segments,
                    questions = questions,
                    existingPolishedFullText = session.polishedFullText,
                    existingClassReportMarkdown = session.classReportMarkdown,
                    existingMindMapJson = session.mindMapJson
                )
                if (artifacts == null) {
                    _aiStatusMessage.value = "生成失败：${classroomAiAssistant.lastErrorMessage ?: "请检查网络或 AI 助教密钥"}"
                } else {
                    val mergedPolished = artifacts.polishedFullText.ifBlank { session.polishedFullText }
                    val mergedReport = artifacts.classReportMarkdown.ifBlank { session.classReportMarkdown }
                    val mergedMindMap = artifacts.mindMapJson.ifBlank { session.mindMapJson }
                    classroomRepository.saveSessionAiArtifacts(
                        sessionId = sessionId,
                        polishedFullText = mergedPolished,
                        classReportMarkdown = mergedReport,
                        mindMapJson = mergedMindMap
                    )
                    if (session.polishedFullText.isBlank() && mergedPolished.isBlank()) {
                        _aiStatusMessage.value = "整理全文生成失败：${classroomAiAssistant.lastErrorMessage ?: "模型返回为空，请稍后重试"}"
                    }
                }
            } finally {
                _isGeneratingArtifacts.value = false
            }
        }
    }

    fun sendChatMessage(sessionId: Long, question: String) {
        val cleanQuestion = question.trim()
        if (cleanQuestion.isEmpty() || _isSendingChat.value) return

        viewModelScope.launch {
            val settings = settingsRepository.getCurrentSettings()
            if (!settings.hasValidLlmCredentials()) {
                _aiStatusMessage.value = "请先在「设置」中填入 AI 助教密钥"
                return@launch
            }

            val session = classroomRepository.getSessionById(sessionId) ?: return@launch
            val segments = classroomRepository.getSegmentsOnce(sessionId)
            val transcriptText = if (session.polishedFullText.isNotBlank()) {
                session.polishedFullText
            } else {
                segments.joinToString("\n") { it.displayText }
            }
            if (transcriptText.isBlank() && session.classReportMarkdown.isBlank()) {
                _aiStatusMessage.value = "当前课堂暂无内容可供问答"
                return@launch
            }

            val history = classroomRepository.getChatMessagesOnce(sessionId)
            classroomRepository.addChatMessage(sessionId, role = "user", content = cleanQuestion)

            _isSendingChat.value = true
            _aiStatusMessage.value = null
            try {
                val reply = classroomAiAssistant.askCourseQuestion(
                    settings = settings,
                    sessionTitle = session.title,
                    outlineAndHotwords = buildSessionContextText(session),
                    classReport = session.classReportMarkdown,
                    transcriptText = transcriptText,
                    history = history,
                    userQuestion = cleanQuestion
                )
                if (reply.isNullOrBlank()) {
                    _aiStatusMessage.value = "AI 回复失败，请稍后重试"
                } else {
                    classroomRepository.addChatMessage(sessionId, role = "assistant", content = reply)
                }
            } finally {
                _isSendingChat.value = false
            }
        }
    }

    fun clearChat(sessionId: Long) {
        viewModelScope.launch {
            classroomRepository.clearChatMessages(sessionId)
        }
    }

    private fun buildSessionContextText(session: ClassroomSessionEntity): String {
        val hotwords = classroomRepository.decodeHotwords(session.hotwordsJson)
        return buildString {
            if (hotwords.isNotEmpty()) {
                append("关键词：")
                append(hotwords.joinToString("、"))
                append('\n')
            }
            if (session.outlineText.isNotBlank()) {
                append(session.outlineText.trim())
            }
        }
    }

    suspend fun buildMarkdownForSession(sessionId: Long): Pair<String, String>? {
        val session = classroomRepository.getSessionById(sessionId) ?: return null
        val segments = classroomRepository.getSegmentsOnce(sessionId)
        val markdown = classroomRepository.exportSessionToMarkdown(session, segments)
        val safeTitle = session.title
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { "sheepclass_${session.id}" }
        return "$safeTitle.md" to markdown
    }

    suspend fun writeMarkdownToUri(
        contentResolver: ContentResolver,
        uri: Uri,
        markdown: String
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                writer.write(markdown)
            } != null
        }.getOrDefault(false)
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(
                classroomRepository = container.classroomRepository,
                settingsRepository = container.settingsRepository,
                classroomAiAssistant = container.classroomAiAssistant
            ) as T
        }
    }
}
