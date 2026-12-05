package com.shortspilot.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.shortspilot.data.local.dao.QueuedVideoDao
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

sealed class UploadResult {
    data class Success(val youtubeVideoId: String) : UploadResult()
    data class RetryableError(val message: String) : UploadResult()
    data class QuotaExceeded(val message: String) : UploadResult()
    data class AuthExpired(val message: String) : UploadResult()
    data class FatalError(val message: String) : UploadResult()
}

private sealed class ResumeProbeResult {
    data class ResumeAt(val nextOffset: Long) : ResumeProbeResult()
    data class AlreadyCompleted(val youtubeVideoId: String) : ResumeProbeResult()
    data object SessionExpired : ResumeProbeResult()
    data object AuthExpired : ResumeProbeResult()
    data class Retryable(val message: String) : ResumeProbeResult()
}

class YouTubeResumableUploader(
    private val context: Context,
    private val videoDao: QueuedVideoDao
) {
    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    // 8 MB chunks (strict multiple of 256 KB as required by YouTube Resumable Upload API)
    // Reduces HTTP round-trips, DB writes, and notification churn while keeping memory modest.
    private val chunkSizeBytes = 8 * 1024 * 1024
    private val maxThumbnailBytes = 2 * 1024 * 1024

    suspend fun upload(
        video: QueuedVideoEntity,
        accessToken: String,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): UploadResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(video.uri)
        val mimeType = resolveVideoMimeType(uri)

        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (e: SecurityException) {
            DebugLogger.log("YouTubeUpload", "Video #${video.id}: SecurityException opening file")
            return@withContext UploadResult.FatalError("Permission to read this video file was lost. Remove and re-pick the video.")
        } catch (e: Exception) {
            DebugLogger.log("YouTubeUpload", "Video #${video.id}: Error opening file: ${e.message}")
            return@withContext UploadResult.FatalError("Unable to open video file: ${e.message}")
        } ?: return@withContext UploadResult.FatalError("Unable to open video file.")

        try {
            pfd.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).use { fis ->
                    // Always prefer the exact byte size of the open file descriptor over potentially stale MediaStore columns
                    val totalSize = resolveExactFileSize(uri, descriptor.statSize, fis)
                    if (totalSize <= 0L) {
                        DebugLogger.log("YouTubeUpload", "Video #${video.id}: cannot read exact file size")
                        return@withContext UploadResult.FatalError("Cannot read video file size. Re-pick the video and try again.")
                    }

                    var sessionUrl = video.uploadSessionUrl
                    var offset = 0L

                    // If an existing resumable session exists and file size still matches,
                    // ask YouTube for its exact server-side byte offset before sending any bytes.
                    if (!sessionUrl.isNullOrBlank()) {
                        if (video.totalBytes > 0L && video.totalBytes != totalSize) {
                            DebugLogger.log(
                                "YouTubeUpload",
                                "Video #${video.id}: file size changed (${video.totalBytes} -> $totalSize); starting fresh session"
                            )
                            sessionUrl = null
                            videoDao.updateUploadProgress(video.id, null, 0L, totalSize)
                        } else {
                            when (val probe = probeResumeOffset(sessionUrl, totalSize, accessToken)) {
                                is ResumeProbeResult.AlreadyCompleted -> {
                                    videoDao.updateUploadProgress(video.id, sessionUrl, totalSize, totalSize)
                                    onProgress(totalSize, totalSize)
                                    DebugLogger.log("YouTubeUpload", "Probe confirmed upload already complete -> ${probe.youtubeVideoId}")
                                    return@withContext UploadResult.Success(probe.youtubeVideoId)
                                }
                                is ResumeProbeResult.ResumeAt -> {
                                    offset = probe.nextOffset.coerceIn(0L, totalSize)
                                    DebugLogger.log("YouTubeUpload", "Resuming video #${video.id} at server-confirmed byte $offset/$totalSize")
                                    videoDao.updateUploadProgress(video.id, sessionUrl, offset, totalSize)
                                }
                                is ResumeProbeResult.SessionExpired -> {
                                    DebugLogger.log("YouTubeUpload", "Saved session expired for video #${video.id}; creating new session")
                                    sessionUrl = null
                                    offset = 0L
                                    videoDao.updateUploadProgress(video.id, null, 0L, totalSize)
                                }
                                is ResumeProbeResult.AuthExpired -> {
                                    return@withContext UploadResult.AuthExpired("YouTube authorization expired (HTTP 401). Reconnect your channel.")
                                }
                                is ResumeProbeResult.Retryable -> {
                                    return@withContext UploadResult.RetryableError(probe.message)
                                }
                            }
                        }
                    }

                    if (sessionUrl.isNullOrBlank()) {
                        val initResult = initiateSession(video, accessToken, mimeType, totalSize)
                        if (initResult.isFailure) {
                            val msg = initResult.exceptionOrNull()?.message ?: "Session init failed"
                            return@withContext when {
                                msg.contains("(401)") -> {
                                    DebugLogger.log("YouTubeUpload", "Init HTTP 401 auth expired for video #${video.id}")
                                    UploadResult.AuthExpired("YouTube authorization expired (HTTP 401). Reconnect your channel.")
                                }
                                msg.contains("quotaExceeded", ignoreCase = true) -> {
                                    DebugLogger.log("YouTubeUpload", "Init quotaExceeded for video #${video.id}")
                                    UploadResult.QuotaExceeded("YouTube daily API quota exceeded. Try again tomorrow.")
                                }
                                msg.contains("(403)") -> {
                                    DebugLogger.log("YouTubeUpload", "Init HTTP 403 forbidden for video #${video.id}: $msg")
                                    UploadResult.FatalError("YouTube denied upload (HTTP 403): ${extractYouTubeErrorSummary(msg)}")
                                }
                                msg.contains("(400)") -> {
                                    DebugLogger.log("YouTubeUpload", "Init HTTP 400 bad request for video #${video.id}: $msg")
                                    UploadResult.FatalError("YouTube rejected video settings (HTTP 400): ${extractYouTubeErrorSummary(msg)}")
                                }
                                else -> {
                                    DebugLogger.log("YouTubeUpload", "Init retryable error for video #${video.id}: $msg")
                                    UploadResult.RetryableError(msg)
                                }
                            }
                        }
                        sessionUrl = initResult.getOrThrow()
                        offset = 0L
                        videoDao.updateUploadProgress(video.id, sessionUrl, 0L, totalSize)
                    }

                    onProgress(offset, totalSize)

                    val buffer = ByteArray(chunkSizeBytes)
                    while (offset < totalSize) {
                        currentCoroutineContext().ensureActive()

                        // Guarantee file cursor matches YouTube's exact expected byte offset before reading
                        val seekOk = seekToExactOffset(fis, offset)
                        if (!seekOk) {
                            DebugLogger.log("YouTubeUpload", "Seek failed at offset=$offset; resetting upload session")
                            videoDao.updateUploadProgress(video.id, null, 0L, totalSize)
                            return@withContext UploadResult.RetryableError("File stream could not resume from offset. Restarting upload cleanly…")
                        }

                        val toRead = minOf(chunkSizeBytes.toLong(), totalSize - offset).toInt()
                        val bytesRead = readFully(fis, buffer, toRead)
                        if (bytesRead <= 0) {
                            DebugLogger.log("YouTubeUpload", "Unexpected EOF at offset=$offset/$totalSize; resetting session")
                            videoDao.updateUploadProgress(video.id, null, 0L, totalSize)
                            return@withContext UploadResult.RetryableError("Video file stream ended early. Retrying from start…")
                        }

                        val endByte = offset + bytesRead - 1
                        val body = buffer.toRequestBody(mimeType.toMediaType(), 0, bytesRead)

                        val request = Request.Builder()
                            .url(sessionUrl)
                            .put(body)
                            .header("Authorization", "Bearer $accessToken")
                            .header("Content-Range", "bytes $offset-$endByte/$totalSize")
                            .build()

                        val response = client.newCall(request).execute()
                        val code = response.code
                        val rangeHeader = response.header("Range")
                        val responseBody = response.body?.string().orEmpty()
                        response.close()

                        when (code) {
                            308 -> {
                                val serverOffset = parseRangeNextOffset(rangeHeader)
                                offset = if (serverOffset != null && serverOffset in 0L..totalSize) {
                                    serverOffset
                                } else {
                                    offset + bytesRead
                                }
                                videoDao.updateUploadProgress(video.id, sessionUrl, offset, totalSize)
                                val pct = ((offset * 100) / totalSize.coerceAtLeast(1L)).toInt()
                                DebugLogger.log("YouTubeUpload", "Chunk 308: $offset/$totalSize ($pct%)")
                                onProgress(offset, totalSize)
                            }
                            200, 201 -> {
                                videoDao.updateUploadProgress(video.id, sessionUrl, totalSize, totalSize)
                                onProgress(totalSize, totalSize)
                                val ytId = runCatching {
                                    gson.fromJson(responseBody, JsonObject::class.java)
                                        ?.get("id")?.asString
                                }.getOrNull()
                                DebugLogger.log("YouTubeUpload", "Upload complete HTTP $code -> videoId=$ytId")
                                return@withContext if (!ytId.isNullOrBlank()) {
                                    UploadResult.Success(ytId)
                                } else {
                                    UploadResult.FatalError("Uploaded, but missing video ID in response.")
                                }
                            }
                            403 -> {
                                return@withContext if (responseBody.contains("quotaExceeded", ignoreCase = true)) {
                                    DebugLogger.log("YouTubeUpload", "Chunk HTTP 403 quotaExceeded")
                                    UploadResult.QuotaExceeded("YouTube daily API quota exceeded.")
                                } else {
                                    DebugLogger.log("YouTubeUpload", "Chunk HTTP 403 forbidden")
                                    UploadResult.FatalError("Forbidden (403): ${extractYouTubeErrorSummary(responseBody)}")
                                }
                            }
                            401 -> {
                                DebugLogger.log("YouTubeUpload", "Chunk HTTP 401 auth expired")
                                return@withContext UploadResult.AuthExpired("YouTube authorization expired (HTTP 401). Reconnect your channel.")
                            }
                            400, 404, 410 -> {
                                DebugLogger.log("YouTubeUpload", "Session invalid/expired HTTP $code; resetting progress")
                                videoDao.updateUploadProgress(video.id, null, 0L, totalSize)
                                return@withContext UploadResult.RetryableError("Upload session reset ($code). Retrying from start…")
                            }
                            in 500..599, 429 -> {
                                DebugLogger.log("YouTubeUpload", "Transient server error HTTP $code")
                                return@withContext UploadResult.RetryableError("YouTube server busy (HTTP $code). Retrying…")
                            }
                            else -> {
                                DebugLogger.log("YouTubeUpload", "Fatal upload error HTTP $code")
                                return@withContext UploadResult.FatalError("Upload failed ($code): ${extractYouTubeErrorSummary(responseBody)}")
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            val msg = "Network interrupted during upload: ${e.message ?: "connection dropped"}"
            DebugLogger.log("YouTubeUpload", msg)
            return@withContext UploadResult.RetryableError(msg)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = "Upload error: ${e.message ?: "unexpected failure"}"
            DebugLogger.log("YouTubeUpload", msg)
            return@withContext UploadResult.FatalError(msg)
        }

        UploadResult.RetryableError("Upload loop ended unexpectedly.")
    }

    private fun probeResumeOffset(
        sessionUrl: String,
        totalSize: Long,
        accessToken: String
    ): ResumeProbeResult {
        return try {
            val request = Request.Builder()
                .url(sessionUrl)
                .put(ByteArray(0).toRequestBody(null, 0, 0))
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Range", "bytes */$totalSize")
                .build()

            client.newCall(request).execute().use { response ->
                val code = response.code
                val rangeHeader = response.header("Range")
                val body = response.body?.string().orEmpty()
                when (code) {
                    308 -> ResumeProbeResult.ResumeAt(parseRangeNextOffset(rangeHeader) ?: 0L)
                    200, 201 -> {
                        val ytId = runCatching {
                            gson.fromJson(body, JsonObject::class.java)?.get("id")?.asString
                        }.getOrNull()
                        if (!ytId.isNullOrBlank()) {
                            ResumeProbeResult.AlreadyCompleted(ytId)
                        } else {
                            ResumeProbeResult.SessionExpired
                        }
                    }
                    401 -> ResumeProbeResult.AuthExpired
                    400, 404, 410 -> ResumeProbeResult.SessionExpired
                    else -> ResumeProbeResult.Retryable("Could not verify upload resume status (HTTP $code).")
                }
            }
        } catch (e: IOException) {
            ResumeProbeResult.Retryable("Network error checking resume position: ${e.message ?: "offline"}")
        }
    }

    private fun seekToExactOffset(fis: FileInputStream, targetOffset: Long): Boolean {
        return try {
            val channel = fis.channel
            if (channel.position() != targetOffset) {
                channel.position(targetOffset)
            }
            channel.position() == targetOffset
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveVideoMimeType(uri: Uri): String {
        val detected = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return if (!detected.isNullOrBlank() && detected.startsWith("video/")) {
            detected
        } else {
            "video/mp4"
        }
    }

    private fun resolveExactFileSize(uri: Uri, statSize: Long, fis: FileInputStream): Long {
        val channelSize = runCatching { fis.channel.size() }.getOrDefault(-1L)
        if (channelSize > 0L) return channelSize
        if (statSize > 0L) return statSize
        return queryFileSize(uri)
    }

    suspend fun uploadThumbnail(
        youtubeVideoId: String,
        thumbnailUriString: String,
        accessToken: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(thumbnailUriString)
            val rawMime = context.contentResolver.getType(uri)
            val mimeType = if (rawMime == "image/png" || rawMime == "image/jpeg") rawMime else "image/jpeg"

            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Cannot read thumbnail file")

            val (payloadBytes, finalMime) = if (rawBytes.size <= maxThumbnailBytes) {
                rawBytes to mimeType
            } else {
                compressThumbnailToJpeg(rawBytes) to "image/jpeg"
            }

            val encodedId = URLEncoder.encode(youtubeVideoId, "UTF-8")
            val url = "https://www.googleapis.com/upload/youtube/v3/thumbnails/set?videoId=$encodedId&uploadType=media"
            val request = Request.Builder()
                .url(url)
                .post(payloadBytes.toRequestBody(finalMime.toMediaType()))
                .header("Authorization", "Bearer $accessToken")
                .build()

            client.newCall(request).execute().use { response ->
                val code = response.code
                val body = if (!response.isSuccessful) response.body?.string().orEmpty().take(200) else ""
                DebugLogger.log(
                    "YouTubeThumb",
                    "POST thumbnails/set?videoId=$youtubeVideoId (${payloadBytes.size}B) -> HTTP $code"
                )
                if (!response.isSuccessful) {
                    throw IllegalStateException("Thumbnail upload failed ($code): $body")
                }
            }
        }
    }

    private fun compressThumbnailToJpeg(rawBytes: ByteArray): ByteArray {
        val original = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: throw IllegalStateException("Invalid thumbnail image")
        val maxDim = 1280
        val scaled = if (original.width > maxDim || original.height > maxDim) {
            val ratio = minOf(maxDim.toFloat() / original.width, maxDim.toFloat() / original.height)
            Bitmap.createScaledBitmap(
                original,
                (original.width * ratio).toInt().coerceAtLeast(1),
                (original.height * ratio).toInt().coerceAtLeast(1),
                true
            ).also { if (it !== original) original.recycle() }
        } else {
            original
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        scaled.recycle()
        return out.toByteArray()
    }

    private fun initiateSession(
        video: QueuedVideoEntity,
        accessToken: String,
        mimeType: String,
        totalSize: Long
    ): Result<String> = runCatching {
        val normalized = buildShortsSnippetMetadata(
            rawTitle = video.title ?: video.displayName,
            rawDescription = video.description.orEmpty(),
            rawHashtags = video.hashtags.orEmpty()
        )

        val statusObj = JsonObject().apply {
            addProperty("privacyStatus", "private")
            addProperty("selfDeclaredMadeForKids", false)
            video.scheduledPublishAt?.let { millis ->
                addProperty("publishAt", Instant.ofEpochMilli(millis).toString())
            }
        }

        val tagsJsonArray = JsonArray().apply {
            normalized.tags.forEach { add(it) }
        }

        val snippetObj = JsonObject().apply {
            addProperty("title", normalized.title)
            addProperty("description", normalized.description)
            add("tags", tagsJsonArray)
            addProperty("categoryId", "22")
        }

        val payload = JsonObject().apply {
            add("snippet", snippetObj)
            add("status", statusObj)
        }

        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
            .post(gson.toJson(payload).toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mimeType)
            .header("X-Upload-Content-Length", totalSize.toString())
            .build()

        client.newCall(request).execute().use { response ->
            val location = response.header("Location")
            val code = response.code
            val err = if (!response.isSuccessful) response.body?.string().orEmpty() else ""

            DebugLogger.log(
                "YouTubeUpload",
                "Init resumable Shorts session (${totalSize}B, $mimeType, ${video.width}x${video.height}, ${video.durationMs / 1000}s) -> HTTP $code"
            )

            if (code in 200..299 && !location.isNullOrBlank()) {
                location
            } else {
                throw IllegalStateException("Init failed ($code): $err")
            }
        }
    }

    internal data class ShortsSnippetMetadata(
        val title: String,
        val description: String,
        val tags: List<String>
    )

    companion object {
        /**
         * Parses a YouTube HTTP 308 `Range` response header (e.g. `bytes=0-8388607`)
         * and returns the exact next byte offset (`8388608`). Returns `null` if absent or malformed.
         */
        internal fun parseRangeNextOffset(rangeHeader: String?): Long? {
            if (rangeHeader.isNullOrBlank()) return null
            val match = Regex("bytes=\\d+-(\\d+)", RegexOption.IGNORE_CASE).find(rangeHeader.trim())
                ?: return null
            val lastReceived = match.groupValues[1].toLongOrNull() ?: return null
            return if (lastReceived >= 0L) lastReceived + 1L else null
        }

        internal fun buildShortsSnippetMetadata(
            rawTitle: String,
            rawDescription: String,
            rawHashtags: String
        ): ShortsSnippetMetadata {
            val baseTitle = rawTitle.trim().ifBlank { "New Short" }
            val hasShortsInTitle = baseTitle.contains("#short", ignoreCase = true)
            val finalTitle = if (hasShortsInTitle) {
                baseTitle.take(100)
            } else {
                val maxBase = 100 - " #Shorts".length
                "${baseTitle.take(maxBase).trimEnd()} #Shorts"
            }

            val cleanTagsText = rawHashtags.trim()
            val tagsWithShorts = if (cleanTagsText.contains("#short", ignoreCase = true)) {
                cleanTagsText
            } else if (cleanTagsText.isBlank()) {
                "#Shorts"
            } else {
                "#Shorts $cleanTagsText"
            }

            val finalDescription = buildString {
                val desc = rawDescription.trim()
                if (desc.isNotEmpty()) {
                    append(desc)
                    append("\n\n")
                }
                append(tagsWithShorts)
            }

            val parsedTags = buildList {
                add("shorts")
                add("youtubeshorts")
                tagsWithShorts
                    .split(Regex("[\\s,]+"))
                    .map { it.trim().removePrefix("#").trim() }
                    .filter { it.isNotBlank() }
                    .forEach { tag ->
                        if (none { it.equals(tag, ignoreCase = true) }) {
                            add(tag)
                        }
                    }
            }

            return ShortsSnippetMetadata(
                title = finalTitle,
                description = finalDescription,
                tags = parsedTags
            )
        }
    }

    private fun extractYouTubeErrorSummary(raw: String): String {
        val jsonStart = raw.indexOf('{')
        if (jsonStart >= 0) {
            val parsedMsg = runCatching {
                gson.fromJson(raw.substring(jsonStart), JsonObject::class.java)
                    ?.getAsJsonObject("error")
                    ?.get("message")?.asString
            }.getOrNull()
            if (!parsedMsg.isNullOrBlank()) return parsedMsg
        }
        return raw.take(180)
    }

    private fun queryFileSize(uri: Uri): Long {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) {
                        val size = cursor.getLong(idx)
                        if (size > 0L) return size
                    }
                }
            }
        return context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    }

    private fun readFully(fis: FileInputStream, buffer: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val read = fis.read(buffer, total, length - total)
            if (read == -1) break
            total += read
        }
        return total
    }
}
