package com.xrezt.javalauncher

import android.content.Intent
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
import com.xrezt.javalauncher.ui.LauncherHomeScreen
import com.xrezt.javalauncher.ui.OnyxColors

class MainActivity : ComponentActivity() {
    private var resumeTrigger by mutableIntStateOf(0)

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

            // Reload settings whenever returning from GameActivity
            LaunchedEffect(resumeTrigger) {
                settings = LauncherPreferences.load(this@MainActivity)
            }

            val onyxScheme = darkColorScheme(
                primary = OnyxColors.Emerald,
                secondary = OnyxColors.Cyan,
                background = OnyxColors.BgDark,
                surface = OnyxColors.Surface
            )

            MaterialTheme(colorScheme = onyxScheme) {
                LauncherHomeScreen(
                    settings = settings,
                    resumeSignal = resumeTrigger,
                    onUpdateSettings = { updated ->
                        settings = updated
                        LauncherPreferences.save(this@MainActivity, updated)
                    },
                    onLaunchGame = {
                        LauncherPreferences.save(this@MainActivity, settings)
                        startActivity(Intent(this@MainActivity, GameActivity::class.java))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTrigger++
    }
}
