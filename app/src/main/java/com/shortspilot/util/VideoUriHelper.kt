package com.shortspilot.util

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class PickedVideoMeta(
    val uri: String,
    val contentHash: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long
)

object VideoUriHelper {

    fun takePersistableReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    suspend fun extractVideoMeta(context: Context, uri: Uri): PickedVideoMeta =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            var displayName = "short_${System.currentTimeMillis()}.mp4"
            var fileSize = 0L

            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                    }
                }

            if (fileSize <= 0L) {
                fileSize = runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                }.getOrDefault(0L).coerceAtLeast(0L)
            }

            val retriever = MediaMetadataRetriever()
            var durationMs = 0L
            var width = 0
            var height = 0
            try {
                retriever.setDataSource(context, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                if (rotation == 90 || rotation == 270) {
                    width = rawHeight
                    height = rawWidth
                } else {
                    width = rawWidth
                    height = rawHeight
                }
            } finally {
                runCatching { retriever.release() }
            }

            PickedVideoMeta(
                uri = uri.toString(),
                contentHash = computePartialHash(context, uri, fileSize),
                displayName = displayName,
                durationMs = durationMs,
                width = width,
                height = height,
                fileSizeBytes = fileSize
            )
        }

    fun isShortsCompatible(width: Int, height: Int, durationMs: Long): Boolean {
        if (durationMs > 180_000L) return false
        if (width <= 0 || height <= 0) return false
        return height >= width
    }

    private fun computePartialHash(context: Context, uri: Uri, fileSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(fileSize.toString().toByteArray())
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(64 * 1024)
            val bytesRead = input.read(buffer)
            if (bytesRead > 0) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
