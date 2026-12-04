package com.shortspilot.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.YouTubeAuthHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    application: Application,
    private val repository: ShortsRepository
) : AndroidViewModel(application) {

    val settings: StateFlow<UserSettings> = repository.userSettings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserSettings()
        )

    val logs: StateFlow<List<String>> = DebugLogger.logs

    private val _isFetchingChannel = MutableStateFlow(false)
    val isFetchingChannel: StateFlow<Boolean> = _isFetchingChannel.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }

    fun saveWorkerConfig(url: String, secret: String) = viewModelScope.launch {
        repository.setWorkerBaseUrl(url)
        repository.setWorkerAppSecret(secret)
        DebugLogger.log("Settings", "Saved Worker URL & secret (configured=${secret.isNotBlank()})")
        _statusMessage.value = "Worker configuration saved"
    }

    fun setDefaultNiche(niche: String) = viewModelScope.launch {
        repository.setDefaultNiche(niche)
    }

    fun setDefaultLanguage(language: String) = viewModelScope.launch {
        repository.setDefaultLanguage(language)
    }

    fun setWifiOnly(enabled: Boolean) = viewModelScope.launch { repository.setWifiOnlyUpload(enabled) }
    fun setAutoSchedule(enabled: Boolean) = viewModelScope.launch { repository.setAutoScheduleEnabled(enabled) }
    fun setDailyLimit(limit: Int) = viewModelScope.launch {
        repository.setDailyUploadLimit(limit)
        _statusMessage.value = "Daily limit updated"
    }

    fun onGoogleSignInAccount(email: String?, fallbackDisplayName: String?) {
        viewModelScope.launch {
            repository.setConnectedAccount(email, fallbackDisplayName)
            _isFetchingChannel.value = true
            when (val tokenRes = YouTubeAuthHelper.getAccessTokenSafe(getApplication())) {
                is YouTubeAuthHelper.TokenResult.Success -> {
                    val channelRes = YouTubeAuthHelper.fetchChannelTitle(tokenRes.token)
                    if (channelRes.isSuccess) {
                        val channelTitle = channelRes.getOrThrow()
                        repository.setConnectedAccount(email, channelTitle)
                        _statusMessage.value = "Connected YouTube channel: $channelTitle"
                    } else {
                        val msg = channelRes.exceptionOrNull()?.message ?: "Could not fetch channel title"
                        _statusMessage.value = "Signed in, but $msg"
                    }
                }
                is YouTubeAuthHelper.TokenResult.NeedsReauth -> {
                    _statusMessage.value = "Signed in, but YouTube permissions need consent."
                }
                is YouTubeAuthHelper.TokenResult.Error -> {
                    _statusMessage.value = "Signed in, token lookup error: ${tokenRes.message}"
                }
            }
            _isFetchingChannel.value = false
        }
    }

    fun clearConnectedAccount() {
        viewModelScope.launch {
            repository.setConnectedAccount(null, null)
            DebugLogger.log("YouTubeAuth", "Signed out from YouTube account")
            _statusMessage.value = "Signed out"
        }
    }

    fun clearLogs() {
        DebugLogger.clear()
        _statusMessage.value = "Debug logs cleared"
    }

    fun getLogsText(): String = DebugLogger.getAllAsText()

    class Factory(
        private val application: Application,
        private val repository: ShortsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(application, repository) as T
        }
    }
}
