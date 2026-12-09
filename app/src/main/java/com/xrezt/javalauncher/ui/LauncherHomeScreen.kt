package com.xrezt.javalauncher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.data.SavedServer
import com.xrezt.javalauncher.downloader.DownloadProgress
import com.xrezt.javalauncher.downloader.ManifestResult
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader
import com.xrezt.javalauncher.downloader.VersionEntry
import com.xrezt.javalauncher.engine.OnyxNativeBridge
import kotlinx.coroutines.launch
import java.util.Locale

enum class SidebarTab(val label: String, val icon: OnyxIconType) {
    PLAY("Play", OnyxIconType.PLAY),
    VERSIONS("Versions", OnyxIconType.VERSIONS),
    SERVERS("Servers", OnyxIconType.SERVERS),
    LOGS("Logs", OnyxIconType.LOGS),
    SETTINGS("Settings", OnyxIconType.SETTINGS)
}

@Composable
fun LauncherHomeScreen(
    settings: LauncherSettings,
    resumeSignal: Int = 0,
    initialTab: SidebarTab = SidebarTab.PLAY,
    onUpdateSettings: (LauncherSettings) -> Unit,
    onLaunchGame: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(DownloadProgress()) }
    var installedIds by remember(resumeSignal) {
        mutableStateOf(MinecraftFileDownloader.getInstalledVersionIds(context))
    }
    var installedStatus by remember(settings.selectedVersion, installedIds, resumeSignal) {
        mutableStateOf(MinecraftFileDownloader.inspectVersion(context, settings.selectedVersion))
    }

    var manifest by remember { mutableStateOf<ManifestResult?>(null) }
    var isLoadingManifest by remember { mutableStateOf(false) }
    var manifestError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isLoadingManifest = true
        val res = MinecraftFileDownloader.fetchVersionManifest()
        res.onSuccess { data ->
            manifest = data
            manifestError = null
        }.onFailure { err ->
            manifestError = err.message ?: "Unable to fetch version catalog"
        }
        isLoadingManifest = false
    }

    fun startDownload(versionId: String) {
        if (isDownloading) return
        isDownloading = true
        scope.launch {
            MinecraftFileDownloader.downloadVersionFiles(
                context = context,
                versionId = versionId
            ) { progress ->
                downloadProgress = progress
            }
            installedIds = MinecraftFileDownloader.getInstalledVersionIds(context)
            installedStatus = MinecraftFileDownloader.inspectVersion(context, settings.selectedVersion)
            isDownloading = false
        }
    }

    val backgroundBrush = Brush.radialGradient(
        colors = listOf(Color(0xFF102033), OnyxColors.BgMid, OnyxColors.BgDark),
        radius = 1200f
    )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
    ) {
        OnyxSidebar(
            activeTab = activeTab,
            onSelectTab = { activeTab = it },
            versionBadge = settings.selectedVersion
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            when (activeTab) {
                SidebarTab.PLAY -> PlayDashboardTab(
                    settings = settings,
                    latestRelease = manifest?.latestRelease,
                    installedStatus = installedStatus,
                    isDownloading = isDownloading,
                    downloadProgress = downloadProgress,
                    onUpdateSettings = onUpdateSettings,
                    onOpenVersions = { activeTab = SidebarTab.VERSIONS },
                    onDownloadClick = { startDownload(settings.selectedVersion) },
                    onLaunchGame = onLaunchGame
                )

                SidebarTab.VERSIONS -> VersionsBrowserTab(
                    selectedVersion = settings.selectedVersion,
                    manifest = manifest,
                    isLoading = isLoadingManifest,
                    error = manifestError,
                    installedIds = installedIds,
                    isDownloading = isDownloading,
                    onRefresh = {
                        scope.launch {
                            isLoadingManifest = true
                            MinecraftFileDownloader.fetchVersionManifest(forceRefresh = true)
                                .onSuccess { manifest = it; manifestError = null }
                                .onFailure { manifestError = it.message }
                            isLoadingManifest = false
                        }
                    },
                    onSelectVersion = { entry ->
                        onUpdateSettings(settings.copy(selectedVersion = entry.id))
                        activeTab = SidebarTab.PLAY
                    },
                    onSelectAndDownload = { entry ->
                        onUpdateSettings(settings.copy(selectedVersion = entry.id))
                        activeTab = SidebarTab.PLAY
                        startDownload(entry.id)
                    }
                )

                SidebarTab.SERVERS -> ServersManagerTab(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                    onQuickJoin = { server ->
                        onUpdateSettings(settings.copy(serverAddress = server.address))
                        onLaunchGame()
                    }
                )

                SidebarTab.LOGS -> LogsViewerTab(resumeSignal = resumeSignal)

                SidebarTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                    onCacheCleared = {
                        installedIds = emptySet()
                        installedStatus = MinecraftFileDownloader.inspectVersion(context, settings.selectedVersion)
                    }
                )
            }
        }
    }
}

