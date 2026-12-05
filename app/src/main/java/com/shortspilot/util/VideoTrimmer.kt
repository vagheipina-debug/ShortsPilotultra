package com.shortspilot.util

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class TrimResult(
    val outputUri: Uri,
    val durationMs: Long,
    val fileSizeBytes: Long
)

/**
 * Lossless MP4 trimmer using Android's MediaExtractor + MediaMuxer.
 * Preserves BOTH video and audio tracks plus orientation metadata in ~1 second without re-encoding lag.
 */
object VideoTrimmer {

    const val MIN_TRIM_DURATION_MS = 1_000L
    const val RECOMMENDED_SHORTS_MAX_MS = 60_000L
    const val YOUTUBE_SHORTS_MAX_MS = 180_000L

    internal fun clampTrimRangeMs(
        startMs: Long,
        endMs: Long,
        totalDurationMs: Long,
        maxWindowMs: Long = YOUTUBE_SHORTS_MAX_MS
    ): Pair<Long, Long> {
        val safeTotal = totalDurationMs.coerceAtLeast(MIN_TRIM_DURATION_MS)
        val clampedStart = startMs.coerceIn(0L, (safeTotal - MIN_TRIM_DURATION_MS).coerceAtLeast(0L))
        val maxEnd = minOf(safeTotal, clampedStart + maxWindowMs)
        val minEnd = minOf(safeTotal, clampedStart + MIN_TRIM_DURATION_MS)
        val clampedEnd = endMs.coerceIn(minEnd, maxEnd.coerceAtLeast(minEnd))
        return clampedStart to clampedEnd
    }

