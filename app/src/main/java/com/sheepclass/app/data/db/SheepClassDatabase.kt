package com.sheepclass.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ClassroomSessionEntity::class,
        TranscriptSegmentEntity::class,
        TeacherQuestionEntity::class,
        SessionChatMessageEntity::class,
        UsageCostRecordEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class SheepClassDatabase : RoomDatabase() {

    abstract fun classroomDao(): ClassroomDao

    companion object {
        @Volatile
        private var instance: SheepClassDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE classroom_sessions ADD COLUMN polishedFullText TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE classroom_sessions ADD COLUMN classReportMarkdown TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE classroom_sessions ADD COLUMN mindMapJson TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `teacher_questions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionId` INTEGER NOT NULL,
                        `utteranceKey` TEXT NOT NULL,
                        `questionText` TEXT NOT NULL,
                        `shortAnswer` TEXT NOT NULL,
                        `detailedAnswer` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `isDismissed` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`sessionId`) REFERENCES `classroom_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_teacher_questions_sessionId` ON `teacher_questions` (`sessionId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_chat_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionId` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`sessionId`) REFERENCES `classroom_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_session_chat_messages_sessionId` ON `session_chat_messages` (`sessionId`)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE transcript_segments ADD COLUMN tag TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE classroom_sessions ADD COLUMN flashcardsJson TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `usage_cost_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionId` INTEGER NOT NULL,
                        `sessionTitle` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `inputTokens` INTEGER NOT NULL,
                        `outputTokens` INTEGER NOT NULL,
                        `audioDurationMs` INTEGER NOT NULL,
                        `costCny` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_usage_cost_records_createdAt` ON `usage_cost_records` (`createdAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_usage_cost_records_category` ON `usage_cost_records` (`category`)"
                )
            }
        }

        fun getInstance(context: Context): SheepClassDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SheepClassDatabase::class.java,
                    "sheep_class.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
