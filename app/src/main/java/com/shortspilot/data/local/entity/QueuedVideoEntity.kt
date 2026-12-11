package com.shortspilot.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.shortspilot.domain.model.VideoStatus

@Entity(tableName = "queued_videos")
data class QueuedVideoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val contentHash: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val title: String? = null,
    val description: String? = null,
    val hashtags: String? = null,
    val status: String = VideoStatus.PENDING,
    val youtubeVideoId: String? = null,
    val instagramMediaId: String? = null,
    val uploadToYouTube: Boolean = true,
    val uploadToInstagram: Boolean = false,
    val scheduledPublishAt: Long? = null,
    val uploadSessionUrl: String? = null,
    val uploadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val thumbnailUri: String? = null,
    val reelCoverOffsetMs: Long = 0L,
    val reelLocationName: String? = null,
    val hasCustomMetadata: Boolean = false,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
