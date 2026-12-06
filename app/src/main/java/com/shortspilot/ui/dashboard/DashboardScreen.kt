package com.shortspilot.ui.dashboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.repository.EnqueueResult
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import com.shortspilot.ui.components.ChannelAvatar
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.VideoStatusBadge
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.util.VideoUriHelper
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val queueIstFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM • hh:mm a 'IST'").withZone(ZoneId.of("Asia/Kolkata"))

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
    repository: ShortsRepository,
    onOpenMetadata: (Long) -> Unit,
    onOpenConnect: () -> Unit,
    onOpenInstagramConnect: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedFilter by remember { mutableStateOf(QueueFilter.ALL) }
    var isImportingVideos by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Upload proceeds whether or not notifications are allowed */ }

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
                    message = "Wi-Fi Only is ON (you're on mobile data). Turn it off in Settings to upload now.",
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
            snackbarHostState.showSnackbar(
                if (videoId != null) "Starting upload…" else "Uploading READY queue…"
            )
        }
    }

    val filteredVideos by remember(uiState.videos, selectedFilter) {
        derivedStateOf {
            when (selectedFilter) {
                QueueFilter.ALL -> uiState.videos
                QueueFilter.PENDING -> uiState.videos.filter { it.status == VideoStatus.PENDING }
                QueueFilter.READY -> uiState.videos.filter { it.status == VideoStatus.READY }
                QueueFilter.UPLOADING -> uiState.videos.filter { it.status == VideoStatus.UPLOADING }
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

    // Multi-video selection launcher preserving persistable read permission & duplicate protection
    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isImportingVideos = true
            var addedCount = 0
            var duplicateCount = 0
            var autoFilledCount = 0
            var warnedNonShort = false
            var singleAddedId: Long? = null

            try {
                for (uri in uris) {
                    VideoUriHelper.takePersistableReadPermission(context, uri)
                    val meta = VideoUriHelper.extractVideoMeta(context, uri)
                    if (!VideoUriHelper.isShortsCompatible(meta.width, meta.height, meta.durationMs)) {
                        warnedNonShort = true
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
                            addedCount++
                            if (result.autoFilledFromTemplate) {
                                autoFilledCount++
                            } else if (uris.size == 1) {
                                singleAddedId = result.id
                            }
                        }
                        is EnqueueResult.Duplicate -> duplicateCount++
                    }
                }
            } finally {
                isImportingVideos = false
            }

            val anyConnected = (uiState.settings.isYouTubeConnected && !uiState.settings.authNeedsReauth) ||
                (uiState.settings.isInstagramConnected && !uiState.settings.instagramNeedsReauth)
            if (autoFilledCount > 0 && anyConnected) {
                UploadShortWorker.enqueueUpload(context, replaceExisting = false)
            }

            if (singleAddedId != null) {
                if (warnedNonShort) {
                    snackbarHostState.showSnackbar("Heads up: clip is horizontal or over 3 min (you can trim it on the next screen).")
                }
                onOpenMetadata(singleAddedId!!)
            } else {
                val summary = buildString {
                    if (addedCount > 0) append("Added $addedCount video(s)")
                    if (autoFilledCount > 0) append(" ($autoFilledCount auto-filled & queued)")
                    if (duplicateCount > 0) {
                        if (isNotEmpty()) append(" • ")
                        append("$duplicateCount duplicate(s) skipped")
                    }
                    if (warnedNonShort) {
                        if (isNotEmpty()) append(" • ")
                        append("Some clips need trimming for Shorts")
                    }
                }.ifBlank { "No new videos added." }
                snackbarHostState.showSnackbar(summary)
            }
        }
    }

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
                            modifier = Modifier.size(32.dp)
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
                                text = if (uiState.settings.aiModeEnabled) "AI Mode" else "Default Mode • No AI",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.settings.aiModeEnabled) StudioTertiary else StudioEmerald
                            )
                        }
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = {
                            val hasReady = uiState.videos.any { it.status == VideoStatus.READY }
                            val hasPending = uiState.videos.any { it.status == VideoStatus.PENDING }
                            if (!hasReady && hasPending) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Enter metadata for pending videos before uploading.")
                                }
                            } else if (!hasReady) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("No READY videos in queue yet.")
                                }
                            } else {
                                triggerUpload(videoId = null)
                            }
                        },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("upload_ready_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = "Upload Ready Videos"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { multiVideoPicker.launch(arrayOf("video/*")) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp),
                icon = { Icon(Icons.Rounded.VideoCall, contentDescription = null) },
                text = { Text("Add Shorts") },
                modifier = Modifier.testTag("pick_short_fab")
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isImportingVideos) {
                item(key = "importing_banner") {
                    StudioCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Reading selected video(s)…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // YouTube Connection Hero Pill Card
            item(key = "channel_banner") {
                val settings = uiState.settings
                StudioCard(
                    onClick = onOpenConnect,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    borderColor = when {
                        settings.authNeedsReauth -> StudioAmber.copy(alpha = 0.6f)
                        settings.isYouTubeConnected -> StudioEmerald.copy(alpha = 0.4f)
                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_channel_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ChannelAvatar(
                            avatarUrl = settings.connectedChannelAvatarUrl,
                            channelName = settings.connectedChannelName,
                            size = 46.dp,
                            borderColor = when {
                                settings.authNeedsReauth -> StudioAmber
                                settings.isYouTubeConnected -> StudioEmerald
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = settings.connectedChannelName ?: "Connect YouTube Channel",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    settings.authNeedsReauth -> "Authorization expired — tap to reconnect"
                                    settings.isYouTubeConnected -> settings.connectedEmail ?: "Ready for scheduled Shorts uploads"
                                    else -> "Tap to link your Google account & YouTube channel"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (settings.authNeedsReauth) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Manage YouTube connection",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Instagram Account Hero Pill Card (mirrors YouTube Channel connection)
            item(key = "instagram_banner") {
                val settings = uiState.settings
                StudioCard(
                    onClick = onOpenInstagramConnect,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    borderColor = when {
                        settings.instagramNeedsReauth -> StudioAmber.copy(alpha = 0.6f)
                        settings.isInstagramConnected -> StudioEmerald.copy(alpha = 0.4f)
                        else -> StudioSecondary.copy(alpha = 0.4f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_instagram_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ChannelAvatar(
                            avatarUrl = settings.instagramAvatarUrl,
                            channelName = settings.instagramUsername ?: "IG",
                            size = 46.dp,
                            borderColor = when {
                                settings.instagramNeedsReauth -> StudioAmber
                                settings.isInstagramConnected -> StudioEmerald
                                else -> StudioSecondary
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = settings.instagramUsername?.let { "@$it" } ?: "Connect Instagram Account",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    settings.instagramNeedsReauth -> "Instagram session expired — tap to reconnect"
                                    settings.isInstagramConnected -> "Instagram Reels linked • ${settings.instagramAccountType ?: "Professional"}"
                                    else -> "Tap to link Instagram Creator/Business for Reels"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (settings.instagramNeedsReauth) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Manage Instagram connection",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Wi-Fi Only Warning Banner when user is on Mobile Data with READY videos
            if (readyCount > 0 && isBlockedByWifiOnly(context, uiState.settings.wifiOnlyUpload)) {
                item(key = "wifi_only_warning") {
                    StudioCard(
                        containerColor = StudioAmberContainer,
                        borderColor = StudioAmber.copy(alpha = 0.55f)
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
                                    Text(
                                        text = "Paused — Waiting for Wi-Fi",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Turn off Wi-Fi Only in Settings to upload on 5G/mobile data.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = onOpenSettings) {
                                Text("Settings", color = StudioAmber)
                            }
                        }
                    }
                }
            }

            // Studio Overview Metrics Row
            item(key = "metrics_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioMetricTile(
                        label = "Ready",
                        value = readyCount.toString(),
                        accent = StudioTertiary,
                        modifier = Modifier.weight(1f)
                    )
                    StudioMetricTile(
                        label = "Scheduled",
                        value = scheduledCount.toString(),
                        accent = StudioEmerald,
                        modifier = Modifier.weight(1f)
                    )
                    StudioMetricTile(
                        label = "Failed",
                        value = failedCount.toString(),
                        accent = if (failedCount > 0) StudioRose else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Apply Same Metadata to All Active Strip
            if (uiState.settings.applySameMetadataToAll &&
                uiState.settings.defaultTemplateTitle.isNotBlank()
            ) {
                item(key = "apply_all_banner") {
                    StudioCard(
                        containerColor = StudioSecondaryContainer,
                        borderColor = StudioSecondary.copy(alpha = 0.45f)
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
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesomeMotion,
                                    contentDescription = null,
                                    tint = StudioSecondary
                                )
                                Column {
                                    Text(
                                        text = "Apply to All active",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StudioOnSecondaryContainer
                                    )
                                    Text(
                                        text = uiState.settings.defaultTemplateTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StudioOnSecondaryContainer.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            TextButton(onClick = onOpenSettings) {
                                Text("Manage", color = StudioSecondary)
                            }
                        }
                    }
                }
            }

            // Library & Queue Filter Chips
            item(key = "filter_chips") {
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

            if (filteredVideos.isEmpty() && !uiState.isLoading) {
                item(key = "empty_state") {
                    StudioCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (selectedFilter == QueueFilter.ALL) {
                                    "Your Shorts queue is empty"
                                } else {
                                    "No videos in ${selectedFilter.label}"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Tap + Add Shorts to select one or multiple vertical videos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredVideos, key = { it.id }) { video ->
                    VideoQueueCard(
                        video = video,
                        onClick = { onOpenMetadata(video.id) },
                        onDelete = {
                            VideoTrimmer.deleteIfOwnedTrimmedFile(context, video.uri)
                            viewModel.removeVideo(video.id)
                        },
                        onUploadNow = { triggerUpload(videoId = video.id) },
                        onRetry = {
                            viewModel.retryVideo(video.id)
                            triggerUpload(videoId = video.id)
                        }
                    )
                }
            }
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

@Composable
private fun StudioMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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

@Composable
private fun VideoQueueCard(
    video: QueuedVideoEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onUploadNow: () -> Unit,
    onRetry: () -> Unit
) {
    val context = LocalContext.current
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

    StudioCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_card_${video.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(74.dp)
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
                        contentDescription = "Video frame preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        modifier = Modifier.size(26.dp)
                    )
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
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_button_${video.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove video",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = video.title?.takeIf { it.isNotBlank() } ?: video.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val metaLine = buildString {
                    append(VideoUriHelper.formatDuration(video.durationMs))
                    if (video.width > 0 && video.height > 0) append(" • ${video.width}×${video.height}")
                    val platforms = buildList {
                        if (video.uploadToYouTube) add("YT")
                        if (video.uploadToInstagram) add("IG")
                    }
                    if (platforms.isNotEmpty()) append(" • ${platforms.joinToString("+")}")
                    if (video.hasCustomMetadata) append(" • Edited")
                    if (!video.thumbnailUri.isNullOrBlank()) append(" • Thumb")
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val isVerticalShort = VideoUriHelper.isShortsCompatible(video.width, video.height, video.durationMs)
                if (!isVerticalShort && video.width > 0 && video.height > 0) {
                    val reason = when {
                        video.width > video.height -> "Horizontal (${video.width}×${video.height}) — YouTube classifies landscape videos as regular Videos, not Shorts."
                        else -> "Over 3 min (${VideoUriHelper.formatDuration(video.durationMs)}) — Tap card to trim under 60s for Shorts."
                    }
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioAmber
                    )
                }

                if (video.status == VideoStatus.PENDING && video.title.isNullOrBlank()) {
                    Text(
                        text = "Tap to add title, description & hashtags",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioAmber
                    )
                }

                if (video.status == VideoStatus.UPLOADING) {
                    Spacer(Modifier.height(2.dp))
                    if (video.totalBytes > 0L) {
                        val fraction = (video.uploadedBytes.toFloat() / video.totalBytes.toFloat())
                            .coerceIn(0f, 1f)
                        val percent = (fraction * 100).toInt()
                        LinearProgressIndicator(
                            progress = { fraction },
                            color = StudioIndigo,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("upload_progress_${video.id}")
                        )
                        Text(
                            text = "Uploading $percent% • ${formatMegabytes(video.uploadedBytes)} / ${formatMegabytes(video.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioIndigo
                        )
                    } else {
                        LinearProgressIndicator(
                            color = StudioIndigo,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("upload_progress_${video.id}")
                        )
                        Text(
                            text = "Uploading…",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioIndigo
                        )
                    }
                }

                video.scheduledPublishAt?.let { millis ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = StudioSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = queueIstFormatter.format(Instant.ofEpochMilli(millis)),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioSecondary
                        )
                    }
                }

                video.errorMessage?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StudioRoseContainer
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                if (video.status == VideoStatus.READY) {
                    FilledTonalButton(
                        onClick = onUploadNow,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("upload_card_button_${video.id}")
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Upload Now")
                    }
                } else if (video.status == VideoStatus.UPLOADING) {
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("resume_button_${video.id}")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume Upload")
                    }
                } else if (video.status == VideoStatus.FAILED) {
                    FilledTonalButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("retry_button_${video.id}")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry Upload")
                    }
                }
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
