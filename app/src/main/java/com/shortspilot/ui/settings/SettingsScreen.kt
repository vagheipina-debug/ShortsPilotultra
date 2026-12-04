package com.shortspilot.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.YouTubeAuthHelper
import kotlinx.coroutines.launch

private val NICHE_OPTIONS = listOf(
    "General",
    "AI Storytelling",
    "Tech",
    "Facts",
    "Finance",
    "Fitness",
    "Comedy",
    "Gaming"
)

private val LANGUAGE_OPTIONS = listOf(
    "English",
    "Hindi",
    "Gujarati",
    "Hinglish",
    "Spanish"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val isFetchingChannel by viewModel.isFetchingChannel.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var workerUrl by remember(settings.workerBaseUrl) { mutableStateOf(settings.workerBaseUrl) }
    var workerSecret by remember(settings.workerAppSecret) { mutableStateOf(settings.workerAppSecret) }
    var showSecret by remember { mutableStateOf(false) }

    var nicheMenuExpanded by remember { mutableStateOf(false) }
    var languageMenuExpanded by remember { mutableStateOf(false) }

    var dailyLimitText by remember(settings.dailyUploadLimit) {
        mutableStateOf(settings.dailyUploadLimit.toString())
    }
    var logsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            viewModel.onGoogleSignInAccount(account.email, account.displayName)
        } catch (e: ApiException) {
            DebugLogger.log("YouTubeAuth", "Google Sign-In failed with status=${e.statusCode}")
            scope.launch {
                snackbarHostState.showSnackbar("Sign-in failed (${e.statusCode})")
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // YouTube Account Section
            Text("YouTube Account", style = MaterialTheme.typography.titleMedium)

            Button(
                onClick = { signInLauncher.launch(YouTubeAuthHelper.getSignInIntent(context)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("connect_youtube_button")
            ) {
                Text(
                    if (settings.connectedEmail != null) "Reconnect YouTube Account"
                    else "Connect YouTube Account"
                )
            }

            if (isFetchingChannel) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Fetching YouTube channel name...", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (settings.connectedEmail != null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        settings.connectedChannelName?.takeIf { it.isNotBlank() }?.let { channel ->
                            Text(
                                text = "Channel: $channel",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "Account: ${settings.connectedEmail}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(
                            onClick = {
                                YouTubeAuthHelper.signOut(context) { viewModel.clearConnectedAccount() }
                            },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Text("Sign Out")
                        }
                    }
                }
            }

            HorizontalDivider()

            // Cloudflare Worker & AI Defaults Section
            Text("Gemini Worker & AI Defaults", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = workerUrl,
                onValueChange = { workerUrl = it },
                label = { Text("Cloudflare Worker Base URL") },
                placeholder = { Text("https://shortspilot-gemini-proxy.xxx.workers.dev") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("worker_url_input")
            )

            OutlinedTextField(
                value = workerSecret,
                onValueChange = { workerSecret = it },
                label = { Text("Worker App Secret (X-App-Secret)") },
                placeholder = { Text("Optional if APP_SECRET is not set on Worker") },
                singleLine = true,
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { showSecret = !showSecret }) {
                        Text(if (showSecret) "Hide" else "Show")
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("worker_secret_input")
            )

            Button(
                onClick = { viewModel.saveWorkerConfig(workerUrl, workerSecret) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_worker_config_button")
            ) {
                Text("Save Worker Settings")
            }

            // Default Niche Dropdown
            ExposedDropdownMenuBox(
                expanded = nicheMenuExpanded,
                onExpandedChange = { nicheMenuExpanded = !nicheMenuExpanded }
            ) {
                OutlinedTextField(
                    value = settings.defaultNiche,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Default Niche") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = nicheMenuExpanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                        .testTag("default_niche_dropdown")
                )
                ExposedDropdownMenu(
                    expanded = nicheMenuExpanded,
                    onDismissRequest = { nicheMenuExpanded = false }
                ) {
                    NICHE_OPTIONS.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                viewModel.setDefaultNiche(option)
                                nicheMenuExpanded = false
                            }
                        )
                    }
                }
            }

            // Default Language Dropdown
            ExposedDropdownMenuBox(
                expanded = languageMenuExpanded,
                onExpandedChange = { languageMenuExpanded = !languageMenuExpanded }
            ) {
                OutlinedTextField(
                    value = settings.defaultLanguage,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Default Language") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = languageMenuExpanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                        .testTag("default_language_dropdown")
                )
                ExposedDropdownMenu(
                    expanded = languageMenuExpanded,
                    onDismissRequest = { languageMenuExpanded = false }
                ) {
                    LANGUAGE_OPTIONS.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                viewModel.setDefaultLanguage(option)
                                languageMenuExpanded = false
                            }
                        )
                    }
                }
            }

            HorizontalDivider()

            // Upload Preferences Section
            Text("Upload Preferences", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Wi-Fi only uploads")
                Switch(
                    checked = settings.wifiOnlyUpload,
                    onCheckedChange = viewModel::setWifiOnly,
                    modifier = Modifier.testTag("wifi_only_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Auto-assign schedule slots")
                Switch(
                    checked = settings.autoScheduleEnabled,
                    onCheckedChange = viewModel::setAutoSchedule,
                    modifier = Modifier.testTag("auto_schedule_switch")
                )
            }

            OutlinedTextField(
                value = dailyLimitText,
                onValueChange = { dailyLimitText = it.filter { c -> c.isDigit() } },
                label = { Text("Daily upload limit (1-10)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("daily_limit_input")
            )

            Button(
                onClick = { dailyLimitText.toIntOrNull()?.let { viewModel.setDailyLimit(it) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_daily_limit_button")
            ) {
                Text("Save Daily Limit")
            }

            HorizontalDivider()

            // In-App Debug Log Viewer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Debug Logs (${logs.size})", style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = { logsExpanded = !logsExpanded },
                    modifier = Modifier.testTag("toggle_debug_logs_button")
                ) {
                    Text(if (logsExpanded) "Hide" else "View")
                }
            }

            if (logsExpanded) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val text = viewModel.getLogsText()
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("ShortsPilot Logs", text))
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Copied ${logs.size} log lines")
                                    }
                                },
                                enabled = logs.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("copy_logs_button")
                            ) {
                                Text("Copy Logs")
                            }

                            IconButton(
                                onClick = viewModel::clearLogs,
                                enabled = logs.isNotEmpty(),
                                modifier = Modifier.testTag("clear_logs_button")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Clear Debug Logs")
                            }
                        }

                        if (logs.isEmpty()) {
                            Text(
                                text = "No events logged yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = logs.asReversed().joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
