package com.shortspilot.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: ShortsRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings> = repository.userSettings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserSettings()
        )

    fun saveWorkerUrl(url: String) = viewModelScope.launch { repository.setWorkerBaseUrl(url) }
    fun setWifiOnly(enabled: Boolean) = viewModelScope.launch { repository.setWifiOnlyUpload(enabled) }
    fun setAutoSchedule(enabled: Boolean) = viewModelScope.launch { repository.setAutoScheduleEnabled(enabled) }
    fun setDailyLimit(limit: Int) = viewModelScope.launch { repository.setDailyUploadLimit(limit) }

    fun saveConnectedAccount(email: String?, channelName: String?) {
        viewModelScope.launch { repository.setConnectedAccount(email, channelName) }
    }

    fun clearConnectedAccount() {
        viewModelScope.launch { repository.setConnectedAccount(null, null) }
    }

    class Factory(private val repository: ShortsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(repository) as T
        }
    }
}
