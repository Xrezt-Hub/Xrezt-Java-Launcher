package com.xrezt.javalauncher.runtime

import android.content.Context
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader
import com.xrezt.javalauncher.engine.OnyxNativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/**
 * Prepares the Android ARM64 runtime, Bionic LD_LIBRARY_PATH, LWJGL 3.3.3/3.4.1,
 * renderer shared libraries (MobileGlues / GL4ES / Zink), classpath, and arguments,
 * then boots Minecraft directly via HotSpot JNI_CreateJavaVM on an 8 MB stack thread.
 */
object MinecraftProcessLauncher {

    data class PreparedLaunch(
        val javaMajor: Int,
        val lwjglVersion: String,
        val resolvedRenderer: String,
        val mainClass: String,
        val cpJarCount: Int,
        val libJvmPath: String,
        val gameDirPath: String,
        val eglLibPath: String?,
        val ldLibraryPath: String,
        val jvmOptions: List<String>,
        val gameArgs: List<String>,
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
        try {
            OnyxNativeBridge.clearLogs()
            OnyxNativeBridge.startFreshSessionLog(context)
            OnyxNativeBridge.installExitHook()

            val versionId = settings.selectedVersion
            val gameDir = MinecraftFileDownloader.minecraftDir(context)
            val versionDir = File(gameDir, "versions/$versionId")
            val versionJsonFile = File(versionDir, "$versionId.json")
            val clientJarFile = File(versionDir, "$versionId.jar")

            OnyxNativeBridge.appendLog("[Onyx] Preparing launch for Minecraft $versionId (User: ${settings.username})")

            if (!versionJsonFile.exists() || !clientJarFile.exists()) {
                OnyxNativeBridge.appendLog("[Onyx] Version $versionId files missing. Downloading automatically...")
                var dlErr: String? = null
                MinecraftFileDownloader.downloadVersionFiles(context, versionId) { prog ->
                    if (prog.error != null) dlErr = prog.error
                    OnyxNativeBridge.appendLog("[Download] ${(prog.fraction * 100).toInt()}% - ${prog.error ?: prog.status}")
                }
                if (dlErr != null) {
                    OnyxNativeBridge.appendLog("[Onyx Error] Download error: $dlErr")
                    OnyxNativeBridge.onJvmExit(-12)
                    return@withContext -12
                }
            }

            if (!versionJsonFile.exists() || !clientJarFile.exists()) {
                OnyxNativeBridge.appendLog("[Onyx Error] Missing client files for $versionId.")
                OnyxNativeBridge.onJvmExit(-11)
                return@withContext -11
            }

            val versionJsonText = versionJsonFile.readText()
            val requiredJava = detectRequiredJavaMajor(context, versionId)
            val normalizedJava = RuntimeManager.normalizeJavaMajor(requiredJava)
            val lwjglVersion = RuntimeManager.detectLwjglVersion(versionId, versionJsonText)

            if (!RuntimeManager.isRuntimeReady(context, normalizedJava, lwjglVersion)) {
                OnyxNativeBridge.appendLog("[Onyx] Installing Runtime $normalizedJava + LWJGL $lwjglVersion + Renderers...")
                RuntimeManager.ensureRuntimeInstalled(context, normalizedJava, lwjglVersion) { frac, msg ->
                    OnyxNativeBridge.appendLog("[Runtime] ${(frac * 100).toInt()}% - $msg")
                }
            }

            val libJvm = RuntimeManager.findLibJvm(context, normalizedJava)
            if (libJvm == null || !libJvm.exists()) {
                OnyxNativeBridge.appendLog("[Onyx Error] libjvm.so not found for Runtime $normalizedJava.")
                OnyxNativeBridge.onJvmExit(-10)
                return@withContext -10
            }

            val prepared = buildLaunchConfig(
                context = context,
                settings = settings,
                javaMajor = normalizedJava,
                lwjglVersion = lwjglVersion,
                libJvmFile = libJvm,
                surfaceWidth = surfaceWidth,
                surfaceHeight = surfaceHeight
            )

            OnyxNativeBridge.setLdLibraryPath(prepared.ldLibraryPath)
            OnyxNativeBridge.setEglLibrary(prepared.eglLibPath)

            prepared.envVars.forEach { (k, v) ->
                OnyxNativeBridge.setEnv(k, v)
            }

            OnyxNativeBridge.appendLog(
                "[Onyx] Runtime=$normalizedJava | LWJGL=${prepared.lwjglVersion} | Renderer=${prepared.resolvedRenderer} | Main=${prepared.mainClass} | Jars=${prepared.cpJarCount} | Surface=${surfaceWidth}x${surfaceHeight}"
            )

            for (soPath in prepared.preloadLibs) {
                val f = File(soPath)
                if (f.exists()) {
                    OnyxNativeBridge.dlopen(f.absolutePath)
                }
            }

            // Boot HotSpot directly via JNI_CreateJavaVM on an 8 MB stack thread
            suspendCancellableCoroutine { cont ->
                val jvmThread = Thread(
                    null,
                    {
                        val code = try {
                            OnyxNativeBridge.launchJvm(
                                jvmLibPath = prepared.libJvmPath,
                                gameDir = prepared.gameDirPath,
                                jvmOptions = prepared.jvmOptions.toTypedArray(),
                                mainClass = prepared.mainClass,
                                gameArgs = prepared.gameArgs.toTypedArray()
                            )
                        } catch (t: Throwable) {
                            OnyxNativeBridge.appendLog("[Onyx Error] JVM thread exception: ${t.stackTraceToString()}")
                            OnyxNativeBridge.onJvmExit(-50)
                            -50
                        }
                        if (cont.isActive) {
                            cont.resume(code)
                        }
                    },
                    "OnyxJVM",
                    8L * 1024L * 1024L
                )
                jvmThread.start()
            }
        } catch (t: Throwable) {
            OnyxNativeBridge.appendLog("[Onyx Error] Launch failed: ${t.javaClass.simpleName}: ${t.message}")
            t.stackTrace.take(8).forEach { frame ->
                OnyxNativeBridge.appendLog("  at $frame")
            }
            OnyxNativeBridge.onJvmExit(-99)
            -99
        }
    }

