package com.neoxr.notify.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class AppSettings(
    val workerUrl: String = "",
    val serverEnabled: Boolean = false,
    val port: Int = 8080,
    val path: String = "/webhook",
    val publicUrl: String = "",
    val token: String = "",
    val keepLanAwake: Boolean = false,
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
    val systemFont: Boolean = false,
    val themeMode: String = "system",
    val accent: String = "lime",
    val retention: Int = 3,
    val capacity: Int = 200,
    val compact: Boolean = false,
    val privateAlerts: Boolean = false,
    val secure: Boolean = false,
    val scale: Int = 100,
    val shape: String = "soft",
    val maskSensitive: Boolean = false,
    val lockOnScreenOff: Boolean = false,
    val keepPins: Boolean = false,
    val defaultTimeout: Int = 0,
    val alertProfile: String = "Default",
    val richText: Boolean = false,
    val critical: Boolean = false,
    val inspect: Boolean = false,
    val channelName: String = "",
    val grouping: Boolean = false,
    val dedup: Boolean = true,
    val quiet: Boolean = false,
    val quietStart: Int = 22,
    val quietEnd: Int = 7,
    val pattern: String = "",
    val rules: String = "[]",
    val allowList: String = "",
    val rate: Int = 0,
    val images: String = "",
    val actions: Boolean = false,
    val scheduling: Boolean = false,
    val receipts: Boolean = false,
    val tts: Boolean = false,
    val speechLang: String = "",
    val voice: String = "",
    val speed: Int = 100,
    val pitch: Int = 100,
    val volume: Int = 80,
    val speakTitle: Boolean = true,
    val speakBody: Boolean = true,
    val headset: Boolean = false,
    val profiles: String = "[]",
    val clients: String = "[]",
    val widgetPreview: Boolean = false,
    val language: String = "en"
) {
    val endpoint: String
        get() = if (path.startsWith("/")) path else "/$path"

    fun toJson(): String = JSONObject().apply {
        put("workerUrl", workerUrl)
        put("serverEnabled", serverEnabled)
        put("port", port)
        put("path", path)
        put("publicUrl", publicUrl)
        put("token", token)
        put("keepLanAwake", keepLanAwake)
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
        put("systemFont", systemFont)
        put("themeMode", themeMode)
        put("accent", accent)
        put("language", language)
        put("retention", retention)
        put("capacity", capacity)
        put("compact", compact)
        put("privateAlerts", privateAlerts)
        put("secure", secure)
        put("scale", scale)
        put("shape", shape)
        put("maskSensitive", maskSensitive)
        put("lockOnScreenOff", lockOnScreenOff)
        put("keepPins", keepPins)
        put("defaultTimeout", defaultTimeout)
        put("alertProfile", alertProfile)
        put("richText", richText)
        put("critical", critical)
        put("inspect", inspect)
        put("grouping", grouping)
        put("dedup", dedup)
        put("quiet", quiet)
        put("quietStart", quietStart)
        put("quietEnd", quietEnd)
        put("pattern", pattern)
        put("rules", rules)
        put("allowList", allowList)
        put("rate", rate)
        put("images", images)
        put("actions", actions)
        put("scheduling", scheduling)
        put("receipts", receipts)
        put("tts", tts)
        put("speechLang", speechLang)
        put("voice", voice)
        put("speed", speed)
        put("pitch", pitch)
        put("volume", volume)
        put("speakTitle", speakTitle)
        put("speakBody", speakBody)
        put("headset", headset)
        put("profiles", profiles)
        put("clients", clients)
        put("widgetPreview", widgetPreview)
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
                    workerUrl = o.optString("workerUrl", ""),
                    serverEnabled = o.optBoolean("serverEnabled", d.serverEnabled) && !o.optBoolean("inboxEnabled", false),
                    port = o.optInt("port", d.port),
                    path = o.optString("path", d.path),
                    publicUrl = o.optString("publicUrl", d.publicUrl),
                    token = o.optString("token", d.token),
                    keepLanAwake = o.optBoolean("keepLanAwake", false),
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
                    systemFont = o.optBoolean("systemFont", false),
                    themeMode = o.optString("themeMode", d.themeMode),
                    accent = accent,
                    retention = o.optInt("retention", d.retention),
                    capacity = o.optInt("capacity", d.capacity),
                    compact = o.optBoolean("compact", d.compact),
                    privateAlerts = o.optBoolean("privateAlerts", d.privateAlerts),
                    secure = o.optBoolean("secure", d.secure),
                    scale = o.optInt("scale", d.scale),
                    shape = o.optString("shape", d.shape),
                    maskSensitive = o.optBoolean("maskSensitive", d.maskSensitive),
                    lockOnScreenOff = o.optBoolean("lockOnScreenOff", d.lockOnScreenOff),
                    keepPins = o.optBoolean("keepPins", d.keepPins),
                    defaultTimeout = o.optInt("defaultTimeout", d.defaultTimeout),
                    alertProfile = o.optString("alertProfile", d.alertProfile),
                    richText = o.optBoolean("richText", d.richText),
                    critical = o.optBoolean("critical", d.critical),
                    inspect = o.optBoolean("inspect", d.inspect),
                    grouping = o.optBoolean("grouping", d.grouping),
                    dedup = o.optBoolean("dedup", d.dedup),
                    quiet = o.optBoolean("quiet", d.quiet),
                    quietStart = o.optInt("quietStart", d.quietStart),
                    quietEnd = o.optInt("quietEnd", d.quietEnd),
                    pattern = o.optString("pattern", d.pattern),
                    rules = o.optString("rules", d.rules),
                    allowList = o.optString("allowList", d.allowList),
                    rate = o.optInt("rate", d.rate),
                    images = o.optString("images", d.images),
                    actions = o.optBoolean("actions", d.actions),
                    scheduling = o.optBoolean("scheduling", d.scheduling),
                    receipts = o.optBoolean("receipts", d.receipts),
                    tts = o.optBoolean("tts", d.tts),
                    speechLang = o.optString("speechLang", d.speechLang),
                    voice = o.optString("voice", d.voice),
                    speed = o.optInt("speed", d.speed),
                    pitch = o.optInt("pitch", d.pitch),
                    volume = o.optInt("volume", d.volume),
                    speakTitle = o.optBoolean("speakTitle", d.speakTitle),
                    speakBody = o.optBoolean("speakBody", d.speakBody),
                    headset = o.optBoolean("headset", d.headset),
                    profiles = o.optString("profiles", d.profiles),
                    clients = o.optString("clients", d.clients),
                    widgetPreview = o.optBoolean("widgetPreview", d.widgetPreview),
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

    @Synchronized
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
