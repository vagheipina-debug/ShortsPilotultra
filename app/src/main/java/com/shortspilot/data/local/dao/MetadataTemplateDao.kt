package com.shortspilot.data.local.dao

import androidx.room.*
import com.shortspilot.data.local.entity.MetadataTemplateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MetadataTemplateDao {

    @Query("SELECT * FROM metadata_templates ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MetadataTemplateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: MetadataTemplateEntity): Long

    @Query("DELETE FROM metadata_templates WHERE id = :id")
    suspend fun deleteById(id: Long)
}
