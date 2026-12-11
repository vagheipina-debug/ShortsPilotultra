package com.shortspilot.ui.connect

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shortspilot.data.preferences.UserSettings
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.util.DebugLogger
import com.shortspilot.util.InstagramAuthHelper
import com.shortspilot.util.InstagramCallbackParseResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InstagramConnectUiState(
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val configuredAppId: String = "",
    val configuredRedirectUri: String = ""
)

class InstagramConnectViewModel(
    application: Application,
    private val repository: ShortsRepository
) : AndroidViewModel(application) {

    val settings: StateFlow<UserSettings> = repository.userSettings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserSettings()
    )

    private val _uiState = MutableStateFlow(InstagramConnectUiState())
    val uiState: StateFlow<InstagramConnectUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.userSettings.collect { s ->
                _uiState.update {
                    it.copy(
                        configuredAppId = InstagramAuthHelper.getConfiguredAppId(s.instagramAppId),
                        configuredRedirectUri = InstagramAuthHelper.getConfiguredRedirectUri(
                            savedRedirectUri = s.instagramRedirectUri,
                            workerBaseUrl = s.workerBaseUrl
                        )
                    )
                }
            }
        }

        viewModelScope.launch {
            InstagramAuthHelper.callbackEvents.collect { callbackUri ->
                handleOAuthCallback(callbackUri)
            }
        }
    }

    fun saveOAuthConfig(rawAppId: String, rawRedirectUri: String) {
        val cleanAppId = rawAppId.trim()
        if (cleanAppId.isBlank() || !cleanAppId.all { it.isDigit() }) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter a valid numeric Instagram App ID (from Instagram -> API setup with Instagram login).",
                    successMessage = null
                )
            }
            return
        }
        val normalizedRedirect = InstagramAuthHelper.normalizeRedirectUri(rawRedirectUri)
        if (normalizedRedirect.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter a valid HTTPS Cloudflare Worker URL (e.g. https://your-worker.workers.dev/instagram/callback).",
                    successMessage = null
                )
            }
            return
        }

        viewModelScope.launch {
            repository.setInstagramOAuthConfig(cleanAppId, normalizedRedirect)
            DebugLogger.log("InstagramAuth", "Saved public Instagram App ID and redirect URI")
            _uiState.update {
                it.copy(
                    configuredAppId = cleanAppId,
                    configuredRedirectUri = normalizedRedirect,
                    errorMessage = null,
                    successMessage = "Saved Instagram OAuth setup. Copy the Redirect URI into Meta Console, then tap Connect."
                )
            }
        }
    }

    fun importFromMetaEmbedUrl(rawEmbedUrl: String) {
        val parsed = InstagramAuthHelper.parseEmbedUrl(rawEmbedUrl)
        if (parsed == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "Could not find a valid Instagram App ID (client_id) in that URL. Copy the Embed URL from Meta -> Instagram -> Business login settings.",
                    successMessage = null
                )
            }
            return
        }
        val (clientId, redirectUri) = parsed
        val finalRedirect = redirectUri.ifBlank { _uiState.value.configuredRedirectUri }
        viewModelScope.launch {
            if (finalRedirect.isNotBlank()) {
                repository.setInstagramOAuthConfig(clientId, finalRedirect)
            }
            _uiState.update {
                it.copy(
                    configuredAppId = clientId,
                    configuredRedirectUri = finalRedirect,
                    errorMessage = null,
                    successMessage = if (finalRedirect.isNotBlank()) {
                        "Imported Instagram App ID & Redirect URI from Meta Embed URL!"
                    } else {
                        "Imported Instagram App ID ($clientId). Now enter your Cloudflare Worker URL and tap Save Setup."
                    }
                )
            }
        }
    }

    fun connectWithAccessToken(rawToken: String) {
        val cleanToken = InstagramAuthHelper.sanitizeAccessToken(rawToken)
        if (cleanToken.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Paste a valid Instagram User Access Token from Meta for Developers -> Instagram -> API setup with Instagram login -> 2. Generate access tokens.",
                    successMessage = null
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Verifying Instagram token with Meta…",
                    errorMessage = null,
                    successMessage = null
                )
            }
            val profileResult = InstagramAuthHelper.fetchProfile(cleanToken)
            profileResult.onSuccess { profile ->
                // Meta's generated Instagram Business Login tokens are 60-day long-lived tokens
                InstagramAuthHelper.saveAccessToken(
                    context = getApplication(),
                    accessToken = cleanToken,
                    expiresInSeconds = 5_184_000L,
                    graphHost = profile.graphHost
                )
                repository.setConnectedInstagramAccount(
                    userId = profile.userId,
                    username = profile.username,
                    displayName = profile.displayName,
                    avatarUrl = profile.avatarUrl,
                    accountType = profile.accountType,
                    needsReauth = false
                )
                DebugLogger.log("InstagramAuth", "Connected Instagram @${profile.username} via verified access token")
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = null,
                        successMessage = "Connected @${profile.username} for Reels publishing!"
                    )
                }
            }.onFailure { err ->
                val detail = err.message.orEmpty()
                val friendly = if (detail.contains("HTTP 400") || detail.contains("HTTP 401") || detail.contains("Invalid OAuth")) {
                    "Instagram rejected this token ($detail). Make sure you copied the token from Instagram -> API setup with Instagram login -> 2. Generate access tokens (not a Facebook Page token)."
                } else {
                    detail.ifBlank { "Could not verify Instagram token." }
                }
                DebugLogger.log("InstagramAuth", "Direct token verify failed: $detail")
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = friendly,
                        successMessage = null
                    )
                }
            }
        }
    }

    fun cancelPendingAuthorization() {
        _uiState.update {
            it.copy(
                isBusy = false,
                busyMessage = null
            )
        }
    }

    fun startAuthorization(context: Context) {
        viewModelScope.launch {
            val currentSettings = repository.userSettings.first()
            val appId = InstagramAuthHelper.getConfiguredAppId(currentSettings.instagramAppId)
            val redirectUri = InstagramAuthHelper.getConfiguredRedirectUri(
                savedRedirectUri = currentSettings.instagramRedirectUri,
                workerBaseUrl = currentSettings.workerBaseUrl
            )

            if (appId.isBlank() || redirectUri.isBlank()) {
                val missing = buildList {
                    if (appId.isBlank()) add("Instagram App ID")
                    if (redirectUri.isBlank()) add("Worker / Redirect URL")
                }.joinToString(" and ")
                _uiState.update {
                    it.copy(
                        errorMessage = "Enter and save your $missing below before tapping Connect Instagram Account.",
                        successMessage = null
                    )
                }
                DebugLogger.log("InstagramAuth", "Blocked OAuth start: missing $missing")
                return@launch
            }

            val state = InstagramAuthHelper.generateAndStoreOAuthState(getApplication())
            val authorizeUrl = InstagramAuthHelper.buildAuthorizeUrl(
                appId = appId,
                redirectUri = redirectUri,
                state = state
            )

            DebugLogger.log("InstagramAuth", "Launching Instagram Business OAuth in browser")
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Waiting for Instagram authorization…",
                    errorMessage = null,
                    successMessage = null
                )
            }

            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authorizeUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = "Could not open browser for Instagram login: ${err.message}"
                    )
                }
            }
        }
    }

    private fun handleOAuthCallback(uri: Uri) {
        InstagramAuthHelper.clearPendingCallbackReplay()
        val payload = uri.fragment ?: uri.encodedQuery

        when (val parsed = InstagramAuthHelper.parseCallbackFragment(payload)) {
            is InstagramCallbackParseResult.Error -> {
                DebugLogger.log("InstagramAuth", "OAuth callback error: ${parsed.message}")
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = parsed.message,
                        successMessage = null
                    )
                }
            }
            is InstagramCallbackParseResult.Success -> {
                val stateValid = InstagramAuthHelper.verifyAndConsumeOAuthState(getApplication(), parsed.state)
                if (!stateValid) {
                    DebugLogger.log("InstagramAuth", "Rejected OAuth callback due to state mismatch")
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = "Security verification failed (OAuth state mismatch). Tap Connect Instagram to try again.",
                            successMessage = null
                        )
                    }
                    return
                }

                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            isBusy = true,
                            busyMessage = "Loading Instagram account profile…",
                            errorMessage = null
                        )
                    }
                    InstagramAuthHelper.saveAccessToken(getApplication(), parsed.accessToken, parsed.expiresInSeconds)
                    val profileResult = InstagramAuthHelper.fetchProfile(parsed.accessToken)
                    profileResult.onSuccess { profile ->
                        repository.setConnectedInstagramAccount(
                            userId = profile.userId,
                            username = profile.username,
                            displayName = profile.displayName,
                            avatarUrl = profile.avatarUrl,
                            accountType = profile.accountType,
                            needsReauth = false
                        )
                        DebugLogger.log("InstagramAuth", "Connected Instagram @${profile.username} (${profile.accountType ?: "PRO"})")
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                errorMessage = null,
                                successMessage = "Connected @${profile.username} for Reels publishing!"
                            )
                        }
                    }.onFailure { err ->
                        InstagramAuthHelper.clearAccessToken(getApplication())
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                errorMessage = err.message ?: "Could not load Instagram profile."
                            )
                        }
                    }
                }
            }
        }
    }

    fun refreshProfile() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Refreshing Instagram profile…",
                    errorMessage = null,
                    successMessage = null
                )
            }
            val token = InstagramAuthHelper.refreshLongLivedTokenIfNeeded(getApplication())
            if (token.isNullOrBlank()) {
                repository.setInstagramNeedsReauth(true)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = "Instagram session expired. Tap Reconnect Instagram."
                    )
                }
                return@launch
            }
            InstagramAuthHelper.fetchProfile(token).onSuccess { profile ->
                repository.setConnectedInstagramAccount(
                    userId = profile.userId,
                    username = profile.username,
                    displayName = profile.displayName,
                    avatarUrl = profile.avatarUrl,
                    accountType = profile.accountType,
                    needsReauth = false
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        successMessage = "Instagram profile refreshed (@${profile.username})."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        errorMessage = err.message ?: "Failed to refresh Instagram profile."
                    )
                }
            }
        }
    }

    fun disconnectAccount() {
        viewModelScope.launch {
            InstagramAuthHelper.clearAccessToken(getApplication())
            repository.setConnectedInstagramAccount(
                userId = null,
                username = null,
                displayName = null,
                avatarUrl = null,
                accountType = null,
                needsReauth = false
            )
            DebugLogger.log("InstagramAuth", "Disconnected Instagram account and cleared encrypted token")
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    errorMessage = null,
                    successMessage = "Instagram account disconnected."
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
            return InstagramConnectViewModel(application, repository) as T
        }
    }
}
