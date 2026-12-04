package com.shortspilot.data.remote

data class MetadataRequest(
    val frames: List<String>,
    val filename: String,
    val durationSec: Int,
    val niche: String = "general",
    val language: String = "English"
)

data class MetadataResponse(
    val title: String,
    val description: String,
    val hashtags: List<String>
)
