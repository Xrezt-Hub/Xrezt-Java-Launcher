package com.xrezt.javalauncher.downloader

import android.content.Context
import com.xrezt.javalauncher.data.LauncherSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class VersionEntry(
    val id: String,
    val type: String, // "release", "snapshot", "old_beta", "old_alpha"
    val url: String,
    val releaseTime: String
) {
    val shortDate: String
        get() = releaseTime.take(10)

    val displayType: String
        get() = when (type) {
            "release" -> "Release"
            "snapshot" -> "Snapshot"
            "old_beta" -> "Old Beta"
            "old_alpha" -> "Old Alpha"
            else -> type.replaceFirstChar { it.uppercase() }
        }
}

data class ManifestResult(
    val latestRelease: String,
    val latestSnapshot: String,
    val versions: List<VersionEntry>
)

data class DownloadProgress(
    val fraction: Float = 0f,
    val status: String = "Ready to download",
    val versionJsonReady: Boolean = false,
    val clientJarReady: Boolean = false,
    val assetIndexReady: Boolean = false,
    val librariesDownloaded: Int = 0,
    val librariesTotal: Int = 0,
    val error: String? = null
)

data class InstalledVersionStatus(
    val versionId: String,
    val hasVersionJson: Boolean,
    val hasClientJar: Boolean,
    val totalSizeMb: Double
) {
    val isReady: Boolean get() = hasVersionJson && hasClientJar
}

object MinecraftFileDownloader {
    private const val MANIFEST_URL =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    @Volatile
    private var cachedManifest: ManifestResult? = null

    fun minecraftDir(context: Context): File =
        File(context.filesDir, "minecraft").apply { mkdirs() }

    fun getInstalledVersionIds(context: Context): Set<String> {
        val versionsDir = File(minecraftDir(context), "versions")
        if (!versionsDir.exists()) return emptySet()
        return versionsDir.listFiles()
            ?.filter { dir ->
                dir.isDirectory &&
                    File(dir, "${dir.name}.json").exists() &&
                    File(dir, "${dir.name}.jar").exists()
            }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()
    }

    fun inspectVersion(context: Context, versionId: String): InstalledVersionStatus {
        val baseDir = minecraftDir(context)
        val verDir = File(baseDir, "versions/$versionId")
        val jsonFile = File(verDir, "$versionId.json")
        val jarFile = File(verDir, "$versionId.jar")
        val totalBytes = baseDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return InstalledVersionStatus(
            versionId = versionId,
            hasVersionJson = jsonFile.exists() && jsonFile.length() > 0,
            hasClientJar = jarFile.exists() && jarFile.length() > 0,
            totalSizeMb = totalBytes / (1024.0 * 1024.0)
        )
    }

    fun clearCache(context: Context) {
        minecraftDir(context).deleteRecursively()
        minecraftDir(context).mkdirs()
    }

