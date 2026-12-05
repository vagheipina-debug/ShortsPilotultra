package com.shortspilot.worker

import android.content.Context
import androidx.work.*
import com.shortspilot.ShortsPilotApp
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class QueueCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as ShortsPilotApp
        val nextReady = app.repository.getNextReadyVideo() ?: return Result.success()
        UploadShortWorker.enqueueUpload(applicationContext, nextReady.id)
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "shortspilot_periodic_queue_check"

        suspend fun schedulePeriodic(context: Context, replace: Boolean = false) {
            val app = context.applicationContext as ShortsPilotApp
            val settings = app.repository.userSettings.first()

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (settings.wifiOnlyUpload) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .build()

            val request = PeriodicWorkRequestBuilder<QueueCheckWorker>(2, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