    private fun buildLaunchConfig(
        context: Context,
        settings: LauncherSettings,
        javaMajor: Int,
        lwjglVersion: String,
        libJvmFile: File,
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

        val javaHome = RuntimeManager.findJavaHome(context, javaMajor) ?: libJvmFile.parentFile!!.parentFile!!.parentFile!!
        val javaLibDir = RuntimeManager.findJavaLibDir(context, javaMajor) ?: File(javaHome, "lib")
        val libJliFile = RuntimeManager.findLibJli(context, javaMajor)
        val lwjglDir = RuntimeManager.lwjglDir(context, lwjglVersion)
        val lwjglNativesDir = RuntimeManager.lwjglNativesDir(context, lwjglVersion)
        val renderersDir = RuntimeManager.renderersDir(context)

        val resolvedRenderer = if (settings.renderer == "Auto") {
            if (RuntimeManager.prefersMobileGlues(versionId, lwjglVersion)) "MobileGlues" else "GL4ES"
        } else {
            settings.renderer
        }

        val rendererSo = RuntimeManager.findRendererLibrary(context, resolvedRenderer)
            ?: File(renderersDir, "libgl4es_114.so")

        val eglLibPath = if (rendererSo.name.contains("mobileglues", ignoreCase = true)) {
            rendererSo.absolutePath
        } else {
            null
        }

        val ldLibraryPath = linkedSetOf(
            lwjglNativesDir.absolutePath,
            renderersDir.absolutePath,
            libJliFile?.parentFile?.absolutePath.orEmpty(),
            libJvmFile.parentFile?.absolutePath.orEmpty(),
            javaLibDir.absolutePath,
            File(javaHome, "lib").absolutePath,
            File(javaHome, "lib/jli").absolutePath,
            File(javaHome, "lib/server").absolutePath,
            File(javaHome, "lib/aarch64").absolutePath,
            File(javaHome, "lib/aarch64/jli").absolutePath,
            File(javaHome, "lib/aarch64/server").absolutePath,
            context.applicationInfo.nativeLibraryDir
        ).filter { it.isNotBlank() && File(it).exists() }.joinToString(":")

        val mgConfigDir = File(gameDir, "MG").apply { mkdirs() }
        val mgConfigFile = File(mgConfigDir, "config.json")
        if (!mgConfigFile.exists()) {
            runCatching {
                mgConfigFile.writeText(
                    """
                    {
                      "enableANGLE": 0,
                      "enableNoError": 0,
                      "enableExtGL43": 1,
                      "enableExtComputeShader": 1,
                      "enableExtTimerQuery": 0,
                      "enableExtDirectStateAccess": 1,
                      "maxGlslCacheSize": 32,
                      "multidrawMode": 0,
                      "angleDepthClearFixMode": 0,
                      "customGLVersion": 0,
                      "fsr1Setting": 0
                    }
                    """.trimIndent()
                )
            }
        }

        val pojavRendererEnv = when (resolvedRenderer) {
            "MobileGlues" -> "opengles3_mobileglues"
            "Zink" -> "vulkan_zink"
            else -> "opengles2"
        }

        val envVars = linkedMapOf(
            "HOME" to gameDir.absolutePath,
            "TMPDIR" to context.cacheDir.absolutePath,
            "JAVA_HOME" to javaHome.absolutePath,
            "LD_LIBRARY_PATH" to ldLibraryPath,
            "LIBGL_MIPMAP" to "3",
            "LIBGL_NORMALIZE" to "1",
            "LIBGL_ES" to if (resolvedRenderer == "MobileGlues") "3" else "2",
            "LIBGL_GL" to if (resolvedRenderer == "MobileGlues") "32" else "21",
            "MG_DIR_PATH" to mgConfigDir.absolutePath,
            "ONYX_RENDERER" to resolvedRenderer,
            "POJAV_RENDERER" to pojavRendererEnv
        )

        // Strict dependency order: libjvm -> libverify -> libjava MUST load BEFORE libzip / libnet / libnio
        val preloadLibs = LinkedHashSet<String>()
        libJliFile?.let { preloadLibs.add(it.absolutePath) }
        preloadLibs.add(libJvmFile.absolutePath)
        listOf(
            "libjimage.so",
            "libfreetype.so",
            "libverify.so",
            "libjava.so",
            "libzip.so",
            "libnet.so",
            "libnio.so",
            "libextnet.so",
            "libmanagement.so",
            "libmanagement_ext.so",
            "libprefs.so",
            "libawt.so",
            "libawt_headless.so",
            "libfontmanager.so",
            "liblcms.so",
            "libjavajpeg.so",
            "libmlib_image.so"
        ).forEach { libName ->
            val f = File(javaLibDir, libName)
            if (f.exists()) preloadLibs.add(f.absolutePath)
        }
        preloadLibs.add(File(renderersDir, "libopenal.so").absolutePath)
        preloadLibs.add(rendererSo.absolutePath)
        // Load core liblwjgl.so first, then every remaining LWJGL native .so
        val coreLwjgl = File(lwjglNativesDir, "liblwjgl.so")
        if (coreLwjgl.exists()) preloadLibs.add(coreLwjgl.absolutePath)
        lwjglNativesDir.listFiles()
            ?.filter { it.isFile && it.extension == "so" && it.name != "liblwjgl.so" }
            ?.sortedBy { it.name }
            ?.forEach { preloadLibs.add(it.absolutePath) }

        val cpEntries = LinkedHashSet<String>()
        lwjglDir.listFiles()?.filter { it.extension == "jar" }?.sortedBy { it.name }?.forEach {
            cpEntries.add(it.absolutePath)
        }

        val librariesArray = versionJson.optJSONArray("libraries") ?: JSONArray()
        for (i in 0 until librariesArray.length()) {
            val libObj = librariesArray.getJSONObject(i)
            if (!isLibraryAllowed(libObj)) continue
            val name = libObj.optString("name")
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
        val safeRamMb = settings.ramMb.coerceIn(768, 4096)

        val jvmOptions = mutableListOf(
            "-XX:+IgnoreUnrecognizedVMOptions",
            "-Xmx${safeRamMb}M",
            "-Djava.home=${javaHome.absolutePath}",
            "-Djava.io.tmpdir=${context.cacheDir.absolutePath}",
            "-Duser.home=${gameDir.absolutePath}",
            "-Duser.dir=${gameDir.absolutePath}",
            "-Djava.class.path=${cpEntries.joinToString(":")}",
            "-Djava.library.path=$ldLibraryPath",
            "-Dorg.lwjgl.librarypath=${lwjglNativesDir.absolutePath}",
            "-Dorg.lwjgl.opengl.libname=${rendererSo.name}",
            "-Dorg.lwjgl.openal.libname=libopenal.so",
            "-Dorg.lwjgl.system.SharedLibraryExtractPath=${context.cacheDir.absolutePath}",
            "-Dglfwstub.windowWidth=${surfaceWidth.coerceAtLeast(854)}",
            "-Dglfwstub.windowHeight=${surfaceHeight.coerceAtLeast(480)}",
            "-Dglfwstub.initEgl=false",
            "-Djava.awt.headless=true"
        )

        if (!isJava8) {
            jvmOptions.addAll(
                listOf(
                    "-Djdk.module.addopens.0=java.base/java.util=ALL-UNNAMED",
                    "-Djdk.module.addopens.1=java.base/java.lang=ALL-UNNAMED",
                    "-Djdk.module.addopens.2=java.base/java.lang.invoke=ALL-UNNAMED",
                    "-Djdk.module.addopens.3=java.base/java.nio=ALL-UNNAMED"
                )
            )
        }

        settings.customLaunchArgs
            .split(" ")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { jvmOptions.add(it) }

        val mainClass = versionJson.optString("mainClass", "net.minecraft.client.main.Main")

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

        return PreparedLaunch(
            javaMajor = javaMajor,
            lwjglVersion = lwjglVersion,
            resolvedRenderer = resolvedRenderer,
            mainClass = mainClass,
            cpJarCount = cpEntries.size,
            libJvmPath = libJvmFile.absolutePath,
            gameDirPath = gameDir.absolutePath,
            eglLibPath = eglLibPath,
            ldLibraryPath = ldLibraryPath,
            jvmOptions = jvmOptions,
            gameArgs = gameArgs,
            envVars = envVars,
            preloadLibs = preloadLibs.toList()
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
                osObj.optString("name") == "linux"
            }
            if (matches) {
                allowed = (action == "allow")
            }
        }
        return allowed
    }
}
