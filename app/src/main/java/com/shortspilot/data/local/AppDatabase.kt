package com.shortspilot.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.shortspilot.data.local.dao.MetadataTemplateDao
import com.shortspilot.data.local.dao.QueuedVideoDao
import com.shortspilot.data.local.dao.ScheduleSlotDao
import com.shortspilot.data.local.dao.UploadHistoryDao
import com.shortspilot.data.local.entity.MetadataTemplateEntity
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
        UploadHistoryEntity::class,
        MetadataTemplateEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun queuedVideoDao(): QueuedVideoDao
    abstract fun scheduleSlotDao(): ScheduleSlotDao
    abstract fun uploadHistoryDao(): UploadHistoryDao
    abstract fun metadataTemplateDao(): MetadataTemplateDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN totalBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN thumbnailUri TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN hasCustomMetadata INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS metadata_templates (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        hashtags TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN instagramMediaId TEXT")
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN uploadToYouTube INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN uploadToInstagram INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE upload_history ADD COLUMN instagramMediaId TEXT")
                db.execSQL("ALTER TABLE upload_history ADD COLUMN platform TEXT NOT NULL DEFAULT 'YOUTUBE'")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN reelCoverOffsetMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE queued_videos ADD COLUMN reelLocationName TEXT")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shortspilot.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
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
