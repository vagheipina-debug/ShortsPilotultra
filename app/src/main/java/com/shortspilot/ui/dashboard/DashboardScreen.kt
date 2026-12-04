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
                    height = meta.height
                )) {
                    is EnqueueResult.Added -> onOpenMetadata(result.id)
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
                    IconButton(onClick = {
                        scope.launch {
                            UploadShortWorker.enqueueUpload(context)
                            snackbarHostState.showSnackbar("Upload worker queued")
                        }
                    }) {
                        Icon(Icons.Default.Send, contentDescription = "Upload Ready Videos")
                    }
                    TextButton(onClick = onOpenHistory) {
                        Text("History")
                    }
                    IconButton(onClick = onOpenSchedule) {
                        Icon(Icons.Default.DateRange, contentDescription = "Schedule")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { videoPicker.launch(arrayOf("video/*")) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Pick Short") }
            )
        }
    ) { padding ->
        if (uiState.videos.isEmpty() && !uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Queue is empty. Tap + Pick Short to add a video.")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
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

    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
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
                Text(
                    text = "Status: ${video.status} • ${video.durationMs / 1000}s (${video.width}x${video.height})",
                    style = MaterialTheme.typography.bodySmall
                )
                video.scheduledPublishAt?.let { millis ->
                    Text(
                        text = "Slot: ${istFormatter.format(Instant.ofEpochMilli(millis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                video.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2
                    )
                }
                if (video.status == VideoStatus.FAILED) {
                    TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) {
                        Text("Retry")
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete")
            }
        }
    }
}
