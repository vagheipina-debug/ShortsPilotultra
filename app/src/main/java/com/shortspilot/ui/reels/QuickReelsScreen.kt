package com.shortspilot.ui.reels

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.ui.components.ChannelAvatar
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioEmptyState
import com.shortspilot.ui.components.StudioSectionHeader
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.components.VideoPreviewAndTrimCard
import com.shortspilot.ui.components.VideoStatusBadge
import com.shortspilot.ui.shorts.SelectedVideoThumbTile
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.util.VideoUriHelper
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val HASHTAG_PRESETS = listOf(
    "#Reels #InstagramReels #Viral",
    "#Creator #BehindTheScenes #Daily",
    "#TechTips #Shorts #HowTo",
    "#Motivation #Mindset #Growth"
)

private val reelDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM • hh:mm a").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickReelsScreen(
    viewModel: QuickReelsViewModel,
    onBack: () -> Unit,
    onOpenInstagramConnect: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var isTrimming by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var showSchedulePicker by remember { mutableStateOf(false) }
    var showPublishReview by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeMessage()
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            viewModel.setImporting(true)
            try {
                val metas = uris.map { uri ->
                    VideoUriHelper.takePersistableReadPermission(context, uri)
                    VideoUriHelper.extractVideoMeta(context, uri)
                }
                viewModel.addDrafts(metas)
            } finally {
                viewModel.setImporting(false)
            }
        }
    }

    val igReady = uiState.settings.isInstagramConnected && !uiState.settings.instagramNeedsReauth
    val activeDraft = uiState.activeDraft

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
                    Column {
                        Text("Quick Upload Reels", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Official Meta Reels API • Fast workflow",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioInstagram
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("quick_reels_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { videoPicker.launch(arrayOf("video/*")) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_reels_pick_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (uiState.drafts.isEmpty()) "Select" else "Add")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Instagram Account Status Banner
            StudioCard(
                onClick = onOpenInstagramConnect,
                contentPadding = 14.dp,
                borderColor = when {
                    uiState.settings.instagramNeedsReauth -> StudioAmber.copy(alpha = 0.6f)
                    igReady -> StudioEmerald.copy(alpha = 0.45f)
                    else -> StudioInstagram.copy(alpha = 0.55f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_reels_account_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ChannelAvatar(
                        avatarUrl = uiState.settings.instagramAvatarUrl,
                        channelName = uiState.settings.instagramUsername ?: "IG",
                        size = 44.dp,
                        borderColor = when {
                            uiState.settings.instagramNeedsReauth -> StudioAmber
                            igReady -> StudioEmerald
                            else -> StudioInstagram
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = uiState.settings.instagramUsername?.let { "@$it" }
                                ?: "Connect Instagram Account",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                uiState.settings.instagramNeedsReauth -> "Token expired — tap to reconnect Instagram"
                                igReady -> "${uiState.settings.instagramAccountType ?: "Creator / Business"} • Official Reels API ready"
                                else -> "Connect a Creator or Business account to publish Reels"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.settings.instagramNeedsReauth) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StudioStatusPill(
                        label = when {
                            uiState.settings.instagramNeedsReauth -> "RECONNECT"
                            igReady -> "READY"
                            else -> "CONNECT"
                        },
                        textColor = when {
                            uiState.settings.instagramNeedsReauth -> StudioAmber
                            igReady -> StudioEmerald
                            else -> StudioInstagram
                        },
                        backgroundColor = when {
                            uiState.settings.instagramNeedsReauth -> StudioAmberContainer
                            igReady -> StudioEmeraldContainer
                            else -> StudioInstagramContainer
                        },
                        leadingDot = igReady
                    )
                }
            }

            if (uiState.isImporting) {
                StudioCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StudioInstagram)
                        Text("Loading selected Reel video(s)…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // 2. Video Selection & Draft Editor
            if (uiState.drafts.isEmpty() && !uiState.isImporting) {
                StudioEmptyState(
                    icon = Icons.Rounded.MovieFilter,
                    title = "Select Video → Add Caption → Publish",
                    subtitle = "Pick one or multiple vertical MP4 clips (3s–15m, up to 1 GB) to preview, pick a cover frame, and publish straight to Instagram Reels.",
                    actionLabel = "Select Reel Video(s)",
                    onAction = { videoPicker.launch(arrayOf("video/*")) },
                    accentColor = StudioInstagram
                )
            } else if (activeDraft != null) {
                // Selected Reels Thumbnail Strip
                StudioCard(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Selected Reels (${uiState.drafts.size})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Tap thumbnail to edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(uiState.drafts, key = { _, d -> d.meta.uri }) { idx, draft ->
                            SelectedVideoThumbTile(
                                uri = draft.meta.uri,
                                durationText = VideoUriHelper.formatDuration(draft.meta.durationMs),
                                selected = idx == uiState.activeDraftIndex,
                                onSelect = { viewModel.selectDraft(idx) },
                                onRemove = { viewModel.removeDraft(idx) }
                            )
                        }
                    }
                }

                // Live Video + Sound Preview + Inline Trimmer
                VideoPreviewAndTrimCard(
                    videoUri = activeDraft.meta.uri,
                    durationMs = activeDraft.meta.durationMs,
                    width = activeDraft.meta.width,
                    height = activeDraft.meta.height,
                    isTrimming = isTrimming,
                    onApplyTrim = { startMs, endMs ->
                        scope.launch {
                            isTrimming = true
                            val result = VideoTrimmer.trimVideoLossless(
                                context = context,
                                sourceUri = Uri.parse(activeDraft.meta.uri),
                                startMs = startMs,
                                endMs = endMs,
                                videoId = System.currentTimeMillis()
                            )
                            isTrimming = false
                            result.onSuccess { trimmed ->
                                viewModel.updateActiveDraft { d ->
                                    d.copy(
                                        meta = d.meta.copy(
                                            uri = trimmed.outputUri.toString(),
                                            durationMs = trimmed.durationMs,
                                            fileSizeBytes = trimmed.fileSizeBytes
                                        ),
                                        coverOffsetMs = 0L
                                    )
                                }
                                snackbarHostState.showSnackbar("Trimmed Reel to ${VideoUriHelper.formatDuration(trimmed.durationMs)}")
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(err.message ?: "Trim failed")
                            }
                        }
                    }
                )

                // Validation & Video Technical Chips
                val validation = activeDraft.validation
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        StudioStatusPill(
                            label = VideoUriHelper.formatDuration(activeDraft.meta.durationMs),
                            textColor = MaterialTheme.colorScheme.onSurface,
                            backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            leadingDot = false
                        )
                    }
                    if (activeDraft.meta.width > 0 && activeDraft.meta.height > 0) {
                        item {
                            StudioStatusPill(
                                label = "${activeDraft.meta.width}×${activeDraft.meta.height}",
                                textColor = MaterialTheme.colorScheme.onSurface,
                                backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                leadingDot = false
                            )
                        }
                    }
                    item {
                        StudioStatusPill(
                            label = VideoUriHelper.formatFileSize(activeDraft.meta.fileSizeBytes),
                            textColor = MaterialTheme.colorScheme.onSurface,
                            backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            leadingDot = false
                        )
                    }
                    item {
                        StudioStatusPill(
                            label = if (validation.isValid) "Reels Ready" else "Needs Fix",
                            textColor = if (validation.isValid) StudioEmerald else StudioRose,
                            backgroundColor = if (validation.isValid) StudioEmeraldContainer else StudioRoseContainer,
                            leadingDot = false
                        )
                    }
                }

                validation.errors.forEach { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioRoseContainer,
                        border = BorderStroke(1.dp, StudioRose.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = StudioRose, modifier = Modifier.size(18.dp))
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
                validation.warnings.forEach { warn ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioAmberContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = StudioAmber, modifier = Modifier.size(16.dp))
                            Text(warn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }

                // 3. Cover Frame Selector (Meta Reels API thumb_offset)
                ReelCoverFrameSelector(
                    videoUri = activeDraft.meta.uri,
                    durationMs = activeDraft.meta.durationMs,
                    coverOffsetMs = activeDraft.coverOffsetMs,
                    onOffsetChange = { newMs ->
                        viewModel.updateActiveDraft { it.copy(coverOffsetMs = newMs) }
                    }
                )

                // 4. Reel Metadata Editor (Caption, Hashtags, Presets, Templates, Location, Bulk Mode)
                StudioCard {
                    StudioSectionHeader(
                        title = if (uiState.bulkMode) "Bulk Reel Caption (All ${uiState.drafts.size})" else "Reel Caption & Tags",
                        subtitle = if (uiState.bulkMode) "Applied to all selected Reels" else activeDraft.meta.displayName,
                        icon = Icons.Rounded.Edit,
                        iconTint = StudioInstagram,
                        iconContainerColor = StudioInstagramContainer,
                        trailing = {
                            TextButton(
                                onClick = { showSaveTemplateDialog = true },
                                modifier = Modifier.testTag("save_reel_template_button")
                            ) {
                                Text("Save Template")
                            }
                        }
                    )

                    if (uiState.drafts.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Apply same caption & hashtags to all", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = uiState.bulkMode,
                                onCheckedChange = viewModel::setBulkMode,
                                modifier = Modifier.testTag("reels_bulk_toggle")
                            )
                        }
                    }

                    // Saved Caption Templates
                    if (uiState.captionTemplates.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Saved Caption Templates",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(uiState.captionTemplates, key = { it.id }) { tpl ->
                                AssistChip(
                                    onClick = {
                                        if (uiState.bulkMode) {
                                            viewModel.updateBulkCaption(tpl.title)
                                            viewModel.updateBulkHashtags(tpl.hashtags)
                                        } else {
                                            viewModel.updateActiveDraft {
                                                it.copy(caption = tpl.title, hashtags = tpl.hashtags)
                                            }
                                        }
                                    },
                                    label = { Text(tpl.name) },
                                    leadingIcon = { Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    val captionValue = if (uiState.bulkMode) uiState.bulkCaption else activeDraft.caption
                    val hashtagsValue = if (uiState.bulkMode) uiState.bulkHashtags else activeDraft.hashtags

                    OutlinedTextField(
                        value = captionValue,
                        onValueChange = { updated ->
                            if (uiState.bulkMode) viewModel.updateBulkCaption(updated.take(2_000))
                            else viewModel.updateActiveDraft { it.copy(caption = updated.take(2_000)) }
                        },
                        label = { Text("Reel Caption") },
                        placeholder = { Text("Write an engaging hook for your Reel…") },
                        supportingText = { Text("${captionValue.length}/2200 characters") },
                        minLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reel_caption_input")
                    )

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = hashtagsValue,
                        onValueChange = { updated ->
                            if (uiState.bulkMode) viewModel.updateBulkHashtags(updated)
                            else viewModel.updateActiveDraft { it.copy(hashtags = updated) }
                        },
                        label = { Text("Hashtags") },
                        placeholder = { Text("#Reels #Creator #Daily") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reel_hashtags_input")
                    )

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Hashtag Presets",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(HASHTAG_PRESETS) { preset ->
                            AssistChip(
                                onClick = {
                                    val merged = if (hashtagsValue.contains(preset)) hashtagsValue else "$hashtagsValue $preset".trim()
                                    if (uiState.bulkMode) viewModel.updateBulkHashtags(merged)
                                    else viewModel.updateActiveDraft { it.copy(hashtags = merged) }
                                },
                                label = { Text(preset, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = activeDraft.locationName,
                        onValueChange = { loc ->
                            viewModel.updateActiveDraft { it.copy(locationName = loc) }
                        },
                        label = { Text("Location (optional)") },
                        placeholder = { Text("e.g. Mumbai, India") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reel_location_input")
                    )
                }

                // 5. Publishing Options: Publish Now vs Schedule
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!igReady) {
                                onOpenInstagramConnect()
                            } else {
                                showSchedulePicker = true
                            }
                        },
                        enabled = !uiState.isSubmitting && uiState.drafts.all { it.validation.isValid },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("reel_schedule_button")
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Schedule")
                    }

                    Button(
                        onClick = {
                            if (!igReady) {
                                onOpenInstagramConnect()
                            } else {
                                showPublishReview = true
                            }
                        },
                        enabled = !uiState.isSubmitting && uiState.drafts.all { it.validation.isValid },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioInstagram),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("reel_publish_now_button")
                    ) {
                        Icon(Icons.Rounded.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Publish Now")
                    }
                }
            }

            // 6. Dedicated Reel Upload Queue
            if (uiState.reelQueue.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Instagram Reels Queue (${uiState.reelQueue.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                uiState.reelQueue.forEach { reel ->
                    ReelQueueRowCard(
                        reel = reel,
                        onRetry = { viewModel.retryReel(context, reel.id) },
                        onCancel = { viewModel.cancelReel(context, reel) },
                        onDelete = { viewModel.removeQueuedReel(reel.id) }
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    // Confirm Publish Now Review Dialog
    if (showPublishReview) {
        val count = uiState.drafts.size
        AlertDialog(
            onDismissRequest = { showPublishReview = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Publish $count Reel${if (count > 1) "s" else ""} Now?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Account: @${uiState.settings.instagramUsername ?: "Instagram"}")
                    Text(
                        text = "ShortsPilot will upload via Meta's official Resumable Reels API and only mark as Published after Instagram confirms publication.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPublishReview = false
                        viewModel.publishOrScheduleDrafts(context, scheduledUtcMillis = null)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioInstagram),
                    modifier = Modifier.testTag("confirm_publish_reel_button")
                ) { Text("Confirm & Publish") }
            },
            dismissButton = {
                TextButton(onClick = { showPublishReview = false }) { Text("Review Again") }
            }
        )
    }

    // Save Caption Template Dialog
    if (showSaveTemplateDialog && activeDraft != null) {
        var tplName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Save Caption Template") },
            text = {
                OutlinedTextField(
                    value = tplName,
                    onValueChange = { tplName = it },
                    label = { Text("Template Name") },
                    placeholder = { Text("e.g. Daily Tech Reel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cap = if (uiState.bulkMode) uiState.bulkCaption else activeDraft.caption
                        val tags = if (uiState.bulkMode) uiState.bulkHashtags else activeDraft.hashtags
                        viewModel.saveCaptionTemplate(tplName, cap, tags)
                        showSaveTemplateDialog = false
                    },
                    enabled = tplName.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveTemplateDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Schedule Date + Time Picker Dialog
    if (showSchedulePicker) {
        ScheduleReelDateTimeDialog(
            onDismiss = { showSchedulePicker = false },
            onConfirmUtcMillis = { targetMillis ->
                showSchedulePicker = false
                viewModel.publishOrScheduleDrafts(context, scheduledUtcMillis = targetMillis)
            }
        )
    }
}

@Composable
private fun ReelCoverFrameSelector(
    videoUri: String,
    durationMs: Long,
    coverOffsetMs: Long,
    onOffsetChange: (Long) -> Unit
) {
    val context = LocalContext.current
    val coverFrame by produceState<Bitmap?>(initialValue = null, key1 = videoUri, key2 = coverOffsetMs) {
        value = VideoUriHelper.loadFrameAtOffsetMs(context, videoUri, coverOffsetMs)
    }
    val maxMs = durationMs.coerceAtLeast(1_000L)

    StudioCard(contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(82.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (coverFrame != null) {
                    Image(
                        bitmap = coverFrame!!.asImageBitmap(),
                        contentDescription = "Selected Reel cover frame",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.Photo, contentDescription = null, tint = StudioInstagram)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Reel Cover Frame", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = VideoUriHelper.formatDuration(coverOffsetMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = StudioInstagram
                    )
                }
                Text(
                    text = "Scrub to choose the cover thumbnail sent via Meta Reels API.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = coverOffsetMs.toFloat().coerceIn(0f, maxMs.toFloat()),
                    onValueChange = { onOffsetChange(it.toLong()) },
                    valueRange = 0f..maxMs.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reel_cover_slider")
                )
            }
        }
    }
}

@Composable
private fun ReelQueueRowCard(
    reel: QueuedVideoEntity,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = reel.uri) {
        value = VideoUriHelper.loadCachedThumbnail(context, reel.uri)
    }

    StudioCard(
        contentPadding = 14.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reel_queue_card_${reel.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(50.dp)
                    .height(74.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = "Reel thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = StudioInstagram)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoStatusBadge(status = reel.status)
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove Reel",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = reel.title?.takeIf { it.isNotBlank() } ?: reel.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (VideoStatus.isActiveTransfer(reel.status)) {
                    if (reel.status == VideoStatus.UPLOADING && reel.totalBytes > 0L) {
                        val frac = (reel.uploadedBytes.toFloat() / reel.totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { frac },
                            color = StudioInstagram,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                        Text(
                            text = "Uploading ${(frac * 100).toInt()}% • ${VideoUriHelper.formatFileSize(reel.uploadedBytes)} / ${VideoUriHelper.formatFileSize(reel.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioInstagram
                        )
                    } else {
                        LinearProgressIndicator(
                            color = StudioSecondary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                        Text(
                            text = when (reel.status) {
                                VideoStatus.PROCESSING -> "Instagram processing Reel…"
                                VideoStatus.PUBLISHING -> "Publishing Reel…"
                                else -> "Uploading Reel…"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioSecondary
                        )
                    }
                }

                reel.scheduledPublishAt?.let { ts ->
                    Text(
                        text = "Scheduled: ${reelDateFormatter.format(Instant.ofEpochMilli(ts))}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = StudioSecondary
                    )
                }

                reel.instagramMediaId?.let { mediaId ->
                    Text(
                        text = "Published Reel ID: $mediaId",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = StudioEmerald
                    )
                }

                reel.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioRose,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                AnimatedVisibility(visible = reel.status == VideoStatus.FAILED || VideoStatus.isActiveTransfer(reel.status) || reel.status == VideoStatus.SCHEDULED) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (reel.status == VideoStatus.FAILED) {
                            FilledTonalButton(
                                onClick = onRetry,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry")
                            }
                        }
                        if (VideoStatus.isActiveTransfer(reel.status) || reel.status == VideoStatus.SCHEDULED) {
                            OutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Text(if (reel.status == VideoStatus.SCHEDULED) "Cancel Schedule" else "Cancel")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleReelDateTimeDialog(
    onDismiss: () -> Unit,
    onConfirmUtcMillis: (Long) -> Unit
) {
    val defaultDate = remember { LocalDate.now().plusDays(1) }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = defaultDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
    )
    val timePickerState = rememberTimePickerState(initialHour = 19, initialMinute = 0, is24Hour = false)
    var step by remember { mutableIntStateOf(0) }

    if (step == 0) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                Button(onClick = { step = 1 }) { Text("Next: Time") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Select Publish Time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                Button(onClick = {
                    val dateMillis = datePickerState.selectedDateMillis ?: System.currentTimeMillis()
                    val pickedDate = Instant.ofEpochMilli(dateMillis).atZone(ZoneId.of("UTC")).toLocalDate()
                    val pickedTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                    val targetMillis = ZonedDateTime.of(pickedDate, pickedTime, ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
                    onConfirmUtcMillis(targetMillis)
                }) { Text("Schedule Reel") }
            },
            dismissButton = {
                TextButton(onClick = { step = 0 }) { Text("Back") }
            }
        )
    }
}