@Composable
private fun OnyxSidebar(
    activeTab: SidebarTab,
    onSelectTab: (SidebarTab) -> Unit,
    versionBadge: String
) {
    Column(
        modifier = Modifier
            .width(104.dp)
            .fillMaxHeight()
            .background(OnyxColors.Sidebar)
            .border(width = 1.dp, color = OnyxColors.Border)
            .padding(vertical = 12.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OnyxLogo(size = 40.dp)
            Text(
                text = "ONYX",
                color = OnyxColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp
            )
            Box(
                modifier = Modifier
                    .background(OnyxColors.Emerald.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                    .border(1.dp, OnyxColors.Emerald.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = versionBadge,
                    color = OnyxColors.EmeraldBright,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            SidebarTab.entries.forEach { tab ->
                val selected = tab == activeTab
                val bg = if (selected) {
                    Brush.horizontalGradient(
                        listOf(
                            OnyxColors.Emerald.copy(alpha = 0.24f),
                            OnyxColors.Cyan.copy(alpha = 0.14f)
                        )
                    )
                } else {
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .border(
                            width = if (selected) 1.dp else 0.dp,
                            color = if (selected) OnyxColors.Emerald.copy(alpha = 0.65f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 7.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    OnyxIcon(
                        type = tab.icon,
                        tint = if (selected) OnyxColors.EmeraldBright else OnyxColors.TextSecondary,
                        size = 16.dp
                    )
                    Text(
                        text = tab.label,
                        color = if (selected) OnyxColors.TextPrimary else OnyxColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Text(
            text = "v3.1",
            color = OnyxColors.TextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun LogsViewerTab(resumeSignal: Int) {
    val context = LocalContext.current
    var logText by remember(resumeSignal) {
        mutableStateOf(OnyxNativeBridge.readLatestLog(context))
    }
    var copiedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "LATEST ENGINE LOG",
                    color = OnyxColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Persistent native & crash output from ${OnyxNativeBridge.logFile(context).name}",
                    color = OnyxColors.TextSecondary,
                    fontSize = 11.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        logText = OnyxNativeBridge.readLatestLog(context)
                        copiedNotice = false
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Refresh", color = OnyxColors.CyanBright, fontSize = 11.sp)
                }
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Onyx latest.log", logText))
                        copiedNotice = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        if (copiedNotice) "Copied!" else "Copy Log",
                        color = Color(0xFF04140E),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = {
                        OnyxNativeBridge.clearLatestLog(context)
                        logText = OnyxNativeBridge.readLatestLog(context)
                        copiedNotice = false
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, OnyxColors.Crimson.copy(alpha = 0.6f))
                ) {
                    Text("Clear", color = OnyxColors.Crimson, fontSize = 11.sp)
                }
            }
        }

        GlassCard(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val scrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
            ) {
                Text(
                    text = logText,
                    color = OnyxColors.TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun PlayDashboardTab(
    settings: LauncherSettings,
    latestRelease: String?,
    installedStatus: com.xrezt.javalauncher.downloader.InstalledVersionStatus,
    isDownloading: Boolean,
    downloadProgress: DownloadProgress,
    onUpdateSettings: (LauncherSettings) -> Unit,
    onOpenVersions: () -> Unit,
    onDownloadClick: () -> Unit,
    onLaunchGame: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF0E2925), Color(0xFF101D30), Color(0xFF0B111E))
                        )
                    )
                    .border(1.dp, OnyxColors.Emerald.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OnyxLogo(size = 54.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "ONYX LAUNCHER",
                                color = OnyxColors.TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.2.sp
                            )
                            Text(
                                text = if (latestRelease != null)
                                    "All versions live • Latest $latestRelease"
                                else
                                    "Native Runtime • Multiplayer Ready",
                                color = OnyxColors.EmeraldBright,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x990A101D))
                            .border(1.dp, OnyxColors.BorderBright, RoundedCornerShape(12.dp))
                            .clickable { onOpenVersions() }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text("VERSION", color = OnyxColors.TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = settings.selectedVersion,
                            color = OnyxColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text("Tap to switch ›", color = OnyxColors.CyanBright, fontSize = 10.sp)
                    }
                }
            }

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PLAYER IDENTITY",
                            color = OnyxColors.CyanBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        if (settings.username.length >= 3) OnyxColors.Emerald else OnyxColors.Amber,
                                        CircleShape
                                    )
                            )
                            Text(
                                text = if (settings.username.length >= 3) "Multiplayer Ready" else "Min 3 chars",
                                color = OnyxColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(listOf(OnyxColors.Emerald, OnyxColors.Cyan))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = settings.username.take(2).uppercase().ifBlank { "OX" },
                                color = Color(0xFF04120E),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        OnyxTextField(
                            value = settings.username,
                            onValueChange = { input ->
                                val clean = input.filter { it.isLetterOrDigit() || it == '_' }.take(16)
                                onUpdateSettings(settings.copy(username = clean))
                            },
                            label = "Username",
                            placeholder = "Enter player name",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OnyxTextField(
                        value = settings.serverAddress,
                        onValueChange = { onUpdateSettings(settings.copy(serverAddress = it)) },
                        label = "Quick-Join Server IP (optional)",
                        placeholder = "play.myserver.net:25565",
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "UUID: ${settings.offlineUuid()}",
                        color = OnyxColors.TextMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "GAME & RUNTIME FILES",
                            color = OnyxColors.EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Box(
                            modifier = Modifier
                                .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
                                .border(1.dp, OnyxColors.Border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.1f MB stored", installedStatus.totalSizeMb),
                                color = OnyxColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    StatusCheckPill("Client & Libraries (${settings.selectedVersion})", installedStatus.hasClientJar || downloadProgress.clientJarReady)
                    StatusCheckPill(
                        "ARM64 Runtime ${installedStatus.requiredRuntimeMajor} + LWJGL ${installedStatus.requiredLwjgl}",
                        installedStatus.hasRuntime || downloadProgress.runtimeReady
                    )

                    if (isDownloading || downloadProgress.fraction > 0f || downloadProgress.error != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { downloadProgress.fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = if (downloadProgress.error != null) OnyxColors.Crimson else OnyxColors.EmeraldBright,
                                trackColor = Color(0xFF1E293B)
                            )
                            Text(
                                text = downloadProgress.error ?: downloadProgress.status,
                                color = if (downloadProgress.error != null) OnyxColors.Crimson else OnyxColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    OutlinedButton(
                        enabled = !isDownloading,
                        onClick = onDownloadClick,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isDownloading) OnyxColors.Border else OnyxColors.Emerald.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OnyxIcon(OnyxIconType.DOWNLOAD, OnyxColors.EmeraldBright, size = 16.dp)
                            Text(
                                text = if (isDownloading) "Installing..."
                                else if (installedStatus.isReady) "Verify / Re-Download ${settings.selectedVersion}"
                                else "Download ${settings.selectedVersion} & Runtime",
                                color = OnyxColors.EmeraldBright,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile("MEMORY", "${settings.ramMb} MB", OnyxColors.CyanBright, Modifier.weight(1f))
                MetricTile("RENDERER", settings.renderer, OnyxColors.EmeraldBright, Modifier.weight(1f))
                MetricTile("SNEAK", if (settings.sneakToggleMode) "Toggle" else "Hold", OnyxColors.Amber, Modifier.weight(1f))
            }

            val playEnabled = settings.username.length >= 3 && !isDownloading
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (playEnabled) {
                            Brush.horizontalGradient(listOf(OnyxColors.Emerald, OnyxColors.Cyan))
                        } else {
                            Brush.horizontalGradient(listOf(Color(0xFF1E293B), Color(0xFF1E293B)))
                        }
                    )
                    .clickable(enabled = playEnabled) { onLaunchGame() },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OnyxIcon(
                        type = OnyxIconType.PLAY,
                        tint = if (playEnabled) Color(0xFF031510) else OnyxColors.TextMuted,
                        size = 18.dp
                    )
                    Text(
                        text = if (installedStatus.isReady)
                            "PLAY  ${settings.selectedVersion}"
                        else
                            "INSTALL  &  PLAY  ${settings.selectedVersion}",
                        color = if (playEnabled) Color(0xFF031510) else OnyxColors.TextMuted,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun VersionsBrowserTab(
    selectedVersion: String,
    manifest: ManifestResult?,
    isLoading: Boolean,
    error: String?,
    installedIds: Set<String>,
    isDownloading: Boolean,
    onRefresh: () -> Unit,
    onSelectVersion: (VersionEntry) -> Unit,
    onSelectAndDownload: (VersionEntry) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("release") }
    var oldestFirst by remember { mutableStateOf(false) }

    val filteredVersions = remember(manifest, searchQuery, activeFilter, oldestFirst) {
        val all = manifest?.versions ?: emptyList()
        val matching = all.filter { entry ->
            val typeOk = activeFilter == "all" || entry.type == activeFilter
            val queryOk = searchQuery.isBlank() || entry.id.contains(searchQuery.trim(), ignoreCase = true)
            typeOk && queryOk
        }
        if (oldestFirst) matching.reversed() else matching
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(0.75f)) {
                Text(
                    text = "ALL VERSIONS",
                    color = OnyxColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "${filteredVersions.size} builds • rd-132211 to ${manifest?.latestRelease ?: "Latest"}",
                    color = OnyxColors.TextSecondary,
                    fontSize = 11.sp
                )
            }

            OnyxTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = "Search version (e.g. 1.8.9, rd-132211)",
                placeholder = "Search...",
                modifier = Modifier.weight(1.2f)
            )

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(OnyxColors.SurfaceElevated)
                    .border(1.dp, OnyxColors.BorderBright, RoundedCornerShape(10.dp))
                    .clickable { oldestFirst = !oldestFirst }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OnyxIcon(OnyxIconType.SORT, OnyxColors.CyanBright, size = 15.dp)
                Text(
                    text = if (oldestFirst) "Oldest First" else "Newest First",
                    color = OnyxColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val filters = listOf(
                "all" to "All (${manifest?.versions?.size ?: 0})",
                "release" to "Releases",
                "snapshot" to "Snapshots",
                "old_beta" to "Old Beta",
                "old_alpha" to "Old Alpha"
            )
            filters.forEach { (key, title) ->
                val selected = activeFilter == key
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) OnyxColors.Emerald.copy(alpha = 0.22f) else OnyxColors.Surface
                        )
                        .border(
                            1.dp,
                            if (selected) OnyxColors.EmeraldBright else OnyxColors.Border,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { activeFilter = key }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = title,
                        color = if (selected) OnyxColors.EmeraldBright else OnyxColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = OnyxColors.EmeraldBright)
                        Text("Loading full Mojang version archive...", color = OnyxColors.TextSecondary, fontSize = 12.sp)
                    }
                }

                error != null && manifest == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(error, color = OnyxColors.Crimson, fontSize = 13.sp)
                        Button(onClick = onRefresh) { Text("Retry") }
                    }
                }

                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredVersions, key = { it.id }) { entry ->
                            val isSelected = entry.id == selectedVersion
                            val isInstalled = installedIds.contains(entry.id)
                            val badgeColor = when (entry.type) {
                                "release" -> OnyxColors.EmeraldBright
                                "snapshot" -> OnyxColors.CyanBright
                                "old_beta" -> OnyxColors.Amber
                                else -> Color(0xFFC084FC)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) Color(0xE612242E) else OnyxColors.Surface)
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) OnyxColors.EmeraldBright else OnyxColors.Border,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable { onSelectVersion(entry) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .background(badgeColor, CircleShape)
                                    )
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = entry.id,
                                                color = OnyxColors.TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = entry.displayType,
                                                    color = badgeColor,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            if (isInstalled) {
                                                Box(
                                                    modifier = Modifier
                                                        .background(OnyxColors.Emerald.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "INSTALLED",
                                                        color = OnyxColors.EmeraldBright,
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = "Released ${entry.shortDate}",
                                            color = OnyxColors.TextMuted,
                                            fontSize = 10.sp
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { onSelectVersion(entry) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            if (isSelected) "Selected" else "Select",
                                            color = if (isSelected) OnyxColors.EmeraldBright else OnyxColors.TextPrimary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Button(
                                        enabled = !isDownloading,
                                        onClick = { onSelectAndDownload(entry) },
                                        colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            if (isInstalled) "Re-Download" else "Download",
                                            color = Color(0xFF04140E),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServersManagerTab(
    settings: LauncherSettings,
    onUpdateSettings: (LauncherSettings) -> Unit,
    onQuickJoin: (SavedServer) -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var newIp by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        GlassCard(modifier = Modifier.weight(0.85f).fillMaxHeight()) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "ADD MULTIPLAYER SERVER",
                    color = OnyxColors.CyanBright,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                OnyxTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = "Server Name",
                    placeholder = "My Survival SMP",
                    modifier = Modifier.fillMaxWidth()
                )
                OnyxTextField(
                    value = newIp,
                    onValueChange = { newIp = it },
                    label = "Server IP / Port",
                    placeholder = "play.server.net:25565",
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = newName.isNotBlank() && newIp.isNotBlank(),
                    onClick = {
                        val updated = settings.savedServers + SavedServer(
                            name = newName.trim(),
                            address = newIp.trim()
                        )
                        onUpdateSettings(settings.copy(savedServers = updated))
                        newName = ""
                        newIp = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OnyxIcon(OnyxIconType.PLUS, Color(0xFF04140E), size = 16.dp)
                        Text("Save Server", color = Color(0xFF04140E), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(1.15f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "SAVED SERVERS (${settings.savedServers.size})",
                color = OnyxColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(settings.savedServers, key = { it.id }) { server ->
                    val isActive = settings.serverAddress == server.address
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) Color(0xE612242E) else OnyxColors.Surface)
                            .border(
                                1.dp,
                                if (isActive) OnyxColors.CyanBright else OnyxColors.Border,
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { onUpdateSettings(settings.copy(serverAddress = server.address)) }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = server.name,
                                color = OnyxColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = server.address.ifBlank { "Auto-scan LAN games" },
                                color = OnyxColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { onQuickJoin(server) },
                                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Cyan),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Join", color = Color(0xFF03151B), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            if (server.id != "local-lan") {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(OnyxColors.Crimson.copy(alpha = 0.16f))
                                        .clickable {
                                            val remaining = settings.savedServers.filterNot { it.id == server.id }
                                            onUpdateSettings(settings.copy(savedServers = remaining))
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    OnyxIcon(OnyxIconType.TRASH, OnyxColors.Crimson, size = 16.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(OnyxColors.Surface)
            .border(1.dp, OnyxColors.Border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        content = content
    )
}

@Composable
fun OnyxTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        placeholder = { Text(placeholder, color = OnyxColors.TextMuted, fontSize = 12.sp) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = OnyxColors.EmeraldBright,
            unfocusedBorderColor = OnyxColors.BorderBright,
            focusedContainerColor = Color(0xFF0B111E),
            unfocusedContainerColor = Color(0xFF0B111E),
            focusedTextColor = OnyxColors.TextPrimary,
            unfocusedTextColor = OnyxColors.TextPrimary,
            focusedLabelColor = OnyxColors.EmeraldBright,
            unfocusedLabelColor = OnyxColors.TextSecondary,
            cursorColor = OnyxColors.EmeraldBright
        ),
        modifier = modifier
    )
}

@Composable
private fun StatusCheckPill(label: String, ready: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0B111E))
            .border(
                1.dp,
                if (ready) OnyxColors.Emerald.copy(alpha = 0.35f) else OnyxColors.Border,
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = OnyxColors.TextPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (ready) {
                OnyxIcon(OnyxIconType.CHECK, OnyxColors.EmeraldBright, size = 13.dp)
            }
            Text(
                text = if (ready) "READY" else "NEEDED",
                color = if (ready) OnyxColors.EmeraldBright else OnyxColors.Amber,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(OnyxColors.Surface)
            .border(1.dp, OnyxColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = OnyxColors.TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text(value, color = accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}
