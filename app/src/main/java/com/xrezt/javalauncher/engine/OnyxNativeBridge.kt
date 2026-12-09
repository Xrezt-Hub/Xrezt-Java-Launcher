package com.xrezt.javalauncher.engine

import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Low-level JNI bridge into libonyx_runtime.so (OpenJDK JLI_Launch + ANativeWindow + GLFW input).
 */
object OnyxNativeBridge {
    val isNativeLoaded: Boolean = try {
        System.loadLibrary("onyx_runtime")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private val _consoleLogs = MutableStateFlow<List<String>>(
        listOf("[Onyx] Native runtime bridge initialized (loaded=$isNativeLoaded)")
    )
    val consoleLogs: StateFlow<List<String>> = _consoleLogs.asStateFlow()

    private val _jvmExitCode = MutableStateFlow<Int?>(null)
    val jvmExitCode: StateFlow<Int?> = _jvmExitCode.asStateFlow()

    fun appendLog(line: String) {
        _consoleLogs.update { prev ->
            (prev + line).takeLast(120)
        }
    }

    fun clearLogs() {
        _consoleLogs.value = emptyList()
        _jvmExitCode.value = null
    }

    @JvmStatic
    fun onNativeLog(line: String) {
        appendLog(line)
    }

    @JvmStatic
    fun onJvmExit(code: Int) {
        _jvmExitCode.value = code
        appendLog("[Onyx] Game process exited with code $code")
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

    fun launchJvm(jliPath: String, args: Array<String>): Int {
        if (!isNativeLoaded) {
            appendLog("[Onyx Error] libonyx_runtime.so not loaded on this ABI.")
            return -99
        }
        return nativeLaunchJvm(jliPath, args)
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

    fun sendChar(codePoint: Int) {
        if (isNativeLoaded) nativeSendChar(codePoint)
    }

    @JvmStatic
    private external fun nativeSetEnv(key: String, value: String)

    @JvmStatic
    private external fun nativeDlopen(libPath: String): Boolean

    @JvmStatic
    private external fun nativeAttachSurface(surface: Surface?, width: Int, height: Int)

    @JvmStatic
    private external fun nativeLaunchJvm(jliPath: String, args: Array<String>): Int

    @JvmStatic
    private external fun nativeSendKey(keyCode: Int, isDown: Boolean)

    @JvmStatic
    private external fun nativeSendMouseButton(button: Int, isDown: Boolean)

    @JvmStatic
    private external fun nativeSendCursorPos(x: Float, y: Float)

    @JvmStatic
    private external fun nativeSendChar(codePoint: Int)
}
