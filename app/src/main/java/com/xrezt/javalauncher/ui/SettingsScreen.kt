package com.xrezt.javalauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader

@Composable
fun SettingsScreen(
    settings: LauncherSettings,
    onUpdateSettings: (LauncherSettings) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var cacheClearedMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1117))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CUSTOM LAUNCHER SETTINGS",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F6FEB))
            ) {
                Text("Save & Back")
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left Column: Engine & Performance
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2128)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("JAVA ENGINE & GRAPHICS", color = Color(0xFF58A6FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)

                    Text("RAM Allocation: ${settings.ramMb} MB", color = Color.White, fontSize = 13.sp)
                    Slider(
                        value = settings.ramMb.toFloat(),
                        onValueChange = { value ->
                            val snapped = ((value / 256f).toInt() * 256).coerceIn(1024, 6144)
                            onUpdateSettings(settings.copy(ramMb = snapped))
                        },
                        valueRange = 1024f..6144f
                    )

                    Text("OpenGL Renderer", color = Color.White, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("GL4ES", "HolyGL4ES", "Zink").forEach { renderer ->
                            FilterChip(
                                selected = settings.renderer == renderer,
                                onClick = { onUpdateSettings(settings.copy(renderer = renderer)) },
                                label = { Text(renderer) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = settings.customJvmArgs,
                        onValueChange = { onUpdateSettings(settings.copy(customJvmArgs = it)) },
                        label = { Text("Custom JVM Arguments") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = {
                            MinecraftFileDownloader.clearCache(context)
                            cacheClearedMessage = "Downloaded game files cleared."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Downloaded Minecraft Files", color = Color(0xFFF85149))
                    }

                    cacheClearedMessage?.let { msg ->
                        Text(msg, color = Color(0xFF3FB950), fontSize = 12.sp)
                    }
                }
            }

            // Right Column: WASD + Sneak HUD Controls
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2128)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("TOUCH CONTROLS & HUD", color = Color(0xFF3FB950), fontSize = 12.sp, fontWeight = FontWeight.Bold)

                    Text("Control Button Scale: ${String.format("%.2fx", settings.controlScale)}", color = Color.White, fontSize = 13.sp)
                    Slider(
                        value = settings.controlScale,
                        onValueChange = { onUpdateSettings(settings.copy(controlScale = it)) },
                        valueRange = 0.75f..1.35f
                    )

                    Text("HUD Opacity: ${(settings.controlOpacity * 100).toInt()}%", color = Color.White, fontSize = 13.sp)
                    Slider(
                        value = settings.controlOpacity,
                        onValueChange = { onUpdateSettings(settings.copy(controlOpacity = it)) },
                        valueRange = 0.25f..1.0f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Center Sneak Mode", color = Color.White, fontSize = 13.sp)
                            Text(
                                if (settings.sneakToggleMode) "Tap once to crouch / tap again to stand"
                                else "Hold down to sneak",
                                color = Color(0xFF8B949E),
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = settings.sneakToggleMode,
                            onCheckedChange = { onUpdateSettings(settings.copy(sneakToggleMode = it)) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show HUD Controls on Start", color = Color.White, fontSize = 13.sp)
                        Switch(
                            checked = settings.showHudOnStart,
                            onCheckedChange = { onUpdateSettings(settings.copy(showHudOnStart = it)) }
                        )
                    }
                }
            }
        }
    }
}
