package com.xrezt.javalauncher.runtime

import android.content.Context
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader
import com.xrezt.javalauncher.engine.OnyxNativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Prepares the Android ARM64 OpenJDK environment, renderer shared libraries,
 * classpath, and game arguments, then launches the real Minecraft client inside the JVM.
 */
object MinecraftProcessLauncher {

    data class PreparedLaunch(
        val javaMajor: Int,
        val libJliPath: String,
        val jvmArgs: List<String>,
        val envVars: Map<String, String>,
        val preloadLibs: List<String>
    )

    fun detectRequiredJavaMajor(context: Context, versionId: String): Int {
        val verJson = File(
            MinecraftFileDownloader.minecraftDir(context),
            "versions/$versionId/$versionId.json"
        )
        if (!verJson.exists()) return 21
        return runCatching {
            val root = JSONObject(verJson.readText())
            root.optJSONObject("javaVersion")?.optInt("majorVersion", 8) ?: 8
        }.getOrDefault(8)
    }

    suspend fun launchGame(
        context: Context,
        settings: LauncherSettings,
        surfaceWidth: Int,
        surfaceHeight: Int
    ): Int = withContext(Dispatchers.IO) {
        OnyxNativeBridge.clearLogs()
        val versionId = settings.selectedVersion
        val gameDir = MinecraftFileDownloader.minecraftDir(context)
        val versionDir = File(gameDir, "versions/$versionId")
        val versionJsonFile = File(versionDir, "$versionId.json")
        val clientJarFile = File(versionDir, "$versionId.jar")

        if (!versionJsonFile.exists() || !clientJarFile.exists()) {
            OnyxNativeBridge.appendLog("[Onyx] Version $versionId files missing. Downloading automatically...")
            MinecraftFileDownloader.downloadVersionFiles(context, versionId) { prog ->
                OnyxNativeBridge.appendLog("[Download] ${(prog.fraction * 100).toInt()}% - ${prog.status}")
            }
        }

        val requiredJava = detectRequiredJavaMajor(context, versionId)
        val normalizedJava = RuntimeManager.normalizeJavaMajor(requiredJava)
        if (!RuntimeManager.isRuntimeReady(context, normalizedJava)) {
            OnyxNativeBridge.appendLog("[Onyx] Installing OpenJDK $normalizedJava + LWJGL3 + ${settings.renderer}...")
            RuntimeManager.ensureRuntimeInstalled(context, normalizedJava) { frac, msg ->
                OnyxNativeBridge.appendLog("[Runtime] ${(frac * 100).toInt()}% - $msg")
            }
        }

        val libJli = RuntimeManager.findLibJli(context, normalizedJava)
        if (libJli == null || !libJli.exists()) {
            OnyxNativeBridge.appendLog("[Onyx Error] libjli.so not found for OpenJDK $normalizedJava.")
            return@withContext -10
        }

        val prepared = buildLaunchConfig(
            context = context,
            settings = settings,
            javaMajor = normalizedJava,
            libJliFile = libJli,
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight
        )

        prepared.envVars.forEach { (k, v) ->
            OnyxNativeBridge.setEnv(k, v)
        }

        for (soPath in prepared.preloadLibs) {
            if (File(soPath).exists()) {
                OnyxNativeBridge.dlopen(soPath)
            }
        }

        OnyxNativeBridge.appendLog("[Onyx] Booting Minecraft $versionId on OpenJDK $normalizedJava (${settings.renderer})...")
        OnyxNativeBridge.launchJvm(prepared.libJliPath, prepared.jvmArgs.toTypedArray())
    }

