package com.sheepclass.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ClassroomSessionEntity::class,
        TranscriptSegmentEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SheepClassDatabase : RoomDatabase() {

    abstract fun classroomDao(): ClassroomDao

    companion object {
        @Volatile
        private var instance: SheepClassDatabase? = null

        fun getInstance(context: Context): SheepClassDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SheepClassDatabase::class.java,
                    "sheep_class.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