    /**
     * Fetches the complete live Mojang version catalog from newest build down to rd-132211.
     */
    suspend fun fetchVersionManifest(forceRefresh: Boolean = false): Result<ManifestResult> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cachedManifest?.let { return@withContext Result.success(it) }
            }
            runCatching {
                val manifestJson = JSONObject(fetchText(MANIFEST_URL))
                val latestObj = manifestJson.getJSONObject("latest")
                val latestRelease = latestObj.optString("release", "1.21.4")
                val latestSnapshot = latestObj.optString("snapshot", latestRelease)
                val versionsArray = manifestJson.getJSONArray("versions")
                val list = ArrayList<VersionEntry>(versionsArray.length())
                for (i in 0 until versionsArray.length()) {
                    val obj = versionsArray.getJSONObject(i)
                    list.add(
                        VersionEntry(
                            id = obj.getString("id"),
                            type = obj.optString("type", "release"),
                            url = obj.getString("url"),
                            releaseTime = obj.optString("releaseTime", "")
                        )
                    )
                }
                ManifestResult(
                    latestRelease = latestRelease,
                    latestSnapshot = latestSnapshot,
                    versions = list
                ).also { cachedManifest = it }
            }
        }

    fun buildLaunchArgs(context: Context, settings: LauncherSettings): List<String> {
        val gameDir = minecraftDir(context)
        val assetsDir = File(gameDir, "assets")
        val verDir = File(gameDir, "versions/${settings.selectedVersion}")
        val versionJsonFile = File(verDir, "${settings.selectedVersion}.json")

        val assetIndexId = if (versionJsonFile.exists()) {
            runCatching {
                JSONObject(versionJsonFile.readText())
                    .getJSONObject("assetIndex")
                    .getString("id")
            }.getOrDefault(settings.selectedVersion)
        } else {
            settings.selectedVersion
        }

        val args = mutableListOf(
            "-Xmx${settings.ramMb}M",
            "-Dorg.lwjgl.opengl.libname=${settings.renderer}",
            "--username", settings.username.ifBlank { "Player123" },
            "--version", settings.selectedVersion,
            "--gameDir", gameDir.absolutePath,
            "--assetsDir", assetsDir.absolutePath,
            "--assetIndex", assetIndexId,
            "--uuid", settings.offlineUuid(),
            "--accessToken", "0",
            "--userType", "legacy"
        )

        if (settings.serverAddress.isNotBlank()) {
            args.add("--quickPlayMultiplayer")
            args.add(settings.serverAddress.trim())
        }

        return args
    }

    /**
     * Downloads version metadata, asset index JSON, client JAR, and required libraries.
     */
    suspend fun downloadVersionFiles(
        context: Context,
        versionId: String,
        onProgress: (DownloadProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        var progress = DownloadProgress(fraction = 0.05f, status = "Fetching version manifest...")
        onProgress(progress)

        try {
            val baseDir = minecraftDir(context)
            val versionDir = File(baseDir, "versions/$versionId").apply { mkdirs() }
            val libsDir = File(baseDir, "libraries").apply { mkdirs() }
            val indexesDir = File(baseDir, "assets/indexes").apply { mkdirs() }

            val manifest = cachedManifest ?: fetchVersionManifest().getOrThrow()
            val versionUrl = manifest.versions.firstOrNull { it.id == versionId }?.url

            if (versionUrl == null) {
                onProgress(progress.copy(error = "Version $versionId was not found in Mojang's manifest."))
                return@withContext
            }

            progress = progress.copy(fraction = 0.14f, status = "Downloading $versionId.json...")
            onProgress(progress)
            val versionMetaText = fetchText(versionUrl)
            File(versionDir, "$versionId.json").writeText(versionMetaText)
            val versionMeta = JSONObject(versionMetaText)
            progress = progress.copy(versionJsonReady = true, fraction = 0.24f)
            onProgress(progress)

            // Asset Index JSON
            val assetIndexObj = versionMeta.optJSONObject("assetIndex")
            if (assetIndexObj != null) {
                val assetId = assetIndexObj.getString("id")
                val assetUrl = assetIndexObj.getString("url")
                progress = progress.copy(status = "Downloading asset index ($assetId)...")
                onProgress(progress)
                val assetIndexFile = File(indexesDir, "$assetId.json")
                if (!assetIndexFile.exists() || assetIndexFile.length() == 0L) {
                    downloadToFile(assetUrl, assetIndexFile)
                }
            }
            progress = progress.copy(assetIndexReady = true, fraction = 0.34f)
            onProgress(progress)

            // Client JAR
            val clientUrl = versionMeta
                .getJSONObject("downloads")
                .getJSONObject("client")
                .getString("url")
            val clientJarFile = File(versionDir, "$versionId.jar")
            progress = progress.copy(status = "Downloading $versionId.jar...")
            onProgress(progress)
            if (!clientJarFile.exists() || clientJarFile.length() == 0L) {
                downloadToFile(clientUrl, clientJarFile)
            }
            progress = progress.copy(clientJarReady = true, fraction = 0.58f)
            onProgress(progress)

            // Required Libraries
            val librariesArray = versionMeta.optJSONArray("libraries")
            val artifactTasks = mutableListOf<Pair<String, File>>()
            if (librariesArray != null) {
                for (i in 0 until librariesArray.length()) {
                    val lib = librariesArray.getJSONObject(i)
                    val downloads = lib.optJSONObject("downloads") ?: continue
                    val artifact = downloads.optJSONObject("artifact") ?: continue
                    val url = artifact.optString("url")
                    val path = artifact.optString("path")
                    if (url.isNotBlank() && path.isNotBlank()) {
                        artifactTasks.add(url to File(libsDir, path))
                    }
                }
            }

            val totalLibs = artifactTasks.size.coerceAtLeast(1)
            artifactTasks.forEachIndexed { index, (url, targetFile) ->
                if (!targetFile.exists() || targetFile.length() == 0L) {
                    targetFile.parentFile?.mkdirs()
                    downloadToFile(url, targetFile)
                }
                val libFrac = 0.58f + (0.42f * ((index + 1).toFloat() / totalLibs.toFloat()))
                progress = progress.copy(
                    fraction = libFrac.coerceAtMost(1f),
                    librariesDownloaded = index + 1,
                    librariesTotal = artifactTasks.size,
                    status = "Downloading libraries (${index + 1}/${artifactTasks.size})..."
                )
                onProgress(progress)
            }

            onProgress(
                progress.copy(
                    fraction = 1f,
                    status = "Ready! Minecraft $versionId downloaded.",
                    error = null
                )
            )
        } catch (e: Exception) {
            onProgress(
                progress.copy(
                    status = "Download failed",
                    error = e.message ?: "Network error"
                )
            )
        }
    }

    private fun fetchText(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            requestMethod = "GET"
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun downloadToFile(urlString: String, target: File) {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            requestMethod = "GET"
        }
        conn.inputStream.use { input ->
            target.outputStream().use { output ->
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        }
    }
}
