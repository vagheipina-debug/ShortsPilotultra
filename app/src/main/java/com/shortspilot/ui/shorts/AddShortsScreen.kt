package com.shortspilot.ui.shorts

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioEmptyState
import com.shortspilot.ui.components.StudioSectionHeader
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.components.VideoPreviewAndTrimCard
import com.shortspilot.ui.theme.*
import com.shortspilot.util.PickedVideoMeta
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.util.VideoUriHelper
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.launch

private data class DraftShortItem(
    val meta: PickedVideoMeta,
    val title: String = "",
    val description: String = "",
    val hashtags: String = "#Shorts"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddShortsScreen(
    repository: ShortsRepository,
    onBack: () -> Unit,
    onOpenConnect: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by repository.userSettings.collectAsState(initial = UserSettings())

    var drafts by remember { mutableStateOf<List<DraftShortItem>>(emptyList()) }
    var activeIndex by remember { mutableIntStateOf(0) }
    var bulkMode by remember { mutableStateOf(false) }
    var bulkTitle by remember(settings.defaultTemplateTitle) { mutableStateOf(settings.defaultTemplateTitle) }
    var bulkDesc by remember(settings.defaultTemplateDescription) { mutableStateOf(settings.defaultTemplateDescription) }
    var bulkTags by remember(settings.defaultTemplateHashtags) {
        mutableStateOf(settings.defaultTemplateHashtags.ifBlank { "#Shorts" })
    }
    var alsoPostInstagram by remember(settings.isInstagramConnected, settings.instagramAutoCrosspost) {
        mutableStateOf(settings.isInstagramConnected && settings.instagramAutoCrosspost)
    }
    var isImporting by remember { mutableStateOf(false) }
    var isTrimming by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    val activeDraft = drafts.getOrNull(activeIndex)

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isImporting = true
            try {
                val added = mutableListOf<DraftShortItem>()
                for (uri in uris) {
                    VideoUriHelper.takePersistableReadPermission(context, uri)
                    val meta = VideoUriHelper.extractVideoMeta(context, uri)
                    if (drafts.none { it.meta.contentHash == meta.contentHash }) {
                        val prefillTitle = if (settings.applySameMetadataToAll) settings.defaultTemplateTitle else ""
                        val prefillDesc = if (settings.applySameMetadataToAll) settings.defaultTemplateDescription else ""
                        val prefillTags = settings.defaultTemplateHashtags.ifBlank { "#Shorts" }
                        added.add(
                            DraftShortItem(
                                meta = meta,
                                title = prefillTitle,
                                description = prefillDesc,
                                hashtags = prefillTags
                            )
                        )
                    }
                }
                if (added.isNotEmpty()) {
                    val startIdx = drafts.size
                    drafts = drafts + added
                    if (drafts.size == added.size) activeIndex = 0 else activeIndex = startIdx
                }
            } finally {
                isImporting = false
            }
        }
    }

    fun saveAndQueue(startUploadImmediately: Boolean) {
        if (drafts.isEmpty() || isSubmitting) return
        scope.launch {
            isSubmitting = true
            try {
                if (startUploadImmediately && (!settings.isYouTubeConnected || settings.authNeedsReauth)) {
                    snackbarHostState.showSnackbar("Connect your YouTube channel first.")
                    onOpenConnect()
                    return@launch
                }
                var readyCount = 0
                var pendingCount = 0
                for (item in drafts) {
                    val effectiveTitle = if (bulkMode) bulkTitle.trim() else item.title.trim()
                    val effectiveDesc = if (bulkMode) bulkDesc.trim() else item.description.trim()
                    val effectiveTags = (if (bulkMode) bulkTags else item.hashtags).trim().ifBlank { "#Shorts" }
                    val isReady = effectiveTitle.isNotBlank()
                    val publishAt = if (isReady && settings.autoScheduleEnabled) {
                        repository.computeNextAutoSlotUtcMillis()
                    } else {
                        null
                    }
                    repository.enqueueCustomVideo(
                        uri = item.meta.uri,
                        contentHash = item.meta.contentHash,
                        displayName = item.meta.displayName,
                        durationMs = item.meta.durationMs,
                        width = item.meta.width,
                        height = item.meta.height,
                        totalBytes = item.meta.fileSizeBytes,
                        title = effectiveTitle.ifBlank { null },
                        description = effectiveDesc.ifBlank { null },
                        hashtags = effectiveTags,
                        uploadToYouTube = true,
                        uploadToInstagram = alsoPostInstagram && settings.isInstagramConnected,
                        status = if (isReady) VideoStatus.READY else VideoStatus.PENDING,
                        scheduledPublishAt = publishAt
                    )
                    if (isReady) readyCount++ else pendingCount++
                }
                if (startUploadImmediately && readyCount > 0) {
                    UploadShortWorker.enqueueUpload(context, replaceExisting = true)
                }
                val msg = when {
                    startUploadImmediately && readyCount > 0 -> "Uploading $readyCount Short(s)…"
                    readyCount > 0 && pendingCount > 0 -> "Queued $readyCount ready, $pendingCount need info"
                    readyCount > 0 -> "Queued $readyCount Short(s) ready to upload"
                    else -> "Added $pendingCount video(s) as Needs Info"
                }
                snackbarHostState.showSnackbar(msg)
                onBack()
            } finally {
                isSubmitting = false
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
                    Column {
                        Text("Add YouTube Shorts", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (settings.aiModeEnabled) "AI Mode available • Manual default" else "Default Mode • No AI",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioEmerald
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("add_shorts_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { videoPicker.launch(arrayOf("video/*")) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("add_more_shorts_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (drafts.isEmpty()) "Select" else "Add More")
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
            if (isImporting) {
                StudioCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Inspecting selected videos…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (drafts.isEmpty() && !isImporting) {
                StudioEmptyState(
                    icon = Icons.Rounded.SmartDisplay,
                    title = "Select Shorts to Upload",
                    subtitle = "Choose one or multiple vertical videos (9:16, under 3 min). Manual metadata is active by default — zero AI calls.",
                    actionLabel = "Select Video(s)",
                    onAction = { videoPicker.launch(arrayOf("video/*")) },
                    accentColor = StudioPrimary
                )
            } else if (activeDraft != null) {
                // Selected Videos Thumbnail Strip
                StudioCard(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Selected Videos (${drafts.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        StudioStatusPill(
                            label = "Default Mode • No AI",
                            textColor = StudioEmerald,
                            backgroundColor = StudioEmeraldContainer
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(drafts, key = { _, item -> item.meta.uri }) { idx, item ->
                            SelectedVideoThumbTile(
                                uri = item.meta.uri,
                                durationText = VideoUriHelper.formatDuration(item.meta.durationMs),
                                selected = idx == activeIndex,
                                onSelect = { activeIndex = idx },
                                onRemove = {
                                    drafts = drafts.toMutableList().also { it.removeAt(idx) }
                                    activeIndex = activeIndex.coerceAtMost((drafts.size - 1).coerceAtLeast(0))
                                }
                            )
                        }
                    }
                }

                // Video Preview + Lossless Trimmer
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
                                drafts = drafts.toMutableList().also { list ->
                                    list[activeIndex] = activeDraft.copy(
                                        meta = activeDraft.meta.copy(
                                            uri = trimmed.outputUri.toString(),
                                            durationMs = trimmed.durationMs,
                                            fileSizeBytes = trimmed.fileSizeBytes
                                        )
                                    )
                                }
                                snackbarHostState.showSnackbar("Trimmed to ${VideoUriHelper.formatDuration(trimmed.durationMs)} (sound + video preserved)")
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(err.message ?: "Trim failed")
                            }
                        }
                    }
                )

                // Video Specs Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isCompatible = VideoUriHelper.isShortsCompatible(
                        activeDraft.meta.width,
                        activeDraft.meta.height,
                        activeDraft.meta.durationMs
                    )
                    StudioStatusPill(
                        label = VideoUriHelper.formatDuration(activeDraft.meta.durationMs),
                        textColor = MaterialTheme.colorScheme.onSurface,
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        leadingDot = false
                    )
                    if (activeDraft.meta.width > 0 && activeDraft.meta.height > 0) {
                        StudioStatusPill(
                            label = "${activeDraft.meta.width}×${activeDraft.meta.height}",
                            textColor = MaterialTheme.colorScheme.onSurface,
                            backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            leadingDot = false
                        )
                    }
                    StudioStatusPill(
                        label = VideoUriHelper.formatFileSize(activeDraft.meta.fileSizeBytes),
                        textColor = MaterialTheme.colorScheme.onSurface,
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        leadingDot = false
                    )
                    StudioStatusPill(
                        label = if (isCompatible) "Shorts OK" else "Check Size",
                        textColor = if (isCompatible) StudioEmerald else StudioAmber,
                        backgroundColor = if (isCompatible) StudioEmeraldContainer else StudioAmberContainer,
                        leadingDot = false
                    )
                }

                // Metadata Editor (Individual or Bulk)
                StudioCard {
                    StudioSectionHeader(
                        title = if (bulkMode) "Bulk Metadata (All ${drafts.size} Shorts)" else "Short Metadata",
                        subtitle = if (bulkMode) "Applied to every selected video" else activeDraft.meta.displayName,
                        icon = Icons.Rounded.EditNote
                    )

                    if (drafts.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Apply same title & description to all",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Switch(
                                checked = bulkMode,
                                onCheckedChange = { bulkMode = it },
                                modifier = Modifier.testTag("add_shorts_bulk_toggle")
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    val titleVal = if (bulkMode) bulkTitle else activeDraft.title
                    val descVal = if (bulkMode) bulkDesc else activeDraft.description
                    val tagsVal = if (bulkMode) bulkTags else activeDraft.hashtags

                    OutlinedTextField(
                        value = titleVal,
                        onValueChange = { updated ->
                            if (bulkMode) bulkTitle = updated.take(100)
                            else drafts = drafts.toMutableList().also { it[activeIndex] = activeDraft.copy(title = updated.take(100)) }
                        },
                        label = { Text("Title (required to upload)") },
                        placeholder = { Text("Catchy hook under 100 characters") },
                        supportingText = { Text("${titleVal.length}/100 • #Shorts is automatically ensured for YouTube Shorts") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_shorts_title_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = descVal,
                        onValueChange = { updated ->
                            if (bulkMode) bulkDesc = updated
                            else drafts = drafts.toMutableList().also { it[activeIndex] = activeDraft.copy(description = updated) }
                        },
                        label = { Text("Description") },
                        minLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_shorts_description_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = tagsVal,
                        onValueChange = { updated ->
                            if (bulkMode) bulkTags = updated
                            else drafts = drafts.toMutableList().also { it[activeIndex] = activeDraft.copy(hashtags = updated) }
                        },
                        label = { Text("Tags / Hashtags") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_shorts_tags_input")
                    )

                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Visibility, contentDescription = null, tint = StudioSecondary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Visibility: Uploads as Private with automatic IST scheduled publishAt slot.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (settings.isInstagramConnected) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Also cross-post to Instagram Reels", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "@${settings.instagramUsername}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StudioInstagram
                                )
                            }
                            Switch(checked = alsoPostInstagram, onCheckedChange = { alsoPostInstagram = it })
                        }
                    }
                }

                // Bottom Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { saveAndQueue(startUploadImmediately = false) },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("add_shorts_queue_button")
                    ) {
                        Text("Save to Queue")
                    }
                    Button(
                        onClick = { saveAndQueue(startUploadImmediately = true) },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("add_shorts_upload_now_button")
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Upload Now")
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
internal fun SelectedVideoThumbTile(
    uri: String,
    durationText: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = VideoUriHelper.loadCachedThumbnail(context, uri)
    }

    Box(modifier = Modifier.size(width = 76.dp, height = 104.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            ),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onSelect)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = "Selected video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                ) {
                    Text(
                        text = durationText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Surface(
            onClick = onRemove,
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.75f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(26.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove video",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
