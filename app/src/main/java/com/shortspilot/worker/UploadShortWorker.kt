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
import com.shortspilot.data.remote.InstagramReelsUploader
import com.shortspilot.data.remote.InstagramUploadResult
import com.shortspilot.data.remote.UploadResult
import com.shortspilot.data.remote.YouTubeResumableUploader
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.InstagramAuthHelper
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
            val settings = repo.userSettings.first()

            // Guard 1: ensure metadata exists (never auto-call AI in Default Mode)
            if (video.title.isNullOrBlank()) {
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

            val wantsYouTube = video.uploadToYouTube
            val wantsInstagram = video.uploadToInstagram
            if (!wantsYouTube && !wantsInstagram) {
                val msg = "No upload destination selected. Enable YouTube or Instagram in Metadata Editor."
                repo.updateStatus(video.id, VideoStatus.PENDING, msg)
                return Result.failure()
            }

            // Guard 2: ensure YouTube scheduledPublishAt is not in the past (YouTube rejects past publishAt with HTTP 400)
            if (wantsYouTube) {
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
            }

            val titleText = video.title ?: video.displayName
            DebugLogger.log(
                "UploadWorker",
                "Starting upload for video #${video.id} ($titleText, yt=$wantsYouTube, ig=$wantsInstagram)"
            )
            setForegroundSafe("Preparing $titleText", 0)
            repo.updateStatus(video.id, VideoStatus.UPLOADING, null)

            val notes = mutableListOf<String>()
            var uploadedYouTubeId = video.youtubeVideoId
            var uploadedInstagramId = video.instagramMediaId

            // 1. YouTube Shorts Upload
            if (wantsYouTube && uploadedYouTubeId.isNullOrBlank()) {
                when (val tokenResult = YouTubeAuthHelper.getAccessTokenSilent(applicationContext)) {
                    is YouTubeAuthHelper.TokenResult.NeedsReauth -> {
                        DebugLogger.log("UploadWorker", "YouTube re-auth needed for video #${video.id}")
                        repo.setAuthNeedsReauth(true)
                        repo.updateStatus(video.id, VideoStatus.FAILED, "YouTube authorization expired. Reconnect your YouTube channel.")
                        showReauthNotification(
                            title = "YouTube Re-authentication Needed",
                            body = "Tap to reconnect your YouTube channel in ShortsPilot.",
                            extraKey = "open_connect"
                        )
                        return Result.failure()
                    }
                    is YouTubeAuthHelper.TokenResult.Error -> {
                        DebugLogger.log("UploadWorker", "YouTube token error, retrying: ${tokenResult.message}")
                        repo.updateStatus(video.id, VideoStatus.READY, tokenResult.message)
                        return Result.retry()
                    }
                    is YouTubeAuthHelper.TokenResult.Success -> {
                        repo.setAuthNeedsReauth(false)
                        val uploader = YouTubeResumableUploader(applicationContext, videoDao)
                        var lastNotifiedPct = -10
                        when (val result = uploader.upload(video, tokenResult.token) { uploaded, total ->
                            val pct = ((uploaded * 100) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                            if (pct == 100 || pct - lastNotifiedPct >= 3) {
                                lastNotifiedPct = pct
                                setForegroundSafe("YouTube: $titleText ($pct%)", pct)
                            }
                        }) {
                            is UploadResult.Success -> {
                                uploadedYouTubeId = result.youtubeVideoId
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
                                        notes.add("YouTube thumbnail failed: $errMsg")
                                    }
                                }
                                // Persist YouTube ID immediately so any later Instagram retry won't re-upload to YouTube
                                val latest = videoDao.getById(video.id) ?: video
                                video = latest.copy(
                                    youtubeVideoId = uploadedYouTubeId,
                                    updatedAt = System.currentTimeMillis()
                                )
                                videoDao.update(video)
                                DebugLogger.log("UploadWorker", "YouTube Shorts upload complete (${result.youtubeVideoId})")
                            }
                            is UploadResult.AuthExpired -> {
                                YouTubeAuthHelper.clearCachedToken(applicationContext, tokenResult.token)
                                repo.setAuthNeedsReauth(true)
                                repo.updateStatus(video.id, VideoStatus.FAILED, result.message)
                                showReauthNotification(
                                    title = "YouTube Re-authentication Needed",
                                    body = "Tap to reconnect your YouTube channel in ShortsPilot.",
                                    extraKey = "open_connect"
                                )
                                return Result.failure()
                            }
                            is UploadResult.QuotaExceeded -> {
                                repo.updateStatus(video.id, VideoStatus.READY, result.message)
                                return Result.failure()
                            }
                            is UploadResult.RetryableError -> {
                                repo.updateStatus(video.id, VideoStatus.READY, result.message)
                                return Result.retry()
                            }
                            is UploadResult.FatalError -> {
                                repo.updateStatus(video.id, VideoStatus.FAILED, result.message)
                                repo.recordHistory(
                                    UploadHistoryEntity(
                                        queuedVideoId = video.id,
                                        youtubeVideoId = null,
                                        instagramMediaId = uploadedInstagramId,
                                        platform = "YOUTUBE",
                                        title = titleText,
                                        status = VideoStatus.FAILED,
                                        publishedAt = null,
                                        errorMessage = result.message
                                    )
                                )
                                return Result.failure()
                            }
                        }
                    }
                }
            }

            // 2. Instagram Reels Upload (Meta Graph API Resumable Reels Upload)
            if (wantsInstagram && uploadedInstagramId.isNullOrBlank()) {
                val igUserId = settings.instagramUserId
                val igToken = InstagramAuthHelper.refreshLongLivedTokenIfNeeded(applicationContext)
                if (igUserId.isNullOrBlank() || igToken.isNullOrBlank()) {
                    val msg = "Instagram account needs reconnection before publishing Reels."
                    repo.setInstagramNeedsReauth(true)
                    repo.updateStatus(video.id, VideoStatus.FAILED, msg)
                    showReauthNotification(
                        title = "Instagram Re-authentication Needed",
                        body = "Tap to reconnect your Instagram account in ShortsPilot.",
                        extraKey = "open_instagram_connect"
                    )
                    return Result.failure()
                }

                val currentVideo = video
                val igUploader = InstagramReelsUploader(applicationContext)
                when (val igResult = igUploader.uploadReel(
                    video = currentVideo,
                    igUserId = igUserId,
                    accessToken = igToken,
                    onStageChange = { stageStatus ->
                        repo.updateStatus(currentVideo.id, stageStatus, null)
                    },
                    onBytesUploaded = { uploaded, total ->
                        kotlinx.coroutines.runBlocking {
                            videoDao.updateUploadProgress(
                                id = currentVideo.id,
                                sessionUrl = currentVideo.uploadSessionUrl,
                                uploadedBytes = uploaded,
                                totalBytes = total
                            )
                        }
                    },
                    onProgress = { pct, stage ->
                        setForegroundSafe("Instagram: $stage ($pct%)", pct)
                    }
                )) {
                    is InstagramUploadResult.Success -> {
                        uploadedInstagramId = igResult.instagramMediaId
                        repo.setInstagramNeedsReauth(false)
                        val latest = videoDao.getById(video.id) ?: video
                        video = latest.copy(
                            instagramMediaId = uploadedInstagramId,
                            updatedAt = System.currentTimeMillis()
                        )
                        videoDao.update(video)
                        DebugLogger.log("UploadWorker", "Instagram Reel published (${igResult.instagramMediaId})")
                    }
                    is InstagramUploadResult.AuthExpired -> {
                        InstagramAuthHelper.clearAccessToken(applicationContext)
                        repo.setInstagramNeedsReauth(true)
                        repo.updateStatus(video.id, VideoStatus.FAILED, igResult.message)
                        showReauthNotification(
                            title = "Instagram Re-authentication Needed",
                            body = "Tap to reconnect your Instagram account in ShortsPilot.",
                            extraKey = "open_instagram_connect"
                        )
                        return Result.failure()
                    }
                    is InstagramUploadResult.RetryableError -> {
                        repo.updateStatus(video.id, VideoStatus.READY, igResult.message)
                        return Result.retry()
                    }
                    is InstagramUploadResult.FatalError -> {
                        val combinedMsg = if (!uploadedYouTubeId.isNullOrBlank()) {
                            "YouTube succeeded, but Instagram failed: ${igResult.message}"
                        } else {
                            igResult.message
                        }
                        repo.updateStatus(video.id, VideoStatus.FAILED, combinedMsg)
                        repo.recordHistory(
                            UploadHistoryEntity(
                                queuedVideoId = video.id,
                                youtubeVideoId = uploadedYouTubeId,
                                instagramMediaId = null,
                                platform = if (!uploadedYouTubeId.isNullOrBlank()) "BOTH" else "INSTAGRAM",
                                title = titleText,
                                status = VideoStatus.FAILED,
                                publishedAt = null,
                                errorMessage = combinedMsg
                            )
                        )
                        return Result.failure()
                    }
                }
            }

            // Both / Selected platform(s) succeeded!
            val finalPlatform = when {
                wantsYouTube && wantsInstagram -> "BOTH"
                wantsInstagram -> "INSTAGRAM"
                else -> "YOUTUBE"
            }
            val finalStatus = if (!wantsYouTube && wantsInstagram) {
                VideoStatus.PUBLISHED
            } else {
                VideoStatus.SCHEDULED
            }
            val combinedNote = notes.joinToString(" • ").ifBlank { null }
            val latest = videoDao.getById(video.id) ?: video
            videoDao.update(
                latest.copy(
                    status = finalStatus,
                    youtubeVideoId = uploadedYouTubeId,
                    instagramMediaId = uploadedInstagramId,
                    errorMessage = combinedNote,
                    updatedAt = System.currentTimeMillis()
                )
            )
            repo.recordHistory(
                UploadHistoryEntity(
                    queuedVideoId = video.id,
                    youtubeVideoId = uploadedYouTubeId,
                    instagramMediaId = uploadedInstagramId,
                    platform = finalPlatform,
                    title = titleText,
                    status = finalStatus,
                    publishedAt = if (wantsYouTube) video.scheduledPublishAt else System.currentTimeMillis(),
                    errorMessage = combinedNote
                )
            )
            DebugLogger.log(
                "UploadWorker",
                "Video #${video.id} complete ($finalPlatform: yt=$uploadedYouTubeId, ig=$uploadedInstagramId)"
            )

            // Automatically continue to the next READY video in queue
            val nextReady = repo.getNextReadyVideo()
            if (nextReady != null && nextReady.id != video.id) {
                DebugLogger.log("UploadWorker", "Chaining next READY video #${nextReady.id}")
                enqueueUpload(applicationContext, nextReady.id, replaceExisting = false)
            }
            Result.success()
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

    private fun showReauthNotification(title: String, body: String, extraKey: String) {
        val channelId = "shortspilot_alerts"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "ShortsPilot Alerts", NotificationManager.IMPORTANCE_HIGH)
            )
        }

        val intent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?.apply { putExtra(extraKey, true) }

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            extraKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(title)
            .setContentText(body)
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

        suspend fun enqueueScheduledReel(
            context: Context,
            videoId: Long,
            scheduledUtcMillis: Long
        ) {
            val app = context.applicationContext as ShortsPilotApp
            val settings = app.repository.userSettings.first()
            val delayMs = (scheduledUtcMillis - System.currentTimeMillis()).coerceAtLeast(0L)

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (settings.wifiOnlyUpload) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .build()

            val request = OneTimeWorkRequestBuilder<UploadShortWorker>()
                .setConstraints(constraints)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_VIDEO_ID to videoId))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "shortspilot_scheduled_reel_$videoId",
                ExistingWorkPolicy.REPLACE,
                request
            )
            DebugLogger.log("UploadWorker", "Scheduled Instagram Reel #$videoId in ${delayMs / 1000L}s")
        }

        fun cancelScheduledReel(context: Context, videoId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork("shortspilot_scheduled_reel_$videoId")
        }

        fun cancelActiveUploads(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            DebugLogger.log("UploadWorker", "Cancelled active upload work by user")
        }
    }
}
