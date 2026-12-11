package com.shortspilot.util

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.shortspilot.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class InstagramProfileInfo(
    val userId: String,
    val username: String,
    val displayName: String?,
    val avatarUrl: String?,
    val accountType: String?,
    val graphHost: String = InstagramAuthHelper.HOST_INSTAGRAM_GRAPH
)

sealed class InstagramCallbackParseResult {
    data class Success(val accessToken: String, val expiresInSeconds: Long, val state: String) : InstagramCallbackParseResult()
    data class Error(val message: String) : InstagramCallbackParseResult()
}

object InstagramAuthHelper {

    const val CALLBACK_DEEP_LINK = "shortspilot://instagram-auth"
    const val REQUIRED_SCOPES = "instagram_business_basic,instagram_business_content_publish"
    const val HOST_INSTAGRAM_GRAPH = "https://graph.instagram.com/v22.0"
    const val HOST_FACEBOOK_GRAPH = "https://graph.facebook.com/v22.0"

    private const val PREFS_NAME = "shortspilot_ig_vault"
    private const val KEY_ENCRYPTED_TOKEN = "enc_token"
    private const val KEY_EXPIRES_AT_MS = "expires_at_ms"
    private const val KEY_PENDING_STATE = "pending_oauth_state"
    private const val KEY_GRAPH_HOST = "graph_host"
    private const val KEYSTORE_ALIAS = "shortspilot_ig_token_aes"

    private val gson = Gson()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val _callbackEvents = MutableSharedFlow<Uri>(replay = 1, extraBufferCapacity = 2)
    val callbackEvents: SharedFlow<Uri> = _callbackEvents.asSharedFlow()

    fun deliverCallbackUri(uri: Uri) {
        if (uri.scheme == "shortspilot" && uri.host == "instagram-auth") {
            _callbackEvents.tryEmit(uri)
        }
    }

    fun clearPendingCallbackReplay() {
        _callbackEvents.resetReplayCache()
    }

    fun getConfiguredAppId(savedAppId: String = ""): String {
        val local = savedAppId.trim()
        if (local.isNotBlank() && !local.startsWith("YOUR_")) return local
        val raw = BuildConfig.INSTAGRAM_APP_ID.trim()
        return if (raw.isBlank() || raw.startsWith("YOUR_")) "" else raw
    }

    fun getConfiguredRedirectUri(savedRedirectUri: String = "", workerBaseUrl: String = ""): String {
        val local = normalizeRedirectUri(savedRedirectUri)
        if (local.isNotBlank()) return local
        val fromBuild = normalizeRedirectUri(BuildConfig.INSTAGRAM_REDIRECT_URI)
        if (fromBuild.isNotBlank()) return fromBuild
        return normalizeRedirectUri(workerBaseUrl)
    }

    internal fun normalizeRedirectUri(rawInput: String): String {
        val trimmed = rawInput.trim().trimEnd('/')
        if (trimmed.isBlank() || trimmed.contains("YOUR_")) return ""
        if (!trimmed.startsWith("https://", ignoreCase = true)) return ""
        val afterScheme = trimmed.substringAfter("://")
        if (afterScheme.isBlank() || afterScheme.startsWith("/") || afterScheme.contains(" ")) return ""
        return if (!afterScheme.contains('/')) {
            "$trimmed/instagram/callback"
        } else {
            trimmed
        }
    }

