package com.xrezt.javalauncher.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Standard GLFW key and mouse constants expected by LWJGL3 / Minecraft.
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
 * Input bridge between Onyx HUD touch buttons and the native GLFW/LWJGL3 queue.
 */
object GlfwBridge {
    private val _activeInputs = MutableStateFlow<Set<String>>(emptySet())
    val activeInputs: StateFlow<Set<String>> = _activeInputs.asStateFlow()

    private val _lastEvent = MutableStateFlow("Ready")
    val lastEvent: StateFlow<String> = _lastEvent.asStateFlow()

    fun sendKey(label: String, glfwKeyCode: Int, isDown: Boolean) {
        _activeInputs.update { current ->
            if (isDown) current + label else current - label
        }
        _lastEvent.value = "${if (isDown) "DOWN" else "UP"}: $label (GLFW $glfwKeyCode)"
        OnyxNativeBridge.sendKey(glfwKeyCode, isDown)
    }

    fun sendMouseButton(label: String, button: Int, isDown: Boolean) {
        _activeInputs.update { current ->
            if (isDown) current + label else current - label
        }
        _lastEvent.value = "${if (isDown) "PRESS" else "RELEASE"}: $label (Mouse $button)"
        OnyxNativeBridge.sendMouseButton(button, isDown)
    }

    fun sendCursorPos(x: Float, y: Float) {
        OnyxNativeBridge.sendCursorPos(x, y)
    }

    fun sendCursorDelta(dx: Float, dy: Float) {
        OnyxNativeBridge.sendCursorDelta(dx, dy)
    }

    fun sendScroll(xOffset: Double, yOffset: Double) {
        OnyxNativeBridge.sendScroll(xOffset, yOffset)
    }

    fun sendText(text: String) {
        _lastEvent.value = "IME: $text"
        text.forEach { ch -> OnyxNativeBridge.sendChar(ch.code) }
    }

    fun getFps(): Int = OnyxNativeBridge.getFps()

    fun isGrabbing(): Boolean = OnyxNativeBridge.isGrabbing()
}
