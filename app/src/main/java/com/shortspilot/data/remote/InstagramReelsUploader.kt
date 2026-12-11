package com.shortspilot.data.remote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.InstagramAuthHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.FileInputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

sealed class InstagramUploadResult {
    data class Success(val instagramMediaId: String) : InstagramUploadResult()
    data class AuthExpired(val message: String) : InstagramUploadResult()
    data class RetryableError(val message: String) : InstagramUploadResult()
    data class FatalError(val message: String) : InstagramUploadResult()
}

/**
 * Official Meta Instagram Graph API v22.0 Resumable Reels Uploader.
 * 1) Creates a resumable REELS container on graph.instagram.com
 * 2) Streams raw local video bytes directly to Meta's rupload.facebook.com endpoint
 * 3) Polls container processing status until FINISHED
 * 4) Publishes the Reel via /{igUserId}/media_publish
 */
class InstagramReelsUploader(
    private val context: Context
) {
    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(240, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun uploadReel(
        video: QueuedVideoEntity,
        igUserId: String,
        accessToken: String,
        onStageChange: suspend (status: String) -> Unit = {},
        onBytesUploaded: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        onProgress: suspend (percent: Int, stageLabel: String) -> Unit = { _, _ -> }
    ): InstagramUploadResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(video.uri)
        val totalSize = resolveFileSize(uri)
        if (totalSize <= 0L) {
            return@withContext InstagramUploadResult.FatalError("Cannot read video file size for Instagram upload.")
        }

        val caption = buildReelsCaption(
            rawTitle = video.title ?: video.displayName,
            rawDescription = video.description.orEmpty(),
            rawHashtags = video.hashtags.orEmpty()
        )

        val graphBaseUrl = InstagramAuthHelper.getGraphBaseUrl(context)

        onStageChange(com.shortspilot.domain.model.VideoStatus.UPLOADING)
        onProgress(5, "Creating Instagram Reel container…")
        val initBodyBuilder = FormBody.Builder()
            .add("media_type", "REELS")
            .add("upload_type", "resumable")
            .add("caption", caption)
            .add("share_to_feed", "true")
        if (video.reelCoverOffsetMs > 0L) {
            initBodyBuilder.add("thumb_offset", video.reelCoverOffsetMs.toString())
        }
        val initBody = initBodyBuilder.build()

        val initReq = Request.Builder()
            .url("$graphBaseUrl/$igUserId/media")
            .header("Authorization", "Bearer $accessToken")
            .post(initBody)
            .build()

        val (containerId, uploadUri) = try {
            client.newCall(initReq).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                DebugLogger.log("InstagramUpload", "POST /$igUserId/media (resumable REELS) -> HTTP ${response.code}")
                if (response.code == 401) {
                    return@withContext InstagramUploadResult.AuthExpired("Instagram session expired (HTTP 401). Reconnect your Instagram account.")
                }
                if (!response.isSuccessful) {
                    val summary = extractMetaError(bodyStr)
                    return@withContext if (response.code in 500..599 || response.code == 429) {
                        InstagramUploadResult.RetryableError("Instagram busy (HTTP ${response.code}): $summary")
                    } else {
                        InstagramUploadResult.FatalError("Instagram rejected Reel setup (HTTP ${response.code}): $summary")
                    }
                }
                val json = gson.fromJson(bodyStr, JsonObject::class.java)
                val id = json?.get("id")?.asString.orEmpty()
                val rupload = json?.get("uri")?.asString.orEmpty()
                if (id.isBlank() || rupload.isBlank()) {
                    return@withContext InstagramUploadResult.FatalError("Instagram did not return a resumable upload URI.")
                }
                id to rupload
            }
        } catch (e: IOException) {
            return@withContext InstagramUploadResult.RetryableError("Network error starting Instagram upload: ${e.message}")
        }

        // Strict SSRF safeguard: only send bytes + token to Meta's official upload hosts
        if (!isAllowedMetaUploadUrl(uploadUri)) {
            DebugLogger.log("InstagramUpload", "Blocked unexpected Instagram upload host")
            return@withContext InstagramUploadResult.FatalError("Unexpected upload URL returned by Instagram.")
        }

        // Step 2: Stream local video bytes directly from ContentResolver (low memory footprint)
        onProgress(15, "Uploading Reel to Instagram…")
        val streamBody = object : RequestBody() {
            override fun contentType(): MediaType = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = totalSize
            override fun writeTo(sink: BufferedSink) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("Unable to open local video file")
                pfd.use { descriptor ->
                    FileInputStream(descriptor.fileDescriptor).use { fis ->
                        val buffer = ByteArray(64 * 1024)
                        var uploaded = 0L
                        var lastReported = 0L
                        var read: Int
                        while (fis.read(buffer).also { read = it } != -1) {
                            sink.write(buffer, 0, read)
                            uploaded += read
                            if (uploaded - lastReported >= 512 * 1024L || uploaded >= totalSize) {
                                lastReported = uploaded
                                onBytesUploaded(uploaded, totalSize)
                            }
                        }
                    }
                }
            }
        }

        val uploadReq = Request.Builder()
            .url(uploadUri)
            .header("Authorization", "OAuth $accessToken")
            .header("offset", "0")
            .header("file_size", totalSize.toString())
            .post(streamBody)
            .build()

        try {
            currentCoroutineContext().ensureActive()
            client.newCall(uploadReq).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                DebugLogger.log("InstagramUpload", "POST rupload container=$containerId (${totalSize}B) -> HTTP ${response.code}")
                if (response.code == 401) {
                    return@withContext InstagramUploadResult.AuthExpired("Instagram authorization expired during upload. Reconnect your account.")
                }
                if (!response.isSuccessful) {
                    val summary = extractMetaError(bodyStr)
                    return@withContext if (response.code in 500..599 || response.code == 429) {
                        InstagramUploadResult.RetryableError("Instagram upload interrupted (HTTP ${response.code}): $summary")
                    } else {
                        InstagramUploadResult.FatalError("Instagram binary upload failed (HTTP ${response.code}): $summary")
                    }
                }
            }
        } catch (e: IOException) {
            return@withContext InstagramUploadResult.RetryableError("Network error uploading Reel bytes: ${e.message}")
        }

        // Step 3: Poll container status until Instagram finishes transcoding the Reel
        onStageChange(com.shortspilot.domain.model.VideoStatus.PROCESSING)
        onProgress(75, "Instagram processing Reel…")
        var readyToPublish = false
        for (attempt in 1..30) {
            currentCoroutineContext().ensureActive()
            val statusReq = Request.Builder()
                .url("$graphBaseUrl/$containerId?fields=status_code,status")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val statusCode = try {
                client.newCall(statusReq).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (response.code == 401) {
                        return@withContext InstagramUploadResult.AuthExpired("Instagram token expired while checking Reel status.")
                    }
                    if (!response.isSuccessful) {
                        return@withContext InstagramUploadResult.RetryableError(
                            "Could not check Instagram processing status (HTTP ${response.code}): ${extractMetaError(bodyStr)}"
                        )
                    }
                    val json = gson.fromJson(bodyStr, JsonObject::class.java)
                    val code = json?.get("status_code")?.asString.orEmpty()
                    val detail = json?.get("status")?.asString.orEmpty()
                    if (code.equals("ERROR", ignoreCase = true) || code.equals("EXPIRED", ignoreCase = true)) {
                        return@withContext InstagramUploadResult.FatalError(
                            "Instagram could not process this video ($code): ${detail.ifBlank { "check MP4 H.264/AAC codec and vertical format." }}"
                        )
                    }
                    code
                }
            } catch (e: IOException) {
                return@withContext InstagramUploadResult.RetryableError("Network error polling Instagram status: ${e.message}")
            }

            if (statusCode.equals("FINISHED", ignoreCase = true) || statusCode.equals("PUBLISHED", ignoreCase = true)) {
                readyToPublish = true
                break
            }
            onProgress((75 + attempt).coerceAtMost(92), "Instagram processing Reel…")
            delay(3_000L)
        }

        if (!readyToPublish) {
            return@withContext InstagramUploadResult.RetryableError("Instagram is still processing this Reel. Retry shortly.")
        }

        // Step 4: Publish the Reel to the Instagram feed/Reels tab
        onStageChange(com.shortspilot.domain.model.VideoStatus.PUBLISHING)
        onProgress(95, "Publishing Instagram Reel…")
        val publishReq = Request.Builder()
            .url("$graphBaseUrl/$igUserId/media_publish")
            .header("Authorization", "Bearer $accessToken")
            .post(FormBody.Builder().add("creation_id", containerId).build())
            .build()

        return@withContext try {
            client.newCall(publishReq).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                DebugLogger.log("InstagramUpload", "POST /$igUserId/media_publish -> HTTP ${response.code}")
                if (response.code == 401) {
                    InstagramUploadResult.AuthExpired("Instagram session expired before publish.")
                } else if (!response.isSuccessful) {
                    val summary = extractMetaError(bodyStr)
                    if (response.code in 500..599 || response.code == 429) {
                        InstagramUploadResult.RetryableError("Instagram publish delayed (HTTP ${response.code}): $summary")
                    } else {
                        InstagramUploadResult.FatalError("Instagram publish failed (HTTP ${response.code}): $summary")
                    }
                } else {
                    val mediaId = runCatching {
                        gson.fromJson(bodyStr, JsonObject::class.java)?.get("id")?.asString
                    }.getOrNull()
                    if (!mediaId.isNullOrBlank()) {
                        onProgress(100, "Instagram Reel published")
                        InstagramUploadResult.Success(mediaId)
                    } else {
                        InstagramUploadResult.FatalError("Published, but Instagram returned no media ID.")
                    }
                }
            }
        } catch (e: IOException) {
            InstagramUploadResult.RetryableError("Network error publishing Instagram Reel: ${e.message}")
        }
    }

    private fun resolveFileSize(uri: Uri): Long {
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                if (pfd.statSize > 0L) return pfd.statSize
            }
        }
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

    private fun extractMetaError(raw: String): String {
        val parsed = runCatching {
            val errObj = gson.fromJson(raw, JsonObject::class.java)?.getAsJsonObject("error")
            errObj?.get("error_user_msg")?.asString?.takeIf { it.isNotBlank() }
                ?: errObj?.get("message")?.asString
        }.getOrNull()
        return parsed?.takeIf { it.isNotBlank() } ?: raw.take(180)
    }

    companion object {
        private const val MAX_CAPTION_LENGTH = 2_200

        internal fun isAllowedMetaUploadUrl(url: String): Boolean {
            val parsed = runCatching { URI(url) }.getOrNull() ?: return false
            if (!parsed.scheme.equals("https", ignoreCase = true)) return false
            val host = parsed.host?.lowercase() ?: return false
            return host == "rupload.facebook.com" ||
                host == "graph.instagram.com" ||
                host == "graph.facebook.com"
        }

        internal fun buildReelsCaption(
            rawTitle: String,
            rawDescription: String,
            rawHashtags: String
        ): String {
            val title = rawTitle.trim()
            val desc = rawDescription.trim()
            val tags = rawHashtags.trim()
            val finalTags = when {
                tags.contains("#reel", ignoreCase = true) -> tags
                tags.isBlank() -> "#Reels"
                else -> "$tags #Reels"
            }

            return buildString {
                if (title.isNotEmpty()) append(title)
                if (desc.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(desc)
                }
                if (finalTags.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(finalTags)
                }
            }.take(MAX_CAPTION_LENGTH)
        }
    }
}
