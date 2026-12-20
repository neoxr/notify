package com.neoxr.notify.notify

import com.neoxr.notify.data.AppSettings
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

internal fun quietAt(start: Int, end: Int, hour: Int) =
    if (start < end) hour in start until end else hour >= start || hour < end

internal fun vibration(input: String): LongArray? {
    val entries = input.trim().removeSurrounding("[", "]").split(',')
    if (entries.size !in 2..12) return null
    val result = entries.map { it.trim().toLongOrNull()?.takeIf { n -> n in 0..3000 } ?: return null }
    return result.takeIf { it.sum() in 1..10000 }?.toLongArray()
}

internal fun alertOptions(s: AppSettings, data: JSONObject, source: String, hour: Int): AppSettings {
    val rule = runCatching {
        val rules = JSONArray(s.rules)
        (0 until rules.length()).map { rules.getJSONObject(it) }.firstOrNull {
            source.contains(it.optString("source"), true) &&
                (it.optString("category").isBlank() || it.optString("category").equals(data.optString("category"),true)) &&
                (it.optString("contains").isBlank() || data.toString().contains(it.optString("contains"), true))
        }
    }.getOrNull()
    fun field(key: String) = rule?.optString(key)?.takeIf { it.isNotBlank() } ?: data.optString(key)
    val quiet = s.alertProfile == "Silent" || s.quiet && quietAt(s.quietStart, s.quietEnd, hour)
    val sound = field("sound")
    val pattern = vibration(field("vibrate"))?.joinToString(",") ?: s.pattern
    return s.copy(
        channelName = rule?.optString("category").orEmpty().take(40),
        titleTemplate = rule?.optString("titleTemplate")?.takeIf { it.isNotBlank() } ?: s.titleTemplate,
        bodyTemplate = rule?.optString("bodyTemplate")?.takeIf { it.isNotBlank() } ?: s.bodyTemplate,
        icon = field("icon").takeIf { it in NotificationHelper.iconKeys } ?: s.icon,
        ledColor = field("color").takeIf { it.matches(Regex("#[a-fA-F0-9]{6}")) } ?: s.ledColor,
        importance = if (quiet) 2 else when (field("priority")) {
            "low" -> 2; "normal" -> 3; "high" -> 4; "max" -> 5; else -> when (s.alertProfile) {
                "Work" -> 3; "Personal" -> 4; "Server" -> 5; else -> s.importance
            }
        },
        pattern = pattern,
        sound = !quiet && s.sound && sound !in listOf("silent","false","off"),
        soundUri = if (sound == "default") "" else rule?.optString("soundUri")?.takeIf { it.startsWith("content://") } ?: s.soundUri,
        vibrate = s.vibrate && !quiet && (s.alertProfile != "Work" || field("vibrate").isNotBlank()) && field("vibrate") != "false"
    )
}

internal fun dueTime(data: JSONObject): Long? {
    val raw = data.optString("schedule")
    return raw.toLongOrNull()?.let { if (it in 1..9999999999L) it * 1000 else it }
        ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
}

internal fun spoken(s: AppSettings, data: JSONObject, title: String, body: String): String {
    if (!s.tts || data.opt("tts") == false) return ""
    val custom = data.opt("tts") as? String
    return (custom ?: listOfNotNull(title.takeIf { s.speakTitle }, body.takeIf { s.speakBody })
        .joinToString(". ")).take(1000)
}

internal fun AppSettings.resetSpeech(): AppSettings {
    val defaults = AppSettings()
    return copy(tts = defaults.tts, speechLang = defaults.speechLang, voice = defaults.voice,
        speed = defaults.speed, pitch = defaults.pitch, volume = defaults.volume,
        speakTitle = defaults.speakTitle, speakBody = defaults.speakBody, headset = defaults.headset)
}
