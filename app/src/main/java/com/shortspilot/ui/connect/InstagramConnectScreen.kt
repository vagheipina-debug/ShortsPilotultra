package com.shortspilot.ui.connect

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import com.shortspilot.util.InstagramAuthHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstagramConnectScreen(
    viewModel: InstagramConnectViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showMetaChecklist by remember { mutableStateOf(true) }
    var appIdInput by remember(uiState.configuredAppId) { mutableStateOf(uiState.configuredAppId) }
    var redirectUriInput by remember(uiState.configuredRedirectUri) { mutableStateOf(uiState.configuredRedirectUri) }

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
                        text = "Instagram Connection",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("instagram_connect_back_button")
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
            // Hero Instagram Account Status Card
            StudioCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                borderColor = when {
                    settings.instagramNeedsReauth -> StudioAmber.copy(alpha = 0.55f)
                    settings.isInstagramConnected -> StudioEmerald.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ChannelAvatar(
                        avatarUrl = settings.instagramAvatarUrl,
                        channelName = settings.instagramUsername ?: "IG",
                        size = 64.dp,
                        borderColor = when {
                            settings.instagramNeedsReauth -> StudioAmber
                            settings.isInstagramConnected -> StudioEmerald
                            else -> StudioSecondary
                        }
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        when {
                            settings.instagramNeedsReauth -> StudioStatusPill(
                                label = "RECONNECT NEEDED",
                                textColor = StudioAmber,
                                backgroundColor = StudioAmberContainer
                            )
                            settings.isInstagramConnected -> StudioStatusPill(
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
                            text = settings.instagramUsername?.let { "@$it" }
                                ?: "No Instagram Account Linked",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = when {
                                !settings.instagramDisplayName.isNullOrBlank() ->
                                    "${settings.instagramDisplayName} • ${settings.instagramAccountType ?: "Professional"}"
                                settings.isInstagramConnected ->
                                    settings.instagramAccountType ?: "Creator / Business Account"
                                else ->
                                    "Link an Instagram Creator or Business account to publish Reels alongside YouTube Shorts."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (!settings.instagramUserId.isNullOrBlank()) {
                            Text(
                                text = "IG ID: ${settings.instagramUserId}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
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
                            color = StudioSecondary
                        )
                        Text(
                            text = uiState.busyMessage ?: "Connecting…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (!settings.isInstagramConnected || settings.instagramNeedsReauth) {
                    Button(
                        onClick = { viewModel.startAuthorization(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("connect_instagram_primary_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (settings.instagramNeedsReauth) {
                                "Reconnect Instagram Account"
                            } else {
                                "Connect Instagram Account"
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
                            onClick = { viewModel.refreshProfile() },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("refresh_instagram_button"),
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
                                .testTag("disconnect_instagram_button"),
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
                    modifier = Modifier.testTag("instagram_connect_error_card")
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Instagram authorization error",
                            tint = StudioRose
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Instagram Authorization Failed",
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

            // Live Meta OAuth Configuration Card (Public App ID + Worker Redirect URI only)
            StudioCard {
                StudioSectionHeader(
                    title = "Meta OAuth Setup",
                    subtitle = "Enter your public Instagram App ID & Worker URL (App Secret stays on Cloudflare only)",
                    icon = Icons.Rounded.VerifiedUser
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = appIdInput,
                    onValueChange = { appIdInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Instagram App ID") },
                    placeholder = { Text("e.g. 1234567890123456") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("instagram_app_id_input")
                )
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = redirectUriInput,
                    onValueChange = { redirectUriInput = it },
                    label = { Text("Cloudflare Worker / Redirect URL") },
                    placeholder = { Text("https://your-worker.workers.dev/instagram/callback") },
                    supportingText = {
                        Text("Tip: pasting your base Worker URL automatically adds /instagram/callback.")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("instagram_redirect_uri_input")
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.saveOAuthConfig(appIdInput, redirectUriInput) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("save_ig_oauth_config_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Setup")
                    }
                    if (uiState.configuredRedirectUri.isNotBlank()) {
                        FilledTonalButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Instagram Redirect URI", uiState.configuredRedirectUri))
                                scope.launch { snackbarHostState.showSnackbar("Copied Instagram Redirect URI") }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("copy_ig_redirect_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Redirect URI", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy URL")
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StudioBackground,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Android Callback Deep Link",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = InstagramAuthHelper.CALLBACK_DEEP_LINK,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = StudioTertiary
                        )
                    }
                }
            }

            // Permissions & Security Card
            StudioCard {
                StudioSectionHeader(
                    title = "Authorized Instagram Permissions",
                    subtitle = "Encrypted in Android Keystore — no passwords stored",
                    icon = Icons.Rounded.Security
                )
                Spacer(Modifier.height(14.dp))
                IgPermissionRow(
                    title = "Publish Reels to your account",
                    scope = "instagram_business_content_publish",
                    detail = "Uploads vertical MP4 videos via Meta's Resumable Reels API."
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                IgPermissionRow(
                    title = "Read username & profile picture",
                    scope = "instagram_business_basic",
                    detail = "Displays your linked Instagram Professional profile inside ShortsPilot."
                )
            }

            // Meta Developer Console Checklist
            StudioCard(
                onClick = { showMetaChecklist = !showMetaChecklist },
                modifier = Modifier.testTag("meta_setup_checklist_card")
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
                            tint = StudioSecondary
                        )
                        Column {
                            Text(
                                text = "Meta Developer Setup Checklist",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Required once by Instagram API for direct Reels publishing",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        imageVector = if (showMetaChecklist) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showMetaChecklist) "Collapse checklist" else "Expand checklist",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showMetaChecklist) {
                    Column(
                        modifier = Modifier.padding(top = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        IgChecklistStep("1. Switch your Instagram profile to a Professional account (Creator or Business — free in Instagram Settings).")
                        IgChecklistStep("2. In Meta for Developers (developers.facebook.com), create an app and add the Instagram API with Instagram Login product.")
                        IgChecklistStep("3. Deploy worker.js with INSTAGRAM_APP_ID, INSTAGRAM_APP_SECRET, and INSTAGRAM_REDIRECT_URI (https://<your-worker>/instagram/callback) and add that same Redirect URI in Meta OAuth settings.")
                        IgChecklistStep("4. Add INSTAGRAM_APP_ID and INSTAGRAM_REDIRECT_URI in the AI Studio Secrets panel, rebuild, and tap Connect Instagram Account.")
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
            title = { Text("Disconnect Instagram Account?") },
            text = {
                Text(
                    "ShortsPilot will erase your encrypted Instagram access token from this device and stop publishing Reels until you reconnect.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDisconnectDialog = false
                        viewModel.disconnectAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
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
private fun IgPermissionRow(
    title: String,
    scope: String,
    detail: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = scope,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = StudioSecondary
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun IgChecklistStep(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
