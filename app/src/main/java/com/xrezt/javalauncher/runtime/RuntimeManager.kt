package com.xrezt.javalauncher.runtime

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Downloads and unpacks Android ARM64 runtimes (JRE 8, 17, 21, 25),
 * Android-patched LWJGL 3.3.3 & 3.4.1 jars/natives, OpenGL renderers
 * (MobileGlues, GL4ES, Zink/OSMesa), and OpenAL Soft onto mobile storage.
 */
object RuntimeManager {
    private const val ZALITH_RAW =
        "https://raw.githubusercontent.com/ZalithLauncher/ZalithLauncher2/main/ZalithLauncher"

    const val LWJGL_333 = "3.3.3"
    const val LWJGL_341 = "3.4.1"
    private const val JRE_MARKER = ".onyx_jre_zl2_v2"

    fun runtimesDir(context: Context): File =
        File(context.filesDir, "runtimes").apply { mkdirs() }

    fun jreDir(context: Context, majorVersion: Int): File =
        File(runtimesDir(context), "jre-${normalizeJavaMajor(majorVersion)}")

    fun lwjglDir(context: Context, lwjglVersion: String): File =
        File(runtimesDir(context), "lwjgl-$lwjglVersion").apply { mkdirs() }

    fun lwjglNativesDir(context: Context, lwjglVersion: String): File =
        File(runtimesDir(context), "lwjgl-natives-$lwjglVersion").apply { mkdirs() }

    fun renderersDir(context: Context): File =
        File(runtimesDir(context), "renderers").apply { mkdirs() }

    fun componentsDir(context: Context): File =
        File(runtimesDir(context), "components").apply { mkdirs() }

    fun normalizeJavaMajor(requested: Int): Int = when {
        requested <= 8 -> 8
        requested <= 17 -> 17
        requested <= 21 -> 21
        else -> 25
    }

    fun detectLwjglVersion(versionId: String, versionJsonText: String? = null): String {
        if (versionJsonText != null && versionJsonText.contains("org.lwjgl:lwjgl:3.4")) {
            return LWJGL_341
        }
        val clean = versionId.trim()
        if (clean.startsWith("26.") || clean.startsWith("27.") || clean.startsWith("25w") || clean.startsWith("26w")) {
            return LWJGL_341
        }
        return LWJGL_333
    }

    fun prefersMobileGlues(versionId: String, lwjglVersion: String): Boolean {
        if (lwjglVersion == LWJGL_341) return true
        val clean = versionId.trim()
        return clean.startsWith("1.21") || clean.startsWith("26.") || clean.startsWith("25w") || clean.startsWith("26w")
    }

    fun findLibJli(context: Context, majorVersion: Int): File? {
        val dir = jreDir(context, majorVersion)
        if (!dir.exists()) return null
        return dir.walkTopDown().firstOrNull { it.isFile && it.name == "libjli.so" }
    }

    fun findLibJvm(context: Context, majorVersion: Int): File? {
        val dir = jreDir(context, majorVersion)
        if (!dir.exists()) return null
        return dir.walkTopDown().firstOrNull { it.isFile && it.name == "libjvm.so" }
    }

    fun findJavaLibDir(context: Context, majorVersion: Int): File? {
        val dir = jreDir(context, majorVersion)
        if (!dir.exists()) return null
        val libJava = dir.walkTopDown().firstOrNull { it.isFile && it.name == "libjava.so" }
        return libJava?.parentFile
    }

    fun findJavaHome(context: Context, majorVersion: Int): File? {
        val dir = jreDir(context, majorVersion)
        if (!dir.exists()) return null
        val javaBin = dir.walkTopDown().firstOrNull { it.isFile && it.name == "java" && it.parentFile?.name == "bin" }
        return javaBin?.parentFile?.parentFile ?: dir
    }

    fun findRendererLibrary(context: Context, resolvedRenderer: String): File? {
        val dir = renderersDir(context)
        val libs = dir.listFiles()?.filter { it.isFile && it.extension == "so" }.orEmpty()
        return when (resolvedRenderer) {
            "MobileGlues" -> libs.firstOrNull { it.name.contains("mobileglues", ignoreCase = true) }
                ?: libs.firstOrNull { it.name.contains("gl4es", ignoreCase = true) }
            "Zink" -> libs.firstOrNull { it.name.contains("OSMesa", ignoreCase = true) }
                ?: libs.firstOrNull { it.name.contains("gl4es", ignoreCase = true) }
            else -> libs.firstOrNull { it.name.contains("gl4es", ignoreCase = true) }
                ?: libs.firstOrNull { it.name.contains("mobileglues", ignoreCase = true) }
        }
    }

