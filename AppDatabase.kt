package com.shortspilot.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun queuedVideoDao(): QueuedVideoDao
    abstract fun scheduleSlotDao(): ScheduleSlotDao
    abstract fun uploadHistoryDao(): UploadHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shortspilot.db"
                )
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
