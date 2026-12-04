package com.shortspilot.util

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object YouTubeAuthHelper {

    const val SCOPE_YOUTUBE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
    const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"

    private const val OAUTH_SCOPE_STRING =
        "oauth2:$SCOPE_YOUTUBE_UPLOAD $SCOPE_YOUTUBE_READONLY"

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
            TokenResult.NeedsReauth
        } catch (e: Exception) {
            TokenResult.Error(e.message ?: "Failed to fetch OAuth token")
        }
    }

    fun signOut(context: Context, onComplete: () -> Unit) {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
        GoogleSignIn.getClient(context, gso).signOut().addOnCompleteListener { onComplete() }
    }
}
