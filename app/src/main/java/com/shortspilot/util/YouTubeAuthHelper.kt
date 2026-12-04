package com.shortspilot.util

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object YouTubeAuthHelper {

    const val SCOPE_YOUTUBE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
    const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"

    private const val OAUTH_SCOPE_STRING =
        "oauth2:$SCOPE_YOUTUBE_UPLOAD $SCOPE_YOUTUBE_READONLY"

    private const val CHANNELS_ME_URL =
        "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true"

    private val gson = Gson()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    sealed class TokenResult {
        data class Success(val token: String) : TokenResult()
        data object NeedsReauth : TokenResult()
        data class Error(val message: String) : TokenResult()
    }

    fun getSignInIntent(context: Context): Intent {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_YOUTUBE_UPLOAD), Scope(SCOPE_YOUTUBE_READONLY))
            .build()
        return GoogleSignIn.getClient(context, gso).signInIntent
    }

    fun getLastSignedInAccount(context: Context): GoogleSignInAccount? {
        return GoogleSignIn.getLastSignedInAccount(context)
    }

    suspend fun getAccessTokenSafe(context: Context): TokenResult = withContext(Dispatchers.IO) {
        val account = getLastSignedInAccount(context)?.account
            ?: return@withContext TokenResult.NeedsReauth
        try {
            val token = GoogleAuthUtil.getToken(context, account, OAUTH_SCOPE_STRING)
            TokenResult.Success(token)
        } catch (e: UserRecoverableAuthException) {
            DebugLogger.log("YouTubeAuth", "UserRecoverableAuthException: re-auth required")
            TokenResult.NeedsReauth
        } catch (e: Exception) {
            val msg = e.message ?: "Failed to fetch OAuth token"
            DebugLogger.log("YouTubeAuth", "Token error: $msg")
            TokenResult.Error(msg)
        }
    }

    suspend fun fetchChannelTitle(accessToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(CHANNELS_ME_URL)
                .get()
                .header("Authorization", "Bearer $accessToken")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()
                DebugLogger.log("YouTubeChannel", "GET channels?mine=true -> HTTP $code")
                if (!response.isSuccessful) {
                    throw IllegalStateException("Channel lookup failed (HTTP $code)")
                }
                val root = gson.fromJson(body, JsonObject::class.java)
                val items = root?.getAsJsonArray("items")
                val firstItem = items?.firstOrNull()?.asJsonObject
                val title = firstItem?.getAsJsonObject("snippet")?.get("title")?.asString
                if (title.isNullOrBlank()) {
                    throw IllegalStateException("No YouTube channel found for this account")
                }
                DebugLogger.log("YouTubeChannel", "Connected channel: $title")
                title
            }
        }
    }

    fun signOut(context: Context, onComplete: () -> Unit) {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
        GoogleSignIn.getClient(context, gso).signOut().addOnCompleteListener { onComplete() }
    }
}
