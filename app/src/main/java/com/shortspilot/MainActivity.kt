package com.shortspilot

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.shortspilot.ui.navigation.Routes
import com.shortspilot.ui.navigation.ShortsPilotNavGraph
import com.shortspilot.ui.theme.ShortsPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val openConnect = intent?.getBooleanExtra("open_connect", false) == true
        val openSettings = intent?.getBooleanExtra("open_settings", false) == true
        val startDestination = when {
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
}
