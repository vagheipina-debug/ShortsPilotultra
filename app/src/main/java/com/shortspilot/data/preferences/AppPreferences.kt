package com.shortspilot.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "shortspilot_prefs")

data class UserSettings(
    val workerBaseUrl: String = "",
    val workerAppSecret: String = "",
    val defaultNiche: String = "General",
    val defaultLanguage: String = "English",
    val connectedEmail: String? = null,
    val connectedChannelName: String? = null,
    val wifiOnlyUpload: Boolean = true,
    val autoScheduleEnabled: Boolean = true,
    val dailyUploadLimit: Int = 3,
    val defaultPrivacyStatus: String = "private"
)

class AppPreferences(private val context: Context) {

    private object Keys {
        val WORKER_BASE_URL = stringPreferencesKey("worker_base_url")
        val WORKER_APP_SECRET = stringPreferencesKey("worker_app_secret")
        val DEFAULT_NICHE = stringPreferencesKey("default_niche")
        val DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
        val CONNECTED_EMAIL = stringPreferencesKey("connected_email")
        val CONNECTED_CHANNEL_NAME = stringPreferencesKey("connected_channel_name")
        val WIFI_ONLY_UPLOAD = booleanPreferencesKey("wifi_only_upload")
        val AUTO_SCHEDULE_ENABLED = booleanPreferencesKey("auto_schedule_enabled")
        val DAILY_UPLOAD_LIMIT = intPreferencesKey("daily_upload_limit")
        val DEFAULT_PRIVACY_STATUS = stringPreferencesKey("default_privacy_status")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            workerBaseUrl = prefs[Keys.WORKER_BASE_URL] ?: "",
            workerAppSecret = prefs[Keys.WORKER_APP_SECRET] ?: "",
            defaultNiche = prefs[Keys.DEFAULT_NICHE] ?: "General",
            defaultLanguage = prefs[Keys.DEFAULT_LANGUAGE] ?: "English",
            connectedEmail = prefs[Keys.CONNECTED_EMAIL],
            connectedChannelName = prefs[Keys.CONNECTED_CHANNEL_NAME],
            wifiOnlyUpload = prefs[Keys.WIFI_ONLY_UPLOAD] ?: true,
            autoScheduleEnabled = prefs[Keys.AUTO_SCHEDULE_ENABLED] ?: true,
            dailyUploadLimit = prefs[Keys.DAILY_UPLOAD_LIMIT] ?: 3,
            defaultPrivacyStatus = prefs[Keys.DEFAULT_PRIVACY_STATUS] ?: "private"
        )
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

    suspend fun setConnectedAccount(email: String?, channelName: String?) {
        context.dataStore.edit { prefs ->
            if (email != null) prefs[Keys.CONNECTED_EMAIL] = email else prefs.remove(Keys.CONNECTED_EMAIL)
            if (channelName != null) prefs[Keys.CONNECTED_CHANNEL_NAME] = channelName else prefs.remove(Keys.CONNECTED_CHANNEL_NAME)
        }
    }

    suspend fun setWifiOnlyUpload(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_UPLOAD] = enabled }
    }

    suspend fun setAutoScheduleEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SCHEDULE_ENABLED] = enabled }
    }

    suspend fun setDailyUploadLimit(limit: Int) {
        context.dataStore.edit { it[Keys.DAILY_UPLOAD_LIMIT] = limit.coerceIn(1, 10) }
    }
}
