package com.xrezt.javalauncher.data

import android.content.Context
import java.util.UUID

data class LauncherSettings(
    val username: String = "Player123",
    val selectedVersion: String = "1.20.4",
    val serverAddress: String = "",
    val ramMb: Int = 2048,
    val renderer: String = "GL4ES",
    val controlScale: Float = 1.0f,
    val controlOpacity: Float = 0.78f,
    val sneakToggleMode: Boolean = true,
    val showHudOnStart: Boolean = true,
    val customJvmArgs: String = "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions"
) {
    fun offlineUuid(): String {
        val name = username.ifBlank { "Player" }
        return UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray(Charsets.UTF_8)).toString()
    }
}

object LauncherPreferences {
    private const val PREF_NAME = "xrezt_java_launcher_prefs"

    fun load(context: Context): LauncherSettings {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return LauncherSettings(
            username = prefs.getString("username", "Player123") ?: "Player123",
            selectedVersion = prefs.getString("selectedVersion", "1.20.4") ?: "1.20.4",
            serverAddress = prefs.getString("serverAddress", "") ?: "",
            ramMb = prefs.getInt("ramMb", 2048),
            renderer = prefs.getString("renderer", "GL4ES") ?: "GL4ES",
            controlScale = prefs.getFloat("controlScale", 1.0f),
            controlOpacity = prefs.getFloat("controlOpacity", 0.78f),
            sneakToggleMode = prefs.getBoolean("sneakToggleMode", true),
            showHudOnStart = prefs.getBoolean("showHudOnStart", true),
            customJvmArgs = prefs.getString(
                "customJvmArgs",
                "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions"
            ) ?: "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions"
        )
    }

    fun save(context: Context, settings: LauncherSettings) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().apply {
            putString("username", settings.username)
            putString("selectedVersion", settings.selectedVersion)
            putString("serverAddress", settings.serverAddress)
            putInt("ramMb", settings.ramMb)
            putString("renderer", settings.renderer)
            putFloat("controlScale", settings.controlScale)
            putFloat("controlOpacity", settings.controlOpacity)
            putBoolean("sneakToggleMode", settings.sneakToggleMode)
            putBoolean("showHudOnStart", settings.showHudOnStart)
            putString("customJvmArgs", settings.customJvmArgs)
            apply()
        }
    }
}
