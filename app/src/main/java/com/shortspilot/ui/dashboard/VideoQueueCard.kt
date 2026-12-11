package com.shortspilot.ui.dashboard

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.ui.components.PlatformBadge
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.VideoStatusBadge
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoUriHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val cardIstFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM • hh:mm a 'IST'").withZone(ZoneId.of("Asia/Kolkata"))

@Composable
fun VideoQueueCard(
    video: QueuedVideoEntity,
    selectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onUploadNow: () -> Unit,
    onCancelUpload: () -> Unit,
    onRetry: () -> Unit,
    onViewHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    val previewFrame by produceState<Bitmap?>(
        initialValue = null,
        key1 = video.uri,
        key2 = video.thumbnailUri
    ) {
        value = if (video.thumbnailUri.isNullOrBlank()) {
            VideoUriHelper.loadCachedThumbnail(context, video.uri)
        } else {
            null
        }
    }

    // Measure genuine upload throughput strictly from real byte-delta updates (never fake)
    var lastMeasuredBytes by remember(video.id) { mutableLongStateOf(video.uploadedBytes) }
    var lastMeasuredTimeMs by remember(video.id) { mutableLongStateOf(System.currentTimeMillis()) }
    var measuredBytesPerSec by remember(video.id) { mutableStateOf<Double?>(null) }

    LaunchedEffect(video.uploadedBytes, video.status) {
        if (video.status == VideoStatus.UPLOADING) {
            val now = System.currentTimeMillis()
            val deltaBytes = video.uploadedBytes - lastMeasuredBytes
            val deltaMs = now - lastMeasuredTimeMs
            if (deltaBytes > 0L && deltaMs >= 400L) {
                measuredBytesPerSec = (deltaBytes.toDouble() * 1000.0) / deltaMs.toDouble()
                lastMeasuredBytes = video.uploadedBytes
                lastMeasuredTimeMs = now
            }
        } else {
            measuredBytesPerSec = null
            lastMeasuredBytes = 0L
            lastMeasuredTimeMs = System.currentTimeMillis()
        }
    }

    val isActiveTransfer = VideoStatus.isActiveTransfer(video.status)
    val cardBorder = when {
        isSelected -> MaterialTheme.colorScheme.primary
        video.status == VideoStatus.FAILED -> StudioRose.copy(alpha = 0.5f)
        isActiveTransfer -> StudioTertiary.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    StudioCard(
        onClick = if (selectionMode) onToggleSelect else onClick,
        borderColor = cardBorder,
        containerColor = if (isSelected) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_card_${video.id}")
    ) {
        // TOP SECTION: Thumbnail, Title, Status Badge, Overflow Menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("select_video_${video.id}")
                )
            }

            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(80.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (!video.thumbnailUri.isNullOrBlank()) {
                    AsyncImage(
                        model = Uri.parse(video.thumbnailUri),
                        contentDescription = "Custom thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (previewFrame != null) {
                    Image(
                        bitmap = previewFrame!!.asImageBitmap(),
                        contentDescription = "Video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Duration chip overlaid subtly on bottom of thumbnail
                if (video.durationMs > 0L) {
                    Surface(
                        color = StudioBackground.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = VideoUriHelper.formatDuration(video.durationMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioOnPrimary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    VideoStatusBadge(status = video.status)

                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_menu_${video.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            DropdownMenuItem(
                                text = { Text("Edit Metadata & Trim") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onClick()
                                }
                            )
                            if (video.status == VideoStatus.READY) {
                                DropdownMenuItem(
                                    text = { Text("Upload Now") },
                                    leadingIcon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onUploadNow()
                                    }
                                )
                            }
                            if (video.status == VideoStatus.FAILED) {
                                DropdownMenuItem(
                                    text = { Text("Retry Upload") },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onRetry()
                                    }
                                )
                            }
                            if (isActiveTransfer) {
                                DropdownMenuItem(
                                    text = { Text("Cancel Upload") },
                                    leadingIcon = { Icon(Icons.Rounded.Cancel, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onCancelUpload()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Remove", color = StudioRose) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = StudioRose
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                                modifier = Modifier.testTag("delete_button_${video.id}")
                            )
                        }
                    }
                }

                Text(
                    text = video.title?.takeIf { it.isNotBlank() } ?: video.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // MIDDLE SECTION: Resolution, Size, Platform, Metadata status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PlatformBadge(
                        isYouTube = video.uploadToYouTube,
                        isInstagram = video.uploadToInstagram
                    )
                    val techMeta = buildString {
                        if (video.width > 0 && video.height > 0) append("${video.width}×${video.height}")
                        if (video.totalBytes > 0L) {
                            if (isNotEmpty()) append(" • ")
                            append(VideoUriHelper.formatFileSize(video.totalBytes))
                        }
                        if (video.hasCustomMetadata) {
                            if (isNotEmpty()) append(" • ")
                            append("Edited")
                        }
                    }
                    if (techMeta.isNotEmpty()) {
                        Text(
                            text = techMeta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Warnings for Missing Info or Shorts Compatibility
        val missingFields = buildList {
            if (video.title.isNullOrBlank()) add("title")
            if (video.description.isNullOrBlank()) add("description")
        }
        if (video.status == VideoStatus.PENDING && missingFields.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = StudioAmberContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EditNote,
                        contentDescription = null,
                        tint = StudioAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Missing ${missingFields.joinToString(" & ")} — tap to complete metadata",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        } else if (video.uploadToYouTube && video.width > 0 && video.height > 0 &&
            !VideoUriHelper.isShortsCompatible(video.width, video.height, video.durationMs)
        ) {
            Spacer(Modifier.height(8.dp))
            val reason = if (video.width > video.height) {
                "Landscape (${video.width}×${video.height}) — YouTube may classify as a regular Video instead of a Short."
            } else {
                "Length ${VideoUriHelper.formatDuration(video.durationMs)} (> 3 min) — tap card to trim under 60s."
            }
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = StudioAmber
            )
        }

        // UPLOAD SECTION (Live Real Progress — Never Fake)
        if (isActiveTransfer) {
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, StudioTertiary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val hasBytes = video.status == VideoStatus.UPLOADING && video.totalBytes > 0L
                    if (hasBytes) {
                        val rawFraction = (video.uploadedBytes.toFloat() / video.totalBytes.toFloat()).coerceIn(0f, 1f)
                        val animatedFraction by animateFloatAsState(
                            targetValue = rawFraction,
                            animationSpec = tween(durationMillis = 260),
                            label = "upload_progress"
                        )
                        val percent = (rawFraction * 100).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Uploading $percent%",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioTertiary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${VideoUriHelper.formatFileSize(video.uploadedBytes)} / ${VideoUriHelper.formatFileSize(video.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LinearProgressIndicator(
                            progress = { animatedFraction },
                            color = StudioTertiary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("upload_progress_${video.id}")
                        )
                        measuredBytesPerSec?.takeIf { it > 0.0 }?.let { speedBps ->
                            val speedMbps = speedBps / (1024.0 * 1024.0)
                            val remainingBytes = (video.totalBytes - video.uploadedBytes).coerceAtLeast(0L)
                            val etaSec = (remainingBytes / speedBps).toLong().coerceAtLeast(1L)
                            val etaText = if (etaSec >= 60L) "${etaSec / 60}m ${etaSec % 60}s left" else "${etaSec}s left"
                            Text(
                                text = String.format(Locale.US, "%.2f MB/s • %s", speedMbps, etaText),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        val stageLabel = when (video.status) {
                            VideoStatus.PROCESSING -> "Instagram is processing Reel video…"
                            VideoStatus.PUBLISHING -> "Publishing Reel to your account…"
                            else -> "Uploading video…"
                        }
                        Text(
                            text = stageLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioSecondary
                        )
                        LinearProgressIndicator(
                            color = StudioSecondary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("upload_progress_${video.id}")
                        )
                    }
                }
            }
        }

        // Error Summary Box
        video.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = StudioRoseContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = StudioRose,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // BOTTOM SECTION: Schedule Time + Status-Specific Action Button
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (video.scheduledPublishAt != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = StudioSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = cardIstFormatter.format(Instant.ofEpochMilli(video.scheduledPublishAt)),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = StudioSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = when (video.status) {
                        VideoStatus.PUBLISHED -> "Published successfully"
                        VideoStatus.READY -> "Ready to publish"
                        VideoStatus.FAILED -> "Action needed"
                        else -> "Unscheduled"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.width(8.dp))

            when (video.status) {
                VideoStatus.READY -> {
                    Button(
                        onClick = onUploadNow,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("upload_card_button_${video.id}")
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Upload")
                    }
                }
                VideoStatus.PENDING -> {
                    FilledTonalButton(
                        onClick = onClick,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Info")
                    }
                }
                VideoStatus.UPLOADING, VideoStatus.PROCESSING, VideoStatus.PUBLISHING -> {
                    OutlinedButton(
                        onClick = onCancelUpload,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("cancel_upload_button_${video.id}")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel")
                    }
                }
                VideoStatus.FAILED -> {
                    FilledTonalButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = StudioRoseContainer,
                            contentColor = StudioRose
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("retry_button_${video.id}")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry")
                    }
                }
                VideoStatus.PUBLISHED, VideoStatus.SCHEDULED -> {
                    TextButton(
                        onClick = onViewHistory,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(if (video.status == VideoStatus.PUBLISHED) "History" else "Details")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
