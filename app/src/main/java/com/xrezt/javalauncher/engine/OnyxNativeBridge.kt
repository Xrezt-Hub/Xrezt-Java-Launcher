package com.xrezt.javalauncher.engine

import android.content.Context
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Low-level JNI bridge into libpojavexec.so (dynamic EGL bridge + GLFW input/event-wait +
 * Bionic LD_LIBRARY_PATH hook + crash/exit hooks + direct HotSpot JNI_CreateJavaVM).
 */
object OnyxNativeBridge {
    val isNativeLoaded: Boolean = try {
        System.loadLibrary("pojavexec")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private val fileLock = Any()

    @Volatile
    private var activeLogFile: File? = null

    private val _consoleLogs = MutableStateFlow<List<String>>(
        listOf("[Onyx] Native engine bridge initialized (libpojavexec loaded=$isNativeLoaded)")
    )
    val consoleLogs: StateFlow<List<String>> = _consoleLogs.asStateFlow()

    private val _jvmExitCode = MutableStateFlow<Int?>(null)
    val jvmExitCode: StateFlow<Int?> = _jvmExitCode.asStateFlow()

    fun logFile(context: Context): File {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        return File(dir, "latest.log")
    }

    fun startFreshSessionLog(context: Context) {
        val f = logFile(context)
        synchronized(fileLock) {
            activeLogFile = f
            runCatching { f.writeText("=== Onyx Engine Session ===\n") }
        }
        initLogger(f.absolutePath)
    }

    fun readLatestLog(context: Context): String {
        val f = logFile(context)
        if (!f.exists() || f.length() == 0L) {
            return "No session log recorded yet.\nLaunch a version to capture full native & runtime output here."
        }
        return runCatching {
            val text = f.readText()
            if (text.length > 48_000) text.takeLast(48_000) else text
        }.getOrElse { "Failed to read latest.log: ${it.message}" }
    }

    fun clearLatestLog(context: Context) {
        synchronized(fileLock) {
            runCatching { logFile(context).writeText("") }
        }
    }

    fun appendLog(line: String) {
        _consoleLogs.update { prev ->
            (prev + line).takeLast(200)
        }
        activeLogFile?.let { file ->
            synchronized(fileLock) {
                runCatching { file.appendText("$line\n") }
            }
        }
    }

    fun clearLogs() {
        _consoleLogs.value = emptyList()
        _jvmExitCode.value = null
    }

    @JvmStatic
    fun onNativeLog(line: String) {
        _consoleLogs.update { prev ->
            (prev + line).takeLast(200)
        }
    }

    @JvmStatic
    fun onJvmExit(code: Int) {
        _jvmExitCode.value = code
        appendLog("[Onyx] Runtime exited with code $code")
    }

    fun initLogger(logFilePath: String) {
        if (isNativeLoaded) {
            nativeInitLogger(logFilePath)
        }
    }

    fun installExitHook() {
        if (isNativeLoaded) {
            nativeInstallExitHook()
        }
    }

    fun setLdLibraryPath(ldPath: String): Boolean {
        return if (isNativeLoaded) nativeSetLdLibraryPath(ldPath) else false
    }

    fun setEglLibrary(eglPath: String?) {
        if (isNativeLoaded) {
            nativeSetEglLibrary(eglPath ?: "")
        }
    }

    fun setEnv(key: String, value: String) {
        if (isNativeLoaded) {
            nativeSetEnv(key, value)
        }
    }

    fun dlopen(libPath: String): Boolean {
        return if (isNativeLoaded) nativeDlopen(libPath) else false
    }

    fun attachSurface(surface: Surface?, width: Int, height: Int) {
        if (isNativeLoaded) {
            nativeAttachSurface(surface, width, height)
        }
    }

    fun launchJvm(
        jvmLibPath: String,
        gameDir: String,
        jvmOptions: Array<String>,
        mainClass: String,
        gameArgs: Array<String>
    ): Int {
        if (!isNativeLoaded) {
            appendLog("[Onyx Error] libpojavexec.so not loaded on this device ABI.")
            return -99
        }
        return nativeLaunchJvm(jvmLibPath, gameDir, jvmOptions, mainClass, gameArgs)
    }

    fun sendKey(keyCode: Int, isDown: Boolean) {
        if (isNativeLoaded) nativeSendKey(keyCode, isDown)
    }

    fun sendMouseButton(button: Int, isDown: Boolean) {
        if (isNativeLoaded) nativeSendMouseButton(button, isDown)
    }

    fun sendCursorPos(x: Float, y: Float) {
        if (isNativeLoaded) nativeSendCursorPos(x, y)
    }

    fun sendCursorDelta(dx: Float, dy: Float) {
        if (isNativeLoaded) nativeSendCursorDelta(dx, dy)
    }

    fun sendChar(codePoint: Int) {
        if (isNativeLoaded) nativeSendChar(codePoint)
    }

    fun sendScroll(xOffset: Double, yOffset: Double) {
        if (isNativeLoaded) nativeSendScroll(xOffset, yOffset)
    }

    fun getFps(): Int = if (isNativeLoaded) nativeGetFps() else 0

    fun isGrabbing(): Boolean = if (isNativeLoaded) nativeIsGrabbing() else false

    @JvmStatic
    private external fun nativeInitLogger(logFilePath: String)

    @JvmStatic
    private external fun nativeInstallExitHook()

    @JvmStatic
    private external fun nativeSetLdLibraryPath(ldPath: String): Boolean

    @JvmStatic
    private external fun nativeSetEglLibrary(eglPath: String)

    @JvmStatic
    private external fun nativeSetEnv(key: String, value: String)

    @JvmStatic
    private external fun nativeDlopen(libPath: String): Boolean

    @JvmStatic
    private external fun nativeAttachSurface(surface: Surface?, width: Int, height: Int)

    @JvmStatic
    private external fun nativeLaunchJvm(
        jvmLibPath: String,
        gameDirPath: String,
        jvmOptions: Array<String>,
        mainClassName: String,
        gameArgs: Array<String>
    ): Int

    @JvmStatic
    private external fun nativeSendKey(keyCode: Int, isDown: Boolean)

    @JvmStatic
    private external fun nativeSendMouseButton(button: Int, isDown: Boolean)

    @JvmStatic
    private external fun nativeSendCursorPos(x: Float, y: Float)

    @JvmStatic
    private external fun nativeSendCursorDelta(dx: Float, dy: Float)

    @JvmStatic
    private external fun nativeSendChar(codePoint: Int)

    @JvmStatic
    private external fun nativeSendScroll(xOffset: Double, yOffset: Double)

    @JvmStatic
    private external fun nativeGetFps(): Int

    @JvmStatic
    private external fun nativeIsGrabbing(): Boolean
}
