package com.shortspilot.ui.metadata

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioSectionHeader
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.components.VideoPreviewAndTrimCard
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoUriHelper
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataScreen(
    viewModel: MetadataViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val savedTemplates by viewModel.savedTemplates.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val istZone = remember { ZoneId.of("Asia/Kolkata") }
    val istFormatter = remember {
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy • hh:mm a 'IST'").withZone(istZone)
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var pendingPickedDateUtcMillis by remember { mutableStateOf<Long?>(null) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var templateNameInput by remember { mutableStateOf("") }
    var showResetConfirmDialog by remember { mutableStateOf(false) }

    // Google Play Policy compliant Android Photo Picker (zero storage permission needed)
    val thumbPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            VideoUriHelper.takePersistableReadPermission(context, uri)
            viewModel.setThumbnailUri(uri.toString())
        }
    }

    LaunchedEffect(state.savedSuccess) {
        if (state.savedSuccess) onBack()
    }

    LaunchedEffect(state.infoMessage) {
        val msg = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeInfoMessage()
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
                title = { Text("Metadata Editor", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("metadata_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Clip Summary Card
            state.video?.let { video ->
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = video.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${VideoUriHelper.formatDuration(video.durationMs)} • ${video.width}×${video.height}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StudioStatusPill(
                            label = if (state.aiModeEnabled) "AI MODE" else "DEFAULT • NO AI",
                            textColor = if (state.aiModeEnabled) StudioTertiary else StudioEmerald,
                            backgroundColor = if (state.aiModeEnabled) StudioTertiaryContainer else StudioEmeraldContainer
                        )
                    }
                }

                // Hardware-accelerated Media3 Video + Sound Preview & Inline Lossless Shorts Trimmer
                VideoPreviewAndTrimCard(
                    videoUri = video.uri,
                    durationMs = video.durationMs,
                    width = video.width,
                    height = video.height,
                    isTrimming = state.isTrimming,
                    onApplyTrim = { startMs, endMs -> viewModel.trimVideo(startMs, endMs) }
                )
            }

            // Optional AI Generator Card (strictly shown only when AI Mode is enabled)
            if (state.aiModeEnabled) {
                StudioCard(
                    containerColor = StudioTertiaryContainer.copy(alpha = 0.55f),
                    borderColor = StudioTertiary.copy(alpha = 0.4f)
                ) {
                    StudioSectionHeader(
                        title = "AI Metadata Assistant",
                        subtitle = "${state.defaultNiche} • ${state.defaultLanguage}",
                        icon = Icons.Rounded.AutoAwesome
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.generateWithGemini() },
                        enabled = !state.isGenerating,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("generate_ai_button")
                    ) {
                        if (state.isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Analyzing Keyframes…")
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Generate Title, Description & Tags")
                        }
                    }
                }
            }

            // Saved Templates & Reset to Default Template
            StudioCard {
                StudioSectionHeader(
                    title = "Metadata Templates",
                    subtitle = "Apply a saved template or reset to your Default Template",
                    icon = Icons.Rounded.Bookmarks
                )
                Spacer(Modifier.height(12.dp))

                if (savedTemplates.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(savedTemplates, key = { it.id }) { tpl ->
                            InputChip(
                                selected = false,
                                onClick = { viewModel.applySavedTemplate(tpl) },
                                label = { Text(tpl.name) },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { viewModel.deleteTemplate(tpl.id) },
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Delete template ${tpl.name}",
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("template_chip_${tpl.id}")
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            templateNameInput = ""
                            showSaveTemplateDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("save_template_button")
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Template")
                    }
                    if (state.hasDefaultTemplate) {
                        OutlinedButton(
                            onClick = {
                                if (state.isCustomMetadata && state.title.isNotBlank()) {
                                    showResetConfirmDialog = true
                                } else {
                                    viewModel.resetToDefaultTemplate()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("reset_default_template_button")
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reset Default")
                        }
                    }
                }
            }

            // Title, Description & Hashtags Form
            StudioCard {
                StudioSectionHeader(
                    title = "Video Details",
                    subtitle = "Visible on YouTube Shorts when published",
                    icon = Icons.Rounded.EditNote
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = state.title,
                    onValueChange = viewModel::updateTitle,
                    label = { Text("Title (${state.title.length}/100)") },
                    placeholder = { Text("Enter a punchy Shorts title…") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("title_input")
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = state.description,
                    onValueChange = viewModel::updateDescription,
                    label = { Text("Description") },
                    placeholder = { Text("Add context, credits, or links…") },
                    minLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("description_input")
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = state.hashtags,
                    onValueChange = viewModel::updateHashtags,
                    label = { Text("Hashtags") },
                    placeholder = { Text("#Shorts #Trending") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hashtags_input")
                )
            }

            // Scheduled Publish Slot Override Card
            StudioCard {
                StudioSectionHeader(
                    title = "Publish Slot (IST)",
                    subtitle = if (state.isManualScheduleOverride) "Custom date & time selected" else "Auto-assigned next available slot",
                    icon = Icons.Rounded.EventAvailable
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.scheduledPublishAt?.let { istFormatter.format(Instant.ofEpochMilli(it)) }
                            ?: "No slot assigned (uploads as private draft)",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = StudioSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showDatePicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("change_slot_button")
                    ) {
                        Icon(Icons.Rounded.EditCalendar, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Change Slot")
                    }
                    if (state.isManualScheduleOverride) {
                        OutlinedButton(
                            onClick = { viewModel.resetToAutoSchedule() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("auto_slot_button")
                        ) {
                            Text("Use Auto Slot")
                        }
                    }
                }
            }

            // Custom Thumbnail Card
            StudioCard {
                StudioSectionHeader(
                    title = "Custom Thumbnail (Optional)",
                    subtitle = "Uploaded right after the video finishes",
                    icon = Icons.Rounded.Image
                )
                Spacer(Modifier.height(12.dp))
                if (!state.thumbnailUri.isNullOrBlank()) {
                    AsyncImage(
                        model = Uri.parse(state.thumbnailUri),
                        contentDescription = "Selected custom thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            thumbPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("pick_thumbnail_button")
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.thumbnailUri == null) "Pick Thumbnail" else "Replace")
                    }
                    if (state.thumbnailUri != null) {
                        OutlinedButton(
                            onClick = { viewModel.setThumbnailUri(null) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("remove_thumbnail_button")
                        ) {
                            Text("Remove")
                        }
                    }
                }
            }

            // Publish Destinations Card (YouTube Shorts & Instagram Reels)
            StudioCard {
                StudioSectionHeader(
                    title = "Publish Destinations",
                    subtitle = "Choose where ShortsPilot uploads this clip",
                    icon = Icons.Rounded.Share
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = state.uploadToYouTube,
                        onClick = { viewModel.setUploadToYouTube(!state.uploadToYouTube) },
                        label = { Text("YouTube Shorts") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (state.uploadToYouTube) Icons.Rounded.Check else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dest_youtube_chip")
                    )
                    FilterChip(
                        selected = state.uploadToInstagram,
                        onClick = { viewModel.setUploadToInstagram(!state.uploadToInstagram) },
                        label = { Text("Instagram Reels") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (state.uploadToInstagram) Icons.Rounded.Check else Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dest_instagram_chip")
                    )
                }
                if (state.uploadToInstagram && !state.isInstagramConnected) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Connect your Instagram Creator/Business account in Settings or Studio before uploading Reels.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioAmber
                    )
                }
            }

            state.error?.let { err ->
                StudioCard(
                    containerColor = StudioRoseContainer,
                    borderColor = StudioRose.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            Button(
                onClick = { viewModel.saveAsReady() },
                enabled = !state.isSaving && state.title.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("save_ready_button")
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (state.isSaving) "Saving…" else "Save & Mark READY")
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    // Date Picker Dialog
    if (showDatePicker) {
        val initialDateMillis = state.scheduledPublishAt ?: System.currentTimeMillis()
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pendingPickedDateUtcMillis = datePickerState.selectedDateMillis ?: initialDateMillis
                    showDatePicker = false
                    showTimePicker = true
                }) { Text("Next") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    // Time Picker Dialog
    if (showTimePicker) {
        val baseInstant = Instant.ofEpochMilli(state.scheduledPublishAt ?: (System.currentTimeMillis() + 30 * 60_000L))
        val baseZdt = baseInstant.atZone(istZone)
        val timePickerState = rememberTimePickerState(
            initialHour = baseZdt.hour,
            initialMinute = baseZdt.minute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Select Publish Time (IST)") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(onClick = {
                    val pickedDate = Instant.ofEpochMilli(pendingPickedDateUtcMillis ?: System.currentTimeMillis())
                        .atZone(ZoneId.of("UTC"))
                        .toLocalDate()
                    val combinedIst = ZonedDateTime.of(
                        pickedDate,
                        LocalTime.of(timePickerState.hour, timePickerState.minute),
                        istZone
                    )
                    viewModel.setCustomSchedule(combinedIst.toInstant().toEpochMilli())
                    showTimePicker = false
                }) { Text("Set Slot") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            }
        )
    }

    // Save Template Dialog
    if (showSaveTemplateDialog) {
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Save Reusable Template") },
            text = {
                OutlinedTextField(
                    value = templateNameInput,
                    onValueChange = { templateNameInput = it },
                    label = { Text("Template Name") },
                    placeholder = { Text("e.g., Daily Facts, Tech Tip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.saveCurrentAsTemplate(templateNameInput)
                    showSaveTemplateDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveTemplateDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Confirm Reset to Default Template (never overwrite individual edits without asking)
    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Reset to Default Template?") },
            text = {
                Text("This video has individually edited metadata. Replace it with your saved Default Template?")
            },
            confirmButton = {
                Button(onClick = {
                    showResetConfirmDialog = false
                    viewModel.resetToDefaultTemplate()
                }) { Text("Replace") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) { Text("Keep Edits") }
            }
        )
    }
}