    private fun buildLaunchConfig(
        context: Context,
        settings: LauncherSettings,
        javaMajor: Int,
        libJliFile: File,
        surfaceWidth: Int,
        surfaceHeight: Int
    ): PreparedLaunch {
        val gameDir = MinecraftFileDownloader.minecraftDir(context)
        val assetsDir = File(gameDir, "assets")
        val libsDir = File(gameDir, "libraries")
        val versionId = settings.selectedVersion
        val versionDir = File(gameDir, "versions/$versionId")
        val versionJson = JSONObject(File(versionDir, "$versionId.json").readText())
        val clientJar = File(versionDir, "$versionId.jar")

        val javaHome = RuntimeManager.findJavaHome(context, javaMajor) ?: libJliFile.parentFile!!.parentFile!!
        val lwjglDir = RuntimeManager.lwjglDir(context)
        val lwjglNativesDir = RuntimeManager.lwjglNativesDir(context)
        val renderersDir = RuntimeManager.renderersDir(context)
        val compDir = RuntimeManager.componentsDir(context)

        val rendererSo = when (settings.renderer) {
            "MobileGlues" -> File(renderersDir, "libmobileglues.so").takeIf { it.exists() }
                ?: File(renderersDir, "libgl4es_114.so")
            "Zink" -> File(renderersDir, "libOSMesa_2121.so").takeIf { it.exists() }
                ?: File(renderersDir, "libgl4es_114.so")
            else -> File(renderersDir, "libgl4es_114.so")
        }

        val ldLibraryPath = listOf(
            lwjglNativesDir.absolutePath,
            renderersDir.absolutePath,
            libJliFile.parentFile?.absolutePath ?: "",
            File(javaHome, "lib").absolutePath,
            File(javaHome, "lib/server").absolutePath,
            File(javaHome, "lib/aarch64").absolutePath,
            File(javaHome, "lib/aarch64/server").absolutePath,
            context.applicationInfo.nativeLibraryDir
        ).filter { it.isNotBlank() }.joinToString(":")

        val envVars = linkedMapOf(
            "HOME" to gameDir.absolutePath,
            "TMPDIR" to context.cacheDir.absolutePath,
            "JAVA_HOME" to javaHome.absolutePath,
            "LD_LIBRARY_PATH" to ldLibraryPath,
            "LIBGL_MIPMAP" to "3",
            "LIBGL_NORMALIZE" to "1",
            "LIBGL_ES" to "3",
            "ONYX_RENDERER" to settings.renderer,
            "POJAV_RENDERER" to settings.renderer.lowercase()
        )

        val preloadLibs = listOf(
            File(renderersDir, "libopenal.so").absolutePath,
            rendererSo.absolutePath,
            File(lwjglNativesDir, "liblwjgl.so").absolutePath,
            File(lwjglNativesDir, "liblwjgl_opengl.so").absolutePath,
            File(lwjglNativesDir, "liblwjgl_stb.so").absolutePath
        )

        // Build Classpath: Android-patched LWJGL3 jars + non-desktop game libraries + client JAR
        val cpEntries = LinkedHashSet<String>()
        lwjglDir.listFiles()?.filter { it.extension == "jar" }?.forEach {
            cpEntries.add(it.absolutePath)
        }

        val librariesArray = versionJson.optJSONArray("libraries") ?: JSONArray()
        for (i in 0 until librariesArray.length()) {
            val libObj = librariesArray.getJSONObject(i)
            if (!isLibraryAllowed(libObj)) continue
            val name = libObj.optString("name")
            // Replace desktop LWJGL artifacts with our Android-patched LWJGL3 jars
            if (name.startsWith("org.lwjgl:") || name.startsWith("org.lwjgl.lwjgl:")) continue

            val artifact = libObj.optJSONObject("downloads")?.optJSONObject("artifact")
            val path = artifact?.optString("path").orEmpty()
            if (path.isNotBlank()) {
                val jarFile = File(libsDir, path)
                if (jarFile.exists()) {
                    cpEntries.add(jarFile.absolutePath)
                }
            }
        }
        cpEntries.add(clientJar.absolutePath)

        val isJava8 = javaMajor <= 8
        val cacioDir = if (isJava8) File(compDir, "cacio8") else File(compDir, "cacio17")
        val cacioJars = cacioDir.listFiles()?.filter { it.extension == "jar" }?.joinToString(":") { it.absolutePath }.orEmpty()

        val jvmArgs = mutableListOf(
            "java",
            "-Xmx${settings.ramMb}M",
            "-Xms512M",
            "-Djava.home=${javaHome.absolutePath}",
            "-Djava.io.tmpdir=${context.cacheDir.absolutePath}",
            "-Duser.home=${gameDir.absolutePath}",
            "-Duser.dir=${gameDir.absolutePath}",
            "-Dorg.lwjgl.librarypath=${lwjglNativesDir.absolutePath}",
            "-Dorg.lwjgl.opengl.libname=${rendererSo.name}",
            "-Dglfwstub.windowWidth=${surfaceWidth.coerceAtLeast(854)}",
            "-Dglfwstub.windowHeight=${surfaceHeight.coerceAtLeast(480)}",
            "-Dglfwstub.initEgl=false",
            "-Djava.awt.headless=false",
            "-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit",
            "-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment"
        )

        if (cacioJars.isNotBlank()) {
            jvmArgs.add(if (isJava8) "-Xbootclasspath/p:$cacioJars" else "-Xbootclasspath/a:$cacioJars")
        }

        val patcherJar = File(compDir, "MioLibPatcher.jar")
        if (patcherJar.exists()) {
            jvmArgs.add("-javaagent:${patcherJar.absolutePath}")
        }

        if (!isJava8) {
            jvmArgs.addAll(
                listOf(
                    "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                    "--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang=ALL-UNNAMED"
                )
            )
        }

        settings.customLaunchArgs
            .split(" ")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { jvmArgs.add(it) }

        jvmArgs.add("-cp")
        jvmArgs.add(cpEntries.joinToString(":"))

        val mainClass = versionJson.optString("mainClass", "net.minecraft.client.main.Main")
        jvmArgs.add(mainClass)

        val assetIndexId = versionJson.optJSONObject("assetIndex")?.optString("id") ?: versionId
        val replacements = mapOf(
            "\${auth_player_name}" to settings.username.ifBlank { "Player123" },
            "\${version_name}" to versionId,
            "\${game_directory}" to gameDir.absolutePath,
            "\${assets_root}" to assetsDir.absolutePath,
            "\${game_assets}" to assetsDir.absolutePath,
            "\${assets_index_name}" to assetIndexId,
            "\${auth_uuid}" to settings.offlineUuid(),
            "\${auth_access_token}" to "0",
            "\${auth_session}" to "0",
            "\${user_type}" to "legacy",
            "\${version_type}" to versionJson.optString("type", "release"),
            "\${user_properties}" to "{}"
        )

        val gameArgs = extractGameArguments(versionJson, replacements).toMutableList()
        if (settings.serverAddress.isNotBlank()) {
            val hostPort = settings.serverAddress.trim()
            if (versionJson.has("arguments")) {
                gameArgs.add("--quickPlayMultiplayer")
                gameArgs.add(hostPort)
            } else {
                val parts = hostPort.split(":")
                gameArgs.add("--server")
                gameArgs.add(parts[0])
                if (parts.size > 1) {
                    gameArgs.add("--port")
                    gameArgs.add(parts[1])
                }
            }
        }
        jvmArgs.addAll(gameArgs)

        return PreparedLaunch(
            javaMajor = javaMajor,
            libJliPath = libJliFile.absolutePath,
            jvmArgs = jvmArgs,
            envVars = envVars,
            preloadLibs = preloadLibs
        )
    }

