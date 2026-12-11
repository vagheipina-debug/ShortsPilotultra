package com.shortspilot.ui.schedule

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.QueuedVideoEntity
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import com.shortspilot.worker.UploadShortWorker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ScheduleViewModel(
    private val repository: ShortsRepository
) : ViewModel() {

    val slots: StateFlow<List<ScheduleSlotEntity>> = repository.scheduleSlots
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val scheduledVideos: StateFlow<List<QueuedVideoEntity>> = repository.allVideos
        .map { list ->
            list.filter {
                it.scheduledPublishAt != null &&
                    it.status != VideoStatus.PUBLISHED
            }.sortedBy { it.scheduledPublishAt }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun toggleSlot(slotId: Int, enabled: Boolean) {
        viewModelScope.launch { repository.toggleSlot(slotId, enabled) }
    }

    fun updateSlotTime(slot: ScheduleSlotEntity, hour: Int, minute: Int) {
        viewModelScope.launch { repository.updateSlot(slot.copy(hour = hour, minute = minute)) }
    }

    fun addSlot(hour: Int, minute: Int, label: String) {
        viewModelScope.launch { repository.addSlot(hour, minute, label) }
    }

    fun deleteSlot(slotId: Int) {
        viewModelScope.launch { repository.deleteSlot(slotId) }
    }

    fun rescheduleVideo(context: Context, video: QueuedVideoEntity, newPublishAtUtcMillis: Long) {
        viewModelScope.launch {
            repository.rescheduleVideo(video.id, newPublishAtUtcMillis)
            if (!video.uploadToYouTube && video.uploadToInstagram) {
                UploadShortWorker.enqueueScheduledReel(context, video.id, newPublishAtUtcMillis)
            }
        }
    }

    fun cancelScheduledVideo(context: Context, video: QueuedVideoEntity) {
        viewModelScope.launch {
            if (!video.uploadToYouTube && video.uploadToInstagram) {
                UploadShortWorker.cancelScheduledReel(context, video.id)
            }
            repository.cancelScheduledVideo(video.id)
        }
    }

    class Factory(private val repository: ShortsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScheduleViewModel(repository) as T
        }
    }
}
