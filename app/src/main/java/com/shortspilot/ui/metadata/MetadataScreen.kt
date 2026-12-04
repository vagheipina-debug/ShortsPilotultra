package com.shortspilot.ui.metadata

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shortspilot.data.local.entity.MetadataTemplateEntity
import com.shortspilot.util.VideoUriHelper
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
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
        DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a 'IST'").withZone(istZone)
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var pendingPickedDate by remember { mutableStateOf<LocalDate?>(null) }

    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var newTemplateName by remember { mutableStateOf("") }

    var pendingTemplateToApply by remember { mutableStateOf<MetadataTemplateEntity?>(null) }
    var showConfirmResetDefaultDialog by remember { mutableStateOf(false) }

    val thumbnailPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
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
        state.infoMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeInfoMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(if (state.aiModeEnabled) "Metadata & AI" else "Edit Metadata")
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("metadata_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.video?.let { video ->
                Text(
                    text = "${video.displayName} • ${video.durationMs / 1000}s",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (state.aiModeEnabled) {
                Text(
                    text = "AI Mode: ${state.defaultNiche} • ${state.defaultLanguage} (change in Settings)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = viewModel::generateWithGemini,
                    enabled = !state.isGenerating && state.video != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_gemini_button")
                ) {
                    if (state.isGenerating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Analyzing Keyframes...")
                    } else {
                        Text("Generate with Gemini")
                    }
                }
            } else if (state.title.isBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Default Mode (No AI): Enter your title, description, and hashtags below, or apply a saved template before scheduling.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            state.error?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::updateTitle,
                label = { Text("Title (${state.title.length}/60)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("metadata_title_input")
            )

            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::updateDescription,
                label = { Text("Description") },
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("metadata_description_input")
            )

            OutlinedTextField(
                value = state.hashtags,
                onValueChange = viewModel::updateHashtags,
                label = { Text("Hashtags") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("metadata_hashtags_input")
            )

            // Reusable Metadata Templates & Reset to Default Template Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Metadata Templates",
                        style = MaterialTheme.typography.titleSmall
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                newTemplateName = ""
                                showSaveTemplateDialog = true
                            },
                            enabled = state.title.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_as_template_button")
                        ) {
                            Text("Save as Template")
                        }

                        if (state.hasDefaultTemplate) {
                            OutlinedButton(
                                onClick = {
                                    val hasUnsavedCustom = state.isCustomMetadata &&
                                        (state.title != state.defaultTemplateTitle ||
                                            state.description != state.defaultTemplateDescription ||
                                            state.hashtags != state.defaultTemplateHashtags)
                                    if (hasUnsavedCustom) {
                                        showConfirmResetDefaultDialog = true
                                    } else {
                                        viewModel.resetToDefaultTemplate()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("reset_default_template_button")
                            ) {
                                Text("Reset to Default")
                            }
                        }
                    }

                    if (savedTemplates.isEmpty()) {
                        Text(
                            text = "No saved templates yet. Enter metadata above and tap \"Save as Template\" to reuse it later.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        HorizontalDivider()
                        savedTemplates.forEach { template ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (state.isCustomMetadata && state.title.isNotBlank()) {
                                            pendingTemplateToApply = template
                                        } else {
                                            viewModel.applySavedTemplate(template)
                                        }
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = template.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = template.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        if (state.isCustomMetadata && state.title.isNotBlank()) {
                                            pendingTemplateToApply = template
                                        } else {
                                            viewModel.applySavedTemplate(template)
                                        }
                                    }
                                ) {
                                    Text("Use")
                                }
                                IconButton(
                                    onClick = { viewModel.deleteTemplate(template.id) }
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete template ${template.name}"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Manual Schedule Slot Override Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Publish Schedule (IST)",
                            style = MaterialTheme.typography.titleSmall
                        )
                        AssistChip(
                            onClick = { showDatePicker = true },
                            label = { Text(if (state.isManualScheduleOverride) "Custom" else "Auto") }
                        )
                    }

                    Text(
                        text = state.scheduledPublishAt?.let {
                            istFormatter.format(Instant.ofEpochMilli(it))
                        } ?: "No publish time assigned (stays private)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("change_schedule_button")
                        ) {
                            Icon(
                                Icons.Default.DateRange,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Change Slot")
                        }
                        if (state.isManualScheduleOverride) {
                            TextButton(
                                onClick = viewModel::resetToAutoSchedule,
                                modifier = Modifier.testTag("reset_auto_schedule_button")
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Auto")
                            }
                        }
                    }
                }
            }

            // Custom Thumbnail Card (Optional)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Custom Thumbnail (Optional)",
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (!state.thumbnailUri.isNullOrBlank()) {
                            IconButton(
                                onClick = { viewModel.setThumbnailUri(null) },
                                modifier = Modifier.testTag("remove_thumbnail_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Remove Thumbnail")
                            }
                        }
                    }

                    if (!state.thumbnailUri.isNullOrBlank()) {
                        AsyncImage(
                            model = Uri.parse(state.thumbnailUri),
                            contentDescription = "Selected custom thumbnail preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Text(
                            text = "Pick a JPEG or PNG image (max 2 MB) to upload as the YouTube thumbnail.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            thumbnailPicker.launch(arrayOf("image/jpeg", "image/png"))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pick_thumbnail_button")
                    ) {
                        Text(
                            if (state.thumbnailUri.isNullOrBlank()) "Pick Thumbnail Image"
                            else "Change Thumbnail Image"
                        )
                    }
                }
            }

            Button(
                onClick = viewModel::saveAsReady,
                enabled = !state.isSaving && state.title.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_ready_button")
            ) {
                Text(if (state.isSaving) "Saving..." else "Save & Mark Ready")
            }
        }
    }

    // Save Current Metadata as Named Template Dialog
    if (showSaveTemplateDialog) {
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            title = { Text("Save Metadata Template") },
            text = {
                OutlinedTextField(
                    value = newTemplateName,
                    onValueChange = { newTemplateName = it },
                    label = { Text("Template Name") },
                    placeholder = { Text("e.g. Daily Tech Short") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.saveCurrentAsTemplate(newTemplateName)
                        showSaveTemplateDialog = false
                    },
                    enabled = newTemplateName.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveTemplateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Confirm Overwrite Before Applying Saved Template
    pendingTemplateToApply?.let { template ->
        AlertDialog(
            onDismissRequest = { pendingTemplateToApply = null },
            title = { Text("Replace Edited Metadata?") },
            text = {
                Text("Applying \"${template.name}\" will replace your current title, description, and hashtags for this video.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.applySavedTemplate(template)
                        pendingTemplateToApply = null
                    }
                ) {
                    Text("Replace")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingTemplateToApply = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Confirm Overwrite Before Resetting to Default Template
    if (showConfirmResetDefaultDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmResetDefaultDialog = false },
            title = { Text("Reset to Default Template?") },
            text = {
                Text("This will replace your custom edits on this video with your saved Default Template.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetToDefaultTemplate()
                        showConfirmResetDefaultDialog = false
                    }
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmResetDefaultDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDatePicker) {
        val initialZoned = remember(state.scheduledPublishAt) {
            Instant.ofEpochMilli(state.scheduledPublishAt ?: (System.currentTimeMillis() + 3600_000L))
                .atZone(istZone)
        }
        val initialUtcDateMillis = remember(initialZoned) {
            initialZoned.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcDateMillis)

        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            pendingPickedDate = Instant.ofEpochMilli(selectedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            showDatePicker = false
                            showTimePicker = true
                        }
                    }
                ) {
                    Text("Next")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker && pendingPickedDate != null) {
        val currentZoned = remember(state.scheduledPublishAt) {
            Instant.ofEpochMilli(state.scheduledPublishAt ?: (System.currentTimeMillis() + 3600_000L))
                .atZone(istZone)
        }
        val timePickerState = rememberTimePickerState(
            initialHour = currentZoned.hour,
            initialMinute = currentZoned.minute,
            is24Hour = true
        )

        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Pick Publish Time (IST)") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val date = pendingPickedDate!!
                        val chosenInstant = ZonedDateTime.of(
                            date,
                            LocalTime.of(timePickerState.hour, timePickerState.minute),
                            istZone
                        ).toInstant()
                        viewModel.setCustomSchedule(chosenInstant.toEpochMilli())
                        showTimePicker = false
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