    private fun extractGameArguments(
        versionJson: JSONObject,
        replacements: Map<String, String>
    ): List<String> {
        val result = mutableListOf<String>()
        val modernArgs = versionJson.optJSONObject("arguments")?.optJSONArray("game")
        if (modernArgs != null) {
            for (i in 0 until modernArgs.length()) {
                val item = modernArgs.get(i)
                if (item is String) {
                    result.add(substitute(item, replacements))
                }
            }
            return result
        }

        val legacyRaw = versionJson.optString("minecraftArguments", "")
        if (legacyRaw.isNotBlank()) {
            legacyRaw.split(" ").filter { it.isNotBlank() }.forEach { token ->
                result.add(substitute(token, replacements))
            }
        }
        return result
    }

    private fun substitute(token: String, replacements: Map<String, String>): String {
        var out = token
        for ((k, v) in replacements) {
            out = out.replace(k, v)
        }
        return out
    }

    private fun isLibraryAllowed(libObj: JSONObject): Boolean {
        val rules = libObj.optJSONArray("rules") ?: return true
        var allowed = false
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            val action = rule.optString("action", "allow")
            val osObj = rule.optJSONObject("os")
            val matches = if (osObj == null) {
                true
            } else {
                val osName = osObj.optString("name")
                osName == "linux"
            }
            if (matches) {
                allowed = (action == "allow")
            }
        }
        return allowed
    }
}
