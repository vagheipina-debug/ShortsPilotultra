package com.shortspilot

import android.app.Application
import com.shortspilot.data.local.AppDatabase
import com.shortspilot.data.preferences.AppPreferences
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.util.DebugLogger
import com.shortspilot.worker.QueueCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ShortsPilotApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val preferences: AppPreferences by lazy { AppPreferences(this) }
    val repository: ShortsRepository by lazy { ShortsRepository(database, preferences) }

    override fun onCreate() {
        super.onCreate()
        DebugLogger.init(this)
        DebugLogger.log("App", "ShortsPilot started")
        CoroutineScope(Dispatchers.Default).launch {
            QueueCheckWorker.schedulePeriodic(this@ShortsPilotApp)
        }
    }
}
