package com.shortspilot.data.repository

import com.shortspilot.data.local.AppDatabase
import com.shortspilot.data.local.entity.MetadataTemplateEntity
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
    data class Added(val id: Long, val autoFilledFromTemplate: Boolean = false) : EnqueueResult()
    data class Duplicate(val existingId: Long) : EnqueueResult()
}

class ShortsRepository(
    private val db: AppDatabase,
    private val prefs: AppPreferences
) {
    private val videoDao = db.queuedVideoDao()
    private val slotDao = db.scheduleSlotDao()
    private val historyDao = db.uploadHistoryDao()
    private val templateDao = db.metadataTemplateDao()

    val allVideos: Flow<List<QueuedVideoEntity>> = videoDao.observeAll()
    val activeQueue: Flow<List<QueuedVideoEntity>> = videoDao.observeByStatuses(
        listOf(VideoStatus.PENDING, VideoStatus.READY, VideoStatus.UPLOADING, VideoStatus.FAILED)
    )
    val scheduleSlots: Flow<List<ScheduleSlotEntity>> = slotDao.observeAll()
    val uploadHistory: Flow<List<UploadHistoryEntity>> = historyDao.observeAll()
    val metadataTemplates: Flow<List<MetadataTemplateEntity>> = templateDao.observeAll()
    val userSettings: Flow<UserSettings> = prefs.settingsFlow

    suspend fun getVideoById(id: Long): QueuedVideoEntity? = videoDao.getById(id)

    suspend fun getNextReadyVideo(): QueuedVideoEntity? = videoDao.getNextReadyVideo()

    suspend fun getOccupiedPublishTimestamps(): List<Long> = videoDao.getOccupiedPublishTimestamps()

    suspend fun countEditableVideosWithCustomMetadata(): Int =
        videoDao.countEditableWithCustomMetadata()

    suspend fun computeNextAutoSlotUtcMillis(excludeTimestamp: Long? = null): Long? {
        val settings = prefs.settingsFlow.first()
        val enabledSlots = slotDao.getEnabledSlots()
        val occupied = videoDao.getOccupiedPublishTimestamps()
            .filter { excludeTimestamp == null || it != excludeTimestamp }
        return ScheduleCalculator.findNextAvailableSlotUtcMillis(
            enabledSlots = enabledSlots,
            occupiedUtcMillis = occupied,
            dailyLimit = settings.dailyUploadLimit
        )
    }

    suspend fun enqueueVideo(
        uri: String,
        contentHash: String,
        displayName: String,
        durationMs: Long,
        width: Int,
        height: Int,
        totalBytes: Long = 0L
    ): EnqueueResult {
        val existing = videoDao.getByContentHash(contentHash)
        if (existing != null) {
            return EnqueueResult.Duplicate(existing.id)
        }

        val settings = prefs.settingsFlow.first()
        val shouldAutoFill = settings.applySameMetadataToAll && settings.defaultTemplateTitle.isNotBlank()

        val publishAt = if (shouldAutoFill && settings.autoScheduleEnabled) {
            computeNextAutoSlotUtcMillis()
        } else {
            null
        }

        val defaultToInstagram = settings.isInstagramConnected && settings.instagramAutoCrosspost
        val defaultToYouTube = settings.isYouTubeConnected || !defaultToInstagram

        val id = videoDao.insert(
            QueuedVideoEntity(
                uri = uri,
                contentHash = contentHash,
                displayName = displayName,
                durationMs = durationMs,
                width = width,
                height = height,
                totalBytes = totalBytes,
                uploadToYouTube = defaultToYouTube,
                uploadToInstagram = defaultToInstagram,
                title = if (shouldAutoFill) settings.defaultTemplateTitle else null,
                description = if (shouldAutoFill) settings.defaultTemplateDescription else null,
                hashtags = if (shouldAutoFill) settings.defaultTemplateHashtags else null,
                status = if (shouldAutoFill) VideoStatus.READY else VideoStatus.PENDING,
                scheduledPublishAt = publishAt,
                hasCustomMetadata = false
            )
        )
        return EnqueueResult.Added(id = id, autoFilledFromTemplate = shouldAutoFill)
    }

    suspend fun enqueueCustomVideo(
        uri: String,
        contentHash: String,
        displayName: String,
        durationMs: Long,
        width: Int,
        height: Int,
        totalBytes: Long,
        title: String?,
        description: String?,
        hashtags: String?,
        uploadToYouTube: Boolean,
        uploadToInstagram: Boolean,
        status: String,
        scheduledPublishAt: Long? = null,
        reelCoverOffsetMs: Long = 0L,
        reelLocationName: String? = null
    ): Long {
        val existing = videoDao.getByContentHash(contentHash)
        if (existing != null && existing.uploadToYouTube == uploadToYouTube && existing.uploadToInstagram == uploadToInstagram && existing.status != VideoStatus.PUBLISHED) {
            val updated = existing.copy(
                title = title?.trim()?.ifBlank { existing.title },
                description = description?.trim() ?: existing.description,
                hashtags = hashtags?.trim() ?: existing.hashtags,
                status = status,
                scheduledPublishAt = scheduledPublishAt,
                reelCoverOffsetMs = reelCoverOffsetMs,
                reelLocationName = reelLocationName?.trim()?.ifBlank { null },
                hasCustomMetadata = !title.isNullOrBlank(),
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            videoDao.update(updated)
            return existing.id
        }

        val uniqueHash = if (existing != null) "${contentHash}_${System.currentTimeMillis()}" else contentHash
        return videoDao.insert(
            QueuedVideoEntity(
                uri = uri,
                contentHash = uniqueHash,
                displayName = displayName,
                durationMs = durationMs,
                width = width,
                height = height,
                totalBytes = totalBytes,
                title = title?.trim()?.ifBlank { null },
                description = description?.trim()?.ifBlank { null },
                hashtags = hashtags?.trim()?.ifBlank { null },
                status = status,
                uploadToYouTube = uploadToYouTube,
                uploadToInstagram = uploadToInstagram,
                scheduledPublishAt = scheduledPublishAt,
                reelCoverOffsetMs = reelCoverOffsetMs,
                reelLocationName = reelLocationName?.trim()?.ifBlank { null },
                hasCustomMetadata = !title.isNullOrBlank()
            )
        )
    }

    suspend fun bulkApplyMetadataToIds(
        videoIds: Set<Long>,
        title: String,
        description: String,
        hashtags: String
    ): Int {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank() || videoIds.isEmpty()) return 0
        val cleanDesc = description.trim()
        val cleanTags = hashtags.trim().ifEmpty { "#Shorts" }
        val now = System.currentTimeMillis()
        var count = 0
        for (id in videoIds) {
            val video = videoDao.getById(id) ?: continue
            if (VideoStatus.isActiveTransfer(video.status)) continue
            videoDao.update(
                video.copy(
                    title = cleanTitle,
                    description = cleanDesc,
                    hashtags = cleanTags,
                    status = if (video.status == VideoStatus.PENDING || video.status == VideoStatus.FAILED) VideoStatus.READY else video.status,
                    hasCustomMetadata = true,
                    errorMessage = null,
                    updatedAt = now
                )
            )
            count++
        }
        return count
    }

    suspend fun bulkAutoScheduleIds(videoIds: Set<Long>): Int {
        if (videoIds.isEmpty()) return 0
        val settings = prefs.settingsFlow.first()
        val enabledSlots = slotDao.getEnabledSlots()
        val occupied = videoDao.getOccupiedPublishTimestamps().toMutableList()
        val now = System.currentTimeMillis()
        var count = 0
        for (id in videoIds) {
            val video = videoDao.getById(id) ?: continue
            if (VideoStatus.isActiveTransfer(video.status) || video.status == VideoStatus.PUBLISHED) continue
            val slotUtc = ScheduleCalculator.findNextAvailableSlotUtcMillis(
                enabledSlots = enabledSlots,
                occupiedUtcMillis = occupied,
                dailyLimit = settings.dailyUploadLimit
            ) ?: continue
            occupied.add(slotUtc)
            videoDao.update(
                video.copy(
                    scheduledPublishAt = slotUtc,
                    updatedAt = now
                )
            )
            count++
        }
        return count
    }

    suspend fun rescheduleVideo(videoId: Long, newPublishAtUtcMillis: Long) {
        val video = videoDao.getById(videoId) ?: return
        videoDao.update(
            video.copy(
                scheduledPublishAt = newPublishAtUtcMillis,
                status = if (video.status == VideoStatus.FAILED) VideoStatus.READY else video.status,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun cancelScheduledVideo(videoId: Long) {
        val video = videoDao.getById(videoId) ?: return
        val nextStatus = if (!video.title.isNullOrBlank()) VideoStatus.READY else VideoStatus.PENDING
        videoDao.update(
            video.copy(
                scheduledPublishAt = null,
                status = nextStatus,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveMetadataAndMarkReady(
        videoId: Long,
        title: String,
        description: String,
        hashtags: String,
        autoAssignSlot: Boolean = true,
        scheduledPublishAtOverride: Long? = null,
        thumbnailUri: String? = null,
        isCustomMetadata: Boolean = true,
        uploadToYouTube: Boolean = true,
        uploadToInstagram: Boolean = false
    ) {
        val video = videoDao.getById(videoId) ?: return
        val settings = prefs.settingsFlow.first()

        val publishAt = when {
            scheduledPublishAtOverride != null -> scheduledPublishAtOverride
            autoAssignSlot && settings.autoScheduleEnabled -> {
                computeNextAutoSlotUtcMillis(excludeTimestamp = video.scheduledPublishAt)
            }
            else -> video.scheduledPublishAt
        }

        videoDao.update(
            video.copy(
                title = title.trim(),
                description = description.trim(),
                hashtags = hashtags.trim(),
                status = VideoStatus.READY,
                uploadToYouTube = uploadToYouTube,
                uploadToInstagram = uploadToInstagram,
                scheduledPublishAt = publishAt,
                thumbnailUri = thumbnailUri,
                hasCustomMetadata = isCustomMetadata,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun applyDefaultTemplateToQueue(overwriteCustomEdited: Boolean): Int {
        val settings = prefs.settingsFlow.first()
        val templateTitle = settings.defaultTemplateTitle.trim()
        if (templateTitle.isBlank()) return 0

        val templateDesc = settings.defaultTemplateDescription.trim()
        val templateTags = settings.defaultTemplateHashtags.trim().ifEmpty { "#Shorts" }

        val editableVideos = videoDao.getByStatuses(
            listOf(VideoStatus.PENDING, VideoStatus.READY, VideoStatus.FAILED)
        )
        val enabledSlots = slotDao.getEnabledSlots()
        val occupied = videoDao.getOccupiedPublishTimestamps().toMutableList()
        val now = System.currentTimeMillis()

        var updatedCount = 0
        for (video in editableVideos) {
            if (video.hasCustomMetadata && !overwriteCustomEdited) {
                continue
            }

            val publishAt = if (video.scheduledPublishAt != null) {
                video.scheduledPublishAt
            } else if (settings.autoScheduleEnabled) {
                ScheduleCalculator.findNextAvailableSlotUtcMillis(
                    enabledSlots = enabledSlots,
                    occupiedUtcMillis = occupied,
                    dailyLimit = settings.dailyUploadLimit
                )?.also { occupied.add(it) }
            } else {
                null
            }

            videoDao.update(
                video.copy(
                    title = templateTitle,
                    description = templateDesc,
                    hashtags = templateTags,
                    status = if (video.status == VideoStatus.PENDING) VideoStatus.READY else video.status,
                    scheduledPublishAt = publishAt,
                    hasCustomMetadata = false,
                    errorMessage = null,
                    updatedAt = now
                )
            )
            updatedCount++
        }
        return updatedCount
    }

    suspend fun retryFailedVideo(videoId: Long) {
        val video = videoDao.getById(videoId) ?: return
        val settings = prefs.settingsFlow.first()
        val now = System.currentTimeMillis()
        val minValidPublishAt = now + 5 * 60 * 1000L

        val publishAt = if (video.scheduledPublishAt == null || video.scheduledPublishAt < minValidPublishAt) {
            if (settings.autoScheduleEnabled) {
                computeNextAutoSlotUtcMillis(excludeTimestamp = video.scheduledPublishAt)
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

    suspend fun saveMetadataTemplate(
        name: String,
        title: String,
        description: String,
        hashtags: String
    ): Long {
        return templateDao.insert(
            MetadataTemplateEntity(
                name = name.trim(),
                title = title.trim(),
                description = description.trim(),
                hashtags = hashtags.trim().ifEmpty { "#Shorts" }
            )
        )
    }

    suspend fun deleteMetadataTemplate(id: Long) = templateDao.deleteById(id)

    suspend fun updateStatus(videoId: Long, status: String, errorMessage: String? = null) {
        videoDao.updateStatus(videoId, status, errorMessage)
    }

    suspend fun replaceTrimmedVideo(
        videoId: Long,
        newUri: String,
        newDurationMs: Long,
        newTotalBytes: Long
    ): QueuedVideoEntity? {
        val video = videoDao.getById(videoId) ?: return null
        val updated = video.copy(
            uri = newUri,
            durationMs = newDurationMs,
            totalBytes = newTotalBytes,
            uploadSessionUrl = null,
            uploadedBytes = 0L,
            errorMessage = null,
            updatedAt = System.currentTimeMillis()
        )
        videoDao.update(updated)
        return updated
    }

    suspend fun deleteVideo(videoId: Long) = videoDao.deleteById(videoId)

    suspend fun toggleSlot(slotId: Int, enabled: Boolean) = slotDao.setEnabled(slotId, enabled)

    suspend fun updateSlot(slot: ScheduleSlotEntity) = slotDao.update(slot)

    suspend fun addSlot(hour: Int, minute: Int, label: String): ScheduleSlotEntity {
        val nextId = slotDao.getMaxId() + 1
        val cleanLabel = label.trim().ifBlank { "Short Slot #$nextId" }
        val slot = ScheduleSlotEntity(
            id = nextId,
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            label = cleanLabel,
            isEnabled = true
        )
        slotDao.insert(slot)
        return slot
    }

    suspend fun deleteSlot(slotId: Int) = slotDao.deleteById(slotId)

    suspend fun recordHistory(entry: UploadHistoryEntity) = historyDao.insert(entry)

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun setAiModeEnabled(enabled: Boolean) = prefs.setAiModeEnabled(enabled)
    suspend fun setApplySameMetadataToAll(enabled: Boolean) = prefs.setApplySameMetadataToAll(enabled)
    suspend fun saveDefaultMetadataTemplate(title: String, description: String, hashtags: String) =
        prefs.saveDefaultMetadataTemplate(title, description, hashtags)
    suspend fun setWorkerBaseUrl(url: String) = prefs.setWorkerBaseUrl(url)
    suspend fun setWorkerAppSecret(secret: String) = prefs.setWorkerAppSecret(secret)
    suspend fun setDefaultNiche(niche: String) = prefs.setDefaultNiche(niche)
    suspend fun setDefaultLanguage(language: String) = prefs.setDefaultLanguage(language)
    suspend fun setWifiOnlyUpload(enabled: Boolean) = prefs.setWifiOnlyUpload(enabled)
    suspend fun setAutoScheduleEnabled(enabled: Boolean) = prefs.setAutoScheduleEnabled(enabled)
    suspend fun setDailyUploadLimit(limit: Int) = prefs.setDailyUploadLimit(limit)
    suspend fun setConnectedAccount(
        email: String?,
        channelName: String?,
        channelAvatarUrl: String? = null,
        channelId: String? = null,
        needsReauth: Boolean = false
    ) = prefs.setConnectedAccount(
        email = email,
        channelName = channelName,
        channelAvatarUrl = channelAvatarUrl,
        channelId = channelId,
        needsReauth = needsReauth
    )

    suspend fun setAuthNeedsReauth(needsReauth: Boolean) = prefs.setAuthNeedsReauth(needsReauth)

    suspend fun setConnectedInstagramAccount(
        userId: String?,
        username: String?,
        displayName: String? = null,
        avatarUrl: String? = null,
        accountType: String? = null,
        needsReauth: Boolean = false
    ) = prefs.setConnectedInstagramAccount(
        userId = userId,
        username = username,
        displayName = displayName,
        avatarUrl = avatarUrl,
        accountType = accountType,
        needsReauth = needsReauth
    )

    suspend fun setInstagramNeedsReauth(needsReauth: Boolean) = prefs.setInstagramNeedsReauth(needsReauth)

    suspend fun setInstagramAutoCrosspost(enabled: Boolean) = prefs.setInstagramAutoCrosspost(enabled)

    suspend fun setInstagramOAuthConfig(appId: String, redirectUri: String) =
        prefs.setInstagramOAuthConfig(appId, redirectUri)

    suspend fun setThemeMode(mode: String) = prefs.setThemeMode(mode)
}
