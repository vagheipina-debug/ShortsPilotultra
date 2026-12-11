package com.shortspilot.ui.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val videos: List<QueuedVideoEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val isLoading: Boolean = true
)

class DashboardViewModel(
    private val repository: ShortsRepository
) : ViewModel() {

    val uiState: StateFlow<DashboardUiState> = combine(
        repository.allVideos,
        repository.userSettings
    ) { videos, settings ->
        DashboardUiState(videos = videos, settings = settings, isLoading = false)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    fun removeVideo(videoId: Long) {
        viewModelScope.launch { repository.deleteVideo(videoId) }
    }

    fun removeVideos(videoIds: Set<Long>) {
        viewModelScope.launch {
            videoIds.forEach { repository.deleteVideo(it) }
        }
    }

    fun retryVideo(videoId: Long) {
        viewModelScope.launch { repository.retryFailedVideo(videoId) }
    }

    fun cancelActiveUpload(context: Context, videoId: Long) {
        viewModelScope.launch {
            UploadShortWorker.cancelActiveUploads(context)
            repository.updateStatus(videoId, VideoStatus.READY, null)
        }
    }

    fun bulkApplyMetadata(
        videoIds: Set<Long>,
        title: String,
        description: String,
        hashtags: String,
        onComplete: (Int) -> Unit
    ) {
        viewModelScope.launch {
            val count = repository.bulkApplyMetadataToIds(videoIds, title, description, hashtags)
            onComplete(count)
        }
    }

    fun bulkAutoSchedule(videoIds: Set<Long>, onComplete: (Int) -> Unit) {
        viewModelScope.launch {
            val count = repository.bulkAutoScheduleIds(videoIds)
            onComplete(count)
        }
    }

    class Factory(private val repository: ShortsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(repository) as T
        }
    }
}
