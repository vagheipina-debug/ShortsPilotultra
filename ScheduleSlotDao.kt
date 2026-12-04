package com.shortspilot.data.local.dao

import androidx.room.*
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleSlotDao {

    @Query("SELECT * FROM schedule_slots ORDER BY hour ASC, minute ASC")
    fun observeAll(): Flow<List<ScheduleSlotEntity>>

    @Query("SELECT * FROM schedule_slots WHERE isEnabled = 1 ORDER BY hour ASC, minute ASC")
    suspend fun getEnabledSlots(): List<ScheduleSlotEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(slots: List<ScheduleSlotEntity>)

    @Update
    suspend fun update(slot: ScheduleSlotEntity)

    @Query("UPDATE schedule_slots SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Int, enabled: Boolean)
}
