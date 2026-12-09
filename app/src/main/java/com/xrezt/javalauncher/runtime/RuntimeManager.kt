package com.xrezt.javalauncher.runtime

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Downloads and unpacks Android ARM64 OpenJDK runtimes (JRE 8, 17, 21, 25),
 * patched LWJGL3 jars/natives, OpenGL renderers (GL4ES / MobileGlues / Zink),
 * OpenAL Soft, and Caciocavallo AWT bridge onto mobile storage.
 */
object RuntimeManager {
    private const val ZALITH_RAW =
        "https://raw.githubusercontent.com/ZalithLauncher/ZalithLauncher2/main/ZalithLauncher"
    private const val OPENJDK_RELEASE =
        "https://github.com/aaaapai/android-openjdk-build/releases/download/20260223"

    fun runtimesDir(context: Context): File =
        File(context.filesDir, "runtimes").apply { mkdirs() }

    fun jreDir(context: Context, majorVersion: Int): File =
        File(runtimesDir(context), "jre-$majorVersion")

    fun lwjglDir(context: Context): File =
        File(runtimesDir(context), "lwjgl").apply { mkdirs() }

    fun lwjglNativesDir(context: Context): File =
        File(runtimesDir(context), "lwjgl-natives").apply { mkdirs() }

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

    fun findLibJli(context: Context, majorVersion: Int): File? {
        val dir = jreDir(context, normalizeJavaMajor(majorVersion))
        if (!dir.exists()) return null
        return dir.walkTopDown().firstOrNull { it.isFile && it.name == "libjli.so" }
    }

    fun findJavaHome(context: Context, majorVersion: Int): File? {
        val dir = jreDir(context, normalizeJavaMajor(majorVersion))
        if (!dir.exists()) return null
        val javaBin = dir.walkTopDown().firstOrNull { it.isFile && it.name == "java" && it.parentFile?.name == "bin" }
        return javaBin?.parentFile?.parentFile ?: dir
    }

    fun isRuntimeReady(context: Context, majorVersion: Int): Boolean {
        val hasJli = findLibJli(context, majorVersion) != null
        val hasLwjgl = File(lwjglDir(context), "lwjgl-3.3.3-merged-modules.jar").exists()
        val hasRenderer = File(renderersDir(context), "libgl4es_114.so").exists()
        return hasJli && hasLwjgl && hasRenderer
    }

