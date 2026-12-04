package com.shortspilot.data.local.dao

import androidx.room.*
import com.shortspilot.data.local.entity.UploadHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadHistoryDao {

    @Query("SELECT * FROM upload_history ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<UploadHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: UploadHistoryEntity): Long

    @Query("DELETE FROM upload_history")
    suspend fun clearAll()
}
