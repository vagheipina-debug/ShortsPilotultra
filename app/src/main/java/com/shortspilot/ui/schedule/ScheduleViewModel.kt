package com.shortspilot.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.data.repository.ShortsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    class Factory(private val repository: ShortsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScheduleViewModel(repository) as T
        }
    }
}
