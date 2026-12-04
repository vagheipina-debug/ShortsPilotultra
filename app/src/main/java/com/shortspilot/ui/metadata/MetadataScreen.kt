package com.shortspilot.ui.metadata

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataScreen(
    viewModel: MetadataViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var appSecret by remember { mutableStateOf("") }

    LaunchedEffect(state.savedSuccess) {
        if (state.savedSuccess) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Metadata & AI") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.video?.let { video ->
                Text(
                    text = "${video.displayName} • ${video.durationMs / 1000}s",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            OutlinedTextField(
                value = appSecret,
                onValueChange = { appSecret = it },
                label = { Text("Worker Secret (optional if configured)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { viewModel.generateWithGemini(appSecret = appSecret) },
                enabled = !state.isGenerating && state.video != null,
                modifier = Modifier.fillMaxWidth()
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
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::updateTitle,
                label = { Text("Title (${state.title.length}/60)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::updateDescription,
                label = { Text("Description") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.hashtags,
                onValueChange = viewModel::updateHashtags,
                label = { Text("Hashtags") },
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = viewModel::saveAsReady,
                enabled = !state.isSaving && state.title.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.isSaving) "Saving..." else "Save & Mark Ready")
            }
        }
    }
}
