package com.shortspilot.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "shortspilot_prefs")

data class UserSettings(
    val aiModeEnabled: Boolean = false,
    val applySameMetadataToAll: Boolean = false,
    val defaultTemplateTitle: String = "",
    val defaultTemplateDescription: String = "",
    val defaultTemplateHashtags: String = "#Shorts",
    val workerBaseUrl: String = "",
    val workerAppSecret: String = "",
    val defaultNiche: String = "General",
    val defaultLanguage: String = "English",
    val connectedEmail: String? = null,
    val connectedChannelName: String? = null,
    val connectedChannelAvatarUrl: String? = null,
    val connectedChannelId: String? = null,
    val authNeedsReauth: Boolean = false,
    val instagramUserId: String? = null,
    val instagramUsername: String? = null,
    val instagramDisplayName: String? = null,
    val instagramAvatarUrl: String? = null,
    val instagramAccountType: String? = null,
    val instagramNeedsReauth: Boolean = false,
    val instagramAutoCrosspost: Boolean = true,
    val instagramAppId: String = "",
    val instagramRedirectUri: String = "",
    val wifiOnlyUpload: Boolean = false,
    val autoScheduleEnabled: Boolean = true,
    val dailyUploadLimit: Int = 3,
    val defaultPrivacyStatus: String = "private",
    val themeMode: String = "dark"
) {
    val isYouTubeConnected: Boolean
        get() = !connectedChannelName.isNullOrBlank() || !connectedEmail.isNullOrBlank()

    val isInstagramConnected: Boolean
        get() = !instagramUserId.isNullOrBlank() && !instagramUsername.isNullOrBlank()
}

class AppPreferences(private val context: Context) {

