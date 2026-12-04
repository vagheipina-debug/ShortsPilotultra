package com.shortspilot.ui.dashboard

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.repository.EnqueueResult
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.util.VideoUriHelper
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    repository: ShortsRepository,
    onOpenMetadata: (Long) -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                VideoUriHelper.takePersistableReadPermission(context, uri)
                val meta = VideoUriHelper.extractVideoMeta(context, uri)
                if (!VideoUriHelper.isShortsCompatible(meta.width, meta.height, meta.durationMs)) {
                    snackbarHostState.showSnackbar("Warning: Video is horizontal or >3 min.")
                }
                when (val result = repository.enqueueVideo(
                    uri = meta.uri,
                    contentHash = meta.contentHash,
                    displayName = meta.displayName,
                    durationMs = meta.durationMs,
                    width = meta.width,
                    height = meta.height,
                    totalBytes = meta.fileSizeBytes
                )) {
                    is EnqueueResult.Added -> {
                        if (result.autoFilledFromTemplate) {
                            snackbarHostState.showSnackbar(
                                "Added with default template — tap video to edit anytime."
                            )
                        } else {
                            onOpenMetadata(result.id)
                        }
                    }
                    is EnqueueResult.Duplicate -> snackbarHostState.showSnackbar("Already in queue!")
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("ShortsPilot") },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                val hasReady = uiState.videos.any { it.status == VideoStatus.READY }
                                val hasPending = uiState.videos.any { it.status == VideoStatus.PENDING }
                                if (!hasReady && hasPending) {
                                    snackbarHostState.showSnackbar(
                                        "Enter metadata for pending videos before uploading."
                                    )
                                } else {
                                    UploadShortWorker.enqueueUpload(context)
                                    snackbarHostState.showSnackbar("Upload worker queued")
                                }
                            }
                        },
                        modifier = Modifier.testTag("upload_ready_button")
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "Upload Ready Videos")
                    }
                    TextButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.testTag("history_button")
                    ) {
                        Text("History")
                    }
                    IconButton(
                        onClick = onOpenSchedule,
                        modifier = Modifier.testTag("schedule_button")
                    ) {
                        Icon(Icons.Default.DateRange, contentDescription = "Schedule")
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { videoPicker.launch(arrayOf("video/*")) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Pick Short") },
                modifier = Modifier.testTag("pick_short_fab")
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (uiState.settings.applySameMetadataToAll &&
                uiState.settings.defaultTemplateTitle.isNotBlank()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Apply to All active",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = uiState.settings.defaultTemplateTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = onOpenSettings) {
                            Text("Manage")
                        }
                    }
                }
            }

            if (uiState.videos.isEmpty() && !uiState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Queue is empty. Tap + Pick Short to add a video.")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.videos, key = { it.id }) { video ->
                        VideoQueueCard(
                            video = video,
                            onClick = { onOpenMetadata(video.id) },
                            onDelete = { viewModel.removeVideo(video.id) },
                            onRetry = { viewModel.retryVideo(video.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoQueueCard(
    video: QueuedVideoEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit
) {
    val istFormatter = remember {
        DateTimeFormatter.ofPattern("dd MMM, hh:mm a 'IST'").withZone(ZoneId.of("Asia/Kolkata"))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_card_${video.id}")
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title?.takeIf { it.isNotBlank() } ?: video.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val thumbLabel = if (!video.thumbnailUri.isNullOrBlank()) " • Custom thumb" else ""
                val editLabel = if (video.hasCustomMetadata) " • Edited" else ""
                Text(
                    text = "Status: ${video.status} • ${video.durationMs / 1000}s (${video.width}x${video.height})$editLabel$thumbLabel",
                    style = MaterialTheme.typography.bodySmall
                )

                if (video.status == VideoStatus.PENDING && video.title.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Metadata missing — tap to enter title & description",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (video.status == VideoStatus.UPLOADING) {
                    Spacer(Modifier.height(8.dp))
                    if (video.totalBytes > 0L) {
                        val fraction = (video.uploadedBytes.toFloat() / video.totalBytes.toFloat())
                            .coerceIn(0f, 1f)
                        val percent = (fraction * 100).toInt()
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("upload_progress_${video.id}")
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Uploading $percent% (${formatMegabytes(video.uploadedBytes)} / ${formatMegabytes(video.totalBytes)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("upload_progress_${video.id}")
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Uploading…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                video.scheduledPublishAt?.let { millis ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Slot: ${istFormatter.format(Instant.ofEpochMilli(millis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                video.errorMessage?.let { err ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2
                    )
                }
                if (video.status == VideoStatus.FAILED) {
                    TextButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.testTag("retry_button_${video.id}")
                    ) {
                        Text("Retry")
                    }
                }
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_button_${video.id}")
            ) {
                Icon(Icons.Default.Delete, contentDescription = "Delete")
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
