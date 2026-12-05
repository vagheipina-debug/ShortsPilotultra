package com.shortspilot.ui.connect

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shortspilot.ui.components.ChannelAvatar
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioSectionHeader
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeConnectScreen(
    viewModel: YouTubeConnectViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showSetupChecklist by remember { mutableStateOf(false) }

    val authLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        viewModel.onResolutionResult(context, activityResult.resultCode, activityResult.data)
    }

    LaunchedEffect(uiState.pendingResolution) {
        val pendingIntent = uiState.pendingResolution ?: return@LaunchedEffect
        viewModel.consumeResolutionIntent()
        val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
        authLauncher.launch(request)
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
                    Text(
                        text = "YouTube Connection",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("connect_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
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
            // Hero Channel Status Card
            StudioCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                borderColor = when {
                    settings.authNeedsReauth -> StudioAmber.copy(alpha = 0.55f)
                    settings.isYouTubeConnected -> StudioEmerald.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ChannelAvatar(
                        avatarUrl = settings.connectedChannelAvatarUrl,
                        channelName = settings.connectedChannelName,
                        size = 64.dp,
                        borderColor = when {
                            settings.authNeedsReauth -> StudioAmber
                            settings.isYouTubeConnected -> StudioEmerald
                            else -> MaterialTheme.colorScheme.outline
                        }
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        when {
                            settings.authNeedsReauth -> StudioStatusPill(
                                label = "RECONNECT NEEDED",
                                textColor = StudioAmber,
                                backgroundColor = StudioAmberContainer
                            )
                            settings.isYouTubeConnected -> StudioStatusPill(
                                label = "CONNECTED",
                                textColor = StudioEmerald,
                                backgroundColor = StudioEmeraldContainer
                            )
                            else -> StudioStatusPill(
                                label = "NOT CONNECTED",
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        }

                        Text(
                            text = settings.connectedChannelName
                                ?: if (settings.isYouTubeConnected) "YouTube Channel" else "No YouTube Channel Linked",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (!settings.connectedEmail.isNullOrBlank()) {
                            Text(
                                text = settings.connectedEmail!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = "Authorize with Google Identity Services to upload & schedule Shorts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!settings.connectedChannelId.isNullOrBlank()) {
                            Text(
                                text = "ID: ${settings.connectedChannelId}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                if (uiState.isBusy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = uiState.busyMessage ?: "Working…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (!settings.isYouTubeConnected || settings.authNeedsReauth) {
                    Button(
                        onClick = { viewModel.startAuthorization(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("connect_youtube_primary_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (settings.authNeedsReauth) {
                                "Reconnect Google & YouTube"
                            } else {
                                "Connect Google & YouTube"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.refreshChannel() },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("refresh_channel_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh")
                        }
                        OutlinedButton(
                            onClick = { showDisconnectDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("disconnect_youtube_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Disconnect")
                        }
                    }
                }
            }

            // Error Feedback Banner
            AnimatedVisibility(visible = !uiState.errorMessage.isNullOrBlank()) {
                StudioCard(
                    containerColor = StudioRoseContainer,
                    borderColor = StudioRose.copy(alpha = 0.6f),
                    modifier = Modifier.testTag("connect_error_card")
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Authorization error",
                            tint = StudioRose
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Authorization Failed",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = uiState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Success Feedback Banner
            AnimatedVisibility(visible = !uiState.successMessage.isNullOrBlank()) {
                StudioCard(
                    containerColor = StudioEmeraldContainer,
                    borderColor = StudioEmerald.copy(alpha = 0.5f)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = StudioEmerald
                        )
                        Text(
                            text = uiState.successMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Live Installed App Signing Fingerprint Card (zero guesswork for Google Cloud OAuth Client!)
            StudioCard {
                StudioSectionHeader(
                    title = "Installed App Signing Identity",
                    subtitle = "Must match your Android OAuth Client in Google Cloud",
                    icon = Icons.Rounded.Fingerprint
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StudioBackground,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Package Name",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = uiState.installedPackageName,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = "Installed APK SHA-1",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = uiState.installedApkSha1,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioTertiary
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ShortsPilot SHA-1", uiState.installedApkSha1))
                        scope.launch { snackbarHostState.showSnackbar("Copied installed APK SHA-1") }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("copy_sha1_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Copy Installed SHA-1")
                }
            }

            // Permissions & Security Card
            StudioCard {
                StudioSectionHeader(
                    title = "Authorized YouTube Permissions",
                    subtitle = "Minimum required scopes — no passwords stored",
                    icon = Icons.Rounded.Security
                )
                Spacer(Modifier.height(14.dp))
                PermissionScopeRow(
                    title = "Upload Shorts to your channel",
                    scope = "youtube.upload",
                    detail = "Creates private scheduled videos and optional custom thumbnails."
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                PermissionScopeRow(
                    title = "Read channel name & avatar",
                    scope = "youtube.readonly",
                    detail = "Displays your active channel profile inside ShortsPilot."
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                PermissionScopeRow(
                    title = "Identify Google account email",
                    scope = "userinfo.email",
                    detail = "Confirms which Google account owns the linked YouTube channel."
                )
            }

            // Google Cloud Setup Diagnostic Card
            StudioCard(
                onClick = { showSetupChecklist = !showSetupChecklist },
                modifier = Modifier.testTag("cloud_setup_checklist_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = StudioTertiary
                        )
                        Column {
                            Text(
                                text = "Google Cloud Console Checklist",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Required once per project to avoid Error 10 / 28444 / 12500 / 403",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        imageVector = if (showSetupChecklist) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showSetupChecklist) "Collapse checklist" else "Expand checklist",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showSetupChecklist) {
                    Column(
                        modifier = Modifier.padding(top = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ChecklistStep("1. Enable YouTube Data API v3 in APIs & Services -> Library.")
                        ChecklistStep("2. Configure Google Auth Platform -> Audience (External) and add your Gmail under Test Users.")
                        ChecklistStep("3. Create an Android OAuth 2.0 Client ID matching the exact Package Name and Installed APK SHA-1 shown above.")
                        ChecklistStep("4. Ensure the signed-in Google account already has a YouTube channel created.")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Disconnect YouTube Channel?") },
            text = {
                Text(
                    "ShortsPilot will revoke its active Google authorization token and pause scheduled uploads until you reconnect.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDisconnectDialog = false
                        viewModel.disconnectAccount()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Disconnect")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PermissionScopeRow(
    title: String,
    scope: String,
    detail: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = scope,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily
                ),
                color = StudioTertiary
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ChecklistStep(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
