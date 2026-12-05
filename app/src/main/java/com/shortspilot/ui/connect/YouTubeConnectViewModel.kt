package com.shortspilot.ui.connect

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.util.YouTubeAuthHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YouTubeConnectUiState(
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val pendingResolution: PendingIntent? = null,
    val installedPackageName: String = "",
    val installedApkSha1: String = ""
)

class YouTubeConnectViewModel(
    application: Application,
    private val repository: ShortsRepository
) : AndroidViewModel(application) {

    val settings: StateFlow<UserSettings> = repository.userSettings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserSettings()
        )

    private val _uiState = MutableStateFlow(
        YouTubeConnectUiState(
            installedPackageName = application.packageName,
            installedApkSha1 = YouTubeAuthHelper.getInstalledApkSha1(application) ?: "Unavailable"
        )
    )
    val uiState: StateFlow<YouTubeConnectUiState> = _uiState.asStateFlow()

    fun consumeResolutionIntent() {
        _uiState.update { it.copy(pendingResolution = null) }
    }

    fun clearBanners() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun startAuthorization(activityContext: Context = getApplication()) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Requesting Google & YouTube authorization…",
                    errorMessage = null,
                    successMessage = null
                )
            }
            when (val res = YouTubeAuthHelper.authorizeInteractive(activityContext)) {
                is YouTubeAuthHelper.AuthFlowResult.Authorized -> {
                    fetchAndSaveChannel(res.accessToken)
                }
                is YouTubeAuthHelper.AuthFlowResult.NeedsResolution -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            pendingResolution = res.pendingIntent
                        )
                    }
                }
                is YouTubeAuthHelper.AuthFlowResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    /**
     * Always parses the intent through AuthorizationClient.getAuthorizationResultFromIntent()
     * so real Google Play Services ApiException codes (e.g. 10, 28444, 12500) are surfaced
     * instead of being masked as a generic cancellation.
     */
    fun onResolutionResult(activityContext: Context, resultCode: Int, data: Intent?) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Verifying YouTube channel…",
                    errorMessage = null
                )
            }
            val tokenResult = YouTubeAuthHelper.parseAuthorizationIntent(
                context = activityContext,
                resultCode = resultCode,
                data = data
            )
            if (tokenResult.isSuccess) {
                fetchAndSaveChannel(tokenResult.getOrThrow())
            } else {
                val msg = tokenResult.exceptionOrNull()?.message
                    ?: "Could not complete Google authorization."
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = msg
                    )
                }
            }
        }
    }

    fun refreshChannel() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Refreshing YouTube channel details…",
                    errorMessage = null,
                    successMessage = null
                )
            }
            when (val tokenRes = YouTubeAuthHelper.getAccessTokenSilent(getApplication())) {
                is YouTubeAuthHelper.TokenResult.Success -> {
                    fetchAndSaveChannel(tokenRes.token)
                }
                is YouTubeAuthHelper.TokenResult.NeedsReauth -> {
                    repository.setAuthNeedsReauth(true)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = "Authorization expired. Tap Reconnect Google & YouTube to re-authorize."
                        )
                    }
                }
                is YouTubeAuthHelper.TokenResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = tokenRes.message
                        )
                    }
                }
            }
        }
    }

    fun disconnectAccount() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Revoking YouTube authorization…",
                    errorMessage = null,
                    successMessage = null
                )
            }
            YouTubeAuthHelper.disconnectAccount(getApplication())
            repository.setConnectedAccount(
                email = null,
                channelName = null,
                channelAvatarUrl = null,
                channelId = null,
                needsReauth = false
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    successMessage = "YouTube account disconnected and access token cleared."
                )
            }
        }
    }

    private suspend fun fetchAndSaveChannel(accessToken: String) {
        _uiState.update { it.copy(isBusy = true, busyMessage = "Loading YouTube channel profile…") }
        val profileResult = YouTubeAuthHelper.fetchChannelProfile(accessToken)
        if (profileResult.isSuccess) {
            val profile = profileResult.getOrThrow()
            repository.setConnectedAccount(
                email = profile.email,
                channelName = profile.channelTitle,
                channelAvatarUrl = profile.avatarUrl,
                channelId = profile.channelId,
                needsReauth = false
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    errorMessage = null,
                    successMessage = "Connected to ${profile.channelTitle}"
                )
            }
        } else {
            val errMsg = profileResult.exceptionOrNull()?.message
                ?: "Could not fetch YouTube channel details."
            if (errMsg.contains("401")) {
                YouTubeAuthHelper.clearCachedToken(getApplication(), accessToken)
                repository.setAuthNeedsReauth(true)
            }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    errorMessage = errMsg
                )
            }
        }
    }

    class Factory(
        private val application: Application,
        private val repository: ShortsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return YouTubeConnectViewModel(application, repository) as T
        }
    }
}
