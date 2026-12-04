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
import com.shortspilot.util.DebugLogger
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
    val scheduledPublishAt: Long? = null,
    val isManualScheduleOverride: Boolean = false,
    val thumbnailUri: String? = null,
    val defaultNiche: String = "General",
    val defaultLanguage: String = "English",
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
            val settings = repository.userSettings.first()
            if (video != null) {
                val initialSlot = video.scheduledPublishAt
                    ?: if (settings.autoScheduleEnabled) repository.computeNextAutoSlotUtcMillis() else null

                _uiState.update {
                    it.copy(
                        video = video,
                        title = video.title.orEmpty(),
                        description = video.description.orEmpty(),
                        hashtags = video.hashtags ?: "#Shorts",
                        scheduledPublishAt = initialSlot,
                        isManualScheduleOverride = video.scheduledPublishAt != null,
                        thumbnailUri = video.thumbnailUri,
                        defaultNiche = settings.defaultNiche,
                        defaultLanguage = settings.defaultLanguage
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

    fun setCustomSchedule(utcMillis: Long) {
        val minLeadMillis = System.currentTimeMillis() + 5 * 60 * 1000L
        if (utcMillis < minLeadMillis) {
            _uiState.update { it.copy(error = "Publish time must be at least 5 minutes in the future.") }
            return
        }
        _uiState.update {
            it.copy(
                scheduledPublishAt = utcMillis,
                isManualScheduleOverride = true,
                error = null
            )
        }
    }

    fun resetToAutoSchedule() {
        viewModelScope.launch {
            val existingSlot = _uiState.value.video?.scheduledPublishAt
            val nextAuto = repository.computeNextAutoSlotUtcMillis(excludeTimestamp = existingSlot)
            _uiState.update {
                it.copy(
                    scheduledPublishAt = nextAuto,
                    isManualScheduleOverride = false,
                    error = null
                )
            }
        }
    }

    fun setThumbnailUri(uri: String?) {
        _uiState.update { it.copy(thumbnailUri = uri) }
    }

    fun generateWithGemini() {
        val video = _uiState.value.video ?: return
        viewModelScope.launch {
            val settings = repository.userSettings.first()
            if (settings.workerBaseUrl.isBlank()) {
                _uiState.update { it.copy(error = "Set your Cloudflare Worker URL in Settings first.") }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isGenerating = true,
                    error = null,
                    defaultNiche = settings.defaultNiche,
                    defaultLanguage = settings.defaultLanguage
                )
            }
            try {
                val frames = KeyframeExtractor.extractBase64Frames(
                    context = getApplication(),
                    videoUri = Uri.parse(video.uri),
                    durationMs = video.durationMs
                )
                DebugLogger.log(
                    "MetadataAI",
                    "Extracted ${frames.size} keyframes for ${video.displayName} (${video.durationMs / 1000}s)"
                )
                if (frames.isEmpty()) {
                    _uiState.update { it.copy(isGenerating = false, error = "Could not extract keyframes.") }
                    return@launch
                }

                val api = NetworkModule.createGeminiProxyApi(settings.workerBaseUrl)
                val httpResponse = api.generateMetadata(
                    appSecret = settings.workerAppSecret,
                    request = MetadataRequest(
                        frames = frames,
                        filename = video.displayName,
                        durationSec = (video.durationMs / 1000L).toInt().coerceAtLeast(1),
                        niche = settings.defaultNiche,
                        language = settings.defaultLanguage
                    )
                )
                DebugLogger.log(
                    "MetadataAI",
                    "Worker POST /generate-metadata -> HTTP ${httpResponse.code()} (niche=${settings.defaultNiche}, lang=${settings.defaultLanguage})"
                )

                val body = httpResponse.body()
                if (!httpResponse.isSuccessful || body == null) {
                    val errDetail = httpResponse.errorBody()?.string()?.take(180).orEmpty()
                    _uiState.update {
                        it.copy(
                            isGenerating = false,
                            error = "Worker error (HTTP ${httpResponse.code()}): ${errDetail.ifBlank { httpResponse.message() }}"
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        title = body.title,
                        description = body.description,
                        hashtags = body.hashtags.joinToString(" "),
                        isGenerating = false
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Gemini request failed"
                DebugLogger.log("MetadataAI", "Request exception: $msg")
                _uiState.update {
                    it.copy(isGenerating = false, error = msg)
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
        val minLeadMillis = System.currentTimeMillis() + 5 * 60 * 1000L
        if (state.isManualScheduleOverride && state.scheduledPublishAt != null && state.scheduledPublishAt < minLeadMillis) {
            _uiState.update { it.copy(error = "Selected publish time is too soon. Pick a time at least 5 minutes ahead.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            repository.saveMetadataAndMarkReady(
                videoId = videoId,
                title = state.title,
                description = state.description,
                hashtags = state.hashtags,
                autoAssignSlot = !state.isManualScheduleOverride,
                scheduledPublishAtOverride = state.scheduledPublishAt,
                thumbnailUri = state.thumbnailUri
            )
            DebugLogger.log(
                "Metadata",
                "Saved video #$videoId as READY (manualSlot=${state.isManualScheduleOverride}, hasThumb=${state.thumbnailUri != null})"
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
