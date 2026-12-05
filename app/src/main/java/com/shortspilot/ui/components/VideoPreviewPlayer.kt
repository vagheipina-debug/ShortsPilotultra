package com.shortspilot.ui.components

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.util.VideoUriHelper
import kotlinx.coroutines.delay

/**
 * Hardware-accelerated Media3 ExoPlayer video + sound preview with an inline lossless Shorts trimmer.
 * Uses TextureView inside Compose so scrolling remains smooth without SurfaceView punch-through lag.
 */
@Composable
fun VideoPreviewAndTrimCard(
    videoUri: String,
    durationMs: Long,
    width: Int,
    height: Int,
    isTrimming: Boolean,
    onApplyTrim: (startMs: Long, endMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isPlaying by remember(videoUri) { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var currentPosMs by remember(videoUri) { mutableLongStateOf(0L) }
    var actualDurationMs by remember(videoUri, durationMs) { mutableLongStateOf(durationMs.coerceAtLeast(1_000L)) }
    var playbackError by remember(videoUri) { mutableStateOf<String?>(null) }

    val needsShortsTrim = actualDurationMs > VideoTrimmer.RECOMMENDED_SHORTS_MAX_MS
    var showTrimPanel by remember(videoUri, needsShortsTrim) { mutableStateOf(needsShortsTrim) }

    val defaultEndMs = remember(videoUri, actualDurationMs) {
        minOf(actualDurationMs, 59_000L).coerceAtLeast(VideoTrimmer.MIN_TRIM_DURATION_MS)
    }
    var trimRange by remember(videoUri, actualDurationMs) {
        mutableStateOf(0f..defaultEndMs.toFloat())
    }

    val exoPlayer = remember(videoUri) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, true)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 1f
                setMediaItem(MediaItem.fromUri(Uri.parse(videoUri)))
                prepare()
                playWhenReady = false
            }
    }

    LaunchedEffect(isMuted, exoPlayer) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val d = exoPlayer.duration
                    if (d > 0L && d != C.TIME_UNSET) {
                        actualDurationMs = d
                    }
                    playbackError = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = "Preview unavailable: ${error.localizedMessage ?: "unsupported codec"}"
                isPlaying = false
            }
        }
        exoPlayer.addListener(listener)

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Light 4Hz polling only while playing to avoid Compose recomposition lag
    LaunchedEffect(isPlaying, exoPlayer) {
        while (isPlaying) {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            delay(250L)
        }
    }

    val safeAspectRatio = remember(width, height) {
        if (width > 0 && height > 0) {
            (width.toFloat() / height.toFloat()).coerceIn(9f / 19.5f, 16f / 9f)
        } else {
            9f / 16f
        }
    }
    val previewBoxHeight = if (width > height && width > 0) 200.dp else 280.dp

    StudioCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StudioSectionHeader(
                title = "Video & Sound Preview",
                subtitle = "${VideoUriHelper.formatDuration(actualDurationMs)} • ${if (width > 0 && height > 0) "${width}×${height}" else "Video"}",
                icon = Icons.Rounded.PlayCircle,
                modifier = Modifier.weight(1f)
            )
            if (actualDurationMs > 3_000L) {
                FilterChip(
                    selected = showTrimPanel,
                    onClick = { showTrimPanel = !showTrimPanel },
                    label = { Text(if (needsShortsTrim) "Trim Short" else "Trim") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.ContentCut,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("toggle_trim_button")
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Video Theater Surface (TextureView avoids SurfaceView scroll lag)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(previewBoxHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .clickable {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                }
                .testTag("video_preview_surface"),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        exoPlayer.setVideoTextureView(tv)
                    }
                },
                update = { tv ->
                    exoPlayer.setVideoTextureView(tv)
                },
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(safeAspectRatio)
            )

            // Center Play overlay when paused
            if (!isPlaying) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play video with sound",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            // Mute/Unmute corner toggle
            IconButton(
                onClick = { isMuted = !isMuted },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(48.dp)
                    .testTag("preview_mute_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isMuted) "Unmute sound" else "Mute sound",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        playbackError?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = StudioAmber
            )
        }

        // Playback Scrub Controls
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("preview_play_pause_button")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Slider(
                value = currentPosMs.toFloat().coerceIn(0f, actualDurationMs.toFloat()),
                onValueChange = { pos ->
                    currentPosMs = pos.toLong()
                    exoPlayer.seekTo(currentPosMs)
                },
                valueRange = 0f..actualDurationMs.toFloat().coerceAtLeast(1_000f),
                modifier = Modifier.weight(1f)
            )

            Text(
                text = "${VideoUriHelper.formatDuration(currentPosMs)} / ${VideoUriHelper.formatDuration(actualDurationMs)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Length warning for long clips
        if (actualDurationMs > VideoTrimmer.RECOMMENDED_SHORTS_MAX_MS) {
            Spacer(Modifier.height(6.dp))
            val overMax = actualDurationMs > VideoTrimmer.YOUTUBE_SHORTS_MAX_MS
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (overMax) StudioRoseContainer else StudioAmberContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (overMax) {
                        "This video is ${VideoUriHelper.formatDuration(actualDurationMs)} (over 3 min). Trim it under 60s below so YouTube classifies it as a Short."
                    } else {
                        "Tip: Clips under 60s enter the YouTube Shorts shelf fastest. Use the trimmer below to cut a crisp Short."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overMax) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // Inline Lossless Shorts Trimmer
        if (showTrimPanel && actualDurationMs > 3_000L) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(12.dp))

            val selStartMs = trimRange.start.toLong()
            val selEndMs = trimRange.endInclusive.toLong()
            val selLengthMs = (selEndMs - selStartMs).coerceAtLeast(0L)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Trim Window (Keeps Sound + Video)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${VideoUriHelper.formatDuration(selStartMs)} – ${VideoUriHelper.formatDuration(selEndMs)} (${VideoUriHelper.formatDuration(selLengthMs)})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = if (selLengthMs <= 60_000L) StudioEmerald else StudioAmber
                )
            }

            Spacer(Modifier.height(6.dp))

            // Quick Shorts duration presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(15_000L to "15s", 30_000L to "30s", 59_000L to "59s").forEach { (lenMs, label) ->
                    if (actualDurationMs > lenMs) {
                        AssistChip(
                            onClick = {
                                val start = selStartMs.coerceAtMost((actualDurationMs - lenMs).coerceAtLeast(0L))
                                val end = (start + lenMs).coerceAtMost(actualDurationMs)
                                trimRange = start.toFloat()..end.toFloat()
                                exoPlayer.seekTo(start)
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }

            RangeSlider(
                value = trimRange,
                onValueChange = { updated ->
                    val start = updated.start.toLong()
                    val end = updated.endInclusive.toLong()
                    if (end - start >= VideoTrimmer.MIN_TRIM_DURATION_MS) {
                        trimRange = updated
                    }
                },
                onValueChangeFinished = {
                    exoPlayer.seekTo(trimRange.start.toLong())
                },
                valueRange = 0f..actualDurationMs.toFloat().coerceAtLeast(VideoTrimmer.MIN_TRIM_DURATION_MS.toFloat()),
                modifier = Modifier.fillMaxWidth()
            )

            if (selLengthMs > VideoTrimmer.YOUTUBE_SHORTS_MAX_MS) {
                Text(
                    text = "Selected range is over 3:00 — it will be capped to 3:00 max when trimmed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioAmber
                )
                Spacer(Modifier.height(6.dp))
            }

            FilledTonalButton(
                onClick = {
                    exoPlayer.pause()
                    onApplyTrim(selStartMs, selEndMs)
                },
                enabled = !isTrimming && selLengthMs >= VideoTrimmer.MIN_TRIM_DURATION_MS,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("apply_trim_button")
            ) {
                if (isTrimming) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Trimming Video & Audio…")
                } else {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Trim Short (${VideoUriHelper.formatDuration(selLengthMs)})")
                }
            }
        }
    }
}
