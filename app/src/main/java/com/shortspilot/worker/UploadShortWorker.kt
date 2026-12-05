package com.shortspilot.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.shortspilot.ShortsPilotApp
import com.shortspilot.data.local.entity.UploadHistoryEntity
import com.shortspilot.data.remote.UploadResult
import com.shortspilot.data.remote.YouTubeResumableUploader
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.YouTubeAuthHelper
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class UploadShortWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as ShortsPilotApp
        val repo = app.repository
        val videoDao = app.database.queuedVideoDao()

        val videoId = inputData.getLong(KEY_VIDEO_ID, -1L)
        var video = if (videoId > 0L) videoDao.getById(videoId) else repo.getNextReadyVideo()
        if (video == null) {
            DebugLogger.log("UploadWorker", "No READY video found in queue")
            return Result.success()
        }

        return try {
            // Guard 1: ensure metadata exists (never auto-call AI in Default Mode)
            if (video.title.isNullOrBlank()) {
                val settings = repo.userSettings.first()
                if (settings.applySameMetadataToAll && settings.defaultTemplateTitle.isNotBlank()) {
                    val updated = video.copy(
                        title = settings.defaultTemplateTitle,
                        description = settings.defaultTemplateDescription,
                        hashtags = settings.defaultTemplateHashtags,
                        hasCustomMetadata = false,
                        updatedAt = System.currentTimeMillis()
                    )
                    videoDao.update(updated)
                    video = updated
                    DebugLogger.log("UploadWorker", "Applied saved default template to video #${video.id}")
                } else {
                    val msg = "Metadata missing. Open this video to enter title, description, and hashtags."
                    DebugLogger.log("UploadWorker", "Blocked upload for video #${video.id}: $msg")
                    repo.updateStatus(video.id, VideoStatus.PENDING, msg)
                    return Result.failure()
                }
            }

            // Guard 2: ensure scheduledPublishAt is not in the past (YouTube rejects past publishAt with HTTP 400)
            val minFutureMillis = System.currentTimeMillis() + 5 * 60 * 1000L
            if (video.scheduledPublishAt != null && video.scheduledPublishAt!! < minFutureMillis) {
                val nextFutureSlot = repo.computeNextAutoSlotUtcMillis(excludeTimestamp = video.scheduledPublishAt)
                val updated = video.copy(
                    scheduledPublishAt = nextFutureSlot,
                    updatedAt = System.currentTimeMillis()
                )
                videoDao.update(updated)
                video = updated
                DebugLogger.log("UploadWorker", "Bumped past slot on video #${video.id} to next future IST slot")
            }

            val titleText = video.title ?: video.displayName
            DebugLogger.log("UploadWorker", "Starting upload for video #${video.id} ($titleText)")
            setForegroundSafe("Preparing $titleText", 0)

            when (val tokenResult = YouTubeAuthHelper.getAccessTokenSilent(applicationContext)) {
                is YouTubeAuthHelper.TokenResult.NeedsReauth -> {
                    DebugLogger.log("UploadWorker", "YouTube re-auth needed for video #${video.id}")
                    repo.setAuthNeedsReauth(true)
                    repo.updateStatus(video.id, VideoStatus.FAILED, "YouTube authorization expired. Reconnect your YouTube channel.")
                    showReauthNotification()
                    Result.failure()
                }
                is YouTubeAuthHelper.TokenResult.Error -> {
                    DebugLogger.log("UploadWorker", "Token error, retrying: ${tokenResult.message}")
                    repo.updateStatus(video.id, VideoStatus.READY, tokenResult.message)
                    Result.retry()
                }
                is YouTubeAuthHelper.TokenResult.Success -> {
                    repo.setAuthNeedsReauth(false)
                    repo.updateStatus(video.id, VideoStatus.UPLOADING, null)
                    val uploader = YouTubeResumableUploader(applicationContext, videoDao)
                    var lastNotifiedPct = -10
                    when (val result = uploader.upload(video, tokenResult.token) { uploaded, total ->
                        val pct = ((uploaded * 100) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                        if (pct == 100 || pct - lastNotifiedPct >= 3) {
                            lastNotifiedPct = pct
                            setForegroundSafe("Uploading $titleText ($pct%)", pct)
                        }
                    }) {
                        is UploadResult.Success -> {
                            var thumbNote: String? = null
                            if (!video.thumbnailUri.isNullOrBlank()) {
                                setForegroundSafe("Uploading thumbnail for $titleText", 100)
                                val thumbRes = uploader.uploadThumbnail(
                                    youtubeVideoId = result.youtubeVideoId,
                                    thumbnailUriString = video.thumbnailUri!!,
                                    accessToken = tokenResult.token
                                )
                                if (thumbRes.isFailure) {
                                    val errMsg = thumbRes.exceptionOrNull()?.message ?: "Thumbnail upload failed"
                                    DebugLogger.log("UploadWorker", "Thumbnail warning for ${result.youtubeVideoId}: $errMsg")
                                    thumbNote = "Uploaded, but thumbnail failed: $errMsg"
                                }
                            }

                            val latest = videoDao.getById(video.id) ?: video
                            videoDao.update(
                                latest.copy(
                                    status = VideoStatus.SCHEDULED,
                                    youtubeVideoId = result.youtubeVideoId,
                                    errorMessage = thumbNote,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            repo.recordHistory(
                                UploadHistoryEntity(
                                    queuedVideoId = video.id,
                                    youtubeVideoId = result.youtubeVideoId,
                                    title = titleText,
                                    status = VideoStatus.SCHEDULED,
                                    publishedAt = video.scheduledPublishAt,
                                    errorMessage = thumbNote
                                )
                            )
                            DebugLogger.log("UploadWorker", "Video #${video.id} scheduled on YouTube (${result.youtubeVideoId})")

                            // Automatically continue to the next READY video in queue
                            val nextReady = repo.getNextReadyVideo()
                            if (nextReady != null && nextReady.id != video.id) {
                                DebugLogger.log("UploadWorker", "Chaining next READY video #${nextReady.id}")
                                enqueueUpload(applicationContext, nextReady.id, replaceExisting = false)
                            }
                            Result.success()
                        }
                        is UploadResult.AuthExpired -> {
                            DebugLogger.log("UploadWorker", "Access token rejected (401); clearing cache & notifying user")
                            YouTubeAuthHelper.clearCachedToken(applicationContext, tokenResult.token)
                            repo.setAuthNeedsReauth(true)
                            repo.updateStatus(video.id, VideoStatus.FAILED, result.message)
                            showReauthNotification()
                            Result.failure()
                        }
                        is UploadResult.QuotaExceeded -> {
                            DebugLogger.log("UploadWorker", "Quota exceeded: ${result.message}")
                            repo.updateStatus(video.id, VideoStatus.READY, result.message)
                            Result.failure()
                        }
                        is UploadResult.RetryableError -> {
                            DebugLogger.log("UploadWorker", "Retryable upload error: ${result.message}")
                            repo.updateStatus(video.id, VideoStatus.READY, result.message)
                            Result.retry()
                        }
                        is UploadResult.FatalError -> {
                            DebugLogger.log("UploadWorker", "Fatal upload error: ${result.message}")
                            repo.updateStatus(video.id, VideoStatus.FAILED, result.message)
                            repo.recordHistory(
                                UploadHistoryEntity(
                                    queuedVideoId = video.id,
                                    youtubeVideoId = null,
                                    title = titleText,
                                    status = VideoStatus.FAILED,
                                    publishedAt = null,
                                    errorMessage = result.message
                                )
                            )
                            Result.failure()
                        }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            DebugLogger.log("UploadWorker", "Upload worker cancelled/replaced for video #${video.id}")
            throw e
        } catch (e: Exception) {
            val msg = "Upload failed unexpectedly: ${e.message ?: e::class.java.simpleName}"
            DebugLogger.log("UploadWorker", "Unhandled exception on video #${video.id}: $msg")
            repo.updateStatus(video.id, VideoStatus.FAILED, msg)
            Result.failure()
        }
    }

    private suspend fun setForegroundSafe(text: String, progressPercent: Int) {
        runCatching {
            setForeground(createForegroundInfo(text, progressPercent))
        }.onFailure { err ->
            DebugLogger.log("UploadWorker", "Foreground notification skipped: ${err.message}")
        }
    }

    private fun createForegroundInfo(text: String, progressPercent: Int): ForegroundInfo {
        val channelId = "shortspilot_uploads"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "ShortsPilot Uploads", NotificationManager.IMPORTANCE_LOW)
            )
        }

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle("ShortsPilot")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setProgress(100, progressPercent, progressPercent == 0)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(1001, notification)
        }
    }

    private fun showReauthNotification() {
        val channelId = "shortspilot_alerts"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "ShortsPilot Alerts", NotificationManager.IMPORTANCE_HIGH)
            )
        }

        val intent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?.apply { putExtra("open_connect", true) }

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle("YouTube Re-authentication Needed")
            .setContentText("Tap to reconnect your YouTube channel in ShortsPilot.")
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(1002, notification)
    }

    companion object {
        const val KEY_VIDEO_ID = "video_id"
        private const val UNIQUE_WORK_NAME = "shortspilot_upload_queue"

        suspend fun enqueueUpload(
            context: Context,
            videoId: Long? = null,
            replaceExisting: Boolean = false
        ) {
            val app = context.applicationContext as ShortsPilotApp
            val settings = app.repository.userSettings.first()

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (settings.wifiOnlyUpload) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .build()

            val data = workDataOf(KEY_VIDEO_ID to (videoId ?: -1L))

            val request = OneTimeWorkRequestBuilder<UploadShortWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
            DebugLogger.log(
                "UploadWorker",
                "Enqueued upload work (videoId=${videoId ?: "next"}, wifiOnly=${settings.wifiOnlyUpload}, replace=$replaceExisting)"
            )
        }
    }
}
