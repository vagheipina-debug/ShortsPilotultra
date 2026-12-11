package com.shortspilot.ui.schedule

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.ui.components.PlatformBadge
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioEmptyState
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.components.VideoStatusBadge
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoUriHelper
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val istZone: ZoneId = ZoneId.of("Asia/Kolkata")
private val dayHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy")
private val slotTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("hh:mm a 'IST'").withZone(istZone)

private enum class ScheduleTab { UPCOMING, SLOTS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    viewModel: ScheduleViewModel,
    onOpenMetadata: (Long) -> Unit = {}
) {
    val slots by viewModel.slots.collectAsState()
    val scheduledVideos by viewModel.scheduledVideos.collectAsState()
    val context = LocalContext.current

    var activeTab by remember { mutableStateOf(ScheduleTab.UPCOMING) }
    var editingSlot by remember { mutableStateOf<ScheduleSlotEntity?>(null) }
    var reschedulingVideo by remember { mutableStateOf<QueuedVideoEntity?>(null) }
    var showAddSlotDialog by remember { mutableStateOf(false) }

    val enabledCount = remember(slots) { slots.count { it.isEnabled } }
    val groupedUpcoming = remember(scheduledVideos) {
        scheduledVideos.groupBy { video ->
            Instant.ofEpochMilli(video.scheduledPublishAt ?: System.currentTimeMillis())
                .atZone(istZone)
                .toLocalDate()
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
                        Text("Schedule", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${scheduledVideos.size} upcoming • $enabledCount daily slot(s) active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (activeTab == ScheduleTab.SLOTS) {
                        TextButton(
                            onClick = { showAddSlotDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("add_schedule_slot_fab")
                        ) {
                            Icon(Icons.Rounded.AddAlarm, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Slot")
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
            item(key = "schedule_tab_switcher") {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_tab_selector")
                ) {
                    SegmentedButton(
                        selected = activeTab == ScheduleTab.UPCOMING,
                        onClick = { activeTab = ScheduleTab.UPCOMING },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) {
                        Text("Upcoming (${scheduledVideos.size})", maxLines = 1)
                    }
                    SegmentedButton(
                        selected = activeTab == ScheduleTab.SLOTS,
                        onClick = { activeTab = ScheduleTab.SLOTS },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) {
                        Text("Daily Slots ($enabledCount)", maxLines = 1)
                    }
                }
            }

            if (activeTab == ScheduleTab.UPCOMING) {
                if (groupedUpcoming.isEmpty()) {
                    item(key = "empty_upcoming") {
                        StudioEmptyState(
                            icon = Icons.Rounded.CalendarMonth,
                            title = "No scheduled uploads yet",
                            subtitle = "Add YouTube Shorts or schedule Instagram Reels to see your upcoming calendar timeline here.",
                            actionLabel = "Configure Daily Slots",
                            onAction = { activeTab = ScheduleTab.SLOTS },
                            accentColor = StudioSecondary
                        )
                    }
                } else {
                    groupedUpcoming.forEach { (date, videosForDate) ->
                        item(key = "day_header_$date") {
                            val today = LocalDate.now(istZone)
                            val label = when (date) {
                                today -> "Today • ${dayHeaderFormatter.format(date)}"
                                today.plusDays(1) -> "Tomorrow • ${dayHeaderFormatter.format(date)}"
                                else -> dayHeaderFormatter.format(date)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StudioSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                StudioStatusPill(
                                    label = "${videosForDate.size} upload${if (videosForDate.size > 1) "s" else ""}",
                                    textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    leadingDot = false
                                )
                            }
                        }

                        items(videosForDate, key = { "sched_${it.id}" }) { video ->
                            ScheduledUploadCard(
                                video = video,
                                onEdit = { onOpenMetadata(video.id) },
                                onReschedule = { reschedulingVideo = video },
                                onCancelSchedule = { viewModel.cancelScheduledVideo(context, video) }
                            )
                        }
                    }
                }
            } else {
                item(key = "schedule_info") {
                    StudioCard(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        borderColor = StudioSecondary.copy(alpha = 0.35f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = StudioSecondary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Daily Upload Overview (IST)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Active slots auto-assign publish timestamps in Asia/Kolkata up to 90 days ahead.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                items(slots, key = { it.id }) { slot ->
                    val formatted12 = format12Hour(slot.hour, slot.minute)
                    val slotIcon = when {
                        slot.hour < 12 -> Icons.Rounded.WbSunny
                        slot.hour < 17 -> Icons.Rounded.LightMode
                        else -> Icons.Rounded.NightsStay
                    }

                    StudioCard(
                        onClick = { editingSlot = slot },
                        borderColor = if (slot.isEnabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("slot_card_${slot.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (slot.isEnabled) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    modifier = Modifier.size(46.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = slotIcon,
                                            contentDescription = null,
                                            tint = if (slot.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = slot.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "$formatted12 IST",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = if (slot.isEnabled) StudioSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (slots.size > 1) {
                                    IconButton(
                                        onClick = { viewModel.deleteSlot(slot.id) },
                                        modifier = Modifier.testTag("delete_slot_${slot.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete slot",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = slot.isEnabled,
                                    onCheckedChange = { viewModel.toggleSlot(slot.id, it) },
                                    modifier = Modifier.testTag("slot_switch_${slot.id}")
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingSlot?.let { slot ->
        val pickerState = rememberTimePickerState(initialHour = slot.hour, initialMinute = slot.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { editingSlot = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Edit ${slot.label} (IST)") },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateSlotTime(slot, pickerState.hour, pickerState.minute)
                    editingSlot = null
                }) { Text("Save Time") }
            },
            dismissButton = {
                TextButton(onClick = { editingSlot = null }) { Text("Cancel") }
            }
        )
    }

    reschedulingVideo?.let { video ->
        RescheduleDialog(
            initialMillis = video.scheduledPublishAt ?: (System.currentTimeMillis() + 3_600_000L),
            onDismiss = { reschedulingVideo = null },
            onConfirm = { newMillis ->
                viewModel.rescheduleVideo(context, video, newMillis)
                reschedulingVideo = null
            }
        )
    }

    if (showAddSlotDialog) {
        var labelInput by remember { mutableStateOf("Slot #${slots.size + 1}") }
        val pickerState = rememberTimePickerState(initialHour = 18, initialMinute = 0, is24Hour = false)
        AlertDialog(
            onDismissRequest = { showAddSlotDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Add Daily IST Slot") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("Slot Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TimePicker(state = pickerState)
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addSlot(pickerState.hour, pickerState.minute, labelInput)
                    showAddSlotDialog = false
                }) { Text("Add Slot") }
            },
            dismissButton = {
                TextButton(onClick = { showAddSlotDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ScheduledUploadCard(
    video: QueuedVideoEntity,
    onEdit: () -> Unit,
    onReschedule: () -> Unit,
    onCancelSchedule: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = video.uri) {
        value = VideoUriHelper.loadCachedThumbnail(context, video.uri)
    }

    StudioCard(
        onClick = onEdit,
        contentPadding = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(68.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = "Scheduled video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.SmartDisplay, contentDescription = null, tint = StudioPrimary)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoStatusBadge(status = video.status)
                    PlatformBadge(isYouTube = video.uploadToYouTube, isInstagram = video.uploadToInstagram)
                }
                Text(
                    text = video.title?.takeIf { it.isNotBlank() } ?: video.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                video.scheduledPublishAt?.let { millis ->
                    Text(
                        text = slotTimeFormatter.format(Instant.ofEpochMilli(millis)),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = StudioSecondary
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onReschedule,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
            ) {
                Icon(Icons.Rounded.EventRepeat, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reschedule")
            }
            OutlinedButton(
                onClick = onCancelSchedule,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = StudioRose),
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text("Cancel")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RescheduleDialog(
    initialMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initialZoned = remember(initialMillis) { Instant.ofEpochMilli(initialMillis).atZone(istZone) }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    val timePickerState = rememberTimePickerState(
        initialHour = initialZoned.hour,
        initialMinute = initialZoned.minute,
        is24Hour = false
    )
    var step by remember { mutableIntStateOf(0) }

    if (step == 0) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { Button(onClick = { step = 1 }) { Text("Next: Time") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
        ) {
            DatePicker(state = datePickerState)
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Pick Publish Time (IST)") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                Button(onClick = {
                    val dateMillis = datePickerState.selectedDateMillis ?: initialMillis
                    val pickedDate = Instant.ofEpochMilli(dateMillis).atZone(ZoneId.of("UTC")).toLocalDate()
                    val pickedTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                    val targetMillis = ZonedDateTime.of(pickedDate, pickedTime, istZone).toInstant().toEpochMilli()
                    onConfirm(targetMillis)
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { step = 0 }) { Text("Back") }
            }
        )
    }
}

private fun format12Hour(hour: Int, minute: Int): String {
    val amPm = if (hour < 12) "AM" else "PM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return String.format(Locale.US, "%02d:%02d %s", h12, minute, amPm)
}
