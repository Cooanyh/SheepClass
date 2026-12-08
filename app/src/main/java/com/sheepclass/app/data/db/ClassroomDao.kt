package com.sheepclass.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ClassroomDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ClassroomSessionEntity): Long

    @Update
    suspend fun updateSession(session: ClassroomSessionEntity)

    @Query("SELECT * FROM classroom_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: Long): ClassroomSessionEntity?

    @Query("SELECT * FROM classroom_sessions WHERE id = :sessionId LIMIT 1")
    fun observeSessionById(sessionId: Long): Flow<ClassroomSessionEntity?>

    @Query("SELECT * FROM classroom_sessions WHERE isEnded = 0 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestActiveSession(): ClassroomSessionEntity?

    @Query("UPDATE classroom_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionTitle(sessionId: Long, title: String, updatedAt: Long)

    @Query(
        "UPDATE classroom_sessions SET outlineText = :outlineText, hotwordsJson = :hotwordsJson, updatedAt = :updatedAt WHERE id = :sessionId"
    )
    suspend fun updateSessionContext(
        sessionId: Long,
        outlineText: String,
        hotwordsJson: String,
        updatedAt: Long
    )

    @Query(
        "UPDATE classroom_sessions SET durationMs = :durationMs, isEnded = :isEnded, updatedAt = :updatedAt WHERE id = :sessionId"
    )
    suspend fun updateSessionDurationAndState(
        sessionId: Long,
        durationMs: Long,
        isEnded: Boolean,
        updatedAt: Long
    )

    @Query("DELETE FROM classroom_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: Long)

    @Query(
        "UPDATE classroom_sessions SET polishedFullText = :polishedFullText, classReportMarkdown = :classReportMarkdown, mindMapJson = :mindMapJson, updatedAt = :updatedAt WHERE id = :sessionId"
    )
    suspend fun updateSessionAiArtifacts(
        sessionId: Long,
        polishedFullText: String,
        classReportMarkdown: String,
        mindMapJson: String,
        updatedAt: Long
    )

    @Query("UPDATE classroom_sessions SET flashcardsJson = :flashcardsJson, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionFlashcards(sessionId: Long, flashcardsJson: String, updatedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegment(segment: TranscriptSegmentEntity): Long

    @Query("SELECT * FROM transcript_segments WHERE sessionId = :sessionId ORDER BY sequenceIndex ASC, id ASC")
    suspend fun getSegmentsForSessionOnce(sessionId: Long): List<TranscriptSegmentEntity>

    @Query("SELECT * FROM transcript_segments WHERE sessionId = :sessionId ORDER BY sequenceIndex ASC, id ASC")
    fun observeSegmentsForSession(sessionId: Long): Flow<List<TranscriptSegmentEntity>>

    @Query("SELECT MAX(sequenceIndex) FROM transcript_segments WHERE sessionId = :sessionId")
    suspend fun getMaxSequenceIndex(sessionId: Long): Int?

    @Query("SELECT * FROM transcript_segments WHERE sessionId = :sessionId AND utteranceKey = :utteranceKey LIMIT 1")
    suspend fun getSegmentByUtteranceKey(sessionId: Long, utteranceKey: String): TranscriptSegmentEntity?

    @Query("UPDATE transcript_segments SET rawText = :rawText, endTimeMs = :endTimeMs, refinedText = NULL, isRefined = 0 WHERE id = :segmentId")
    suspend fun updateSegmentRawText(segmentId: Long, rawText: String, endTimeMs: Long)

    @Query("UPDATE transcript_segments SET refinedText = :refinedText, isRefined = 1 WHERE id = :segmentId")
    suspend fun updateRefinedText(segmentId: Long, refinedText: String)

    @Query("UPDATE transcript_segments SET isStarred = :isStarred WHERE id = :segmentId")
    suspend fun updateStarred(segmentId: Long, isStarred: Boolean)

    @Query("UPDATE transcript_segments SET tag = :tag WHERE id = :segmentId")
    suspend fun updateSegmentTag(segmentId: Long, tag: String)

    @Query("DELETE FROM transcript_segments WHERE id = :segmentId")
    suspend fun deleteSegmentById(segmentId: Long)

    @Query(
        """
        SELECT s.id, s.title, s.createdAt, s.updatedAt, s.durationMs, s.outlineText, s.hotwordsJson, s.isEnded,
               (SELECT COUNT(*) FROM transcript_segments t WHERE t.sessionId = s.id) AS segmentCount,
               (SELECT COUNT(*) FROM transcript_segments t WHERE t.sessionId = s.id AND t.isStarred = 1) AS starredCount,
               (SELECT COALESCE(NULLIF(t.refinedText, ''), t.rawText) FROM transcript_segments t WHERE t.sessionId = s.id ORDER BY t.sequenceIndex ASC, t.id ASC LIMIT 1) AS previewText
        FROM classroom_sessions s
        WHERE (:query = ''
               OR s.title LIKE '%' || :query || '%'
               OR s.outlineText LIKE '%' || :query || '%'
               OR EXISTS (
                   SELECT 1 FROM transcript_segments t
                   WHERE t.sessionId = s.id
                     AND (t.rawText LIKE '%' || :query || '%' OR COALESCE(t.refinedText, '') LIKE '%' || :query || '%')
               ))
        ORDER BY s.createdAt DESC
        """
    )
    fun observeSessionSummaries(query: String): Flow<List<SessionSummaryRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTeacherQuestion(question: TeacherQuestionEntity): Long

    @Query("SELECT * FROM teacher_questions WHERE sessionId = :sessionId ORDER BY createdAt DESC, id DESC")
    fun observeTeacherQuestions(sessionId: Long): Flow<List<TeacherQuestionEntity>>

    @Query("SELECT * FROM teacher_questions WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun getTeacherQuestionsOnce(sessionId: Long): List<TeacherQuestionEntity>

    @Query("UPDATE teacher_questions SET isDismissed = 1 WHERE id = :questionId")
    suspend fun dismissTeacherQuestion(questionId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChatMessage(message: SessionChatMessageEntity): Long

    @Query("SELECT * FROM session_chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    fun observeChatMessages(sessionId: Long): Flow<List<SessionChatMessageEntity>>

    @Query("SELECT * FROM session_chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun getChatMessagesOnce(sessionId: Long): List<SessionChatMessageEntity>

    @Query("DELETE FROM session_chat_messages WHERE sessionId = :sessionId")
    suspend fun clearChatMessages(sessionId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsageCostRecord(record: UsageCostRecordEntity): Long

    @Query("SELECT * FROM usage_cost_records ORDER BY createdAt DESC, id DESC")
    fun observeAllUsageCostRecords(): Flow<List<UsageCostRecordEntity>>

    @Query("DELETE FROM usage_cost_records WHERE id NOT IN (SELECT id FROM usage_cost_records ORDER BY createdAt DESC, id DESC LIMIT :maxKeep)")
    suspend fun pruneOldUsageCostRecords(maxKeep: Int)

    @Query("DELETE FROM usage_cost_records")
    suspend fun clearAllUsageCostRecords()
}
