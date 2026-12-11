package com.shortspilot.domain.model

object VideoStatus {
    const val PENDING = "PENDING"
    const val READY = "READY"
    const val UPLOADING = "UPLOADING"
    const val PROCESSING = "PROCESSING"
    const val PUBLISHING = "PUBLISHING"
    const val SCHEDULED = "SCHEDULED"
    const val PUBLISHED = "PUBLISHED"
    const val FAILED = "FAILED"

    fun isActiveTransfer(status: String): Boolean =
        status == UPLOADING || status == PROCESSING || status == PUBLISHING
}
