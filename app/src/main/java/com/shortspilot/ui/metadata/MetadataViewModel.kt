package com.shortspilot.ui.metadata

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.MetadataTemplateEntity
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.remote.MetadataRequest
import com.shortspilot.data.remote.NetworkModule
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.KeyframeExtractor
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.util.VideoUriHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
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
    val aiModeEnabled: Boolean = false,
    val hasDefaultTemplate: Boolean = false,
    val defaultTemplateTitle: String = "",
    val defaultTemplateDescription: String = "",
    val defaultTemplateHashtags: String = "#Shorts",
    val isCustomMetadata: Boolean = false,
    val defaultNiche: String = "General",
    val defaultLanguage: String = "English",
    val isGenerating: Boolean = false,
    val isTrimming: Boolean = false,
    val isSaving: Boolean = false,
    val uploadToYouTube: Boolean = true,
    val uploadToInstagram: Boolean = false,
    val isYouTubeConnected: Boolean = false,
    val isInstagramConnected: Boolean = false,
    val error: String? = null,
    val infoMessage: String? = null,
    val savedSuccess: Boolean = false
)

class MetadataViewModel(
    application: Application,
    private val repository: ShortsRepository,
    private val videoId: Long
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(MetadataUiState())
    val uiState: StateFlow<MetadataUiState> = _uiState.asStateFlow()

    val savedTemplates: StateFlow<List<MetadataTemplateEntity>> = repository.metadataTemplates
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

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
                        aiModeEnabled = settings.aiModeEnabled,
                        hasDefaultTemplate = settings.defaultTemplateTitle.isNotBlank(),
                        defaultTemplateTitle = settings.defaultTemplateTitle,
                        defaultTemplateDescription = settings.defaultTemplateDescription,
                        defaultTemplateHashtags = settings.defaultTemplateHashtags,
                        isCustomMetadata = video.hasCustomMetadata,
                        uploadToYouTube = video.uploadToYouTube,
                        uploadToInstagram = video.uploadToInstagram,
                        isYouTubeConnected = settings.isYouTubeConnected,
                        isInstagramConnected = settings.isInstagramConnected,
                        defaultNiche = settings.defaultNiche,
                        defaultLanguage = settings.defaultLanguage
                    )
                }
            } else {
                _uiState.update { it.copy(error = "Video not found") }
            }
        }
    }

    fun consumeInfoMessage() = _uiState.update { it.copy(infoMessage = null) }

    fun updateTitle(value: String) = _uiState.update {
        it.copy(title = value, isCustomMetadata = true, error = null)
    }

    fun updateDescription(value: String) = _uiState.update {
        it.copy(description = value, isCustomMetadata = true)
    }

    fun updateHashtags(value: String) = _uiState.update {
        it.copy(hashtags = value, isCustomMetadata = true)
    }

    fun setUploadToYouTube(enabled: Boolean) = _uiState.update {
        it.copy(uploadToYouTube = enabled, error = null)
    }

    fun setUploadToInstagram(enabled: Boolean) = _uiState.update {
        it.copy(uploadToInstagram = enabled, error = null)
    }

    fun applySavedTemplate(template: MetadataTemplateEntity) {
        _uiState.update {
            it.copy(
                title = template.title,
                description = template.description,
                hashtags = template.hashtags,
                isCustomMetadata = true,
                error = null,
                infoMessage = "Applied template \"${template.name}\""
            )
        }
        DebugLogger.log("Template", "Applied saved template '${template.name}' to video #$videoId")
    }

    fun saveCurrentAsTemplate(name: String) {
        val state = _uiState.value
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _uiState.update { it.copy(error = "Template name cannot be empty") }
            return
        }
        if (state.title.isBlank()) {
            _uiState.update { it.copy(error = "Enter a title before saving as a template") }
            return
        }
        viewModelScope.launch {
            repository.saveMetadataTemplate(
                name = cleanName,
                title = state.title,
                description = state.description,
                hashtags = state.hashtags
            )
            DebugLogger.log("Template", "Saved reusable template '$cleanName'")
            _uiState.update { it.copy(error = null, infoMessage = "Saved template \"$cleanName\"") }
        }
    }

    fun deleteTemplate(templateId: Long) {
        viewModelScope.launch {
            repository.deleteMetadataTemplate(templateId)
            _uiState.update { it.copy(infoMessage = "Template deleted") }
        }
    }

    fun resetToDefaultTemplate() {
        val state = _uiState.value
        if (!state.hasDefaultTemplate) {
            _uiState.update {
                it.copy(error = "No Default Template saved yet. Set one in Settings.")
            }
            return
        }
        _uiState.update {
            it.copy(
                title = it.defaultTemplateTitle,
                description = it.defaultTemplateDescription,
                hashtags = it.defaultTemplateHashtags,
                isCustomMetadata = false,
                error = null,
                infoMessage = "Reset to Default Template"
            )
        }
        DebugLogger.log("Template", "Reset video #$videoId metadata to Default Template")
    }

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

    fun trimVideo(startMs: Long, endMs: Long) {
        val currentVideo = _uiState.value.video ?: return
        if (_uiState.value.isTrimming) return
        val (clampedStart, clampedEnd) = VideoTrimmer.clampTrimRangeMs(
            startMs = startMs,
            endMs = endMs,
            totalDurationMs = currentVideo.durationMs
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isTrimming = true, error = null) }
            val result = VideoTrimmer.trimVideoLossless(
                context = getApplication(),
                sourceUri = Uri.parse(currentVideo.uri),
                startMs = clampedStart,
                endMs = clampedEnd,
                videoId = currentVideo.id
            )
            result.onSuccess { trimmed ->
                val oldUri = currentVideo.uri
                val updated = repository.replaceTrimmedVideo(
                    videoId = currentVideo.id,
                    newUri = trimmed.outputUri.toString(),
                    newDurationMs = trimmed.durationMs,
                    newTotalBytes = trimmed.fileSizeBytes
                )
                VideoTrimmer.deleteIfOwnedTrimmedFile(getApplication(), oldUri)
                _uiState.update {
                    it.copy(
                        video = updated ?: currentVideo.copy(
                            uri = trimmed.outputUri.toString(),
                            durationMs = trimmed.durationMs,
                            totalBytes = trimmed.fileSizeBytes
                        ),
                        isTrimming = false,
                        infoMessage = "Trimmed with sound & video to ${VideoUriHelper.formatDuration(trimmed.durationMs)}"
                    )
                }
            }.onFailure { err ->
                val msg = err.message ?: "Could not trim this video format."
                DebugLogger.log("VideoTrimmer", "Trim failed for video #${currentVideo.id}: $msg")
                _uiState.update {
                    it.copy(
                        isTrimming = false,
                        error = "Trim failed: $msg"
                    )
                }
            }
        }
    }

    fun generateWithGemini() {
        val video = _uiState.value.video ?: return
        viewModelScope.launch {
            val settings = repository.userSettings.first()
            if (!settings.aiModeEnabled) {
                _uiState.update {
                    it.copy(error = "Default Mode (No AI) is active. Enter metadata manually or enable AI Mode in Settings.")
                }
                return@launch
            }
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
                        isCustomMetadata = true,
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
            _uiState.update { it.copy(error = "Please enter a title before saving.") }
            return
        }
        if (!state.uploadToYouTube && !state.uploadToInstagram) {
            _uiState.update { it.copy(error = "Select at least one destination (YouTube Shorts or Instagram Reels).") }
            return
        }
        val minLeadMillis = System.currentTimeMillis() + 5 * 60 * 1000L
        if (state.uploadToYouTube && state.isManualScheduleOverride && state.scheduledPublishAt != null && state.scheduledPublishAt < minLeadMillis) {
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
                thumbnailUri = state.thumbnailUri,
                isCustomMetadata = state.isCustomMetadata,
                uploadToYouTube = state.uploadToYouTube,
                uploadToInstagram = state.uploadToInstagram
            )
            DebugLogger.log(
                "Metadata",
                "Saved video #$videoId as READY (yt=${state.uploadToYouTube}, ig=${state.uploadToInstagram}, custom=${state.isCustomMetadata})"
            )
            val settings = repository.userSettings.first()
            val ytCanUpload = state.uploadToYouTube && settings.isYouTubeConnected && !settings.authNeedsReauth
            val igCanUpload = state.uploadToInstagram && settings.isInstagramConnected && !settings.instagramNeedsReauth
            if (ytCanUpload || igCanUpload) {
                com.shortspilot.worker.UploadShortWorker.enqueueUpload(
                    context = getApplication(),
                    videoId = videoId,
                    replaceExisting = false
                )
            }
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
