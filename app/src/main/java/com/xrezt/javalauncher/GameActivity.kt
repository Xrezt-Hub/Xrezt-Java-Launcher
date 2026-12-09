package com.xrezt.javalauncher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.xrezt.javalauncher.data.LauncherPreferences
import com.xrezt.javalauncher.ui.GamePlayScreen
import com.xrezt.javalauncher.ui.OnyxColors
import com.xrezt.javalauncher.ui.SettingsScreen
import kotlin.system.exitProcess

/**
 * Runs Minecraft in its own isolated `:game` process so native exits/crashes
 * return cleanly to Onyx Launcher with a full persistent `latest.log`.
 */
class GameActivity : ComponentActivity() {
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
            var showSettings by remember { mutableStateOf(false) }

            val onyxScheme = darkColorScheme(
                primary = OnyxColors.Emerald,
                secondary = OnyxColors.Cyan,
                background = OnyxColors.BgDark,
                surface = OnyxColors.Surface
            )

            MaterialTheme(colorScheme = onyxScheme) {
                if (showSettings) {
                    SettingsScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            settings = updated
                            LauncherPreferences.save(this@GameActivity, updated)
                        },
                        onBack = { showSettings = false }
                    )
                } else {
                    GamePlayScreen(
                        settings = settings,
                        onOpenSettings = { showSettings = true },
                        onExitToLauncher = {
                            finish()
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Cleanly tear down the isolated :game process so the next launch gets a fresh JVM
        if (isFinishing) {
            exitProcess(0)
        }
    }
}
