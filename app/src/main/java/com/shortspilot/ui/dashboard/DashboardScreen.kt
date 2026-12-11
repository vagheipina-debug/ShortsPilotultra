package com.shortspilot.ui.dashboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.ui.components.ChannelAvatar
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioEmptyState
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.launch

private enum class QueueFilter(val label: String) {
    ALL("All"),
    PENDING("Needs Info"),
    READY("Ready"),
    UPLOADING("Uploading"),
    SCHEDULED("Scheduled"),
    FAILED("Failed")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenMetadata: (Long) -> Unit,
    onOpenAddShorts: () -> Unit,
    onOpenQuickReels: () -> Unit,
    onOpenConnect: () -> Unit,
    onOpenInstagramConnect: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedFilter by remember { mutableStateOf(QueueFilter.ALL) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showBulkMetadataDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Upload proceeds regardless */ }

    fun triggerUpload(videoId: Long? = null) {
        scope.launch {
            val settings = uiState.settings
            val targetVideo = videoId?.let { id -> uiState.videos.firstOrNull { it.id == id } }
            val needsYt = targetVideo?.uploadToYouTube ?: (!settings.isInstagramConnected || settings.isYouTubeConnected)
            val needsIg = targetVideo?.uploadToInstagram ?: false

            val ytReady = settings.isYouTubeConnected && !settings.authNeedsReauth
            val igReady = settings.isInstagramConnected && !settings.instagramNeedsReauth

            if (needsYt && !ytReady && (!needsIg || !igReady)) {
                snackbarHostState.showSnackbar("Connect your YouTube channel first.")
                onOpenConnect()
                return@launch
            }
            if (needsIg && !igReady && (!needsYt || !ytReady)) {
                snackbarHostState.showSnackbar("Connect your Instagram account first.")
                onOpenInstagramConnect()
                return@launch
            }
            if (!ytReady && !igReady) {
                snackbarHostState.showSnackbar("Connect YouTube or Instagram first.")
                onOpenConnect()
                return@launch
            }
            if (isBlockedByWifiOnly(context, settings.wifiOnlyUpload)) {
                val res = snackbarHostState.showSnackbar(
                    message = "Wi-Fi Only is ON. Turn it off in Settings to upload on mobile data.",
                    actionLabel = "Settings",
                    duration = SnackbarDuration.Long
                )
                if (res == SnackbarResult.ActionPerformed) onOpenSettings()
                return@launch
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            UploadShortWorker.enqueueUpload(context, videoId = videoId, replaceExisting = true)
            snackbarHostState.showSnackbar(if (videoId != null) "Starting upload…" else "Uploading ready queue…")
        }
    }

    val filteredVideos by remember(uiState.videos, selectedFilter) {
        derivedStateOf {
            when (selectedFilter) {
                QueueFilter.ALL -> uiState.videos
                QueueFilter.PENDING -> uiState.videos.filter { it.status == VideoStatus.PENDING }
                QueueFilter.READY -> uiState.videos.filter { it.status == VideoStatus.READY }
                QueueFilter.UPLOADING -> uiState.videos.filter { VideoStatus.isActiveTransfer(it.status) }
                QueueFilter.SCHEDULED -> uiState.videos.filter {
                    it.status == VideoStatus.SCHEDULED || it.status == VideoStatus.PUBLISHED
                }
                QueueFilter.FAILED -> uiState.videos.filter { it.status == VideoStatus.FAILED }
            }
        }
    }

    val readyCount = remember(uiState.videos) { uiState.videos.count { it.status == VideoStatus.READY } }
    val scheduledCount = remember(uiState.videos) {
        uiState.videos.count { it.status == VideoStatus.SCHEDULED || it.status == VideoStatus.PUBLISHED }
    }
    val failedCount = remember(uiState.videos) { uiState.videos.count { it.status == VideoStatus.FAILED } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "ShortsPilot",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (uiState.settings.aiModeEnabled) "AI Mode • Optional" else "Default Mode • No AI",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.settings.aiModeEnabled) StudioSecondary else StudioEmerald
                            )
                        }
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = {
                            val hasReady = uiState.videos.any { it.status == VideoStatus.READY }
                            val hasPending = uiState.videos.any { it.status == VideoStatus.PENDING }
                            when {
                                !hasReady && hasPending -> scope.launch {
                                    snackbarHostState.showSnackbar("Complete metadata for pending videos before uploading.")
                                }
                                !hasReady -> scope.launch {
                                    snackbarHostState.showSnackbar("No READY videos in queue yet.")
                                }
                                else -> triggerUpload(videoId = null)
                            }
                        },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("upload_ready_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = "Upload Ready Queue"
                        )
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
            // 1. Dual Quick Upload Actions: YouTube Shorts & Instagram Reels
            item(key = "quick_upload_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickUploadPlatformButton(
                        title = "Quick Shorts",
                        subtitle = "YouTube",
                        icon = Icons.Rounded.SmartDisplay,
                        accent = StudioPrimary,
                        containerColor = StudioPrimaryContainer,
                        onClick = onOpenAddShorts,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_upload_shorts_button")
                    )
                    QuickUploadPlatformButton(
                        title = "Quick Reels",
                        subtitle = "Instagram",
                        icon = Icons.Rounded.MovieFilter,
                        accent = StudioInstagram,
                        containerColor = StudioInstagramContainer,
                        onClick = onOpenQuickReels,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_upload_reels_button")
                    )
                }
            }

            // 2. Connected Accounts (YouTube & Instagram)
            item(key = "accounts_section") {
                val settings = uiState.settings
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactAccountRow(
                        platformLabel = "YouTube",
                        title = settings.connectedChannelName ?: "Connect YouTube Channel",
                        subtitle = when {
                            settings.authNeedsReauth -> "Session expired — tap to reconnect"
                            settings.isYouTubeConnected -> settings.connectedEmail ?: "Ready for Shorts uploads"
                            else -> "Link Google account for Shorts"
                        },
                        avatarUrl = settings.connectedChannelAvatarUrl,
                        fallbackInitial = settings.connectedChannelName ?: "YT",
                        isConnected = settings.isYouTubeConnected,
                        needsReauth = settings.authNeedsReauth,
                        brandAccent = StudioPrimary,
                        onClick = onOpenConnect,
                        modifier = Modifier.testTag("dashboard_channel_card")
                    )
                    CompactAccountRow(
                        platformLabel = "Instagram",
                        title = settings.instagramUsername?.let { "@$it" } ?: "Connect Instagram Account",
                        subtitle = when {
                            settings.instagramNeedsReauth -> "Session expired — tap to reconnect"
                            settings.isInstagramConnected -> "${settings.instagramAccountType ?: "Professional"} • Reels ready"
                            else -> "Link Creator or Business account"
                        },
                        avatarUrl = settings.instagramAvatarUrl,
                        fallbackInitial = settings.instagramUsername ?: "IG",
                        isConnected = settings.isInstagramConnected,
                        needsReauth = settings.instagramNeedsReauth,
                        brandAccent = StudioInstagram,
                        onClick = onOpenInstagramConnect,
                        modifier = Modifier.testTag("dashboard_instagram_card")
                    )
                }
            }

            // Wi-Fi Only Warning Banner
            if (readyCount > 0 && isBlockedByWifiOnly(context, uiState.settings.wifiOnlyUpload)) {
                item(key = "wifi_only_warning") {
                    StudioCard(
                        containerColor = StudioAmberContainer,
                        borderColor = StudioAmber.copy(alpha = 0.5f),
                        contentPadding = 12.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = StudioAmber)
                                Column {
                                    Text("Paused — Waiting for Wi-Fi", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Turn off Wi-Fi Only in Settings to upload on mobile data.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = onOpenSettings) { Text("Settings", color = StudioAmber) }
                        }
                    }
                }
            }

            // 3. Compact Tappable Statistics Row (Ready / Scheduled / Failed)
            item(key = "metrics_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioMetricTile(
                        label = "Ready",
                        value = readyCount.toString(),
                        accent = StudioSecondary,
                        selected = selectedFilter == QueueFilter.READY,
                        onClick = { selectedFilter = if (selectedFilter == QueueFilter.READY) QueueFilter.ALL else QueueFilter.READY },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("metric_ready")
                    )
                    StudioMetricTile(
                        label = "Scheduled",
                        value = scheduledCount.toString(),
                        accent = StudioEmerald,
                        selected = selectedFilter == QueueFilter.SCHEDULED,
                        onClick = { selectedFilter = if (selectedFilter == QueueFilter.SCHEDULED) QueueFilter.ALL else QueueFilter.SCHEDULED },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("metric_scheduled")
                    )
                    StudioMetricTile(
                        label = "Failed",
                        value = failedCount.toString(),
                        accent = if (failedCount > 0) StudioRose else MaterialTheme.colorScheme.onSurfaceVariant,
                        selected = selectedFilter == QueueFilter.FAILED,
                        onClick = { selectedFilter = if (selectedFilter == QueueFilter.FAILED) QueueFilter.ALL else QueueFilter.FAILED },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("metric_failed")
                    )
                }
            }

            // 4. Queue Header + Compact Bulk Manage Trigger
            item(key = "queue_header_and_bulk") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Upload Queue (${filteredVideos.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (uiState.videos.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    selectionMode = !selectionMode
                                    if (!selectionMode) selectedIds = emptySet()
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_bulk_select_button")
                            ) {
                                Icon(
                                    imageVector = if (selectionMode) Icons.Rounded.Close else Icons.Rounded.Checklist,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (selectionMode) "Done" else "Bulk Manage")
                            }
                        }
                    }

                    AnimatedVisibility(visible = selectionMode) {
                        StudioCard(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            borderColor = StudioSecondary.copy(alpha = 0.45f),
                            contentPadding = 12.dp
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${selectedIds.size} selected",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    TextButton(
                                        onClick = {
                                            selectedIds = if (selectedIds.size == filteredVideos.size) {
                                                emptySet()
                                            } else {
                                                filteredVideos.map { it.id }.toSet()
                                            }
                                        },
                                        modifier = Modifier.testTag("bulk_select_all_button")
                                    ) {
                                        Text(if (selectedIds.size == filteredVideos.size) "Clear All" else "Select All")
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { showBulkMetadataDialog = true },
                                        enabled = selectedIds.isNotEmpty(),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("bulk_apply_metadata_button")
                                    ) {
                                        Text("Metadata", maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            viewModel.bulkAutoSchedule(selectedIds) { count ->
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Auto-scheduled $count video(s)")
                                                }
                                                selectionMode = false
                                                selectedIds = emptySet()
                                            }
                                        },
                                        enabled = selectedIds.isNotEmpty(),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("bulk_schedule_button")
                                    ) {
                                        Text("Schedule", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val toRemove = selectedIds
                                            uiState.videos.filter { it.id in toRemove }.forEach {
                                                VideoTrimmer.deleteIfOwnedTrimmedFile(context, it.uri)
                                            }
                                            viewModel.removeVideos(toRemove)
                                            selectionMode = false
                                            selectedIds = emptySet()
                                            scope.launch { snackbarHostState.showSnackbar("Removed ${toRemove.size} video(s)") }
                                        },
                                        enabled = selectedIds.isNotEmpty(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StudioRose),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("bulk_delete_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete selected", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }

                    // 5. Horizontally Scrollable Filter Chips
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(QueueFilter.entries) { filter ->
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
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selectedFilter == filter,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // 6. Queue List or Empty State
            if (filteredVideos.isEmpty() && !uiState.isLoading) {
                item(key = "empty_state") {
                    StudioEmptyState(
                        icon = Icons.Rounded.VideoLibrary,
                        title = if (selectedFilter == QueueFilter.ALL) {
                            "No videos in your studio queue"
                        } else {
                            "No videos in ${selectedFilter.label}"
                        },
                        subtitle = if (selectedFilter == QueueFilter.ALL) {
                            "Use Quick Shorts for YouTube or Quick Reels for Instagram to select videos and publish."
                        } else {
                            "Switch filters or add new videos to start scheduling."
                        },
                        actionLabel = if (selectedFilter == QueueFilter.ALL) "Add Shorts" else "Show All",
                        onAction = {
                            if (selectedFilter == QueueFilter.ALL) onOpenAddShorts()
                            else selectedFilter = QueueFilter.ALL
                        }
                    )
                }
            } else {
                items(filteredVideos, key = { it.id }) { video ->
                    VideoQueueCard(
                        video = video,
                        selectionMode = selectionMode,
                        isSelected = video.id in selectedIds,
                        onToggleSelect = {
                            selectedIds = if (video.id in selectedIds) selectedIds - video.id else selectedIds + video.id
                        },
                        onClick = { onOpenMetadata(video.id) },
                        onDelete = {
                            VideoTrimmer.deleteIfOwnedTrimmedFile(context, video.uri)
                            viewModel.removeVideo(video.id)
                        },
                        onUploadNow = { triggerUpload(videoId = video.id) },
                        onCancelUpload = {
                            viewModel.cancelActiveUpload(context, video.id)
                            scope.launch { snackbarHostState.showSnackbar("Upload cancelled") }
                        },
                        onRetry = {
                            viewModel.retryVideo(video.id)
                            triggerUpload(videoId = video.id)
                        },
                        onViewHistory = onOpenHistory
                    )
                }
            }
        }
    }

    if (showBulkMetadataDialog) {
        var bulkTitle by remember { mutableStateOf(uiState.settings.defaultTemplateTitle) }
        var bulkDesc by remember { mutableStateOf(uiState.settings.defaultTemplateDescription) }
        var bulkTags by remember { mutableStateOf(uiState.settings.defaultTemplateHashtags.ifBlank { "#Shorts" }) }

        AlertDialog(
            onDismissRequest = { showBulkMetadataDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Apply Metadata (${selectedIds.size} videos)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = bulkTitle,
                        onValueChange = { bulkTitle = it },
                        label = { Text("Title / Caption") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = bulkDesc,
                        onValueChange = { bulkDesc = it },
                        label = { Text("Description") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = bulkTags,
                        onValueChange = { bulkTags = it },
                        label = { Text("Hashtags") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.bulkApplyMetadata(selectedIds, bulkTitle, bulkDesc, bulkTags) { count ->
                            scope.launch { snackbarHostState.showSnackbar("Updated metadata on $count video(s)") }
                            showBulkMetadataDialog = false
                            selectionMode = false
                            selectedIds = emptySet()
                        }
                    },
                    enabled = bulkTitle.isNotBlank()
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showBulkMetadataDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun QuickUploadPlatformButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = modifier.heightIn(min = 76.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CompactAccountRow(
    platformLabel: String,
    title: String,
    subtitle: String,
    avatarUrl: String?,
    fallbackInitial: String,
    isConnected: Boolean,
    needsReauth: Boolean,
    brandAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioCard(
        onClick = onClick,
        contentPadding = 12.dp,
        cornerRadius = 16.dp,
        borderColor = when {
            needsReauth -> StudioAmber.copy(alpha = 0.55f)
            isConnected -> MaterialTheme.colorScheme.outlineVariant
            else -> brandAccent.copy(alpha = 0.4f)
        },
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ChannelAvatar(
                avatarUrl = avatarUrl,
                channelName = fallbackInitial,
                size = 42.dp,
                borderColor = when {
                    needsReauth -> StudioAmber
                    isConnected -> StudioEmerald
                    else -> brandAccent
                }
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StudioStatusPill(
                        label = when {
                            needsReauth -> "REAUTH"
                            isConnected -> platformLabel.uppercase()
                            else -> "CONNECT"
                        },
                        textColor = when {
                            needsReauth -> StudioAmber
                            isConnected -> StudioEmerald
                            else -> brandAccent
                        },
                        backgroundColor = when {
                            needsReauth -> StudioAmberContainer
                            isConnected -> StudioEmeraldContainer
                            else -> brandAccent.copy(alpha = 0.14f)
                        },
                        leadingDot = isConnected && !needsReauth
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (needsReauth) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Manage $platformLabel account",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StudioMetricTile(
    label: String,
    value: String,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 72.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun isBlockedByWifiOnly(context: Context, wifiOnlyUpload: Boolean): Boolean {
    if (!wifiOnlyUpload) return false
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = cm.activeNetwork ?: return true
    val caps = cm.getNetworkCapabilities(network) ?: return true
    return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
