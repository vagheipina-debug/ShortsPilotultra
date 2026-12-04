package com.shortspilot.data.repository

import com.shortspilot.data.local.AppDatabase
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.data.local.entity.UploadHistoryEntity
import com.shortspilot.data.preferences.AppPreferences
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.domain.usecase.ScheduleCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

sealed class EnqueueResult {
    data class Added(val id: Long) : EnqueueResult()
    data class Duplicate(val existingId: Long) : EnqueueResult()
}

class ShortsRepository(
    private val db: AppDatabase,
    private val prefs: AppPreferences
) {
    private val videoDao = db.queuedVideoDao()
    private val slotDao = db.scheduleSlotDao()
    private val historyDao = db.uploadHistoryDao()

    val allVideos: Flow<List<QueuedVideoEntity>> = videoDao.observeAll()
    val activeQueue: Flow<List<QueuedVideoEntity>> = videoDao.observeByStatuses(
        listOf(VideoStatus.PENDING, VideoStatus.READY, VideoStatus.UPLOADING, VideoStatus.FAILED)
    )
    val scheduleSlots: Flow<List<ScheduleSlotEntity>> = slotDao.observeAll()
    val uploadHistory: Flow<List<UploadHistoryEntity>> = historyDao.observeAll()
    val userSettings: Flow<UserSettings> = prefs.settingsFlow

    suspend fun getVideoById(id: Long): QueuedVideoEntity? = videoDao.getById(id)

    suspend fun getNextReadyVideo(): QueuedVideoEntity? = videoDao.getNextReadyVideo()

    suspend fun getOccupiedPublishTimestamps(): List<Long> = videoDao.getOccupiedPublishTimestamps()

    suspend fun enqueueVideo(
        uri: String,
        contentHash: String,
        displayName: String,
        durationMs: Long,
        width: Int,
        height: Int
    ): EnqueueResult {
        val existing = videoDao.getByContentHash(contentHash)
        if (existing != null) {
            return EnqueueResult.Duplicate(existing.id)
        }
        val id = videoDao.insert(
            QueuedVideoEntity(
                uri = uri,
                contentHash = contentHash,
                displayName = displayName,
                durationMs = durationMs,
                width = width,
                height = height,
                status = VideoStatus.PENDING
            )
        )
        return EnqueueResult.Added(id)
    }

    suspend fun saveMetadataAndMarkReady(
        videoId: Long,
        title: String,
        description: String,
        hashtags: String,
        autoAssignSlot: Boolean = true
    ) {
        val video = videoDao.getById(videoId) ?: return
        val settings = prefs.settingsFlow.first()

        val publishAt = if (autoAssignSlot && settings.autoScheduleEnabled) {
            val enabledSlots = slotDao.getEnabledSlots()
            val occupied = videoDao.getOccupiedPublishTimestamps()
            ScheduleCalculator.findNextAvailableSlotUtcMillis(
                enabledSlots = enabledSlots,
                occupiedUtcMillis = occupied,
                dailyLimit = settings.dailyUploadLimit
            )
        } else {
            video.scheduledPublishAt
        }

        videoDao.update(
            video.copy(
                title = title.trim(),
                description = description.trim(),
                hashtags = hashtags.trim(),
                status = VideoStatus.READY,
                scheduledPublishAt = publishAt,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun retryFailedVideo(videoId: Long) {
        val video = videoDao.getById(videoId) ?: return
        val settings = prefs.settingsFlow.first()
        val now = System.currentTimeMillis()
        val minValidPublishAt = now + 5 * 60 * 1000L

        val publishAt = if (video.scheduledPublishAt == null || video.scheduledPublishAt < minValidPublishAt) {
            if (settings.autoScheduleEnabled) {
                ScheduleCalculator.findNextAvailableSlotUtcMillis(
                    enabledSlots = slotDao.getEnabledSlots(),
                    occupiedUtcMillis = videoDao.getOccupiedPublishTimestamps(),
                    dailyLimit = settings.dailyUploadLimit
                )
            } else null
        } else {
            video.scheduledPublishAt
        }

        videoDao.update(
            video.copy(
                status = VideoStatus.READY,
                scheduledPublishAt = publishAt,
                errorMessage = null,
                updatedAt = now
            )
        )
    }

    suspend fun updateStatus(videoId: Long, status: String, errorMessage: String? = null) {
        videoDao.updateStatus(videoId, status, errorMessage)
    }

    suspend fun deleteVideo(videoId: Long) = videoDao.deleteById(videoId)

    suspend fun toggleSlot(slotId: Int, enabled: Boolean) = slotDao.setEnabled(slotId, enabled)

    suspend fun updateSlot(slot: ScheduleSlotEntity) = slotDao.update(slot)

    suspend fun recordHistory(entry: UploadHistoryEntity) = historyDao.insert(entry)

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun setWorkerBaseUrl(url: String) = prefs.setWorkerBaseUrl(url)
    suspend fun setWifiOnlyUpload(enabled: Boolean) = prefs.setWifiOnlyUpload(enabled)
    suspend fun setAutoScheduleEnabled(enabled: Boolean) = prefs.setAutoScheduleEnabled(enabled)
    suspend fun setDailyUploadLimit(limit: Int) = prefs.setDailyUploadLimit(limit)
    suspend fun setConnectedAccount(email: String?, channelName: String?) =
        prefs.setConnectedAccount(email, channelName)
}
