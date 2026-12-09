package com.xrezt.javalauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.downloader.DownloadProgress
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun LauncherHomeScreen(
    settings: LauncherSettings,
    onUpdateSettings: (LauncherSettings) -> Unit,
    onOpenSettings: () -> Unit,
    onLaunchGame: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(DownloadProgress()) }
    var installedStatus by remember(settings.selectedVersion) {
        mutableStateOf(MinecraftFileDownloader.inspectVersion(context, settings.selectedVersion))
    }

    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF0D1117), Color(0xFF161B22), Color(0xFF0B0F14))
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left Column: Account & Version Setup
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFF1F6FEB), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✦", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text(
                            text = "XREZT JAVA LAUNCHER",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Minecraft: Java Edition • Multiplayer Ready",
                            color = Color(0xFF8B949E),
                            fontSize = 12.sp
                        )
                    }
                }

                // Multiplayer Username Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2128)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "PLAYER PROFILE",
                            color = Color(0xFF58A6FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )

                        OutlinedTextField(
                            value = settings.username,
                            onValueChange = { input ->
                                val filtered = input.filter { it.isLetterOrDigit() || it == '_' }.take(16)
                                onUpdateSettings(settings.copy(username = filtered))
                            },
                            label = { Text("Multiplayer Username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Offline UUID: ${settings.offlineUuid()}",
                            color = Color(0xFF8B949E),
                            fontSize = 11.sp
                        )

                        OutlinedTextField(
                            value = settings.serverAddress,
                            onValueChange = { onUpdateSettings(settings.copy(serverAddress = it)) },
                            label = { Text("Server IP (optional quick-join)") },
                            placeholder = { Text("e.g. play.myserver.net:25565") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Version Selector
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2128)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "MINECRAFT VERSION",
                            color = Color(0xFF58A6FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MinecraftFileDownloader.supportedVersions.forEach { ver ->
                                FilterChip(
                                    selected = settings.selectedVersion == ver,
                                    onClick = {
                                        onUpdateSettings(settings.copy(selectedVersion = ver))
                                    },
                                    label = { Text(ver) }
                                )
                            }
                        }
                    }
                }
            }

            // Right Column: File Downloader + Settings + Play
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2128)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "MOBILE FILE MANAGER",
                                color = Color(0xFF3FB950),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f MB on device", installedStatus.totalSizeMb),
                                color = Color(0xFF8B949E),
                                fontSize = 11.sp
                            )
                        }

                        FileStatusRow("Version Metadata (${settings.selectedVersion}.json)", installedStatus.hasVersionJson || downloadProgress.versionJsonReady)
                        FileStatusRow("Client JAR (${settings.selectedVersion}.jar)", installedStatus.hasClientJar || downloadProgress.clientJarReady)
                        FileStatusRow("Asset Index & Libraries", downloadProgress.librariesTotal > 0 && downloadProgress.librariesDownloaded == downloadProgress.librariesTotal)

                        if (isDownloading || downloadProgress.fraction > 0f || downloadProgress.error != null) {
                            LinearProgressIndicator(
                                progress = { downloadProgress.fraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = if (downloadProgress.error != null) Color(0xFFF85149) else Color(0xFF3FB950)
                            )
                            Text(
                                text = downloadProgress.error ?: downloadProgress.status,
                                color = if (downloadProgress.error != null) Color(0xFFF85149) else Color(0xFFC9D1D9),
                                fontSize = 12.sp
                            )
                        }

                        Button(
                            enabled = !isDownloading,
                            onClick = {
                                isDownloading = true
                                scope.launch {
                                    MinecraftFileDownloader.downloadVersionFiles(
                                        context = context,
                                        versionId = settings.selectedVersion
                                    ) { progress ->
                                        downloadProgress = progress
                                    }
                                    installedStatus = MinecraftFileDownloader.inspectVersion(
                                        context,
                                        settings.selectedVersion
                                    )
                                    isDownloading = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF238636)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (isDownloading) "Downloading Files..."
                                else if (installedStatus.isReady) "Verify / Re-download ${settings.selectedVersion}"
                                else "Download Necessary Files (${settings.selectedVersion})"
                            )
                        }
                    }
                }

                // Config summary pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF161B22), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFF30363D), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "RAM: ${settings.ramMb} MB  •  Renderer: ${settings.renderer}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Sneak: ${if (settings.sneakToggleMode) "Toggle" else "Hold"}  •  HUD Opacity: ${(settings.controlOpacity * 100).toInt()}%",
                            color = Color(0xFF8B949E),
                            fontSize = 11.sp
                        )
                    }
                    OutlinedButton(onClick = onOpenSettings) {
                        Text("Settings")
                    }
                }

                Button(
                    enabled = settings.username.length >= 3 && !isDownloading,
                    onClick = onLaunchGame,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F6FEB)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text(
                        text = if (installedStatus.isReady)
                            "PLAY MINECRAFT ${settings.selectedVersion}"
                        else
                            "LAUNCH HUD & MULTIPLAYER PREVIEW",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun FileStatusRow(label: String, ready: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFC9D1D9), fontSize = 12.sp)
        Text(
            text = if (ready) "READY" else "PENDING",
            color = if (ready) Color(0xFF3FB950) else Color(0xFFD29922),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