    fun generateAndStoreOAuthState(context: Context): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val state = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_STATE, state)
            .apply()
        return state
    }

    fun verifyAndConsumeOAuthState(context: Context, returnedState: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val expected = prefs.getString(KEY_PENDING_STATE, null)
        prefs.edit().remove(KEY_PENDING_STATE).apply()
        return !expected.isNullOrBlank() && expected == returnedState
    }

    fun buildAuthorizeUrl(appId: String, redirectUri: String, state: String): String {
        val encRedirect = URLEncoder.encode(redirectUri, "UTF-8")
        val encScope = URLEncoder.encode(REQUIRED_SCOPES, "UTF-8")
        val encState = URLEncoder.encode(state, "UTF-8")
        return "https://www.instagram.com/oauth/authorize" +
            "?force_reauth=true" +
            "&client_id=${URLEncoder.encode(appId, "UTF-8")}" +
            "&redirect_uri=$encRedirect" +
            "&response_type=code" +
            "&scope=$encScope" +
            "&state=$encState"
    }

    /**
     * Extracts (client_id, redirect_uri) from Meta's generated Instagram Business Login Embed URL.
     * Returns null if no valid numeric client_id is found.
     */
    internal fun parseEmbedUrl(rawUrl: String): Pair<String, String>? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return null
        val query = trimmed.substringAfter('?', missingDelimiterValue = "").substringBefore('#')
        if (query.isBlank()) return null

        val params = mutableMapOf<String, String>()
        query.split('&').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrNull().orEmpty()
                val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull().orEmpty()
                if (key.isNotBlank()) params[key] = value
            }
        }
        val clientId = params["client_id"]?.trim().orEmpty()
        if (clientId.isBlank() || !clientId.all { it.isDigit() }) return null
        val redirectUri = normalizeRedirectUri(params["redirect_uri"].orEmpty())
        return clientId to redirectUri
    }

    /**
     * Cleans a pasted Meta Instagram User Access Token (strips optional "Bearer ", quotes, and whitespace).
     */
    internal fun sanitizeAccessToken(rawInput: String): String {
        val trimmed = rawInput.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
            .trim('"', '\'')
        if (trimmed.length < 20 || trimmed.any { it.isWhitespace() }) return ""
        return trimmed
    }

    internal fun parseCallbackFragment(fragmentOrQuery: String?): InstagramCallbackParseResult {
        if (fragmentOrQuery.isNullOrBlank()) {
            return InstagramCallbackParseResult.Error("Instagram authorization returned an empty response.")
        }
        val params = mutableMapOf<String, String>()
        fragmentOrQuery.split('&').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                params[key] = value
            }
        }
        val error = params["error"] ?: params["error_description"]
        if (!error.isNullOrBlank()) {
            return InstagramCallbackParseResult.Error(error)
        }
        val token = params["access_token"]
        val state = params["state"].orEmpty()
        if (token.isNullOrBlank()) {
            return InstagramCallbackParseResult.Error("No Instagram access token was returned.")
        }
        val expiresIn = params["expires_in"]?.toLongOrNull()?.coerceAtLeast(300L) ?: 5_184_000L
        return InstagramCallbackParseResult.Success(
            accessToken = token,
            expiresInSeconds = expiresIn,
            state = state
        )
    }

    fun saveAccessToken(
        context: Context,
        accessToken: String,
        expiresInSeconds: Long,
        graphHost: String = HOST_INSTAGRAM_GRAPH
    ) {
        val encrypted = encryptToken(accessToken)
        val expiresAtMs = System.currentTimeMillis() + (expiresInSeconds * 1000L)
        val safeHost = if (graphHost == HOST_FACEBOOK_GRAPH) HOST_FACEBOOK_GRAPH else HOST_INSTAGRAM_GRAPH
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENCRYPTED_TOKEN, encrypted)
            .putLong(KEY_EXPIRES_AT_MS, expiresAtMs)
            .putString(KEY_GRAPH_HOST, safeHost)
            .apply()
    }

    fun getGraphBaseUrl(context: Context): String {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GRAPH_HOST, HOST_INSTAGRAM_GRAPH)
        return if (stored == HOST_FACEBOOK_GRAPH) HOST_FACEBOOK_GRAPH else HOST_INSTAGRAM_GRAPH
    }

    fun getAccessToken(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY_ENCRYPTED_TOKEN, null) ?: return null
        val expiresAtMs = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        if (expiresAtMs > 0L && System.currentTimeMillis() >= expiresAtMs) {
            return null
        }
        return decryptToken(encrypted)
    }

    fun clearAccessToken(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ENCRYPTED_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .remove(KEY_PENDING_STATE)
            .remove(KEY_GRAPH_HOST)
            .apply()
    }

    suspend fun fetchProfile(accessToken: String): Result<InstagramProfileInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val igResult = runCatching { fetchFromInstagramGraph(accessToken) }
            if (igResult.isSuccess) {
                return@runCatching igResult.getOrThrow()
            }
            if (accessToken.startsWith("EAA", ignoreCase = false)) {
                val fbResult = runCatching { fetchFromFacebookGraph(accessToken) }
                if (fbResult.isSuccess) {
                    return@runCatching fbResult.getOrThrow()
                }
                throw fbResult.exceptionOrNull() ?: igResult.exceptionOrNull()!!
            }
            throw igResult.exceptionOrNull()!!
        }
    }

    private fun fetchFromInstagramGraph(accessToken: String): InstagramProfileInfo {
        val request = Request.Builder()
            .url("$HOST_INSTAGRAM_GRAPH/me?fields=user_id,id,username,name,profile_picture_url,account_type")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            DebugLogger.log("InstagramAuth", "GET graph.instagram.com/v22.0/me -> HTTP ${response.code}")
            if (response.code == 401 || response.code == 403) {
                throw IllegalStateException("Instagram authorization expired or denied (HTTP ${response.code}). Reconnect your account.")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("Could not load Instagram profile (HTTP ${response.code}): ${extractGraphError(body)}")
            }
            val root = gson.fromJson(body, JsonObject::class.java)
                ?: throw IllegalStateException("Invalid Instagram profile response.")
            val userId = root.get("user_id")?.asString?.takeIf { it.isNotBlank() }
                ?: root.get("id")?.asString?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Instagram user ID missing. Ensure this is a Creator or Business account.")
            val username = root.get("username")?.asString?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Instagram username missing from profile response.")
            val displayName = root.get("name")?.asString?.takeIf { it.isNotBlank() }
            val avatarUrl = root.get("profile_picture_url")?.asString?.takeIf { it.startsWith("https://") }
            val accountType = root.get("account_type")?.asString?.takeIf { it.isNotBlank() }

            return InstagramProfileInfo(
                userId = userId,
                username = username,
                displayName = displayName,
                avatarUrl = avatarUrl,
                accountType = accountType,
                graphHost = HOST_INSTAGRAM_GRAPH
            )
        }
    }

    private fun fetchFromFacebookGraph(accessToken: String): InstagramProfileInfo {
        // 1) Try Facebook Pages linked to an Instagram Business/Creator account
        val accountsReq = Request.Builder()
            .url("$HOST_FACEBOOK_GRAPH/me/accounts?fields=id,name,instagram_business_account{id,username,name,profile_picture_url}")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(accountsReq).execute().use { response ->
            val body = response.body?.string().orEmpty()
            DebugLogger.log("InstagramAuth", "GET graph.facebook.com/v22.0/me/accounts -> HTTP ${response.code}")
            if (response.isSuccessful) {
                val data = gson.fromJson(body, JsonObject::class.java)?.getAsJsonArray("data")
                if (data != null) {
                    for (el in data) {
                        val igObj = el?.asJsonObject?.getAsJsonObject("instagram_business_account") ?: continue
                        val id = igObj.get("id")?.asString?.takeIf { it.isNotBlank() } ?: continue
                        val username = igObj.get("username")?.asString?.takeIf { it.isNotBlank() }
                            ?: igObj.get("name")?.asString?.takeIf { it.isNotBlank() }
                            ?: id
                        return InstagramProfileInfo(
                            userId = id,
                            username = username,
                            displayName = igObj.get("name")?.asString?.takeIf { it.isNotBlank() },
                            avatarUrl = igObj.get("profile_picture_url")?.asString?.takeIf { it.startsWith("https://") },
                            accountType = "BUSINESS",
                            graphHost = HOST_FACEBOOK_GRAPH
                        )
                    }
                }
            }
        }

        // 2) Fallback for Meta Business System User tokens with directly assigned Instagram accounts
        val assignedReq = Request.Builder()
            .url("$HOST_FACEBOOK_GRAPH/me/assigned_instagram_accounts?fields=id,username,name,profile_picture_url")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(assignedReq).execute().use { response ->
            val body = response.body?.string().orEmpty()
            DebugLogger.log("InstagramAuth", "GET graph.facebook.com/v22.0/me/assigned_instagram_accounts -> HTTP ${response.code}")
            if (response.isSuccessful) {
                val data = gson.fromJson(body, JsonObject::class.java)?.getAsJsonArray("data")
                val first = data?.firstOrNull()?.asJsonObject
                val id = first?.get("id")?.asString?.takeIf { it.isNotBlank() }
                if (id != null) {
                    val username = first.get("username")?.asString?.takeIf { it.isNotBlank() }
                        ?: first.get("name")?.asString?.takeIf { it.isNotBlank() }
                        ?: id
                    return InstagramProfileInfo(
                        userId = id,
                        username = username,
                        displayName = first.get("name")?.asString?.takeIf { it.isNotBlank() },
                        avatarUrl = first.get("profile_picture_url")?.asString?.takeIf { it.startsWith("https://") },
                        accountType = "BUSINESS",
                        graphHost = HOST_FACEBOOK_GRAPH
                    )
                }
            }
            throw IllegalStateException(
                "No linked Instagram Business account found on this Facebook token. Tap the blue \"Generate Instagram Access Token\" button in Meta Explorer (starts with IGAA...) and paste that token instead."
            )
        }
    }

    suspend fun refreshLongLivedTokenIfNeeded(context: Context): String? = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentToken = getAccessToken(context) ?: return@withContext null
        val graphHost = getGraphBaseUrl(context)
        if (graphHost == HOST_FACEBOOK_GRAPH) {
            return@withContext currentToken
        }
        val expiresAtMs = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        val remainingMs = expiresAtMs - System.currentTimeMillis()
        // Refresh automatically when fewer than 7 days remain
        if (remainingMs > 7L * 24 * 60 * 60 * 1000L) {
            return@withContext currentToken
        }

        val url = "https://graph.instagram.com/refresh_access_token" +
            "?grant_type=ig_refresh_token&access_token=${URLEncoder.encode(currentToken, "UTF-8")}"
        val refreshed = runCatching {
            httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = gson.fromJson(response.body?.string().orEmpty(), JsonObject::class.java)
                val newToken = json?.get("access_token")?.asString?.takeIf { it.isNotBlank() }
                val newExpires = json?.get("expires_in")?.asLong ?: 5_184_000L
                if (newToken != null) {
                    saveAccessToken(context, newToken, newExpires, HOST_INSTAGRAM_GRAPH)
                    DebugLogger.log("InstagramAuth", "Refreshed long-lived Instagram token")
                    newToken
                } else {
                    null
                }
            }
        }.getOrNull()
        refreshed ?: currentToken
    }

    private fun extractGraphError(raw: String): String {
        val msg = runCatching {
            gson.fromJson(raw, JsonObject::class.java)
                ?.getAsJsonObject("error")
                ?.get("message")?.asString
        }.getOrNull()
        return msg?.takeIf { it.isNotBlank() } ?: raw.take(160)
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: run {
            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }
    }.getOrNull()

    private fun encryptToken(plainToken: String): String {
        val key = getOrCreateKeystoreSecretKey()
            ?: return "plain:${Base64.encodeToString(plainToken.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)}"
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainToken.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "gcm:$ivB64:$ctB64"
    }

    private fun decryptToken(stored: String): String? = runCatching {
        when {
            stored.startsWith("gcm:") -> {
                val parts = stored.split(':')
                if (parts.size != 3) return null
                val key = getOrCreateKeystoreSecretKey() ?: return null
                val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                val ciphertext = Base64.decode(parts[2], Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
            }
            stored.startsWith("plain:") -> {
                String(Base64.decode(stored.removePrefix("plain:"), Base64.NO_WRAP), StandardCharsets.UTF_8)
            }
            else -> null
        }
    }.getOrNull()
}
