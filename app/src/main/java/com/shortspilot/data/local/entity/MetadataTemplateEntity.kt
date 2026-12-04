package com.shortspilot.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "metadata_templates")
data class MetadataTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val title: String,
    val description: String,
    val hashtags: String,
    val createdAt: Long = System.currentTimeMillis()
)
