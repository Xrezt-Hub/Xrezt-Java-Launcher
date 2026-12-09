package com.xrezt.javalauncher.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Standard GLFW key and mouse constants expected by LWJGL3 / Minecraft Java Edition.
 */
object GlfwKeys {
    const val W = 87
    const val A = 65
    const val S = 83
    const val D = 68
    const val LEFT_SHIFT = 340
    const val SPACE = 32
    const val E = 69
    const val Q = 81
    const val T = 84
    const val TAB = 258
    const val ESCAPE = 256
    const val F3 = 292
    const val F5 = 294

    const val MOUSE_LEFT = 0
    const val MOUSE_RIGHT = 1
}

/**
 * Input bridge between Android Jetpack Compose controls and the native LWJGL3/GLFW layer.
 * Tracks live pressed keys so controls can be tested even before attaching a native JVM binary.
 */
object GlfwBridge {
    private var nativeLoaded = false

    private val _activeInputs = MutableStateFlow<Set<String>>(emptySet())
    val activeInputs: StateFlow<Set<String>> = _activeInputs.asStateFlow()

    private val _lastEvent = MutableStateFlow("Ready")
    val lastEvent: StateFlow<String> = _lastEvent.asStateFlow()

    init {
        nativeLoaded = try {
            System.loadLibrary("xrezt_glfw_bridge")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun sendKey(label: String, glfwKeyCode: Int, isDown: Boolean) {
        _activeInputs.update { current ->
            if (isDown) current + label else current - label
        }
        _lastEvent.value = "${if (isDown) "DOWN" else "UP"}: $label (GLFW $glfwKeyCode)"
        if (nativeLoaded) {
            nativeSendKeyEvent(glfwKeyCode, isDown)
        }
    }

    fun sendMouseButton(label: String, button: Int, isDown: Boolean) {
        _activeInputs.update { current ->
            if (isDown) current + label else current - label
        }
        _lastEvent.value = "${if (isDown) "PRESS" else "RELEASE"}: $label (Mouse $button)"
        if (nativeLoaded) {
            nativeSendMouseButton(button, isDown)
        }
    }

    fun sendCursorPos(x: Float, y: Float) {
        if (nativeLoaded) {
            nativeSendCursorPos(x, y)
        }
    }

    fun sendText(text: String) {
        _lastEvent.value = "IME TEXT: $text"
        if (nativeLoaded) {
            text.forEach { ch -> nativeSendChar(ch.code) }
        }
    }

    private external fun nativeSendKeyEvent(keyCode: Int, isDown: Boolean)
    private external fun nativeSendMouseButton(button: Int, isDown: Boolean)
    private external fun nativeSendCursorPos(x: Float, y: Float)
    private external fun nativeSendChar(codePoint: Int)
}
