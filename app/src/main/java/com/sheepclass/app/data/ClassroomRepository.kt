package com.sheepclass.app.data

import com.sheepclass.app.data.db.ClassroomDao
import com.sheepclass.app.data.db.ClassroomSessionEntity
import com.sheepclass.app.data.db.SessionSummaryRow
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ClassroomRepository(
    private val dao: ClassroomDao
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observeSession(sessionId: Long): Flow<ClassroomSessionEntity?> =
        dao.observeSessionById(sessionId).flowOn(Dispatchers.IO)

    fun observeSegments(sessionId: Long): Flow<List<TranscriptSegmentEntity>> =
        dao.observeSegmentsForSession(sessionId).flowOn(Dispatchers.IO)

    fun observeSessionSummaries(query: String): Flow<List<SessionSummaryRow>> =
        dao.observeSessionSummaries(query.trim()).flowOn(Dispatchers.IO)

    suspend fun getSessionById(sessionId: Long): ClassroomSessionEntity? =
        withContext(Dispatchers.IO) {
            dao.getSessionById(sessionId)
        }

    suspend fun getSegmentsOnce(sessionId: Long): List<TranscriptSegmentEntity> =
        withContext(Dispatchers.IO) {
            dao.getSegmentsForSessionOnce(sessionId)
        }

    suspend fun createNewSession(defaultTitle: String? = null): ClassroomSessionEntity =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val title = defaultTitle?.takeIf { it.isNotBlank() } ?: formatDefaultTitle(now)
            val entity = ClassroomSessionEntity(
                title = title,
                createdAt = now,
                updatedAt = now,
                durationMs = 0L,
                outlineText = "",
                hotwordsJson = "[]",
                isEnded = false
            )
            val id = dao.insertSession(entity)
            entity.copy(id = id)
        }

    suspend fun getOrCreateActiveSession(): ClassroomSessionEntity =
        withContext(Dispatchers.IO) {
            dao.getLatestActiveSession() ?: createNewSession()
        }

    suspend fun updateTitle(sessionId: Long, title: String) = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            dao.updateSessionTitle(sessionId, cleanTitle, System.currentTimeMillis())
        }
    }

    suspend fun updateContext(
        sessionId: Long,
        outlineText: String,
        hotwords: List<String>
    ) = withContext(Dispatchers.IO) {
        val normalizedWords = hotwords
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(100)
        val encoded = json.encodeToString(normalizedWords)
        dao.updateSessionContext(
            sessionId = sessionId,
            outlineText = outlineText,
            hotwordsJson = encoded,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun decodeHotwords(hotwordsJson: String): List<String> {
        if (hotwordsJson.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(hotwordsJson)
        }.getOrDefault(emptyList())
    }

    suspend fun updateDurationAndState(
        sessionId: Long,
        durationMs: Long,
        isEnded: Boolean
    ) = withContext(Dispatchers.IO) {
        dao.updateSessionDurationAndState(
            sessionId = sessionId,
            durationMs = durationMs,
            isEnded = isEnded,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun appendFinalSegment(
        sessionId: Long,
        utteranceKey: String,
        rawText: String,
        startTimeMs: Long,
        endTimeMs: Long
    ): TranscriptSegmentEntity = withContext(Dispatchers.IO) {
        val nextIndex = (dao.getMaxSequenceIndex(sessionId) ?: -1) + 1
        val segment = TranscriptSegmentEntity(
            sessionId = sessionId,
            sequenceIndex = nextIndex,
            utteranceKey = utteranceKey,
            rawText = rawText.trim(),
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            createdAt = System.currentTimeMillis()
        )
        val id = dao.insertSegment(segment)
        segment.copy(id = id)
    }

    suspend fun applyRefinement(segmentId: Long, refinedText: String) = withContext(Dispatchers.IO) {
        val clean = refinedText.trim()
        if (clean.isNotEmpty()) {
            dao.updateRefinedText(segmentId, clean)
        }
    }

    suspend fun toggleStarred(segmentId: Long, currentStarred: Boolean) = withContext(Dispatchers.IO) {
        dao.updateStarred(segmentId, !currentStarred)
    }

    suspend fun deleteSession(sessionId: Long) = withContext(Dispatchers.IO) {
        dao.deleteSessionById(sessionId)
    }

    fun exportSessionToMarkdown(
        session: ClassroomSessionEntity,
        segments: List<TranscriptSegmentEntity>
    ): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val hotwords = decodeHotwords(session.hotwordsJson)
        val starredSegments = segments.filter { it.isStarred }

        return buildString {
            appendLine("# ${session.title}")
            appendLine()
            appendLine("- **记录时间**：${dateFormat.format(Date(session.createdAt))}")
            appendLine("- **课堂时长**：${formatDurationReadable(session.durationMs)}")
            appendLine("- **字幕句数**：${segments.size} 句")
            if (hotwords.isNotEmpty()) {
                appendLine("- **本课热词**：${hotwords.joinToString("、")}")
            }
            if (session.outlineText.isNotBlank()) {
                appendLine()
                appendLine("## 课程大纲 / 课件摘要")
                appendLine()
                appendLine(session.outlineText.trim())
            }
            if (starredSegments.isNotEmpty()) {
                appendLine()
                appendLine("## 重点摘录 (${starredSegments.size})")
                appendLine()
                starredSegments.forEach { seg ->
                    val ts = formatTimestampOffset(seg.startTimeMs)
                    appendLine("- **[$ts]** ${seg.displayText}")
                }
            }
            appendLine()
            appendLine("## 完整课堂实录")
            appendLine()
            if (segments.isEmpty()) {
                appendLine("_暂无字幕记录_")
            } else {
                segments.forEach { seg ->
                    val ts = formatTimestampOffset(seg.startTimeMs)
                    val starMark = if (seg.isStarred) " ⭐" else ""
                    val refineMark = if (seg.isRefined) " *(已精修)*" else ""
                    appendLine("**[$ts]**$starMark$refineMark ${seg.displayText}")
                    appendLine()
                }
            }
        }
    }

    companion object {
        fun formatDefaultTitle(timestampMs: Long): String {
            val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            return "课堂笔记 ${fmt.format(Date(timestampMs))}"
        }

        fun formatDurationReadable(durationMs: Long): String {
            val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        fun formatTimestampOffset(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