    suspend fun trimVideoLossless(
        context: Context,
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        videoId: Long
    ): Result<TrimResult> = withContext(Dispatchers.IO) {
        runCatching {
            val outDir = File(context.filesDir, "trimmed_shorts").apply { mkdirs() }
            val outFile = File(outDir, "short_${videoId}_${System.currentTimeMillis()}.mp4")

            val rotation = readOrientationDegrees(context, sourceUri)
            val startUs = startMs.coerceAtLeast(0L) * 1_000L
            val endUs = endMs.coerceAtLeast(startMs + MIN_TRIM_DURATION_MS) * 1_000L

            val probeExtractor = MediaExtractor()
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null
            var maxBufferSize = 1024 * 1024

            try {
                probeExtractor.setDataSource(context, sourceUri, null)
                for (i in 0 until probeExtractor.trackCount) {
                    val fmt = probeExtractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (videoTrackIndex == -1 && mime.startsWith("video/")) {
                        videoTrackIndex = i
                        videoFormat = fmt
                        if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufferSize = maxOf(maxBufferSize, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    } else if (audioTrackIndex == -1 && mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                        if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufferSize = maxOf(maxBufferSize, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                }
            } finally {
                probeExtractor.release()
            }

            if (videoTrackIndex == -1 || videoFormat == null) {
                throw IllegalStateException("No compatible video track found in this file.")
            }

            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerStarted = false
            try {
                if (rotation in listOf(0, 90, 180, 270)) {
                    muxer.setOrientationHint(rotation)
                }
                val muxerVideoTrack = muxer.addTrack(videoFormat)
                val muxerAudioTrack = audioFormat?.let { muxer.addTrack(it) } ?: -1

                muxer.start()
                muxerStarted = true

                val buffer = ByteBuffer.allocate(maxBufferSize.coerceAtLeast(1024 * 1024))
                val bufferInfo = MediaCodec.BufferInfo()

                // 1. Copy video track from keyframe at/before startUs so playback never starts frozen or lagging
                val videoExtractor = MediaExtractor()
                var baseTimeUs = startUs
                var maxWrittenPtsUs = 0L
                try {
                    videoExtractor.setDataSource(context, sourceUri, null)
                    videoExtractor.selectTrack(videoTrackIndex)
                    videoExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                    val firstSampleTime = videoExtractor.sampleTime
                    if (firstSampleTime >= 0L) {
                        baseTimeUs = firstSampleTime
                    }

                    var lastVideoPts = -1L
                    var wroteVideoFrames = 0
                    while (true) {
                        val sampleSize = videoExtractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        val sampleTime = videoExtractor.sampleTime
                        if (sampleTime < 0L) break
                        if (sampleTime > endUs && wroteVideoFrames > 0) break

                        val rawPts = (sampleTime - baseTimeUs).coerceAtLeast(0L)
                        val pts = if (rawPts <= lastVideoPts) lastVideoPts + 1L else rawPts
                        lastVideoPts = pts
                        if (pts > maxWrittenPtsUs) maxWrittenPtsUs = pts

                        val flags = mapExtractorFlags(videoExtractor.sampleFlags)
                        bufferInfo.set(0, sampleSize, pts, flags)
                        muxer.writeSampleData(muxerVideoTrack, buffer, bufferInfo)
                        wroteVideoFrames++
                        videoExtractor.advance()
                    }
                    if (wroteVideoFrames == 0) {
                        throw IllegalStateException("Selected trim range produced no video frames.")
                    }
                } finally {
                    videoExtractor.release()
                }

                // 2. Copy audio track synchronized to the exact same baseTimeUs so sound + video stay locked in sync
                if (audioTrackIndex != -1 && muxerAudioTrack != -1) {
                    val audioExtractor = MediaExtractor()
                    try {
                        audioExtractor.setDataSource(context, sourceUri, null)
                        audioExtractor.selectTrack(audioTrackIndex)
                        audioExtractor.seekTo(baseTimeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                        var lastAudioPts = -1L
                        while (true) {
                            val sampleSize = audioExtractor.readSampleData(buffer, 0)
                            if (sampleSize < 0) break
                            val sampleTime = audioExtractor.sampleTime
                            if (sampleTime < 0L) break
                            if (sampleTime > endUs) break
                            if (sampleTime < baseTimeUs) {
                                audioExtractor.advance()
                                continue
                            }

                            val rawPts = (sampleTime - baseTimeUs).coerceAtLeast(0L)
                            val pts = if (rawPts <= lastAudioPts) lastAudioPts + 1L else rawPts
                            lastAudioPts = pts
                            if (pts > maxWrittenPtsUs) maxWrittenPtsUs = pts

                            val flags = mapExtractorFlags(audioExtractor.sampleFlags)
                            bufferInfo.set(0, sampleSize, pts, flags)
                            muxer.writeSampleData(muxerAudioTrack, buffer, bufferInfo)
                            audioExtractor.advance()
                        }
                    } finally {
                        audioExtractor.release()
                    }
                }

                muxer.stop()
                muxerStarted = false

                val finalDurationMs = (maxWrittenPtsUs / 1_000L).coerceAtLeast(endMs - startMs)
                DebugLogger.log(
                    "VideoTrimmer",
                    "Trimmed video #$videoId to ${VideoUriHelper.formatDuration(finalDurationMs)} (${outFile.length()}B, audio=${audioTrackIndex != -1}, rot=$rotation)"
                )
                TrimResult(
                    outputUri = Uri.fromFile(outFile),
                    durationMs = finalDurationMs,
                    fileSizeBytes = outFile.length()
                )
            } catch (e: Exception) {
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { outFile.delete() }
                throw e
            } finally {
                runCatching { muxer.release() }
            }
        }
    }

    fun deleteIfOwnedTrimmedFile(context: Context, uriString: String?) {
        if (uriString.isNullOrBlank()) return
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        if (uri.scheme != "file" || uri.path.isNullOrBlank()) return
        val file = File(uri.path!!)
        val trimmedDir = File(context.filesDir, "trimmed_shorts")
        if (file.parentFile?.canonicalPath == trimmedDir.canonicalPath) {
            runCatching { file.delete() }
        }
    }

    private fun readOrientationDegrees(context: Context, uri: Uri): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun mapExtractorFlags(extractorFlags: Int): Int {
        var codecFlags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return codecFlags
    }
}
