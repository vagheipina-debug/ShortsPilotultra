package com.shortspilot.ui.metadata

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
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
    val context = LocalContext.current

    val istZone = remember { ZoneId.of("Asia/Kolkata") }
    val istFormatter = remember {
        DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a 'IST'").withZone(istZone)
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var pendingPickedDate by remember { mutableStateOf<LocalDate?>(null) }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Metadata & AI") },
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

            Text(
                text = "AI defaults: ${state.defaultNiche} • ${state.defaultLanguage} (change in Settings)",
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
