package com.shortspilot

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.shortspilot.ui.navigation.Routes
import com.shortspilot.ui.navigation.ShortsPilotNavGraph
import com.shortspilot.ui.theme.ShortsPilotTheme
import com.shortspilot.util.InstagramAuthHelper

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        handleIncomingAuthIntent(intent)

        val openConnect = intent?.getBooleanExtra("open_connect", false) == true
        val openInstagramConnect = intent?.getBooleanExtra("open_instagram_connect", false) == true ||
            (intent?.data?.scheme == "shortspilot" && intent?.data?.host == "instagram-auth")
        val openSettings = intent?.getBooleanExtra("open_settings", false) == true
        val startDestination = when {
            openInstagramConnect -> Routes.INSTAGRAM_CONNECT
            openConnect -> Routes.CONNECT
            openSettings -> Routes.SETTINGS
            else -> Routes.DASHBOARD
        }
        setContent {
            ShortsPilotTheme {
                ShortsPilotNavGraph(startDestination = startDestination)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingAuthIntent(intent)
    }

    private fun handleIncomingAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "shortspilot" && data.host == "instagram-auth") {
            InstagramAuthHelper.deliverCallbackUri(data)
        }
    }
}
