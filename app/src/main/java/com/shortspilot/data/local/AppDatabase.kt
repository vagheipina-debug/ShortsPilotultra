package com.shortspilot.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.shortspilot.data.local.dao.QueuedVideoDao
import com.shortspilot.data.local.dao.ScheduleSlotDao
import com.shortspilot.data.local.dao.UploadHistoryDao
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.data.local.entity.UploadHistoryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        QueuedVideoEntity::class,
        ScheduleSlotEntity::class,
        UploadHistoryEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun queuedVideoDao(): QueuedVideoDao
    abstract fun scheduleSlotDao(): ScheduleSlotDao
    abstract fun uploadHistoryDao(): UploadHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN totalBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN thumbnailUri TEXT")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shortspilot.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            CoroutineScope(Dispatchers.IO).launch {
                                getInstance(context).scheduleSlotDao().insertAll(DEFAULT_SLOTS)
                            }
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }

        val DEFAULT_SLOTS = listOf(
            ScheduleSlotEntity(1, 9, 0, "Morning Short", true),
            ScheduleSlotEntity(2, 14, 0, "Afternoon Short", true),
            ScheduleSlotEntity(3, 20, 0, "Evening Short", true)
        )
    }
}
