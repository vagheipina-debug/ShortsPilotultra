package com.shortspilot.ui.reels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.MetadataTemplateEntity
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.util.PickedVideoMeta
import com.shortspilot.util.VideoUriHelper
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReelDraft(
    val meta: PickedVideoMeta,
    val caption: String = "",
    val hashtags: String = "#Reels",
    val coverOffsetMs: Long = 0L,
    val locationName: String = ""
) {
    val validation: VideoUriHelper.ReelValidationResult
        get() = VideoUriHelper.validateReelRequirements(
            width = meta.width,
            height = meta.height,
            durationMs = meta.durationMs,
            fileSizeBytes = meta.fileSizeBytes
        )
}

data class QuickReelsUiState(
    val settings: UserSettings = UserSettings(),
    val reelQueue: List<QueuedVideoEntity> = emptyList(),
    val captionTemplates: List<MetadataTemplateEntity> = emptyList(),
    val drafts: List<ReelDraft> = emptyList(),
    val activeDraftIndex: Int = 0,
    val isImporting: Boolean = false,
    val isSubmitting: Boolean = false,
    val bulkMode: Boolean = false,
    val bulkCaption: String = "",
    val bulkHashtags: String = "#Reels",
    val statusMessage: String? = null
) {
    val activeDraft: ReelDraft? get() = drafts.getOrNull(activeDraftIndex)
}

