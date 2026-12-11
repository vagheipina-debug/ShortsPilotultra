package com.shortspilot.ui.history

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shortspilot.data.local.entity.UploadHistoryEntity
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.ui.components.PlatformBadge
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioEmptyState
import com.shortspilot.ui.components.VideoStatusBadge
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoUriHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    SUCCESSFUL("Successful"),
    FAILED("Failed"),
    YOUTUBE("YouTube"),
    INSTAGRAM("Instagram")
}

private val historyIstFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy • hh:mm a 'IST'").withZone(ZoneId.of("Asia/Kolkata"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var showClearDialog by remember { mutableStateOf(false) }

    val filteredEntries by remember(uiState.entries, selectedFilter) {
        derivedStateOf {
            when (selectedFilter) {
                HistoryFilter.ALL -> uiState.entries
                HistoryFilter.SUCCESSFUL -> uiState.entries.filter {
                    it.status == VideoStatus.PUBLISHED || it.status == VideoStatus.SCHEDULED
                }
                HistoryFilter.FAILED -> uiState.entries.filter { it.status == VideoStatus.FAILED }
                HistoryFilter.YOUTUBE -> uiState.entries.filter {
                    it.platform == "YOUTUBE" || it.platform == "BOTH"
                }
                HistoryFilter.INSTAGRAM -> uiState.entries.filter {
                    it.platform == "INSTAGRAM" || it.platform == "BOTH"
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Column {
                        Text("Upload History", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${uiState.entries.size} recorded upload(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (uiState.entries.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.testTag("clear_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Clear upload history"
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "history_filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HistoryFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag("history_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item(key = "history_empty") {
                    StudioEmptyState(
                        icon = Icons.Rounded.History,
                        title = if (selectedFilter == HistoryFilter.ALL) {
                            "No upload history yet"
                        } else {
                            "No ${selectedFilter.label.lowercase()} uploads"
                        },
                        subtitle = "Published YouTube Shorts, Instagram Reels, and failed attempts will appear here with full platform details.",
                        actionLabel = if (selectedFilter != HistoryFilter.ALL) "Show All" else null,
                        onAction = if (selectedFilter != HistoryFilter.ALL) {
                            { selectedFilter = HistoryFilter.ALL }
                        } else null,
                        accentColor = StudioSecondary
                    )
                }
            } else {
                items(filteredEntries, key = { it.id }) { item ->
                    HistoryEventCard(
                        item = item,
                        videoUri = uiState.videoUrisById[item.queuedVideoId]
                    )
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Clear Upload History?") },
            text = { Text("Removes past upload logs from this device. Your published YouTube and Instagram videos are unaffected.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HistoryEventCard(
    item: UploadHistoryEntity,
    videoUri: String?
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = videoUri) {
        value = videoUri?.let { VideoUriHelper.loadCachedThumbnail(context, it) }
    }

    val isYt = item.platform == "YOUTUBE" || item.platform == "BOTH"
    val isIg = item.platform == "INSTAGRAM" || item.platform == "BOTH"

    StudioCard(
        contentPadding = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(50.dp)
                    .height(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = "Uploaded video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (isIg && !isYt) Icons.Rounded.MovieFilter else Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = if (isIg && !isYt) StudioInstagram else StudioPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoStatusBadge(status = item.status)
                        PlatformBadge(isYouTube = isYt, isInstagram = isIg)
                    }
                }

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = historyIstFormatter.format(Instant.ofEpochMilli(item.createdAt)),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                item.youtubeVideoId?.let { ytId ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = "YouTube ID: $ytId",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioTertiary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                item.instagramMediaId?.let { igId ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = "Instagram Reel ID: $igId",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioInstagram,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                item.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioRoseContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
