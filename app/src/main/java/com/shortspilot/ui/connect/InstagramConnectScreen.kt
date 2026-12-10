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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shortspilot.ui.components.ChannelAvatar
import com.shortspilot.ui.components.StudioCard
import com.shortspilot.ui.components.StudioSectionHeader
import com.shortspilot.ui.components.StudioStatusPill
import com.shortspilot.ui.theme.*
import com.shortspilot.util.InstagramAuthHelper
import kotlinx.coroutines.launch

private enum class IgConnectMethod {
    QUICK_TOKEN,
    BROWSER_OAUTH
}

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
    var selectedMethod by remember { mutableStateOf(IgConnectMethod.QUICK_TOKEN) }
    var tokenInput by remember { mutableStateOf("") }
    var showTokenPlain by remember { mutableStateOf(false) }
    var appIdInput by remember(uiState.configuredAppId) { mutableStateOf(uiState.configuredAppId) }
    var redirectUriInput by remember(uiState.configuredRedirectUri) { mutableStateOf(uiState.configuredRedirectUri) }

    LaunchedEffect(settings.isInstagramConnected) {
        if (settings.isInstagramConnected) {
            tokenInput = ""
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

                if (uiState.isBusy) {
                    Spacer(Modifier.height(16.dp))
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
                        TextButton(
                            onClick = { viewModel.cancelPendingAuthorization() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cancel_ig_auth_button")
                        ) {
                            Text("Cancel")
                        }
                    }
                } else if (settings.isInstagramConnected && !settings.instagramNeedsReauth) {
                    Spacer(Modifier.height(16.dp))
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
                                text = "Instagram Connection Error",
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

            // Connection Method Selector
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ig_connect_method_selector")
            ) {
                SegmentedButton(
                    selected = selectedMethod == IgConnectMethod.QUICK_TOKEN,
                    onClick = { selectedMethod = IgConnectMethod.QUICK_TOKEN },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = selectedMethod == IgConnectMethod.QUICK_TOKEN) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    modifier = Modifier.testTag("ig_method_quick_token_tab")
                ) {
                    Text("Quick Token", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SegmentedButton(
                    selected = selectedMethod == IgConnectMethod.BROWSER_OAUTH,
                    onClick = { selectedMethod = IgConnectMethod.BROWSER_OAUTH },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = selectedMethod == IgConnectMethod.BROWSER_OAUTH) {
                            Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    modifier = Modifier.testTag("ig_method_browser_oauth_tab")
                ) {
                    Text("Browser OAuth", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (selectedMethod == IgConnectMethod.QUICK_TOKEN) {
                // Option 1: Direct Meta Token Connect (No Cloudflare Worker or Redirect URI needed)
                StudioCard(
                    borderColor = StudioSecondary.copy(alpha = 0.45f)
                ) {
                    StudioSectionHeader(
                        title = "Quick Connect with Meta Token",
                        subtitle = "Fastest way — no Cloudflare Worker or Redirect URI needed",
                        icon = Icons.Rounded.Key
                    )
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Instagram Access Token") },
                        placeholder = { Text("Paste token (starts with IGAA... or IGQ...)") },
                        singleLine = true,
                        visualTransformation = if (showTokenPlain) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showTokenPlain = !showTokenPlain },
                                modifier = Modifier.testTag("toggle_ig_token_visibility_button")
                            ) {
                                Icon(
                                    imageVector = if (showTokenPlain) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showTokenPlain) "Hide token" else "Show token"
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("instagram_access_token_input")
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val clip = readClipboardText(context)
                                if (clip.isNotBlank()) {
                                    tokenInput = clip.trim()
                                    scope.launch { snackbarHostState.showSnackbar("Pasted token from clipboard") }
                                } else {
                                    scope.launch { snackbarHostState.showSnackbar("Clipboard is empty") }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .testTag("paste_ig_token_button")
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste token", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Paste")
                        }

                        Button(
                            onClick = { viewModel.connectWithAccessToken(tokenInput) },
                            enabled = !uiState.isBusy && tokenInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("connect_instagram_token_button")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify & Connect")
                        }
                    }

                    Spacer(Modifier.height(14.dp))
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
                                text = "How to get this token in 30 seconds:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IgChecklistStep("1. Open developers.facebook.com -> your app -> Instagram -> API setup with Instagram login.")
                            IgChecklistStep("2. Under \"2. Generate access tokens\", tap Add account (Creator or Business) and log in.")
                            IgChecklistStep("3. Tap Generate token, copy it, paste it above, and tap Verify & Connect. ShortsPilot encrypts it in Android Keystore and auto-refreshes it.")
                        }
                    }
                }
            } else {
                // Option 2: Browser OAuth Setup (Public App ID + Worker Redirect URI only)
                StudioCard {
                    StudioSectionHeader(
                        title = "Browser OAuth Setup",
                        subtitle = "Uses your Instagram App ID + Cloudflare Worker callback",
                        icon = Icons.Rounded.VerifiedUser
                    )
                    Spacer(Modifier.height(12.dp))

                    FilledTonalButton(
                        onClick = {
                            val clip = readClipboardText(context)
                            if (clip.isBlank()) {
                                scope.launch { snackbarHostState.showSnackbar("Copy Meta's Embed URL first, then tap here.") }
                            } else {
                                viewModel.importFromMetaEmbedUrl(clip)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("paste_meta_embed_url_button")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Auto-Fill from Copied Meta Embed URL")
                    }

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = appIdInput,
                        onValueChange = { appIdInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Instagram App ID (NOT main Meta App ID)") },
                        placeholder = { Text("From Instagram -> Business login settings") },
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
                            Text("Pasting your base Worker URL automatically adds /instagram/callback.")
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
                        FilledTonalButton(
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
                            OutlinedButton(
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

                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = { viewModel.startAuthorization(context) },
                        enabled = !uiState.isBusy,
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
                                "Reconnect via Browser"
                            } else {
                                "Connect via Browser"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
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

private fun readClipboardText(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    val item = clipboard.primaryClip?.getItemAt(0) ?: return ""
    return item.coerceToText(context)?.toString().orEmpty()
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
