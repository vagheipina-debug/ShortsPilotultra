package com.shortspilot.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.shortspilot.BuildConfig
import com.shortspilot.ui.components.ChannelAvatar
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioSectionHeader
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.theme.*
import com.shortspilot.util.VideoUriHelper
import kotlinx.coroutines.launch

private val NICHE_OPTIONS = listOf("General", "AI Storytelling", "Tech", "Facts", "Motivation", "Finance")
private val LANGUAGE_OPTIONS = listOf("English", "Hindi", "Gujarati", "Hinglish")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenConnect: () -> Unit,
    onOpenInstagramConnect: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val overwriteConfirmation by viewModel.overwriteConfirmation.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var defaultTitleInput by remember(settings.defaultTemplateTitle) { mutableStateOf(settings.defaultTemplateTitle) }
    var defaultDescInput by remember(settings.defaultTemplateDescription) { mutableStateOf(settings.defaultTemplateDescription) }
    var defaultTagsInput by remember(settings.defaultTemplateHashtags) { mutableStateOf(settings.defaultTemplateHashtags) }

    var workerUrlInput by remember(settings.workerBaseUrl) { mutableStateOf(settings.workerBaseUrl) }
    var workerSecretInput by remember(settings.workerAppSecret) { mutableStateOf(settings.workerAppSecret) }
    var showSecret by remember { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeStatusMessage()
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
                        Text("Settings", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Modes, templates, account & diagnostics",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
            // SECTION: ACCOUNT
            SettingsGroupLabel("ACCOUNT")

            // 1. YouTube Channel Connection Card (opens dedicated Connect screen)
            StudioCard(
                onClick = onOpenConnect,
                borderColor = when {
                    settings.authNeedsReauth -> StudioAmber.copy(alpha = 0.6f)
                    settings.isYouTubeConnected -> StudioEmerald.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_youtube_connect_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ChannelAvatar(
                        avatarUrl = settings.connectedChannelAvatarUrl,
                        channelName = settings.connectedChannelName,
                        size = 50.dp,
                        borderColor = when {
                            settings.authNeedsReauth -> StudioAmber
                            settings.isYouTubeConnected -> StudioEmerald
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "YouTube Channel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = settings.connectedChannelName ?: "Connect Google & YouTube",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                settings.authNeedsReauth -> "Session expired — tap to reconnect"
                                settings.isYouTubeConnected -> settings.connectedEmail ?: "Authorized via Google Identity"
                                else -> "Manage OAuth sign-in & channel permissions"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settings.authNeedsReauth) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StudioStatusPill(
                        label = when {
                            settings.authNeedsReauth -> "REAUTH"
                            settings.isYouTubeConnected -> "LINKED"
                            else -> "SETUP"
                        },
                        textColor = when {
                            settings.authNeedsReauth -> StudioAmber
                            settings.isYouTubeConnected -> StudioEmerald
                            else -> MaterialTheme.colorScheme.primary
                        },
                        backgroundColor = when {
                            settings.authNeedsReauth -> StudioAmberContainer
                            settings.isYouTubeConnected -> StudioEmeraldContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                        leadingDot = false
                    )
                }
            }

            // 1b. Instagram Account Connection Card (mirrors YouTube Channel)
            StudioCard(
                onClick = onOpenInstagramConnect,
                borderColor = when {
                    settings.instagramNeedsReauth -> StudioAmber.copy(alpha = 0.6f)
                    settings.isInstagramConnected -> StudioEmerald.copy(alpha = 0.45f)
                    else -> StudioSecondary.copy(alpha = 0.45f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_instagram_connect_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ChannelAvatar(
                        avatarUrl = settings.instagramAvatarUrl,
                        channelName = settings.instagramUsername ?: "IG",
                        size = 50.dp,
                        borderColor = when {
                            settings.instagramNeedsReauth -> StudioAmber
                            settings.isInstagramConnected -> StudioEmerald
                            else -> StudioSecondary
                        }
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Instagram Account",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = settings.instagramUsername?.let { "@$it" } ?: "Connect Instagram Account",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                settings.instagramNeedsReauth -> "Session expired — tap to reconnect"
                                settings.isInstagramConnected -> settings.instagramAccountType ?: "Linked for Instagram Reels"
                                else -> "Link Creator/Business account for Reels publishing"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settings.instagramNeedsReauth) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StudioStatusPill(
                        label = when {
                            settings.instagramNeedsReauth -> "REAUTH"
                            settings.isInstagramConnected -> "LINKED"
                            else -> "SETUP"
                        },
                        textColor = when {
                            settings.instagramNeedsReauth -> StudioAmber
                            settings.isInstagramConnected -> StudioEmerald
                            else -> StudioSecondary
                        },
                        backgroundColor = when {
                            settings.instagramNeedsReauth -> StudioAmberContainer
                            settings.isInstagramConnected -> StudioEmeraldContainer
                            else -> StudioSecondaryContainer
                        },
                        leadingDot = false
                    )
                }
            }

            // SECTION: APPEARANCE
            SettingsGroupLabel("APPEARANCE")

            StudioCard {
                StudioSectionHeader(
                    title = "Theme",
                    subtitle = "Choose dark studio, light, or system appearance",
                    icon = Icons.Rounded.Palette,
                    iconTint = StudioSecondary,
                    iconContainerColor = StudioSecondaryContainer
                )
                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("theme_mode_selector")
                ) {
                    val options = listOf("dark" to "Dark", "light" to "Light", "system" to "System")
                    options.forEachIndexed { idx, (key, label) ->
                        SegmentedButton(
                            selected = settings.themeMode == key,
                            onClick = { viewModel.setThemeMode(key) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                            modifier = Modifier.testTag("theme_mode_$key")
                        ) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }

            // SECTION: UPLOAD SETTINGS
            SettingsGroupLabel("UPLOAD SETTINGS")

            // 2. Metadata Mode Card (Default Mode No AI vs Optional AI Mode)
            StudioCard {
                StudioSectionHeader(
                    title = "Metadata Mode",
                    subtitle = if (settings.aiModeEnabled) {
                        "AI Mode enabled — Gemini keyframes assistant active"
                    } else {
                        "Default Mode (No AI) — zero AI API calls, no keys needed"
                    },
                    icon = Icons.Rounded.AutoAwesome
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ModeOptionCard(
                        title = "Default (No AI)",
                        subtitle = "Manual & templates",
                        selected = !settings.aiModeEnabled,
                        onClick = { viewModel.setAiModeEnabled(false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_default_button")
                    )
                    ModeOptionCard(
                        title = "AI Mode",
                        subtitle = "Optional Gemini proxy",
                        selected = settings.aiModeEnabled,
                        onClick = { viewModel.setAiModeEnabled(true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_ai_button")
                    )
                }
            }

            // 3. Reuse Metadata Across All Videos (Default Template + Apply to All)
            StudioCard {
                StudioSectionHeader(
                    title = "Reuse Metadata Across Videos",
                    subtitle = "Works independently of AI Mode and persists offline",
                    icon = Icons.Rounded.AutoAwesomeMotion
                )
                Spacer(Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Apply Same Metadata to All Videos",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Auto-fills queued & newly picked Shorts without overwriting custom edits.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = settings.applySameMetadataToAll,
                            onCheckedChange = { checked ->
                                viewModel.requestToggleApplyToAll(
                                    enabled = checked,
                                    title = defaultTitleInput,
                                    description = defaultDescInput,
                                    hashtags = defaultTagsInput
                                )
                            },
                            modifier = Modifier.testTag("apply_to_all_switch")
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = defaultTitleInput,
                    onValueChange = { defaultTitleInput = it },
                    label = { Text("Default Title") },
                    placeholder = { Text("Title reused across videos") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("default_title_input")
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = defaultDescInput,
                    onValueChange = { defaultDescInput = it },
                    label = { Text("Default Description") },
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("default_description_input")
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = defaultTagsInput,
                    onValueChange = { defaultTagsInput = it },
                    label = { Text("Default Hashtags") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("default_hashtags_input")
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.requestSaveDefaultTemplate(
                                title = defaultTitleInput,
                                description = defaultDescInput,
                                hashtags = defaultTagsInput
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("save_default_template_button")
                    ) {
                        Text("Save Template")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.requestResetQueueToDefault(
                                title = defaultTitleInput,
                                description = defaultDescInput,
                                hashtags = defaultTagsInput
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("reset_queue_template_button")
                    ) {
                        Text("Reset Queue")
                    }
                }
            }

            // 4. Optional AI Mode Settings (shown only when AI Mode is ON)
            AnimatedVisibility(visible = settings.aiModeEnabled) {
                StudioCard(borderColor = StudioTertiary.copy(alpha = 0.45f)) {
                    StudioSectionHeader(
                        title = "AI Mode (Cloudflare Worker)",
                        subtitle = "Optional Gemini proxy configuration",
                        icon = Icons.Rounded.SmartToy
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = workerUrlInput,
                        onValueChange = { workerUrlInput = it },
                        label = { Text("Worker Base URL") },
                        placeholder = { Text("https://shortspilot-proxy.workers.dev") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("worker_url_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = workerSecretInput,
                        onValueChange = { workerSecretInput = it },
                        label = { Text("Worker App Secret") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showSecret = !showSecret }) {
                                Icon(
                                    imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showSecret) "Hide secret" else "Show secret"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("worker_secret_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.saveWorkerConfig(workerUrlInput, workerSecretInput) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("save_worker_config_button")
                    ) {
                        Text("Save Worker Config")
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Default Niche",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(NICHE_OPTIONS) { niche ->
                            FilterChip(
                                selected = settings.defaultNiche == niche,
                                onClick = { viewModel.setDefaultNiche(niche) },
                                label = { Text(niche) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Default Language",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LANGUAGE_OPTIONS) { lang ->
                            FilterChip(
                                selected = settings.defaultLanguage == lang,
                                onClick = { viewModel.setDefaultLanguage(lang) },
                                label = { Text(lang) }
                            )
                        }
                    }
                }
            }

            // 5. Upload & Scheduling Preferences
            StudioCard {
                StudioSectionHeader(
                    title = "Upload Preferences",
                    subtitle = "Network and daily cadence safeguards",
                    icon = Icons.Rounded.CloudSync
                )
                Spacer(Modifier.height(12.dp))

                SettingsSwitchRow(
                    title = "Wi-Fi Only Uploads",
                    subtitle = "Prevents large Shorts uploads on metered mobile data",
                    checked = settings.wifiOnlyUpload,
                    onCheckedChange = viewModel::setWifiOnly,
                    testTag = "wifi_only_switch"
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                SettingsSwitchRow(
                    title = "Auto-Schedule Next IST Slot",
                    subtitle = "Automatically picks the next open IST publish time",
                    checked = settings.autoScheduleEnabled,
                    onCheckedChange = viewModel::setAutoSchedule,
                    testTag = "auto_schedule_switch"
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                SettingsSwitchRow(
                    title = "Auto-Select Instagram Reels",
                    subtitle = "Automatically include Instagram Reels when adding new videos",
                    checked = settings.instagramAutoCrosspost,
                    onCheckedChange = viewModel::setInstagramAutoCrosspost,
                    testTag = "instagram_crosspost_switch"
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Daily Upload Limit",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Maximum Shorts scheduled per day (up to 50)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { viewModel.setDailyLimit((settings.dailyUploadLimit - 1).coerceAtLeast(1)) },
                            modifier = Modifier.testTag("daily_limit_minus")
                        ) {
                            Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "Decrease daily limit")
                        }
                        Text(
                            text = "${settings.dailyUploadLimit}",
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioSecondary
                        )
                        IconButton(
                            onClick = { viewModel.setDailyLimit((settings.dailyUploadLimit + 1).coerceAtMost(50)) },
                            modifier = Modifier.testTag("daily_limit_plus")
                        ) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Increase daily limit")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(3, 6, 10, 20, 50)) { preset ->
                        FilterChip(
                            selected = settings.dailyUploadLimit == preset,
                            onClick = { viewModel.setDailyLimit(preset) },
                            label = { Text("$preset / day") },
                            modifier = Modifier.testTag("daily_limit_preset_$preset")
                        )
                    }
                }
            }

            // SECTION: GENERAL
            SettingsGroupLabel("GENERAL")

            StudioCard {
                StudioSectionHeader(
                    title = "Notifications, Storage & App Info",
                    subtitle = "Background upload alerts, local cache & version",
                    icon = Icons.Rounded.Info,
                    iconTint = StudioTertiary,
                    iconContainerColor = StudioTertiaryContainer
                )
                Spacer(Modifier.height(12.dp))

                val notificationsEnabled = remember(context) {
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Upload Notifications", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (notificationsEnabled) "Enabled for live progress & auth alerts" else "Disabled in Android system settings",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Manage") }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)

                var cacheBytes by remember { mutableLongStateOf(viewModel.computeTrimmedCacheBytes()) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local Trimmed Cache", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${VideoUriHelper.formatFileSize(cacheBytes)} used by locally trimmed clips",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = {
                            viewModel.clearTrimmedCache()
                            cacheBytes = viewModel.computeTrimmedCacheBytes()
                        },
                        enabled = cacheBytes > 0L,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Clear") }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ShortsPilot", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Official YouTube Data API v3 & Meta Reels Graph API",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StudioStatusPill(
                        label = "v${BuildConfig.VERSION_NAME}",
                        textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        leadingDot = false
                    )
                }
            }

            // 6. In-App Debug Log Viewer & Support
            StudioCard {
                StudioSectionHeader(
                    title = "Diagnostic Logs & Help",
                    subtitle = "Auth, upload progress & HTTP events (tokens never logged)",
                    icon = Icons.Rounded.Terminal
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("ShortsPilot Logs", viewModel.getLogsText()))
                            scope.launch { snackbarHostState.showSnackbar("Copied ${logs.size} log lines") }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("copy_logs_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Logs")
                    }
                    OutlinedButton(
                        onClick = { viewModel.clearLogs() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_logs_button")
                    ) {
                        Text("Clear")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StudioBackground,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val previewLines = logs.takeLast(25)
                    Text(
                        text = if (previewLines.isEmpty()) {
                            "No diagnostic events yet."
                        } else {
                            previewLines.joinToString("\n")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    // Overwrite Protection Dialog — NEVER overwrite individually edited metadata without asking
    overwriteConfirmation?.let { confirmation ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissOverwriteConfirmation() },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Keep Individually Edited Videos?") },
            text = {
                Text(
                    "${confirmation.customEditedCount} queued video(s) have individually edited metadata. " +
                        "Do you want to keep those edits or overwrite all queued videos with your Default Template?"
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmOverwriteDecision(overwriteCustomEdited = false) },
                    modifier = Modifier.testTag("keep_custom_edits_button")
                ) {
                    Text("Keep Custom Edits")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.confirmOverwriteDecision(overwriteCustomEdited = true) },
                    modifier = Modifier.testTag("overwrite_all_button")
                ) {
                    Text("Overwrite All", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

@Composable
private fun ModeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SettingsGroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}
