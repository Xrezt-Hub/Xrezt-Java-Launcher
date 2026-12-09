package com.xrezt.javalauncher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedServer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val address: String
)

data class LauncherSettings(
    val username: String = "Player123",
    val selectedVersion: String = "1.21.4",
    val serverAddress: String = "",
    val ramMb: Int = 2048,
    val renderer: String = "Auto", // Auto, MobileGlues, GL4ES, Zink
    val controlScale: Float = 1.0f,
    val controlOpacity: Float = 0.80f,
    val sneakToggleMode: Boolean = true,
    val showHudOnStart: Boolean = true,
    val customLaunchArgs: String = "-XX:+UseG1GC",
    val savedServers: List<SavedServer> = listOf(
        SavedServer(id = "local-lan", name = "Local Network (LAN)", address = ""),
        SavedServer(id = "demo-smp", name = "Survival SMP", address = "play.example-smp.net:25565")
    )
) {
    fun offlineUuid(): String {
        val name = username.ifBlank { "Player" }
        return UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray(Charsets.UTF_8)).toString()
    }
}

object LauncherPreferences {
    private const val PREF_NAME = "onyx_launcher_prefs"

    fun load(context: Context): LauncherSettings {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val defaultSettings = LauncherSettings()
        val serversRaw = prefs.getString("savedServers", null)
        val parsedServers = if (serversRaw.isNullOrBlank()) {
            defaultSettings.savedServers
        } else {
            runCatching {
                val arr = JSONArray(serversRaw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            SavedServer(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                name = obj.optString("name", "Server"),
                                address = obj.optString("address", "")
                            )
                        )
                    }
                }
            }.getOrDefault(defaultSettings.savedServers)
        }

        val savedRenderer = prefs.getString("renderer", defaultSettings.renderer) ?: defaultSettings.renderer
        val normalizedRenderer = if (savedRenderer == "HolyGL4ES") "MobileGlues" else savedRenderer

        return LauncherSettings(
            username = prefs.getString("username", defaultSettings.username) ?: defaultSettings.username,
            selectedVersion = prefs.getString("selectedVersion", defaultSettings.selectedVersion) ?: defaultSettings.selectedVersion,
            serverAddress = prefs.getString("serverAddress", "") ?: "",
            ramMb = prefs.getInt("ramMb", defaultSettings.ramMb),
            renderer = normalizedRenderer,
            controlScale = prefs.getFloat("controlScale", defaultSettings.controlScale),
            controlOpacity = prefs.getFloat("controlOpacity", defaultSettings.controlOpacity),
            sneakToggleMode = prefs.getBoolean("sneakToggleMode", defaultSettings.sneakToggleMode),
            showHudOnStart = prefs.getBoolean("showHudOnStart", defaultSettings.showHudOnStart),
            customLaunchArgs = prefs.getString("customLaunchArgs", defaultSettings.customLaunchArgs)
                ?: defaultSettings.customLaunchArgs,
            savedServers = parsedServers
        )
    }

    fun save(context: Context, settings: LauncherSettings) {
        val serversJson = JSONArray().apply {
            settings.savedServers.forEach { server ->
                put(
                    JSONObject().apply {
                        put("id", server.id)
                        put("name", server.name)
                        put("address", server.address)
                    }
                )
            }
        }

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
            putString("customLaunchArgs", settings.customLaunchArgs)
            putString("savedServers", serversJson.toString())
            commit()
        }
    }
}
