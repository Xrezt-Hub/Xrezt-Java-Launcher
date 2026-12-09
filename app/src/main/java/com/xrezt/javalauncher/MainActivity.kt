package com.xrezt.javalauncher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.xrezt.javalauncher.data.LauncherPreferences
import com.xrezt.javalauncher.ui.GamePlayScreen
import com.xrezt.javalauncher.ui.LauncherHomeScreen
import com.xrezt.javalauncher.ui.SettingsScreen

private enum class LauncherScreenRoute {
    HOME,
    SETTINGS,
    GAME
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val initialSettings = LauncherPreferences.load(this)

        setContent {
            var settings by remember { mutableStateOf(initialSettings) }
            var currentRoute by remember { mutableStateOf(LauncherScreenRoute.HOME) }
            var previousRoute by remember { mutableStateOf(LauncherScreenRoute.HOME) }

            val darkScheme = darkColorScheme(
                primary = Color(0xFF1F6FEB),
                secondary = Color(0xFF3FB950),
                background = Color(0xFF0D1117),
                surface = Color(0xFF161B22)
            )

            MaterialTheme(colorScheme = darkScheme) {
                when (currentRoute) {
                    LauncherScreenRoute.HOME -> LauncherHomeScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            settings = updated
                            LauncherPreferences.save(this@MainActivity, updated)
                        },
                        onOpenSettings = {
                            previousRoute = LauncherScreenRoute.HOME
                            currentRoute = LauncherScreenRoute.SETTINGS
                        },
                        onLaunchGame = {
                            currentRoute = LauncherScreenRoute.GAME
                        }
                    )

                    LauncherScreenRoute.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            settings = updated
                            LauncherPreferences.save(this@MainActivity, updated)
                        },
                        onBack = {
                            currentRoute = previousRoute
                        }
                    )

                    LauncherScreenRoute.GAME -> GamePlayScreen(
                        settings = settings,
                        onOpenSettings = {
                            previousRoute = LauncherScreenRoute.GAME
                            currentRoute = LauncherScreenRoute.SETTINGS
                        },
                        onExitToLauncher = {
                            currentRoute = LauncherScreenRoute.HOME
                        }
                    )
                }
            }
        }
    }
}
