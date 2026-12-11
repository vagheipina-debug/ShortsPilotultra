package com.shortspilot.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale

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

    private val thumbCache = object : LruCache<String, Bitmap>(24) {}

    fun takePersistableReadPermission(context: Context, uri: Uri) {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    suspend fun extractVideoMeta(context: Context, uri: Uri): PickedVideoMeta =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            var displayName = uri.lastPathSegment?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() }
                ?: "short_${System.currentTimeMillis()}.mp4"
            var fileSize = 0L

            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val f = File(uri.path!!)
                if (f.exists()) {
                    displayName = f.name
                    fileSize = f.length()
                }
            } else {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                            if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                        }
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

    /**
     * Loads a tiny, memory-cached video frame thumbnail on Dispatchers.IO so queue scrolling stays 60fps.
     */
    suspend fun loadCachedThumbnail(context: Context, uriString: String): Bitmap? {
        thumbCache.get(uriString)?.let { return it }
        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uriString))
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        500_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        180,
                        260
                    ) ?: retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        180,
                        260
                    )
                } else {
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                        val ratio = minOf(180f / raw.width.coerceAtLeast(1), 260f / raw.height.coerceAtLeast(1), 1f)
                        if (ratio < 1f) {
                            Bitmap.createScaledBitmap(
                                raw,
                                (raw.width * ratio).toInt().coerceAtLeast(1),
                                (raw.height * ratio).toInt().coerceAtLeast(1),
                                true
                            ).also { if (it !== raw) raw.recycle() }
                        } else {
                            raw
                        }
                    }
                }
                if (bmp != null) {
                    thumbCache.put(uriString, bmp)
                }
                bmp
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    fun isShortsCompatible(width: Int, height: Int, durationMs: Long): Boolean {
        if (durationMs > 180_000L) return false
        if (width <= 0 || height <= 0) return false
        return height >= width
    }

    /**
     * Validates a video against Meta Instagram Reels API publishing requirements.
     * Returns blocking errors (API rejects) and non-blocking warnings (aspect ratio / recommendations).
     */
    data class ReelValidationResult(
        val errors: List<String> = emptyList(),
        val warnings: List<String> = emptyList()
    ) {
        val isValid: Boolean get() = errors.isEmpty()
    }

    fun validateReelRequirements(
        width: Int,
        height: Int,
        durationMs: Long,
        fileSizeBytes: Long
    ): ReelValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (durationMs in 1L..2_999L) {
            errors.add("Too short (${formatDuration(durationMs)}). Instagram Reels must be at least 3 seconds.")
        }
        if (durationMs > 15 * 60 * 1000L) {
            errors.add("Over 15 minutes (${formatDuration(durationMs)}). Trim the clip to publish as an Instagram Reel.")
        }
        if (fileSizeBytes > 1_073_741_824L) {
            errors.add("File exceeds Instagram's 1 GB limit (${formatFileSize(fileSizeBytes)}).")
        }
        if (width > 0 && height > 0) {
            if (width > height) {
                warnings.add("Horizontal video (${width}×${height}). Vertical 9:16 video is recommended for Instagram Reels.")
            } else if (width < 540) {
                warnings.add("Low resolution (${width}×${height}). 720p or 1080×1920 is recommended.")
            }
        }
        if (durationMs in 90_001L..(15 * 60 * 1000L)) {
            warnings.add("Clip is ${formatDuration(durationMs)}. Reels under 90 seconds reach the widest Reels feed distribution.")
        }
        return ReelValidationResult(errors = errors, warnings = warnings)
    }

    suspend fun loadFrameAtOffsetMs(context: Context, uriString: String, offsetMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uriString))
                val timeUs = (offsetMs.coerceAtLeast(0L)) * 1_000L
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        270,
                        480
                    )
                } else {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    fun formatDuration(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0L) / 1000L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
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