    fun isRuntimeReady(
        context: Context,
        majorVersion: Int,
        lwjglVersion: String = LWJGL_333
    ): Boolean {
        val normalized = normalizeJavaMajor(majorVersion)
        val jreFolder = jreDir(context, normalized)
        val hasJli = File(jreFolder, JRE_MARKER).exists() && findLibJli(context, normalized) != null
        val lwjglFolder = lwjglDir(context, lwjglVersion)
        val hasLwjglCore = File(lwjglFolder, "lwjgl.jar").exists() &&
            File(lwjglFolder, "lwjgl-$lwjglVersion-merged-modules.jar").exists()
        val hasLwjglNatives = File(lwjglNativesDir(context, lwjglVersion), "liblwjgl.so").exists()
        val hasMobileGlues = File(renderersDir(context), ".mobileglues_v3_ready").exists()
        val hasGl4es = File(renderersDir(context), "libgl4es_114.so").exists()
        return hasJli && hasLwjglCore && hasLwjglNatives && hasMobileGlues && hasGl4es
    }

    suspend fun ensureRuntimeInstalled(
        context: Context,
        majorVersion: Int,
        lwjglVersion: String = LWJGL_333,
        onProgress: (Float, String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val normalized = normalizeJavaMajor(majorVersion)
        val targetJre = jreDir(context, normalized)
        val tmpDir = File(context.cacheDir, "onyx_runtime_tmp").apply { mkdirs() }

        try {
            // 1. Install Android-tested OpenJDK Runtime (8, 17, 21, or 25) using universal + bin-arm64
            if (!File(targetJre, JRE_MARKER).exists() || findLibJli(context, normalized) == null) {
                targetJre.deleteRecursively()
                targetJre.mkdirs()

                val jreBaseUrl = "$ZALITH_RAW/src/main/assets/runtimes/jre-$normalized"

                onProgress(0.08f, "Downloading Runtime $normalized core...")
                val uni = File(tmpDir, "jre$normalized-universal.tar.xz")
                downloadFile("$jreBaseUrl/universal.tar.xz", uni)
                onProgress(0.22f, "Extracting Runtime $normalized core...")
                extractTarXz(uni, targetJre)
                uni.delete()

                onProgress(0.32f, "Downloading Runtime $normalized ARM64...")
                val bin = File(tmpDir, "jre$normalized-arm64.tar.xz")
                downloadFile("$jreBaseUrl/bin-arm64.tar.xz", bin)
                onProgress(0.44f, "Extracting Runtime $normalized ARM64...")
                extractTarXz(bin, targetJre)
                bin.delete()

                markExecutables(targetJre)
                File(targetJre, JRE_MARKER).writeText("ok")
            }

            // 2. Install Android-patched LWJGL (3.3.3 or 3.4.1) jars + native .so libraries
            val lwjgl = lwjglDir(context, lwjglVersion)
            val lwjglNatives = lwjglNativesDir(context, lwjglVersion)
            val lwjglJars = buildList {
                add("lwjgl.jar")
                add("lwjgl-$lwjglVersion-merged-modules.jar")
                add("lwjgl-lwjglx.jar")
                add("lwjgl-openal.jar")
                add("lwjgl-stb.jar")
                add("lwjgl-tinyfd.jar")
                add("lwjgl-freetype.jar")
                add("lwjgl-nanovg.jar")
                add("lwjgl-shaderc.jar")
                add("lwjgl-spvc.jar")
                add("lwjgl-vma.jar")
                if (lwjglVersion == LWJGL_341) {
                    add("lwjgl-spng.jar")
                }
            }

            onProgress(0.52f, "Installing LWJGL $lwjglVersion jars...")
            lwjglJars.forEachIndexed { idx, jarName ->
                val out = File(lwjgl, jarName)
                if (!out.exists() || out.length() == 0L) {
                    downloadFile("$ZALITH_RAW/src/main/assets/app_runtime/lwjgl/$lwjglVersion/$jarName", out)
                }
                val frac = 0.52f + (0.14f * ((idx + 1).toFloat() / lwjglJars.size.toFloat()))
                onProgress(frac, "LWJGL $lwjglVersion (${idx + 1}/${lwjglJars.size})...")
            }

            if (!File(lwjglNatives, "liblwjgl.so").exists()) {
                onProgress(0.68f, "Downloading LWJGL $lwjglVersion ARM64 natives...")
                val aar = File(tmpDir, "lwjgl-$lwjglVersion-natives.aar")
                downloadFile("$ZALITH_RAW/libs/lwjgl-$lwjglVersion-natives-release.aar", aar)
                onProgress(0.72f, "Extracting LWJGL $lwjglVersion ARM64 natives...")
                val count = extractAarJniLibs(aar, lwjglNatives)
                aar.delete()
                if (count == 0) {
                    throw IOException("No ARM64 .so natives found inside lwjgl-$lwjglVersion-natives-release.aar")
                }
            }

            // 3. Install Renderers (GL4ES + MobileGlues + OSMesa/Zink) + OpenAL Soft
            val renderers = renderersDir(context)
            val gl4es = File(renderers, "libgl4es_114.so")
            if (!gl4es.exists() || gl4es.length() == 0L) {
                onProgress(0.76f, "Downloading GL4ES renderer...")
                downloadFile("$ZALITH_RAW/src/main/jniLibs/arm64-v8a/libgl4es_114.so", gl4es)
            }

            val mgMarker = File(renderers, ".mobileglues_v3_ready")
            if (!mgMarker.exists()) {
                onProgress(0.82f, "Installing MobileGlues renderer (1.21+ / 26.x)...")
                val mgAar = File(tmpDir, "mobileglues.aar")
                downloadFile("$ZALITH_RAW/libs/MobileGlues-release.aar", mgAar)
                extractAarJniLibs(mgAar, renderers)
                mgAar.delete()
                mgMarker.writeText("ok")
            }

            val osmesa = File(renderers, "libOSMesa_2121.so")
            if (!osmesa.exists() || osmesa.length() == 0L) {
                onProgress(0.89f, "Downloading Zink / OSMesa renderer...")
                downloadFile("$ZALITH_RAW/src/main/jniLibs/arm64-v8a/libOSMesa_2121.so", osmesa)
            }

            val openal = File(renderers, "libopenal.so")
            if (!openal.exists() || openal.length() == 0L) {
                onProgress(0.94f, "Installing OpenAL Soft audio...")
                val oalAar = File(tmpDir, "openal.aar")
                downloadFile("$ZALITH_RAW/libs/openal-soft-release.aar", oalAar)
                extractAarJniLibs(oalAar, renderers)
                oalAar.delete()
            }

            markExecutables(renderers)
            markExecutables(lwjglNatives)
            onProgress(1.0f, "Runtime $normalized + LWJGL $lwjglVersion + Renderers ready!")
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private fun downloadFile(urlString: String, target: File) {
        target.parentFile?.mkdirs()
        val tempFile = File(target.parentFile, "${target.name}.part")
        var lastError: Exception? = null

        for (attempt in 1..2) {
            try {
                if (tempFile.exists()) tempFile.delete()
                val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 25000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "OnyxLauncher/3.2")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IOException("HTTP $code downloading ${target.name}")
                }
                conn.inputStream.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                }
                if (target.exists()) target.delete()
                if (!tempFile.renameTo(target)) {
                    tempFile.copyTo(target, overwrite = true)
                    tempFile.delete()
                }
                return
            } catch (e: Exception) {
                lastError = e
                tempFile.delete()
            }
        }
        throw lastError ?: IOException("Failed to download $urlString")
    }

