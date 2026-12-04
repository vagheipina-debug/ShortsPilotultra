package com.shortspilot.ui.schedule

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    viewModel: ScheduleViewModel
) {
    val slots by viewModel.slots.collectAsState()
    var editingSlot by remember { mutableStateOf<ScheduleSlotEntity?>(null) }

    val enabledCount = remember(slots) { slots.count { it.isEnabled } }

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
                        Text("Upload Scheduler", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "$enabledCount of ${slots.size} daily IST slots active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "schedule_info") {
                StudioCard(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    borderColor = StudioSecondary.copy(alpha = 0.35f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = StudioSecondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "India Standard Time (Asia/Kolkata)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Videos upload as Private with scheduled publishAt timestamps across up to 3 Shorts per day.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(slots, key = { it.id }) { slot ->
                val formatted24 = String.format(Locale.US, "%02d:%02d", slot.hour, slot.minute)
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
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = slotIcon,
                                        contentDescription = null,
                                        tint = if (slot.isEnabled) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = slot.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    StudioStatusPill(
                                        label = if (slot.isEnabled) "ACTIVE" else "PAUSED",
                                        textColor = if (slot.isEnabled) StudioEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        backgroundColor = if (slot.isEnabled) StudioEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        leadingDot = false
                                    )
                                }
                                Text(
                                    text = "$formatted12 IST ($formatted24)",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (slot.isEnabled) StudioSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Tap card to change time",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

    editingSlot?.let { slot ->
        val pickerState = rememberTimePickerState(
            initialHour = slot.hour,
            initialMinute = slot.minute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { editingSlot = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Edit ${slot.label} Slot (IST)") },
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
