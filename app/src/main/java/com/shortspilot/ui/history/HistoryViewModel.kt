package com.shortspilot.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.local.entity.UploadHistoryEntity
import com.shortspilot.data.repository.ShortsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUiState(
    val entries: List<UploadHistoryEntity> = emptyList(),
    val videoUrisById: Map<Long, String> = emptyMap()
)

class HistoryViewModel(
    private val repository: ShortsRepository
) : ViewModel() {

    val uiState: StateFlow<HistoryUiState> = combine(
        repository.uploadHistory,
        repository.allVideos
    ) { history, videos ->
        HistoryUiState(
            entries = history,
            videoUrisById = videos.associate { it.id to it.uri }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HistoryUiState()
    )

    fun clearHistory() {
        viewModelScope.launch { repository.clearHistory() }
    }

    class Factory(private val repository: ShortsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(repository) as T
        }
    }
}
