package com.shortspilot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.shortspilot.ui.navigation.Routes
import com.shortspilot.ui.navigation.ShortsPilotNavGraph
import com.shortspilot.ui.theme.ShortsPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openSettings = intent?.getBooleanExtra("open_settings", false) == true
        setContent {
            ShortsPilotTheme {
                ShortsPilotNavGraph(
                    startDestination = if (openSettings) Routes.SETTINGS else Routes.DASHBOARD
                )
            }
        }
    }
}
