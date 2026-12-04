package com.shortspilot.data.remote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.shortspilot.data.local.dao.QueuedVideoDao
import com.shortspilot.data.local.entity.QueuedVideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.FileInputStream
import java.time.Instant
import java.util.concurrent.TimeUnit

sealed class UploadResult {
    data class Success(val youtubeVideoId: String) : UploadResult()
    data class RetryableError(val message: String) : UploadResult()
    data class QuotaExceeded(val message: String) : UploadResult()
    data class FatalError(val message: String) : UploadResult()
}

class YouTubeResumableUploader(
    private val context: Context,
    private val videoDao: QueuedVideoDao
) {
    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val chunkSizeBytes = 2 * 1024 * 1024

    suspend fun upload(
        video: QueuedVideoEntity,
        accessToken: String,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): UploadResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(video.uri)
        val totalSize = queryFileSize(uri)
        if (totalSize <= 0L) {
            return@withContext UploadResult.FatalError("Cannot read video file size.")
        }
        val mimeType = context.contentResolver.getType(uri) ?: "video/mp4"

        var sessionUrl = video.uploadSessionUrl
        var offset = video.uploadedBytes

        if (sessionUrl.isNullOrBlank()) {
            val initResult = initiateSession(video, accessToken, mimeType, totalSize)
            if (initResult.isFailure) {
                val msg = initResult.exceptionOrNull()?.message ?: "Session init failed"
                return@withContext if (msg.contains("quotaExceeded", ignoreCase = true)) {
                    UploadResult.QuotaExceeded("YouTube daily API quota exceeded.")
                } else {
                    UploadResult.RetryableError(msg)
                }
            }
            sessionUrl = initResult.getOrThrow()
            offset = 0L
            videoDao.updateUploadProgress(video.id, sessionUrl, 0L)
        }

        onProgress(offset, totalSize)

        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return@withContext UploadResult.FatalError("Unable to open video file.")

        pfd.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { fis ->
                if (offset > 0L) {
                    fis.channel.position(offset)
                }

                val buffer = ByteArray(chunkSizeBytes)
                while (offset < totalSize) {
                    val toRead = minOf(chunkSizeBytes.toLong(), totalSize - offset).toInt()
                    val bytesRead = readFully(fis, buffer, toRead)
                    if (bytesRead <= 0) break

                    val endByte = offset + bytesRead - 1
                    val body = buffer.toRequestBody(mimeType.toMediaType(), 0, bytesRead)

                    val request = Request.Builder()
                        .url(sessionUrl)
                        .put(body)
                        .header("Content-Range", "bytes $offset-$endByte/$totalSize")
                        .build()

                    val response = client.newCall(request).execute()
                    val code = response.code
                    val responseBody = response.body?.string().orEmpty()
                    response.close()

                    when (code) {
                        308 -> {
                            offset += bytesRead
                            videoDao.updateUploadProgress(video.id, sessionUrl, offset)
                            onProgress(offset, totalSize)
                        }
                        200, 201 -> {
                            val ytId = runCatching {
                                gson.fromJson(responseBody, JsonObject::class.java)
                                    ?.get("id")?.asString
                            }.getOrNull()
                            return@withContext if (!ytId.isNullOrBlank()) {
                                UploadResult.Success(ytId)
                            } else {
                                UploadResult.FatalError("Uploaded, but missing video ID in response.")
                            }
                        }
                        403 -> {
                            return@withContext if (responseBody.contains("quotaExceeded", ignoreCase = true)) {
                                UploadResult.QuotaExceeded("YouTube daily API quota exceeded.")
                            } else {
                                UploadResult.FatalError("Forbidden (403): $responseBody")
                            }
                        }
                        401 -> return@withContext UploadResult.FatalError("Auth expired (401): $responseBody")
                        404, 410 -> {
                            videoDao.updateUploadProgress(video.id, null, 0L)
                            return@withContext UploadResult.RetryableError("Upload session expired ($code).")
                        }
                        in 500..599, 429 -> return@withContext UploadResult.RetryableError("Server error ($code)")
                        else -> return@withContext UploadResult.FatalError("Upload failed ($code): $responseBody")
                    }
                }
            }
        }

        UploadResult.RetryableError("Upload loop ended unexpectedly.")
    }

    private fun initiateSession(
        video: QueuedVideoEntity,
        accessToken: String,
        mimeType: String,
        totalSize: Long
    ): Result<String> {
        val fullDescription = buildString {
            append(video.description.orEmpty().trim())
            val tags = video.hashtags.orEmpty().trim()
            if (tags.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(tags)
            }
        }

        val statusObj = JsonObject().apply {
            addProperty("privacyStatus", "private")
            addProperty("selfDeclaredMadeForKids", false)
            video.scheduledPublishAt?.let { millis ->
                addProperty("publishAt", Instant.ofEpochMilli(millis).toString())
            }
        }

        val snippetObj = JsonObject().apply {
            addProperty("title", video.title ?: video.displayName.take(90))
            addProperty("description", fullDescription)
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

        val response = client.newCall(request).execute()
        val location = response.header("Location")
        val code = response.code
        val err = if (!response.isSuccessful) response.body?.string().orEmpty() else ""
        response.close()

        return if (code in 200..299 && !location.isNullOrBlank()) {
            Result.success(location)
        } else {
            Result.failure(IllegalStateException("Init failed ($code): $err"))
        }
    }

    private fun queryFileSize(uri: Uri): Long {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) return cursor.getLong(idx)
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
