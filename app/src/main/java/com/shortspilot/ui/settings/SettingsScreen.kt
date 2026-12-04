package com.shortspilot.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import com.shortspilot.util.YouTubeAuthHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var workerUrl by remember(settings.workerBaseUrl) { mutableStateOf(settings.workerBaseUrl) }
    var dailyLimitText by remember(settings.dailyUploadLimit) {
        mutableStateOf(settings.dailyUploadLimit.toString())
    }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            viewModel.saveConnectedAccount(account.email, account.displayName)
        } catch (e: ApiException) {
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
                    IconButton(onClick = onBack) {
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
            Button(
                onClick = { signInLauncher.launch(YouTubeAuthHelper.getSignInIntent(context)) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (settings.connectedEmail != null) "Reconnect YouTube Account"
                    else "Connect YouTube Account"
                )
            }

            if (settings.connectedEmail != null) {
                Text("Signed in as: ${settings.connectedEmail}")
                TextButton(onClick = {
                    YouTubeAuthHelper.signOut(context) { viewModel.clearConnectedAccount() }
                }) {
                    Text("Sign Out")
                }
            }

            HorizontalDivider()

            OutlinedTextField(
                value = workerUrl,
                onValueChange = { workerUrl = it },
                label = { Text("Cloudflare Worker Base URL") },
                placeholder = { Text("https://shortspilot-gemini-proxy.xxx.workers.dev") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { viewModel.saveWorkerUrl(workerUrl) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Worker URL")
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Wi-Fi only uploads")
                Switch(checked = settings.wifiOnlyUpload, onCheckedChange = viewModel::setWifiOnly)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Auto-assign schedule slots")
                Switch(checked = settings.autoScheduleEnabled, onCheckedChange = viewModel::setAutoSchedule)
            }

            OutlinedTextField(
                value = dailyLimitText,
                onValueChange = { dailyLimitText = it.filter { c -> c.isDigit() } },
                label = { Text("Daily upload limit (1-10)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { dailyLimitText.toIntOrNull()?.let { viewModel.setDailyLimit(it) } },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Daily Limit")
            }
        }
    }
}
