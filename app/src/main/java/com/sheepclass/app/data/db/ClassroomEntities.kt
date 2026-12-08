package com.sheepclass.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object SegmentTag {
    const val NONE = ""
    const val EXAM = "EXAM"
    const val HOMEWORK = "HOMEWORK"
    const val CONFUSED = "CONFUSED"

    fun displayLabel(tag: String): String = when (tag) {
        EXAM -> "🔥 考点"
        HOMEWORK -> "📝 作业"
        CONFUSED -> "❓ 没听懂"
        else -> ""
    }

    fun exportBadge(tag: String): String = when (tag) {
        EXAM -> "[考点]"
        HOMEWORK -> "[作业]"
        CONFUSED -> "[没听懂]"
        else -> ""
    }
}

@Entity(tableName = "classroom_sessions")
data class ClassroomSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val durationMs: Long = 0L,
    val outlineText: String = "",
    val hotwordsJson: String = "[]",
    val isEnded: Boolean = false,
    val polishedFullText: String = "",
    val classReportMarkdown: String = "",
    val mindMapJson: String = "",
    val flashcardsJson: String = ""
)

@Entity(
    tableName = "transcript_segments",
    foreignKeys = [
        ForeignKey(
            entity = ClassroomSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["sessionId", "sequenceIndex"])
    ]
)
data class TranscriptSegmentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long,
    val sequenceIndex: Int,
    val utteranceKey: String,
    val rawText: String,
    val refinedText: String? = null,
    val isRefined: Boolean = false,
    val isStarred: Boolean = false,
    val tag: String = "",
    val startTimeMs: Long = 0L,
    val endTimeMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
) {
    val displayText: String
        get() = refinedText?.takeIf { it.isNotBlank() } ?: rawText
}

data class SessionSummaryRow(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val durationMs: Long,
    val outlineText: String,
    val hotwordsJson: String,
    val isEnded: Boolean,
    val segmentCount: Int,
    val starredCount: Int,
    val previewText: String?
)

@Entity(
    tableName = "teacher_questions",
    foreignKeys = [
        ForeignKey(
            entity = ClassroomSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class TeacherQuestionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long,
    val utteranceKey: String = "",
    val questionText: String,
    val shortAnswer: String,
    val detailedAnswer: String = "",
    val timestampMs: Long = 0L,
    val isDismissed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "session_chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ClassroomSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class SessionChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long,
    val role: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "usage_cost_records",
    indices = [Index(value = ["createdAt"]), Index(value = ["category"])]
)
data class UsageCostRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long = 0L,
    val sessionTitle: String = "",
    val category: String,
    val providerId: String = "",
    val modelName: String = "",
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val audioDurationMs: Long = 0L,
    val costCny: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis()
)
