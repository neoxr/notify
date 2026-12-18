package com.neoxr.notify.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class AppSettings(
    val recordingBanner: Boolean = false,
    val workerUrl: String = "",
    val serverEnabled: Boolean = false,
    val port: Int = 8080,
    val path: String = "/webhook",
    val publicUrl: String = "",
    val token: String = "",
    val autoStart: Boolean = false,
    val preset: String = "default",
    val titleTemplate: String = "{{title}}",
    val bodyTemplate: String = "{{message}}",
    val importance: Int = 4,
    val sound: Boolean = true,
    val soundUri: String = "",
    val soundName: String = "",
    val vibrate: Boolean = true,
    val ledColor: String = "#FFFFFF",
    val icon: String = "bell",
    val showRaw: Boolean = false,
    val themeMode: String = "system",
    val accent: String = "lime",
    val language: String = "en"
) {
    val endpoint: String
        get() = if (path.startsWith("/")) path else "/$path"

    fun toJson(): String = JSONObject().apply {
        put("recordingBanner", recordingBanner)
        put("workerUrl", workerUrl)
        put("serverEnabled", serverEnabled)
        put("port", port)
        put("path", path)
        put("publicUrl", publicUrl)
        put("token", token)
        put("autoStart", autoStart)
        put("preset", preset)
        put("titleTemplate", titleTemplate)
        put("bodyTemplate", bodyTemplate)
        put("importance", importance)
        put("sound", sound)
        put("soundUri", soundUri)
        put("soundName", soundName)
        put("vibrate", vibrate)
        put("ledColor", ledColor)
        put("icon", icon)
        put("showRaw", showRaw)
        put("themeMode", themeMode)
        put("accent", accent)
        put("language", language)
        put("designVersion", 2)
    }.toString()

    companion object {
        fun fromJson(raw: String?): AppSettings {
            if (raw.isNullOrBlank()) return AppSettings()
            return runCatching {
                val o = JSONObject(raw)
                val d = AppSettings()
                val designVersion = o.optInt("designVersion", 0)
                val storedAccent = o.optString("accent", d.accent)
                val accent = if (designVersion < 1 && storedAccent == "blue") "mono" else storedAccent
                val storedLed = o.optString("ledColor", d.ledColor)
                val ledColor = if (designVersion < 2 && storedLed.equals("#3B82F6", ignoreCase = true)) "#FFFFFF" else storedLed
                AppSettings(
                    recordingBanner = o.optBoolean("recordingBanner", false),
                    workerUrl = o.optString("workerUrl", ""),
                    serverEnabled = o.optBoolean("serverEnabled", d.serverEnabled) && !o.optBoolean("inboxEnabled", false),
                    port = o.optInt("port", d.port),
                    path = o.optString("path", d.path),
                    publicUrl = o.optString("publicUrl", d.publicUrl),
                    token = o.optString("token", d.token),
                    autoStart = o.optBoolean("autoStart", d.autoStart),
                    preset = o.optString("preset", d.preset),
                    titleTemplate = o.optString("titleTemplate", d.titleTemplate),
                    bodyTemplate = o.optString("bodyTemplate", d.bodyTemplate),
                    importance = o.optInt("importance", d.importance),
                    sound = o.optBoolean("sound", d.sound),
                    soundUri = o.optString("soundUri", ""),
                    soundName = o.optString("soundName", ""),
                    vibrate = o.optBoolean("vibrate", d.vibrate),
                    ledColor = ledColor,
                    icon = o.optString("icon", d.icon),
                    showRaw = o.optBoolean("showRaw", d.showRaw),
                    themeMode = o.optString("themeMode", d.themeMode),
                    accent = accent,
                    language = o.optString("language", d.language)
                )
            }.getOrDefault(AppSettings())
        }
    }
}

class SettingsRepository private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("notify_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val raw = prefs.getString(KEY, null)
        val settings = AppSettings.fromJson(raw)
        // Remove obsolete inbox credentials during the first launch after an upgrade.
        if (raw?.contains("\"inboxToken\"") == true) {
            prefs.edit().putString(KEY, settings.toJson()).apply()
        }
        return settings
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val current = _settings.value
        val next = transform(current)
        if (next == current) return current
        prefs.edit().putString(KEY, next.toJson()).apply()
        _settings.value = next
        return next
    }

    companion object {
        @Volatile
        private var instance: SettingsRepository? = null
        private const val KEY = "settings_v1"

        fun get(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
    }
}
