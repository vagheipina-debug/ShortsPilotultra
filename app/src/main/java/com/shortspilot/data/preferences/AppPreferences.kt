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
    val wifiOnlyUpload: Boolean = false,
    val autoScheduleEnabled: Boolean = true,
    val dailyUploadLimit: Int = 3,
    val defaultPrivacyStatus: String = "private"
) {
    val isYouTubeConnected: Boolean
        get() = !connectedChannelName.isNullOrBlank() || !connectedEmail.isNullOrBlank()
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
        val WIFI_ONLY_UPLOAD = booleanPreferencesKey("wifi_only_upload")
        val AUTO_SCHEDULE_ENABLED = booleanPreferencesKey("auto_schedule_enabled")
        val DAILY_UPLOAD_LIMIT = intPreferencesKey("daily_upload_limit")
        val DEFAULT_PRIVACY_STATUS = stringPreferencesKey("default_privacy_status")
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
            wifiOnlyUpload = prefs[Keys.WIFI_ONLY_UPLOAD] ?: false,
            autoScheduleEnabled = prefs[Keys.AUTO_SCHEDULE_ENABLED] ?: true,
            dailyUploadLimit = prefs[Keys.DAILY_UPLOAD_LIMIT] ?: 3,
            defaultPrivacyStatus = prefs[Keys.DEFAULT_PRIVACY_STATUS] ?: "private"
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

    suspend fun setWifiOnlyUpload(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_UPLOAD] = enabled }
    }

    suspend fun setAutoScheduleEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SCHEDULE_ENABLED] = enabled }
    }

    suspend fun setDailyUploadLimit(limit: Int) {
        context.dataStore.edit { it[Keys.DAILY_UPLOAD_LIMIT] = limit.coerceIn(1, 50) }
    }
}