class QuickReelsViewModel(
    private val repository: ShortsRepository
) : ViewModel() {

    private val _localState = MutableStateFlow(QuickReelsUiState())
    private val _statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<QuickReelsUiState> = combine(
        repository.userSettings,
        repository.allVideos,
        repository.metadataTemplates,
        _localState,
        _statusMessage
    ) { settings, allVideos, templates, local, message ->
        local.copy(
            settings = settings,
            reelQueue = allVideos.filter { it.uploadToInstagram }.sortedByDescending { it.updatedAt },
            captionTemplates = templates,
            statusMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QuickReelsUiState()
    )

    fun consumeMessage() {
        _statusMessage.value = null
    }

    fun setImporting(importing: Boolean) {
        _localState.update { it.copy(isImporting = importing) }
    }

    fun addDrafts(newMetas: List<PickedVideoMeta>) {
        if (newMetas.isEmpty()) return
        _localState.update { state ->
            val existingHashes = state.drafts.map { it.meta.contentHash }.toSet()
            val added = newMetas.filter { it.contentHash !in existingHashes }.map { meta ->
                ReelDraft(meta = meta, caption = "", hashtags = "#Reels")
            }
            if (added.isEmpty()) {
                _statusMessage.value = "Selected video(s) are already in your draft list."
                state
            } else {
                val nextList = state.drafts + added
                state.copy(
                    drafts = nextList,
                    activeDraftIndex = if (state.drafts.isEmpty()) 0 else state.drafts.size
                )
            }
        }
    }

    fun selectDraft(index: Int) {
        _localState.update { it.copy(activeDraftIndex = index.coerceIn(0, (it.drafts.size - 1).coerceAtLeast(0))) }
    }

    fun removeDraft(index: Int) {
        _localState.update { state ->
            if (index !in state.drafts.indices) return@update state
            val updated = state.drafts.toMutableList().also { it.removeAt(index) }
            state.copy(
                drafts = updated,
                activeDraftIndex = state.activeDraftIndex.coerceAtMost((updated.size - 1).coerceAtLeast(0))
            )
        }
    }

    fun updateActiveDraft(transform: (ReelDraft) -> ReelDraft) {
        _localState.update { state ->
            val idx = state.activeDraftIndex
            if (idx !in state.drafts.indices) return@update state
            val updated = state.drafts.toMutableList()
            updated[idx] = transform(updated[idx])
            state.copy(drafts = updated)
        }
    }

    fun setBulkMode(enabled: Boolean) {
        _localState.update { it.copy(bulkMode = enabled) }
    }

    fun updateBulkCaption(caption: String) {
        _localState.update { it.copy(bulkCaption = caption) }
    }

    fun updateBulkHashtags(hashtags: String) {
        _localState.update { it.copy(bulkHashtags = hashtags) }
    }

    fun saveCaptionTemplate(name: String, caption: String, hashtags: String) {
        val cleanName = name.trim()
        val cleanCaption = caption.trim()
        if (cleanName.isBlank() || cleanCaption.isBlank()) {
            _statusMessage.value = "Enter both a template name and caption."
            return
        }
        viewModelScope.launch {
            repository.saveMetadataTemplate(
                name = cleanName,
                title = cleanCaption,
                description = "",
                hashtags = hashtags.trim().ifBlank { "#Reels" }
            )
            _statusMessage.value = "Saved caption template \"$cleanName\""
        }
    }

    fun publishOrScheduleDrafts(
        context: Context,
        scheduledUtcMillis: Long?
    ) {
        val state = uiState.value
        if (state.drafts.isEmpty() || state.isSubmitting) return

        val invalidDraft = state.drafts.firstOrNull { !it.validation.isValid }
        if (invalidDraft != null) {
            _statusMessage.value = invalidDraft.validation.errors.first()
            return
        }

        viewModelScope.launch {
            _localState.update { it.copy(isSubmitting = true) }
            try {
                val enqueuedIds = mutableListOf<Long>()
                val isScheduled = scheduledUtcMillis != null && scheduledUtcMillis > System.currentTimeMillis() + 60_000L

                for (draft in state.drafts) {
                    val caption = if (state.bulkMode) state.bulkCaption.trim() else draft.caption.trim()
                    val tags = (if (state.bulkMode) state.bulkHashtags else draft.hashtags).trim().ifBlank { "#Reels" }
                    val finalCaption = caption.ifBlank { draft.meta.displayName.substringBeforeLast('.') }
                    val targetStatus = if (isScheduled) VideoStatus.SCHEDULED else VideoStatus.READY

                    val id = repository.enqueueCustomVideo(
                        uri = draft.meta.uri,
                        contentHash = draft.meta.contentHash,
                        displayName = draft.meta.displayName,
                        durationMs = draft.meta.durationMs,
                        width = draft.meta.width,
                        height = draft.meta.height,
                        totalBytes = draft.meta.fileSizeBytes,
                        title = finalCaption,
                        description = draft.locationName.trim().takeIf { it.isNotBlank() }?.let { "Location: $it" },
                        hashtags = tags,
                        uploadToYouTube = false,
                        uploadToInstagram = true,
                        status = targetStatus,
                        scheduledPublishAt = if (isScheduled) scheduledUtcMillis else null,
                        reelCoverOffsetMs = draft.coverOffsetMs,
                        reelLocationName = draft.locationName.trim().ifBlank { null }
                    )
                    enqueuedIds.add(id)
                }

                if (isScheduled && scheduledUtcMillis != null) {
                    enqueuedIds.forEachIndexed { idx, id ->
                        // Space multiple scheduled Reels by 2 minutes if scheduled together
                        val publishAt = scheduledUtcMillis + (idx * 2 * 60_000L)
                        UploadShortWorker.enqueueScheduledReel(context, id, publishAt)
                    }
                    _statusMessage.value = "Scheduled ${enqueuedIds.size} Instagram Reel(s)!"
                } else {
                    enqueuedIds.firstOrNull()?.let { firstId ->
                        UploadShortWorker.enqueueUpload(context, videoId = firstId, replaceExisting = true)
                    }
                    _statusMessage.value = "Publishing ${enqueuedIds.size} Instagram Reel(s) now…"
                }

                _localState.update {
                    it.copy(
                        drafts = emptyList(),
                        activeDraftIndex = 0,
                        isSubmitting = false
                    )
                }
            } catch (e: Exception) {
                _statusMessage.value = "Could not queue Reel: ${e.message}"
                _localState.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun retryReel(context: Context, videoId: Long) {
        viewModelScope.launch {
            repository.retryFailedVideo(videoId)
            UploadShortWorker.enqueueUpload(context, videoId = videoId, replaceExisting = true)
            _statusMessage.value = "Retrying Instagram Reel upload…"
        }
    }

    fun cancelReel(context: Context, video: QueuedVideoEntity) {
        viewModelScope.launch {
            if (VideoStatus.isActiveTransfer(video.status)) {
                UploadShortWorker.cancelActiveUploads(context)
                repository.updateStatus(video.id, VideoStatus.READY, null)
                _statusMessage.value = "Cancelled active Reel upload"
            } else if (video.status == VideoStatus.SCHEDULED) {
                UploadShortWorker.cancelScheduledReel(context, video.id)
                repository.cancelScheduledVideo(video.id)
                _statusMessage.value = "Cancelled scheduled Reel"
            }
        }
    }

    fun removeQueuedReel(videoId: Long) {
        viewModelScope.launch { repository.deleteVideo(videoId) }
    }

    class Factory(private val repository: ShortsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return QuickReelsViewModel(repository) as T
        }
    }
}
