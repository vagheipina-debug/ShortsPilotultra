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

enum class TemplateApplyReason {
    ENABLE_APPLY_ALL,
    UPDATE_TEMPLATE_WHILE_APPLY_ALL,
    RESET_QUEUE_TO_DEFAULT
}

data class OverwriteConfirmation(
    val customEditedCount: Int,
    val reason: TemplateApplyReason
)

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

    private val _overwriteConfirmation = MutableStateFlow<OverwriteConfirmation?>(null)
    val overwriteConfirmation: StateFlow<OverwriteConfirmation?> = _overwriteConfirmation.asStateFlow()

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }

    fun setAiModeEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.setAiModeEnabled(enabled)
        DebugLogger.log(
            "Settings",
            if (enabled) "Switched to AI Mode (Optional)" else "Switched to Default Mode (No AI)"
        )
        _statusMessage.value = if (enabled) {
            "AI Mode enabled"
        } else {
            "Default Mode (No AI) active"
        }
    }

    fun requestSaveDefaultTemplate(title: String, description: String, hashtags: String) =
        viewModelScope.launch {
            repository.saveDefaultMetadataTemplate(title, description, hashtags)
            DebugLogger.log("Template", "Saved default metadata template")

            if (settings.value.applySameMetadataToAll && title.trim().isNotBlank()) {
                val customCount = repository.countEditableVideosWithCustomMetadata()
                if (customCount > 0) {
                    _overwriteConfirmation.value = OverwriteConfirmation(
                        customEditedCount = customCount,
                        reason = TemplateApplyReason.UPDATE_TEMPLATE_WHILE_APPLY_ALL
                    )
                } else {
                    val count = repository.applyDefaultTemplateToQueue(overwriteCustomEdited = false)
                    _statusMessage.value = if (count > 0) {
                        "Default template saved & applied to $count video(s)"
                    } else {
                        "Default template saved"
                    }
                }
            } else {
                _statusMessage.value = "Default template saved"
            }
        }

    fun requestToggleApplyToAll(
        enabled: Boolean,
        title: String,
        description: String,
        hashtags: String
    ) = viewModelScope.launch {
        if (!enabled) {
            repository.setApplySameMetadataToAll(false)
            DebugLogger.log("Template", "Disabled Apply Same Metadata to All Videos")
            _statusMessage.value = "Apply Same Metadata to All disabled"
            return@launch
        }

        if (title.trim().isBlank()) {
            _statusMessage.value = "Enter a Default Title first before enabling Apply to All"
            return@launch
        }

        repository.saveDefaultMetadataTemplate(title, description, hashtags)
        val customCount = repository.countEditableVideosWithCustomMetadata()
        if (customCount > 0) {
            _overwriteConfirmation.value = OverwriteConfirmation(
                customEditedCount = customCount,
                reason = TemplateApplyReason.ENABLE_APPLY_ALL
            )
        } else {
            repository.setApplySameMetadataToAll(true)
            val count = repository.applyDefaultTemplateToQueue(overwriteCustomEdited = false)
            DebugLogger.log("Template", "Enabled Apply to All -> updated $count queued video(s)")
            _statusMessage.value = if (count > 0) {
                "Apply to All enabled ($count queued video(s) updated)"
            } else {
                "Apply to All enabled for new videos"
            }
        }
    }

    fun requestResetQueueToDefault(title: String, description: String, hashtags: String) =
        viewModelScope.launch {
            if (title.trim().isBlank()) {
                _statusMessage.value = "Enter a Default Title first to reset videos"
                return@launch
            }
            repository.saveDefaultMetadataTemplate(title, description, hashtags)
            val customCount = repository.countEditableVideosWithCustomMetadata()
            if (customCount > 0) {
                _overwriteConfirmation.value = OverwriteConfirmation(
                    customEditedCount = customCount,
                    reason = TemplateApplyReason.RESET_QUEUE_TO_DEFAULT
                )
            } else {
                val count = repository.applyDefaultTemplateToQueue(overwriteCustomEdited = false)
                _statusMessage.value = "Reset $count queued video(s) to default template"
            }
        }

    fun confirmOverwriteDecision(overwriteCustomEdited: Boolean) = viewModelScope.launch {
        val pending = _overwriteConfirmation.value ?: return@launch
        _overwriteConfirmation.value = null

        if (pending.reason == TemplateApplyReason.ENABLE_APPLY_ALL) {
            repository.setApplySameMetadataToAll(true)
        }

        val count = repository.applyDefaultTemplateToQueue(overwriteCustomEdited = overwriteCustomEdited)
        DebugLogger.log(
            "Template",
            "Applied default template to $count video(s) (overwriteCustom=$overwriteCustomEdited)"
        )
        _statusMessage.value = if (overwriteCustomEdited) {
            "Applied default template to $count video(s)"
        } else {
            "Updated $count video(s); individually edited videos kept"
        }
    }

    fun dismissOverwriteConfirmation() {
        _overwriteConfirmation.value = null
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
