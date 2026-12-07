package com.sheepclass.app.ui.history

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sheepclass.app.AppContainer
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.ClassroomSessionEntity
import com.sheepclass.app.data.db.SessionSummaryRow
import com.sheepclass.app.data.db.TranscriptSegmentEntity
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
    private val classroomRepository: ClassroomRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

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

    fun observeSession(sessionId: Long): Flow<ClassroomSessionEntity?> =
        classroomRepository.observeSession(sessionId)

    fun observeSegments(sessionId: Long): Flow<List<TranscriptSegmentEntity>> =
        classroomRepository.observeSegments(sessionId)

    fun toggleStar(segment: TranscriptSegmentEntity) {
        viewModelScope.launch {
            classroomRepository.toggleStarred(segment.id, segment.isStarred)
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            classroomRepository.deleteSession(sessionId)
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
            return HistoryViewModel(container.classroomRepository) as T
        }
    }
}
