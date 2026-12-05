package com.shortspilot.util

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class YouTubeChannelProfile(
    val email: String?,
    val channelId: String,
    val channelTitle: String,
    val avatarUrl: String?
)

object YouTubeAuthHelper {

    const val SCOPE_YOUTUBE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
    const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"
    const val SCOPE_USERINFO_EMAIL = "https://www.googleapis.com/auth/userinfo.email"

    private const val CHANNELS_ME_URL =
        "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true"
    private const val USERINFO_URL =
        "https://www.googleapis.com/oauth2/v3/userinfo"
    private const val OAUTH_REVOKE_URL =
        "https://oauth2.googleapis.com/revoke"

    private val gson = Gson()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    sealed class AuthFlowResult {
        data class Authorized(val accessToken: String) : AuthFlowResult()
        data class NeedsResolution(val pendingIntent: PendingIntent) : AuthFlowResult()
        data class Error(val message: String, val statusCode: Int? = null) : AuthFlowResult()
    }

    sealed class TokenResult {
        data class Success(val token: String) : TokenResult()
        data object NeedsReauth : TokenResult()
        data class Error(val message: String) : TokenResult()
    }

    private fun buildAuthorizationRequest(): AuthorizationRequest {
        return AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope(SCOPE_YOUTUBE_UPLOAD),
                    Scope(SCOPE_YOUTUBE_READONLY),
                    Scope(SCOPE_USERINFO_EMAIL)
                )
            )
            .build()
    }

    fun isPlayServicesAvailable(context: Context): Boolean {
        val status = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        return status == ConnectionResult.SUCCESS
    }

    /**
     * Reads the exact SHA-1 signing certificate fingerprint of the currently installed APK.
     */
    @Suppress("DEPRECATION")
    fun getInstalledApkSha1(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo ?: return null
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
            } else {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                info.signatures
            }
            val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return null
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { byte -> "%02X".format(byte) }
        }.getOrNull()
    }

    /**
     * Interactive authorization using Google Identity Services AuthorizationClient.
     * Returns either an immediate valid accessToken, a PendingIntent to launch via
     * ActivityResultContracts.StartIntentSenderForResult, or an actionable error.
     */
    suspend fun authorizeInteractive(context: Context): AuthFlowResult = withContext(Dispatchers.IO) {
        if (!isPlayServicesAvailable(context)) {
            val msg = "Google Play Services is unavailable or outdated on this device. Update Google Play Services and try again."
            DebugLogger.log("YouTubeAuth", msg)
            return@withContext AuthFlowResult.Error(msg)
        }
        try {
            val authClient = if (context is Activity) {
                Identity.getAuthorizationClient(context)
            } else {
                Identity.getAuthorizationClient(context.applicationContext)
            }
            val result = authClient.authorize(buildAuthorizationRequest()).awaitTask()
            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    DebugLogger.log("YouTubeAuth", "Authorization consent UI required")
                    AuthFlowResult.NeedsResolution(pendingIntent)
                } else {
                    AuthFlowResult.Error("Google authorization prompt could not be launched.")
                }
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    DebugLogger.log("YouTubeAuth", "Authorized silently via AuthorizationClient")
                    AuthFlowResult.Authorized(token)
                } else {
                    AuthFlowResult.Error("Google did not return an access token. Check OAuth consent screen and try again.")
                }
            }
        } catch (e: Exception) {
            val statusCode = (e as? ApiException)?.statusCode
            val friendly = mapAuthException(e)
            DebugLogger.log("YouTubeAuth", "AuthorizationClient error (code=$statusCode): $friendly")
            AuthFlowResult.Error(friendly, statusCode)
        }
    }

    /**
     * Parses the activity result returned from StartIntentSenderForResult.
     * Always invokes getAuthorizationResultFromIntent(data) when data != null, even if
     * resultCode != RESULT_OK, so real Google Play Services ApiException codes are surfaced.
     */
    fun parseAuthorizationIntent(context: Context, resultCode: Int, data: Intent?): Result<String> {
        DebugLogger.log("YouTubeAuth", "Resolution returned resultCode=$resultCode, hasData=${data != null}")
        if (data == null) {
            val msg = if (resultCode == Activity.RESULT_CANCELED) {
                "Google authorization closed without a result. If you did not tap Cancel, verify that your Android OAuth Client ID in Google Cloud Console matches the exact Package Name and Installed APK SHA-1 shown below, and that your Gmail is listed under Audience -> Test users."
            } else {
                "Google authorization returned no data (resultCode=$resultCode)."
            }
            DebugLogger.log("YouTubeAuth", msg)
            return Result.failure(IllegalStateException(msg))
        }
        return runCatching {
            val authClient = if (context is Activity) {
                Identity.getAuthorizationClient(context)
            } else {
                Identity.getAuthorizationClient(context.applicationContext)
            }
            val result = authClient.getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                throw IllegalStateException("Google authorization finished without an access token.")
            }
            DebugLogger.log("YouTubeAuth", "Consent granted and access token acquired")
            token
        }.recoverCatching { err ->
            val code = (err as? ApiException)?.statusCode
            val friendly = mapAuthException(err)
            DebugLogger.log("YouTubeAuth", "Consent result error (code=$code, resultCode=$resultCode): $friendly")
            throw IllegalStateException(friendly, err)
        }
    }

    /**
     * Silent token acquisition for background uploads (UploadShortWorker) and channel refresh.
     * Never launches UI; returns NeedsReauth if consent or re-authentication is required.
     */
    suspend fun getAccessTokenSilent(context: Context): TokenResult = withContext(Dispatchers.IO) {
        if (!isPlayServicesAvailable(context)) {
            return@withContext TokenResult.Error("Google Play Services is unavailable.")
        }
        try {
            val result = Identity.getAuthorizationClient(context)
                .authorize(buildAuthorizationRequest())
                .awaitTask()

            if (result.hasResolution()) {
                DebugLogger.log("YouTubeAuth", "Silent token check requires interactive re-authorization")
                TokenResult.NeedsReauth
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    TokenResult.Success(token)
                } else {
                    TokenResult.NeedsReauth
                }
            }
        } catch (e: ApiException) {
            when (e.statusCode) {
                CommonStatusCodes.SIGN_IN_REQUIRED,
                CommonStatusCodes.RESOLUTION_REQUIRED,
                CommonStatusCodes.INVALID_ACCOUNT -> {
                    DebugLogger.log("YouTubeAuth", "Silent auth requires re-auth (code=${e.statusCode})")
                    TokenResult.NeedsReauth
                }
                else -> {
                    val msg = mapAuthException(e)
                    DebugLogger.log("YouTubeAuth", "Silent auth error (code=${e.statusCode}): $msg")
                    TokenResult.Error(msg)
                }
            }
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to fetch OAuth access token"
            DebugLogger.log("YouTubeAuth", "Silent auth exception: $msg")
            TokenResult.Error(msg)
        }
    }

    /**
     * Clears a stale/expired OAuth token from Google Play Services cache (e.g., after HTTP 401).
     */
    suspend fun clearCachedToken(context: Context, accessToken: String?) = withContext(Dispatchers.IO) {
        if (accessToken.isNullOrBlank()) return@withContext
        runCatching {
            GoogleAuthUtil.clearToken(context, accessToken)
            DebugLogger.log("YouTubeAuth", "Cleared stale access token from Play Services cache")
        }.onFailure { err ->
            DebugLogger.log("YouTubeAuth", "clearToken warning: ${err.message}")
        }
    }

    /**
     * Revokes the active OAuth token with Google and clears it from Play Services cache.
     */
    suspend fun disconnectAccount(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tokenResult = getAccessTokenSilent(context)
            if (tokenResult is TokenResult.Success) {
                val token = tokenResult.token
                // Revoke on Google's OAuth endpoint using POST form body (never put token in URL/logs)
                runCatching {
                    val body = FormBody.Builder()
                        .add("token", token)
                        .build()
                    val request = Request.Builder()
                        .url(OAUTH_REVOKE_URL)
                        .post(body)
                        .build()
                    httpClient.newCall(request).execute().use { resp ->
                        DebugLogger.log("YouTubeAuth", "POST oauth2/revoke -> HTTP ${resp.code}")
                    }
                }
                clearCachedToken(context, token)
            }
            DebugLogger.log("YouTubeAuth", "Disconnected YouTube account cleanly")
        }
    }

    /**
     * Fetches the authenticated Google email (userinfo) and YouTube channel profile
     * (channel ID, title, and HTTPS avatar URL) using the authorized OAuth access token.
     */
    suspend fun fetchChannelProfile(accessToken: String): Result<YouTubeChannelProfile> =
        withContext(Dispatchers.IO) {
            runCatching {
                val email = fetchGoogleEmail(accessToken)

                val request = Request.Builder()
                    .url(CHANNELS_ME_URL)
                    .get()
                    .header("Authorization", "Bearer $accessToken")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val body = response.body?.string().orEmpty()
                    DebugLogger.log("YouTubeChannel", "GET channels?part=snippet&mine=true -> HTTP $code")

                    if (!response.isSuccessful) {
                        throw IllegalStateException(mapChannelHttpError(code, body))
                    }

                    parseChannelProfileJson(body, email)
                }
            }
        }

    private fun fetchGoogleEmail(accessToken: String): String? {
        return runCatching {
            val request = Request.Builder()
                .url(USERINFO_URL)
                .get()
                .header("Authorization", "Bearer $accessToken")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                gson.fromJson(body, JsonObject::class.java)?.get("email")?.asString
            }
        }.getOrNull()
    }

    internal fun parseChannelProfileJson(jsonBody: String, email: String?): YouTubeChannelProfile {
        val root = gson.fromJson(jsonBody, JsonObject::class.java)
        val items = root?.getAsJsonArray("items")
        val firstItem = items?.firstOrNull()?.asJsonObject
            ?: throw IllegalStateException(
                "No YouTube channel was found for this Google account. Create a YouTube channel in YouTube Studio first, then reconnect."
            )

        val channelId = firstItem.get("id")?.asString.orEmpty()
        val snippet = firstItem.getAsJsonObject("snippet")
        val title = snippet?.get("title")?.asString
        if (title.isNullOrBlank()) {
            throw IllegalStateException("Connected Google account returned an empty YouTube channel name.")
        }

        val thumbnails = snippet.getAsJsonObject("thumbnails")
        val rawAvatarUrl = thumbnails?.getAsJsonObject("high")?.get("url")?.asString
            ?: thumbnails?.getAsJsonObject("medium")?.get("url")?.asString
            ?: thumbnails?.getAsJsonObject("default")?.get("url")?.asString
        val safeAvatarUrl = rawAvatarUrl?.takeIf { it.startsWith("https://") }

        DebugLogger.log("YouTubeChannel", "Verified channel: $title (id=$channelId, hasAvatar=${safeAvatarUrl != null})")
        return YouTubeChannelProfile(
            email = email,
            channelId = channelId,
            channelTitle = title,
            avatarUrl = safeAvatarUrl
        )
    }

    internal fun mapChannelHttpError(httpCode: Int, responseBody: String): String {
        val lower = responseBody.lowercase()
        return when {
            httpCode == 401 ->
                "YouTube authorization expired or was revoked (HTTP 401). Tap Reconnect to authorize again."
            httpCode == 403 && (lower.contains("accessnotconfigured") || lower.contains("has not been used in project")) ->
                "YouTube Data API v3 is not enabled in your Google Cloud project (HTTP 403). Enable YouTube Data API v3 in Google Cloud Console and retry."
            httpCode == 403 && lower.contains("quotaexceeded") ->
                "YouTube Data API daily quota has been exceeded (HTTP 403). Try again after midnight Pacific Time."
            httpCode == 403 && lower.contains("insufficient") ->
                "Missing YouTube permissions (HTTP 403). Disconnect and reconnect while allowing YouTube channel & upload access."
            httpCode == 403 ->
                "YouTube API denied access (HTTP 403). Verify YouTube Data API v3 is enabled and your Google account is listed as a Test User in OAuth Consent Screen."
            httpCode in 500..599 ->
                "YouTube servers returned a temporary error (HTTP $httpCode). Please try again shortly."
            else ->
                "Failed to load YouTube channel details (HTTP $httpCode)."
        }
    }

    internal fun mapAuthStatusCode(statusCode: Int, rawMessage: String? = null): String {
        return when (statusCode) {
            CommonStatusCodes.DEVELOPER_ERROR, 28444 -> // 10 or Identity Auth developer mismatch
                "Google OAuth configuration mismatch (Error $statusCode). Make sure your Android OAuth 2.0 Client ID in Google Cloud Console matches package com.shortspilot and the exact Installed App SHA-1 shown below, and that your Gmail is listed under Audience -> Test users."
            CommonStatusCodes.CANCELED, 12501 ->
                "Sign-in was canceled (Error $statusCode). If you did not cancel, verify your Android OAuth Client SHA-1 and Test users in Google Cloud Console."
            CommonStatusCodes.NETWORK_ERROR -> // 7
                "Network error while contacting Google Play Services (Error 7). Check your internet connection and try again."
            CommonStatusCodes.SIGN_IN_REQUIRED -> // 4
                "Google sign-in is required (Error 4). Tap Connect Google & YouTube to continue."
            CommonStatusCodes.INTERNAL_ERROR -> // 8
                "Temporary Google Play Services internal error (Error 8). Wait a moment and retry."
            12500 ->
                "Google Sign-In failed (Error 12500). Verify your OAuth Consent Screen is configured in Google Cloud Console and your Google email is added under Test Users."
            12502 ->
                "A sign-in request is already in progress. Please wait and try again."
            else ->
                "Google authorization failed (Error $statusCode)${rawMessage?.let { ": $it" }.orEmpty()}."
        }
    }

    fun mapAuthException(throwable: Throwable): String {
        return when (throwable) {
            is ApiException -> mapAuthStatusCode(throwable.statusCode, throwable.localizedMessage)
            is IOException -> "Network error while communicating with Google. Check your internet connection."
            else -> throwable.message ?: "Google authorization failed unexpectedly."
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exception ->
            if (cont.isActive) cont.resumeWithException(exception)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
