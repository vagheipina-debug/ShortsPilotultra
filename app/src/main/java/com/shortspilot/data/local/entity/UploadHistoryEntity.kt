package com.shortspilot.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "upload_history")
data class UploadHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val queuedVideoId: Long,
    val youtubeVideoId: String?,
    val instagramMediaId: String? = null,
    val platform: String = "YOUTUBE",
    val title: String,
    val status: String,
    val publishedAt: Long?,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