    private object Keys {
        val AI_MODE_ENABLED = booleanPreferencesKey("ai_mode_enabled")
        val APPLY_SAME_METADATA_TO_ALL = booleanPreferencesKey("apply_same_metadata_to_all")
        val DEFAULT_TEMPLATE_TITLE = stringPreferencesKey("default_template_title")
        val DEFAULT_TEMPLATE_DESCRIPTION = stringPreferencesKey("default_template_description")
        val DEFAULT_TEMPLATE_HASHTAGS = stringPreferencesKey("default_template_hashtags")
        val WORKER_BASE_URL = stringPreferencesKey("worker_base_url")
        val WORKER_APP_SECRET = stringPreferencesKey("worker_app_secret")
        val DEFAULT_NICHE = stringPreferencesKey("default_niche")
        val DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
        val CONNECTED_EMAIL = stringPreferencesKey("connected_email")
        val CONNECTED_CHANNEL_NAME = stringPreferencesKey("connected_channel_name")
        val CONNECTED_CHANNEL_AVATAR_URL = stringPreferencesKey("connected_channel_avatar_url")
        val CONNECTED_CHANNEL_ID = stringPreferencesKey("connected_channel_id")
        val AUTH_NEEDS_REAUTH = booleanPreferencesKey("auth_needs_reauth")
        val INSTAGRAM_USER_ID = stringPreferencesKey("instagram_user_id")
        val INSTAGRAM_USERNAME = stringPreferencesKey("instagram_username")
        val INSTAGRAM_DISPLAY_NAME = stringPreferencesKey("instagram_display_name")
        val INSTAGRAM_AVATAR_URL = stringPreferencesKey("instagram_avatar_url")
        val INSTAGRAM_ACCOUNT_TYPE = stringPreferencesKey("instagram_account_type")
        val INSTAGRAM_NEEDS_REAUTH = booleanPreferencesKey("instagram_needs_reauth")
        val INSTAGRAM_AUTO_CROSSPOST = booleanPreferencesKey("instagram_auto_crosspost")
        val INSTAGRAM_APP_ID = stringPreferencesKey("instagram_app_id")
        val INSTAGRAM_REDIRECT_URI = stringPreferencesKey("instagram_redirect_uri")
        val WIFI_ONLY_UPLOAD = booleanPreferencesKey("wifi_only_upload")
        val AUTO_SCHEDULE_ENABLED = booleanPreferencesKey("auto_schedule_enabled")
        val DAILY_UPLOAD_LIMIT = intPreferencesKey("daily_upload_limit")
        val DEFAULT_PRIVACY_STATUS = stringPreferencesKey("default_privacy_status")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            aiModeEnabled = prefs[Keys.AI_MODE_ENABLED] ?: false,
            applySameMetadataToAll = prefs[Keys.APPLY_SAME_METADATA_TO_ALL] ?: false,
            defaultTemplateTitle = prefs[Keys.DEFAULT_TEMPLATE_TITLE] ?: "",
            defaultTemplateDescription = prefs[Keys.DEFAULT_TEMPLATE_DESCRIPTION] ?: "",
            defaultTemplateHashtags = prefs[Keys.DEFAULT_TEMPLATE_HASHTAGS] ?: "#Shorts",
            workerBaseUrl = prefs[Keys.WORKER_BASE_URL] ?: "",
            workerAppSecret = prefs[Keys.WORKER_APP_SECRET] ?: "",
            defaultNiche = prefs[Keys.DEFAULT_NICHE] ?: "General",
            defaultLanguage = prefs[Keys.DEFAULT_LANGUAGE] ?: "English",
            connectedEmail = prefs[Keys.CONNECTED_EMAIL],
            connectedChannelName = prefs[Keys.CONNECTED_CHANNEL_NAME],
            connectedChannelAvatarUrl = prefs[Keys.CONNECTED_CHANNEL_AVATAR_URL],
            connectedChannelId = prefs[Keys.CONNECTED_CHANNEL_ID],
            authNeedsReauth = prefs[Keys.AUTH_NEEDS_REAUTH] ?: false,
            instagramUserId = prefs[Keys.INSTAGRAM_USER_ID],
            instagramUsername = prefs[Keys.INSTAGRAM_USERNAME],
            instagramDisplayName = prefs[Keys.INSTAGRAM_DISPLAY_NAME],
            instagramAvatarUrl = prefs[Keys.INSTAGRAM_AVATAR_URL],
            instagramAccountType = prefs[Keys.INSTAGRAM_ACCOUNT_TYPE],
            instagramNeedsReauth = prefs[Keys.INSTAGRAM_NEEDS_REAUTH] ?: false,
            instagramAutoCrosspost = prefs[Keys.INSTAGRAM_AUTO_CROSSPOST] ?: true,
            instagramAppId = prefs[Keys.INSTAGRAM_APP_ID] ?: "",
            instagramRedirectUri = prefs[Keys.INSTAGRAM_REDIRECT_URI] ?: "",
            wifiOnlyUpload = prefs[Keys.WIFI_ONLY_UPLOAD] ?: false,
            autoScheduleEnabled = prefs[Keys.AUTO_SCHEDULE_ENABLED] ?: true,
            dailyUploadLimit = prefs[Keys.DAILY_UPLOAD_LIMIT] ?: 3,
            defaultPrivacyStatus = prefs[Keys.DEFAULT_PRIVACY_STATUS] ?: "private",
            themeMode = prefs[Keys.THEME_MODE] ?: "dark"
        )
    }

    suspend fun setAiModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AI_MODE_ENABLED] = enabled }
    }

    suspend fun setApplySameMetadataToAll(enabled: Boolean) {
        context.dataStore.edit { it[Keys.APPLY_SAME_METADATA_TO_ALL] = enabled }
    }

    suspend fun saveDefaultMetadataTemplate(title: String, description: String, hashtags: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_TEMPLATE_TITLE] = title.trim()
            prefs[Keys.DEFAULT_TEMPLATE_DESCRIPTION] = description.trim()
            prefs[Keys.DEFAULT_TEMPLATE_HASHTAGS] = hashtags.trim().ifEmpty { "#Shorts" }
        }
    }

    suspend fun setWorkerBaseUrl(url: String) {
        context.dataStore.edit { it[Keys.WORKER_BASE_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setWorkerAppSecret(secret: String) {
        context.dataStore.edit { it[Keys.WORKER_APP_SECRET] = secret.trim() }
    }

    suspend fun setDefaultNiche(niche: String) {
        val trimmed = niche.trim().ifEmpty { "General" }
        context.dataStore.edit { it[Keys.DEFAULT_NICHE] = trimmed }
    }

    suspend fun setDefaultLanguage(language: String) {
        val trimmed = language.trim().ifEmpty { "English" }
        context.dataStore.edit { it[Keys.DEFAULT_LANGUAGE] = trimmed }
    }

    suspend fun setConnectedAccount(
        email: String?,
        channelName: String?,
        channelAvatarUrl: String? = null,
        channelId: String? = null,
        needsReauth: Boolean = false
    ) {
        val safeAvatar = channelAvatarUrl?.takeIf { it.startsWith("https://") }
        context.dataStore.edit { prefs ->
            if (!email.isNullOrBlank()) prefs[Keys.CONNECTED_EMAIL] = email else prefs.remove(Keys.CONNECTED_EMAIL)
            if (!channelName.isNullOrBlank()) prefs[Keys.CONNECTED_CHANNEL_NAME] = channelName else prefs.remove(Keys.CONNECTED_CHANNEL_NAME)
            if (!safeAvatar.isNullOrBlank()) prefs[Keys.CONNECTED_CHANNEL_AVATAR_URL] = safeAvatar else prefs.remove(Keys.CONNECTED_CHANNEL_AVATAR_URL)
            if (!channelId.isNullOrBlank()) prefs[Keys.CONNECTED_CHANNEL_ID] = channelId else prefs.remove(Keys.CONNECTED_CHANNEL_ID)
            prefs[Keys.AUTH_NEEDS_REAUTH] = needsReauth
        }
    }

    suspend fun setAuthNeedsReauth(needsReauth: Boolean) {
        context.dataStore.edit { it[Keys.AUTH_NEEDS_REAUTH] = needsReauth }
    }

    suspend fun setConnectedInstagramAccount(
        userId: String?,
        username: String?,
        displayName: String? = null,
        avatarUrl: String? = null,
        accountType: String? = null,
        needsReauth: Boolean = false
    ) {
        val safeAvatar = avatarUrl?.takeIf { it.startsWith("https://") }
        context.dataStore.edit { prefs ->
            if (!userId.isNullOrBlank()) prefs[Keys.INSTAGRAM_USER_ID] = userId else prefs.remove(Keys.INSTAGRAM_USER_ID)
            if (!username.isNullOrBlank()) prefs[Keys.INSTAGRAM_USERNAME] = username else prefs.remove(Keys.INSTAGRAM_USERNAME)
            if (!displayName.isNullOrBlank()) prefs[Keys.INSTAGRAM_DISPLAY_NAME] = displayName else prefs.remove(Keys.INSTAGRAM_DISPLAY_NAME)
            if (!safeAvatar.isNullOrBlank()) prefs[Keys.INSTAGRAM_AVATAR_URL] = safeAvatar else prefs.remove(Keys.INSTAGRAM_AVATAR_URL)
            if (!accountType.isNullOrBlank()) prefs[Keys.INSTAGRAM_ACCOUNT_TYPE] = accountType else prefs.remove(Keys.INSTAGRAM_ACCOUNT_TYPE)
            prefs[Keys.INSTAGRAM_NEEDS_REAUTH] = needsReauth
        }
    }

    suspend fun setInstagramNeedsReauth(needsReauth: Boolean) {
        context.dataStore.edit { it[Keys.INSTAGRAM_NEEDS_REAUTH] = needsReauth }
    }

    suspend fun setInstagramAutoCrosspost(enabled: Boolean) {
        context.dataStore.edit { it[Keys.INSTAGRAM_AUTO_CROSSPOST] = enabled }
    }

    suspend fun setInstagramOAuthConfig(appId: String, redirectUri: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.INSTAGRAM_APP_ID] = appId.trim()
            prefs[Keys.INSTAGRAM_REDIRECT_URI] = redirectUri.trim()
        }
    }

    suspend fun setWifiOnlyUpload(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_UPLOAD] = enabled }
    }

    suspend fun setAutoScheduleEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SCHEDULE_ENABLED] = enabled }
    }

    suspend fun setDailyUploadLimit(limit: Int) {
        context.dataStore.edit { it[Keys.DAILY_UPLOAD_LIMIT] = limit.coerceIn(1, 50) }
    }

    suspend fun setThemeMode(mode: String) {
        val safe = when (mode) {
            "light", "system" -> mode
            else -> "dark"
        }
        context.dataStore.edit { it[Keys.THEME_MODE] = safe }
    }
}
