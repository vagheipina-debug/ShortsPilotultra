package com.shortspilot.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "schedule_slots")
data class ScheduleSlotEntity(
    @PrimaryKey val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String,
    val isEnabled: Boolean = true
)
