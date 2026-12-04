package com.shortspilot.data.local.dao

import androidx.room.*
import com.shortspilot.data.local.entity.QueuedVideoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface QueuedVideoDao {

    @Query("SELECT * FROM queued_videos ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<QueuedVideoEntity>>

    @Query("SELECT * FROM queued_videos WHERE status IN (:statuses) ORDER BY createdAt ASC")
    fun observeByStatuses(statuses: List<String>): Flow<List<QueuedVideoEntity>>

    @Query("SELECT * FROM queued_videos WHERE status IN (:statuses) ORDER BY createdAt ASC")
    suspend fun getByStatuses(statuses: List<String>): List<QueuedVideoEntity>

    @Query("SELECT COUNT(*) FROM queued_videos WHERE status IN ('PENDING', 'READY', 'FAILED') AND hasCustomMetadata = 1")
    suspend fun countEditableWithCustomMetadata(): Int

    @Query("SELECT * FROM queued_videos WHERE id = :id")
    suspend fun getById(id: Long): QueuedVideoEntity?

    @Query("SELECT * FROM queued_videos WHERE contentHash = :hash LIMIT 1")
    suspend fun getByContentHash(hash: String): QueuedVideoEntity?

    @Query("SELECT * FROM queued_videos WHERE status = 'READY' ORDER BY createdAt ASC LIMIT 1")
    suspend fun getNextReadyVideo(): QueuedVideoEntity?

    @Query("SELECT scheduledPublishAt FROM queued_videos WHERE scheduledPublishAt IS NOT NULL AND status IN ('READY', 'SCHEDULED', 'UPLOADING')")
    suspend fun getOccupiedPublishTimestamps(): List<Long>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(video: QueuedVideoEntity): Long

    @Update
    suspend fun update(video: QueuedVideoEntity)

    @Query("UPDATE queued_videos SET status = :status, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: String,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE queued_videos SET uploadSessionUrl = :sessionUrl, uploadedBytes = :uploadedBytes, totalBytes = :totalBytes, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateUploadProgress(
        id: Long,
        sessionUrl: String?,
        uploadedBytes: Long,
        totalBytes: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Delete
    suspend fun delete(video: QueuedVideoEntity)

    @Query("DELETE FROM queued_videos WHERE id = :id")
    suspend fun deleteById(id: Long)
}
