package com.sheepclass.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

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
    val isEnded: Boolean = false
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
