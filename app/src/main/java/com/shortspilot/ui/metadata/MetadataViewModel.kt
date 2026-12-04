package com.shortspilot.ui.metadata

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.remote.MetadataRequest
import com.shortspilot.data.remote.NetworkModule
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.util.KeyframeExtractor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MetadataUiState(
    val video: QueuedVideoEntity? = null,
    val title: String = "",
    val description: String = "",
    val hashtags: String = "#Shorts",
    val isGenerating: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val savedSuccess: Boolean = false
)

class MetadataViewModel(
    application: Application,
    private val repository: ShortsRepository,
    private val videoId: Long
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(MetadataUiState())
    val uiState: StateFlow<MetadataUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val video = repository.getVideoById(videoId)
            if (video != null) {
                _uiState.update {
                    it.copy(
                        video = video,
                        title = video.title.orEmpty(),
                        description = video.description.orEmpty(),
                        hashtags = video.hashtags ?: "#Shorts"
                    )
                }
            } else {
                _uiState.update { it.copy(error = "Video not found") }
            }
        }
    }

    fun updateTitle(value: String) = _uiState.update { it.copy(title = value) }
    fun updateDescription(value: String) = _uiState.update { it.copy(description = value) }
    fun updateHashtags(value: String) = _uiState.update { it.copy(hashtags = value) }

    fun generateWithGemini(appSecret: String = "", niche: String = "general") {
        val video = _uiState.value.video ?: return
        viewModelScope.launch {
            val settings = repository.userSettings.first()
            if (settings.workerBaseUrl.isBlank()) {
                _uiState.update { it.copy(error = "Set your Cloudflare Worker URL in Settings first.") }
                return@launch
            }

            _uiState.update { it.copy(isGenerating = true, error = null) }
            try {
                val frames = KeyframeExtractor.extractBase64Frames(
                    context = getApplication(),
                    videoUri = Uri.parse(video.uri),
                    durationMs = video.durationMs
                )
                if (frames.isEmpty()) {
                    _uiState.update { it.copy(isGenerating = false, error = "Could not extract keyframes.") }
                    return@launch
                }

                val api = NetworkModule.createGeminiProxyApi(settings.workerBaseUrl)
                val response = api.generateMetadata(
                    appSecret = appSecret,
                    request = MetadataRequest(
                        frames = frames,
                        filename = video.displayName,
                        durationSec = (video.durationMs / 1000L).toInt().coerceAtLeast(1),
                        niche = niche
                    )
                )

                _uiState.update {
                    it.copy(
                        title = response.title,
                        description = response.description,
                        hashtags = response.hashtags.joinToString(" "),
                        isGenerating = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isGenerating = false, error = e.message ?: "Gemini request failed")
                }
            }
        }
    }

    fun saveAsReady() {
        val state = _uiState.value
        if (state.title.isBlank()) {
            _uiState.update { it.copy(error = "Title cannot be empty") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            repository.saveMetadataAndMarkReady(
                videoId = videoId,
                title = state.title,
                description = state.description,
                hashtags = state.hashtags,
                autoAssignSlot = true
            )
            _uiState.update { it.copy(isSaving = false, savedSuccess = true) }
        }
    }

    class Factory(
        private val application: Application,
        private val repository: ShortsRepository,
        private val videoId: Long
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MetadataViewModel(application, repository, videoId) as T
        }
    }
}
