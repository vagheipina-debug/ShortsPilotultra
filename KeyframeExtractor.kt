package com.shortspilot.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

object KeyframeExtractor {

    suspend fun extractBase64Frames(
        context: Context,
        videoUri: Uri,
        durationMs: Long,
        frameCount: Int = 3,
        maxDimensionPx: Int = 512,
        jpegQuality: Int = 70
    ): List<String> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val encodedFrames = mutableListOf<String>()

        try {
            retriever.setDataSource(context, videoUri)
            val safeDuration = durationMs.coerceAtLeast(1_000L)
            val stepMs = safeDuration / (frameCount + 1)

            for (i in 1..frameCount) {
                val timeUs = (stepMs * i) * 1_000L
                val rawBitmap = retriever.getFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                ) ?: continue

                val scaled = scaleDown(rawBitmap, maxDimensionPx)
                if (scaled !== rawBitmap) rawBitmap.recycle()

                val stream = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, stream)
                scaled.recycle()

                encodedFrames.add(Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP))
            }
        } finally {
            runCatching { retriever.release() }
        }
        encodedFrames
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap

        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