    private fun extractTarXz(archive: File, destDir: File) {
        val pendingSymlinks = mutableListOf<Pair<File, String>>()
        archive.inputStream().use { rawIn ->
            BufferedInputStream(rawIn).use { bufIn ->
                XZInputStream(bufIn).use { xzIn ->
                    TarArchiveInputStream(xzIn).use { tarIn ->
                        var entry = tarIn.nextEntry
                        while (entry != null) {
                            val outFile = File(destDir, entry.name)
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else if (entry.isSymbolicLink) {
                                pendingSymlinks.add(outFile to entry.linkName)
                            } else {
                                outFile.parentFile?.mkdirs()
                                if (outFile.exists()) outFile.delete()
                                outFile.outputStream().use { out ->
                                    tarIn.copyTo(out)
                                }
                                if ((entry.mode and 0b001_000_000) != 0) {
                                    outFile.setExecutable(true, false)
                                }
                            }
                            entry = tarIn.nextEntry
                        }
                    }
                }
            }
        }
        for ((linkFile, targetPath) in pendingSymlinks) {
            runCatching {
                linkFile.parentFile?.mkdirs()
                if (linkFile.exists()) linkFile.delete()
                Os.symlink(targetPath, linkFile.absolutePath)
            }
        }
    }

    private fun extractAarJniLibs(aarFile: File, destDir: File): Int {
        var extractedCount = 0
        ZipInputStream(BufferedInputStream(aarFile.inputStream())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && name.contains("arm64-v8a/") && name.endsWith(".so")) {
                    val soName = File(name).name
                    val outFile = File(destDir, soName)
                    if (outFile.exists()) outFile.delete()
                    outFile.outputStream().use { out ->
                        zip.copyTo(out)
                    }
                    outFile.setExecutable(true, false)
                    extractedCount++
                }
                entry = zip.nextEntry
            }
        }
        return extractedCount
    }

    private fun markExecutables(root: File) {
        root.walkTopDown().filter { it.isFile }.forEach { f ->
            if (f.name.endsWith(".so") || f.parentFile?.name == "bin") {
                f.setExecutable(true, false)
            }
        }
    }
}