    suspend fun ensureRuntimeInstalled(
        context: Context,
        majorVersion: Int,
        onProgress: (Float, String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val normalized = normalizeJavaMajor(majorVersion)
        val targetJre = jreDir(context, normalized)
        val tmpDir = File(context.cacheDir, "onyx_runtime_tmp").apply { mkdirs() }

        try {
            // 1. Install OpenJDK JRE (8, 17, 21, or 25)
            if (findLibJli(context, normalized) == null) {
                targetJre.deleteRecursively()
                targetJre.mkdirs()

                when (normalized) {
                    8 -> {
                        onProgress(0.08f, "Downloading OpenJDK 8 universal runtime...")
                        val uni = File(tmpDir, "jre8-universal.tar.xz")
                        downloadFile("$ZALITH_RAW/src/main/assets/runtimes/jre-8/universal.tar.xz", uni)
                        onProgress(0.22f, "Extracting OpenJDK 8 core...")
                        extractTarXz(uni, targetJre)
                        uni.delete()

                        onProgress(0.32f, "Downloading OpenJDK 8 ARM64 binaries...")
                        val bin = File(tmpDir, "jre8-arm64.tar.xz")
                        downloadFile("$ZALITH_RAW/src/main/assets/runtimes/jre-8/bin-arm64.tar.xz", bin)
                        onProgress(0.44f, "Extracting OpenJDK 8 ARM64...")
                        extractTarXz(bin, targetJre)
                        bin.delete()
                    }

                    17 -> {
                        onProgress(0.08f, "Downloading OpenJDK 17 universal runtime...")
                        val uni = File(tmpDir, "jre17-universal.tar.xz")
                        downloadFile("$ZALITH_RAW/src/main/assets/runtimes/jre-17/universal.tar.xz", uni)
                        onProgress(0.22f, "Extracting OpenJDK 17 core...")
                        extractTarXz(uni, targetJre)
                        uni.delete()

                        onProgress(0.32f, "Downloading OpenJDK 17 ARM64 binaries...")
                        val bin = File(tmpDir, "jre17-arm64.tar.xz")
                        downloadFile("$ZALITH_RAW/src/main/assets/runtimes/jre-17/bin-arm64.tar.xz", bin)
                        onProgress(0.44f, "Extracting OpenJDK 17 ARM64...")
                        extractTarXz(bin, targetJre)
                        bin.delete()
                    }

                    21 -> {
                        onProgress(0.10f, "Downloading OpenJDK 21 ARM64 runtime...")
                        val pkg = File(tmpDir, "jre21-arm64.tar.xz")
                        downloadFile("$OPENJDK_RELEASE/jre21-arm64-20260223-release.tar.xz", pkg)
                        onProgress(0.35f, "Unpacking OpenJDK 21 ARM64...")
                        extractTarXz(pkg, targetJre)
                        pkg.delete()
                    }

                    else -> {
                        onProgress(0.10f, "Downloading OpenJDK 25 ARM64 runtime...")
                        val pkg = File(tmpDir, "jre25-arm64.tar.xz")
                        downloadFile("$OPENJDK_RELEASE/jre25-arm64-20260223-release.tar.xz", pkg)
                        onProgress(0.35f, "Unpacking OpenJDK 25 ARM64...")
                        extractTarXz(pkg, targetJre)
                        pkg.delete()
                    }
                }
                markExecutables(targetJre)
            }

            // 2. Install Android-patched LWJGL 3.3.3 jars + native .so libraries
            val lwjgl = lwjglDir(context)
            val lwjglNatives = lwjglNativesDir(context)
            val lwjglJars = listOf(
                "lwjgl-3.3.3-merged-modules.jar",
                "lwjgl-lwjglx.jar",
                "lwjgl-openal.jar",
                "lwjgl-stb.jar",
                "lwjgl-tinyfd.jar"
            )
            onProgress(0.55f, "Installing LWJGL3 mobile runtime jars...")
            for (jarName in lwjglJars) {
                val out = File(lwjgl, jarName)
                if (!out.exists() || out.length() == 0L) {
                    downloadFile("$ZALITH_RAW/src/main/assets/app_runtime/lwjgl/3.3.3/$jarName", out)
                }
            }

            if (lwjglNatives.listFiles().isNullOrEmpty()) {
                onProgress(0.68f, "Extracting LWJGL3 ARM64 natives...")
                val aar = File(tmpDir, "lwjgl-natives.aar")
                downloadFile("$ZALITH_RAW/libs/lwjgl-3.3.3-natives-release.aar", aar)
                extractAarJniLibs(aar, lwjglNatives)
                aar.delete()
            }

            // 3. Install OpenGL Renderers (GL4ES + MobileGlues + OSMesa/Zink) + OpenAL
            val renderers = renderersDir(context)
            val gl4es = File(renderers, "libgl4es_114.so")
            if (!gl4es.exists() || gl4es.length() == 0L) {
                onProgress(0.76f, "Downloading GL4ES OpenGL renderer...")
                downloadFile("$ZALITH_RAW/src/main/jniLibs/arm64-v8a/libgl4es_114.so", gl4es)
            }

            val mgMarker = File(renderers, ".mobileglues_ready")
            if (!mgMarker.exists()) {
                onProgress(0.83f, "Installing MobileGlues renderer (1.21+ / 26.x)...")
                val mgAar = File(tmpDir, "mobileglues.aar")
                downloadFile("$ZALITH_RAW/libs/MobileGlues-release.aar", mgAar)
                extractAarJniLibs(mgAar, renderers)
                mgAar.delete()
                mgMarker.writeText("ok")
            }

            val osmesa = File(renderers, "libOSMesa_2121.so")
            if (!osmesa.exists() || osmesa.length() == 0L) {
                onProgress(0.90f, "Downloading Zink / OSMesa renderer...")
                downloadFile("$ZALITH_RAW/src/main/jniLibs/arm64-v8a/libOSMesa_2121.so", osmesa)
            }

            val openal = File(renderers, "libopenal.so")
            if (!openal.exists() || openal.length() == 0L) {
                onProgress(0.94f, "Installing OpenAL audio engine...")
                val oalAar = File(tmpDir, "openal.aar")
                downloadFile("$ZALITH_RAW/libs/openal-soft-release.aar", oalAar)
                extractAarJniLibs(oalAar, renderers)
                oalAar.delete()
            }

            // 4. Install Caciocavallo AWT bridge + MioLibPatcher
            val comp = componentsDir(context)
            val patcher = File(comp, "MioLibPatcher.jar")
            if (!patcher.exists() || patcher.length() == 0L) {
                onProgress(0.97f, "Installing runtime compatibility patches...")
                downloadFile("$ZALITH_RAW/src/main/assets/components/launcher/MioLibPatcher.jar", patcher)
            }
            val cacio8Dir = File(comp, "cacio8").apply { mkdirs() }
            listOf(
                "ResConfHack.jar",
                "cacio-androidnw-1.10-SNAPSHOT.jar",
                "cacio-shared-1.10-SNAPSHOT.jar"
            ).forEach { name ->
                val f = File(cacio8Dir, name)
                if (!f.exists()) {
                    downloadFile("$ZALITH_RAW/src/main/assets/components/caciocavallo/$name", f)
                }
            }
            val cacio17Dir = File(comp, "cacio17").apply { mkdirs() }
            listOf(
                "cacio-agent.jar",
                "cacio-shared-1.19.1-SNAPSHOT.jar",
                "cacio-tta-1.19.1-SNAPSHOT.jar"
            ).forEach { name ->
                val f = File(cacio17Dir, name)
                if (!f.exists()) {
                    downloadFile("$ZALITH_RAW/src/main/assets/components/caciocavallo17/$name", f)
                }
            }

            markExecutables(renderers)
            markExecutables(lwjglNatives)
            onProgress(1.0f, "OpenJDK $normalized + LWJGL3 + Renderers ready!")
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private fun downloadFile(urlString: String, target: File) {
        target.parentFile?.mkdirs()
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 45000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        conn.inputStream.use { input ->
            target.outputStream().use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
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

    private fun extractAarJniLibs(aarFile: File, destDir: File) {
        ZipInputStream(BufferedInputStream(aarFile.inputStream())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.startsWith("jni/arm64-v8a/") && entry.name.endsWith(".so")) {
                    val soName = File(entry.name).name
                    val outFile = File(destDir, soName)
                    outFile.outputStream().use { out ->
                        zip.copyTo(out)
                    }
                    outFile.setExecutable(true, false)
                }
                entry = zip.nextEntry
            }
        }
    }

    private fun markExecutables(root: File) {
        root.walkTopDown().filter { it.isFile }.forEach { f ->
            if (f.name.endsWith(".so") || f.parentFile?.name == "bin") {
                f.setExecutable(true, false)
            }
        }
    }
}
