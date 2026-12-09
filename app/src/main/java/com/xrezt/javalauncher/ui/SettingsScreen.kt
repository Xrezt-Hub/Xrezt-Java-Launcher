package com.xrezt.javalauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: LauncherSettings,
    onUpdateSettings: (LauncherSettings) -> Unit,
    onCacheCleared: () -> Unit = {},
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var cacheMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (onBack != null) {
                    Modifier
                        .background(OnyxColors.BgDark)
                        .padding(18.dp)
                } else {
                    Modifier
                }
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "CUSTOM SETTINGS",
                    color = OnyxColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Tune performance, renderer, and your WASD + Sneak overlay",
                    color = OnyxColors.TextSecondary,
                    fontSize = 11.sp
                )
            }

            if (onBack != null) {
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save & Return", color = Color(0xFF04140E), fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Left Column: Engine & Storage
            GlassCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "PERFORMANCE & GRAPHICS",
                        color = OnyxColors.CyanBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )

                    // RAM Slider
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Memory Allocation", color = OnyxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("${settings.ramMb} MB", color = OnyxColors.EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = settings.ramMb.toFloat(),
                            onValueChange = { v ->
                                val snapped = ((v / 256f).toInt() * 256).coerceIn(1024, 6144)
                                onUpdateSettings(settings.copy(ramMb = snapped))
                            },
                            valueRange = 1024f..6144f,
                            colors = SliderDefaults.colors(
                                thumbColor = OnyxColors.EmeraldBright,
                                activeTrackColor = OnyxColors.Emerald,
                                inactiveTrackColor = OnyxColors.Border
                            )
                        )
                    }

                    // Renderer Picker
                    Text("Graphics Renderer", color = OnyxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("GL4ES", "HolyGL4ES", "Zink").forEach { renderer ->
                            val selected = settings.renderer == renderer
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) OnyxColors.Emerald.copy(alpha = 0.22f) else Color(0xFF0B111E))
                                    .border(
                                        1.dp,
                                        if (selected) OnyxColors.EmeraldBright else OnyxColors.Border,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onUpdateSettings(settings.copy(renderer = renderer)) }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = renderer,
                                    color = if (selected) OnyxColors.EmeraldBright else OnyxColors.TextSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    OnyxTextField(
                        value = settings.customLaunchArgs,
                        onValueChange = { onUpdateSettings(settings.copy(customLaunchArgs = it)) },
                        label = "Custom Launch Flags",
                        placeholder = "-XX:+UseG1GC",
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = {
                            MinecraftFileDownloader.clearCache(context)
                            onCacheCleared()
                            cacheMessage = "Cleared all downloaded version files."
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OnyxColors.Crimson.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Downloaded Game Files", color = OnyxColors.Crimson, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    cacheMessage?.let {
                        Text(it, color = OnyxColors.EmeraldBright, fontSize = 11.sp)
                    }
                }
            }

            // Right Column: Touch Controls + Live Mini Preview
            GlassCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "WASD + SNEAK CONTROLS",
                        color = OnyxColors.EmeraldBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )

                    // Live Mini D-Pad Preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0A0F1A))
                            .border(1.dp, OnyxColors.Border, RoundedCornerShape(12.dp))
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val previewBtn = (28f * settings.controlScale).dp
                        Column(
                            modifier = Modifier.alpha(settings.controlOpacity),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                MiniKey("PRI", previewBtn)
                                MiniKey("W", previewBtn)
                                MiniKey("SEC", previewBtn)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                MiniKey("A", previewBtn)
                                MiniKey("SNK", previewBtn, highlight = settings.sneakToggleMode)
                                MiniKey("D", previewBtn)
                            }
                            MiniKey("S", previewBtn)
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Button Scale", color = OnyxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(String.format(Locale.US, "%.2fx", settings.controlScale), color = OnyxColors.CyanBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = settings.controlScale,
                            onValueChange = { onUpdateSettings(settings.copy(controlScale = it)) },
                            valueRange = 0.75f..1.35f,
                            colors = SliderDefaults.colors(
                                thumbColor = OnyxColors.CyanBright,
                                activeTrackColor = OnyxColors.Cyan,
                                inactiveTrackColor = OnyxColors.Border
                            )
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("HUD Opacity", color = OnyxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("${(settings.controlOpacity * 100).toInt()}%", color = OnyxColors.CyanBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = settings.controlOpacity,
                            onValueChange = { onUpdateSettings(settings.copy(controlOpacity = it)) },
                            valueRange = 0.25f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = OnyxColors.CyanBright,
                                activeTrackColor = OnyxColors.Cyan,
                                inactiveTrackColor = OnyxColors.Border
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Center Sneak Behavior", color = OnyxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (settings.sneakToggleMode) "Toggle (tap once to crouch)" else "Hold (release to stand)",
                                color = OnyxColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = settings.sneakToggleMode,
                            onCheckedChange = { onUpdateSettings(settings.copy(sneakToggleMode = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF04140E),
                                checkedTrackColor = OnyxColors.EmeraldBright
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show HUD on Launch", color = OnyxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = settings.showHudOnStart,
                            onCheckedChange = { onUpdateSettings(settings.copy(showHudOnStart = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF04140E),
                                checkedTrackColor = OnyxColors.EmeraldBright
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniKey(label: String, size: androidx.compose.ui.unit.Dp, highlight: Boolean = false) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlight) OnyxColors.Emerald.copy(alpha = 0.45f) else Color(0x991E293B))
            .border(1.dp, if (highlight) OnyxColors.EmeraldBright else Color.White.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
    ) {
        Text(label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}
