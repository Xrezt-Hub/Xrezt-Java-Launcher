package com.xrezt.javalauncher.downloader

import android.content.Context
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.runtime.RuntimeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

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
    val runtimeReady: Boolean = false,
    val librariesDownloaded: Int = 0,
    val librariesTotal: Int = 0,
    val error: String? = null
)

data class InstalledVersionStatus(
    val versionId: String,
    val hasVersionJson: Boolean,
    val hasClientJar: Boolean,
    val hasRuntime: Boolean,
    val requiredRuntimeMajor: Int,
    val requiredLwjgl: String,
    val totalSizeMb: Double
) {
    val isReady: Boolean get() = hasVersionJson && hasClientJar && hasRuntime
}

object MinecraftFileDownloader {
    private const val MANIFEST_URL =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    private const val RESOURCES_BASE =
        "https://resources.download.minecraft.net"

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
        val jsonText = if (jsonFile.exists()) runCatching { jsonFile.readText() }.getOrNull() else null
        val major = if (jsonText != null) {
            runCatching {
                JSONObject(jsonText)
                    .optJSONObject("javaVersion")
                    ?.optInt("majorVersion", 8) ?: 8
            }.getOrDefault(8)
        } else {
            if (versionId.startsWith("26.") || versionId.startsWith("27.")) 25 else 21
        }
        val normalizedMajor = RuntimeManager.normalizeJavaMajor(major)
        val lwjglVersion = RuntimeManager.detectLwjglVersion(versionId, jsonText)
        val mcBytes = baseDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val rtBytes = RuntimeManager.runtimesDir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return InstalledVersionStatus(
            versionId = versionId,
            hasVersionJson = jsonFile.exists() && jsonFile.length() > 0,
            hasClientJar = jarFile.exists() && jarFile.length() > 0,
            hasRuntime = RuntimeManager.isRuntimeReady(context, normalizedMajor, lwjglVersion),
            requiredRuntimeMajor = normalizedMajor,
            requiredLwjgl = lwjglVersion,
            totalSizeMb = (mcBytes + rtBytes) / (1024.0 * 1024.0)
        )
    }

    fun clearCache(context: Context) {
        minecraftDir(context).deleteRecursively()
        minecraftDir(context).mkdirs()
    }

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
     * Downloads version metadata, client JAR, required libraries, game assets,
     * and the matching ARM64 runtime + LWJGL (3.3.3 or 3.4.1) + Renderers onto mobile storage.
     */
    suspend fun downloadVersionFiles(
        context: Context,
        versionId: String,
        onProgress: (DownloadProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        var progress = DownloadProgress(fraction = 0.03f, status = "Fetching version manifest...")
        onProgress(progress)

        try {
            val baseDir = minecraftDir(context)
            val versionDir = File(baseDir, "versions/$versionId").apply { mkdirs() }
            val libsDir = File(baseDir, "libraries").apply { mkdirs() }
            val indexesDir = File(baseDir, "assets/indexes").apply { mkdirs() }
            val objectsDir = File(baseDir, "assets/objects").apply { mkdirs() }

            val manifest = cachedManifest ?: fetchVersionManifest().getOrThrow()
            val versionUrl = manifest.versions.firstOrNull { it.id == versionId }?.url

            if (versionUrl == null) {
                onProgress(progress.copy(error = "Version $versionId was not found in Mojang's manifest."))
                return@withContext
            }

            progress = progress.copy(fraction = 0.08f, status = "Downloading $versionId.json...")
            onProgress(progress)
            val versionMetaText = fetchText(versionUrl)
            val versionMeta = JSONObject(versionMetaText)
            writeTextAtomic(File(versionDir, "$versionId.json"), versionMetaText)
            val requiredRuntimeMajor = versionMeta.optJSONObject("javaVersion")?.optInt("majorVersion", 8) ?: 8
            val requiredLwjgl = RuntimeManager.detectLwjglVersion(versionId, versionMetaText)
            progress = progress.copy(versionJsonReady = true, fraction = 0.12f)
            onProgress(progress)

            // 1. Download Client JAR
            val clientObj = versionMeta.getJSONObject("downloads").getJSONObject("client")
            val clientUrl = clientObj.getString("url")
            val expectedClientSize = clientObj.optLong("size", -1L)
            val clientJarFile = File(versionDir, "$versionId.jar")
            progress = progress.copy(status = "Downloading $versionId.jar...")
            onProgress(progress)
            if (!clientJarFile.exists() || clientJarFile.length() == 0L ||
                (expectedClientSize > 0L && clientJarFile.length() != expectedClientSize)
            ) {
                downloadToFileAtomic(clientUrl, clientJarFile)
            }
            progress = progress.copy(clientJarReady = true, fraction = 0.24f)
            onProgress(progress)

            // 2. Download Required Libraries
            val librariesArray = versionMeta.optJSONArray("libraries")
            val artifactTasks = mutableListOf<Triple<String, File, Long>>()
            if (librariesArray != null) {
                for (i in 0 until librariesArray.length()) {
                    val lib = librariesArray.getJSONObject(i)
                    val downloads = lib.optJSONObject("downloads") ?: continue
                    val artifact = downloads.optJSONObject("artifact") ?: continue
                    val url = artifact.optString("url")
                    val path = artifact.optString("path")
                    val size = artifact.optLong("size", -1L)
                    if (url.isNotBlank() && path.isNotBlank()) {
                        artifactTasks.add(Triple(url, File(libsDir, path), size))
                    }
                }
            }

            val totalLibs = artifactTasks.size.coerceAtLeast(1)
            artifactTasks.forEachIndexed { index, (url, targetFile, expectedSize) ->
                val needsDownload = !targetFile.exists() || targetFile.length() == 0L ||
                    (expectedSize > 0L && targetFile.length() != expectedSize)
                if (needsDownload) {
                    downloadToFileAtomic(url, targetFile)
                }
                val libFrac = 0.24f + (0.22f * ((index + 1).toFloat() / totalLibs.toFloat()))
                progress = progress.copy(
                    fraction = libFrac,
                    librariesDownloaded = index + 1,
                    librariesTotal = artifactTasks.size,
                    status = "Downloading libraries (${index + 1}/${artifactTasks.size})..."
                )
                onProgress(progress)
            }

            // 3. Download Asset Index & Game Sound/Texture Objects (self-healing if corrupted)
            val assetIndexObj = versionMeta.optJSONObject("assetIndex")
            if (assetIndexObj != null) {
                val assetId = assetIndexObj.getString("id")
                val assetUrl = assetIndexObj.getString("url")
                progress = progress.copy(status = "Downloading asset index ($assetId)...")
                onProgress(progress)
                val assetIndexFile = File(indexesDir, "$assetId.json")

                val parsedAssetIndex = parseOrRedownloadJson(assetIndexFile, assetUrl)
                progress = progress.copy(assetIndexReady = true, fraction = 0.48f)
                onProgress(progress)

                val objectsJson = parsedAssetIndex?.optJSONObject("objects")
                if (objectsJson != null) {
                    val keys = objectsJson.keys()
                    val hashes = ArrayList<String>()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val entry = objectsJson.optJSONObject(k) ?: continue
                        val hash = entry.optString("hash")
                        if (hash.length >= 2) hashes.add(hash)
                    }
                    val missingHashes = hashes.distinct().filter { hash ->
                        val prefix = hash.substring(0, 2)
                        val f = File(objectsDir, "$prefix/$hash")
                        !f.exists() || f.length() == 0L
                    }
                    if (missingHashes.isNotEmpty()) {
                        val semaphore = Semaphore(6)
                        val completed = AtomicInteger(0)
                        val totalAssets = missingHashes.size
                        missingHashes.chunked(200).forEach { chunk ->
                            chunk.map { hash ->
                                async {
                                    semaphore.withPermit {
                                        val prefix = hash.substring(0, 2)
                                        val target = File(objectsDir, "$prefix/$hash")
                                        runCatching {
                                            downloadToFileAtomic("$RESOURCES_BASE/$prefix/$hash", target)
                                        }
                                        val done = completed.incrementAndGet()
                                        if (done % 40 == 0 || done == totalAssets) {
                                            val assetFrac = 0.48f + (0.24f * (done.toFloat() / totalAssets.toFloat()))
                                            onProgress(
                                                progress.copy(
                                                    fraction = assetFrac,
                                                    status = "Downloading game assets ($done/$totalAssets)..."
                                                )
                                            )
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                }
            }

            // 4. Install Android ARM64 Runtime + LWJGL (3.3.3/3.4.1) + Renderers
            RuntimeManager.ensureRuntimeInstalled(
                context = context,
                majorVersion = requiredRuntimeMajor,
                lwjglVersion = requiredLwjgl
            ) { rtFrac, rtStatus ->
                val combined = 0.72f + (0.28f * rtFrac)
                progress = progress.copy(
                    fraction = combined.coerceAtMost(1f),
                    status = rtStatus
                )
                onProgress(progress)
            }

            onProgress(
                progress.copy(
                    fraction = 1f,
                    runtimeReady = true,
                    status = "Ready! Minecraft $versionId (LWJGL $requiredLwjgl) installed.",
                    error = null
                )
            )
        } catch (e: Exception) {
            val detail = "${e.javaClass.simpleName}: ${e.message ?: "Network/IO error"}"
            onProgress(
                progress.copy(
                    status = "Download failed ($detail)",
                    error = detail
                )
            )
        }
    }

    private fun parseOrRedownloadJson(file: File, url: String): JSONObject? {
        if (file.exists() && file.length() > 0L) {
            val existing = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (existing != null) return existing
            file.delete()
        }
        downloadToFileAtomic(url, file)
        return runCatching { JSONObject(file.readText()) }.getOrNull()
    }

    private fun writeTextAtomic(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun fetchText(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun downloadToFileAtomic(urlString: String, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }
}
