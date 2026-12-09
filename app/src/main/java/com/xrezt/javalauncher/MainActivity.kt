package com.xrezt.javalauncher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import com.xrezt.javalauncher.data.LauncherPreferences
import com.xrezt.javalauncher.ui.GamePlayScreen
import com.xrezt.javalauncher.ui.LauncherHomeScreen
import com.xrezt.javalauncher.ui.OnyxColors
import com.xrezt.javalauncher.ui.SettingsScreen

private enum class AppRoute {
    LAUNCHER,
    GAME,
    IN_GAME_SETTINGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val initialSettings = LauncherPreferences.load(this)

        setContent {
            var settings by remember { mutableStateOf(initialSettings) }
            var currentRoute by remember { mutableStateOf(AppRoute.LAUNCHER) }

            val onyxScheme = darkColorScheme(
                primary = OnyxColors.Emerald,
                secondary = OnyxColors.Cyan,
                background = OnyxColors.BgDark,
                surface = OnyxColors.Surface
            )

            MaterialTheme(colorScheme = onyxScheme) {
                when (currentRoute) {
                    AppRoute.LAUNCHER -> LauncherHomeScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            settings = updated
                            LauncherPreferences.save(this@MainActivity, updated)
                        },
                        onLaunchGame = {
                            currentRoute = AppRoute.GAME
                        }
                    )

                    AppRoute.GAME -> GamePlayScreen(
                        settings = settings,
                        onOpenSettings = {
                            currentRoute = AppRoute.IN_GAME_SETTINGS
                        },
                        onExitToLauncher = {
                            currentRoute = AppRoute.LAUNCHER
                        }
                    )

                    AppRoute.IN_GAME_SETTINGS -> SettingsScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            settings = updated
                            LauncherPreferences.save(this@MainActivity, updated)
                        },
                        onBack = {
                            currentRoute = AppRoute.GAME
                        }
                    )
                }
            }
        }
    }
}
