package com.neoxr.notify.util

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object Template {
    // Closing braces must be escaped: Android's ICU regex engine rejects a bare `}`.
    private val PLACEHOLDER = Regex("\\{\\{\\s*([^{}]+?)\\s*\\}\\}")

    private class Context(
        val json: JSONObject?,
        val raw: String,
        val source: String,
        val title: String,
        val message: String
    )

    fun pretty(payload: String): String {
        val trimmed = payload.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> trimmed
            }
        }.getOrDefault(payload)
    }

    fun renderTitle(template: String, payload: String, source: String): String = runCatching {
        val ctx = buildContext(payload, source)
        val effective = template.ifBlank { "{{title}}" }
        render(effective, ctx).trim().ifBlank { ctx.title }.take(200)
    }.getOrElse {
        payload.lineSequence().firstOrNull()?.take(200)?.ifBlank { null } ?: "Webhook received"
    }

    fun renderBody(template: String, payload: String, source: String): String = runCatching {
        val ctx = buildContext(payload, source)
        val effective = template.ifBlank { "{{message}}" }
        render(effective, ctx).trim().ifBlank { ctx.message }.take(25000)
    }.getOrElse {
        payload.take(25000).ifBlank { "Empty payload" }
    }

    private fun buildContext(payload: String, source: String): Context {
        val trimmed = payload.trim()
        val json = runCatching { JSONObject(trimmed) }.getOrNull()
        val title = firstString(json, "title", "subject", "name", "event", "type") ?: "Webhook received"
        val message = firstString(json, "message", "body", "text", "content", "description")
            ?: if (json != null) compact(trimmed) else trimmed.ifBlank { "Empty payload" }
        return Context(json, trimmed, source, title, message)
    }

    private fun render(template: String, ctx: Context): String =
        PLACEHOLDER.replace(template) { match ->
            val key = match.groupValues[1].trim()
            when {
                key.equals("title", ignoreCase = true) -> ctx.title
                key.equals("message", ignoreCase = true) -> ctx.message
                key.equals("body", ignoreCase = true) -> ctx.message
                key.equals("raw", ignoreCase = true) -> ctx.raw
                key.equals("json", ignoreCase = true) -> pretty(ctx.raw)
                key.equals("source", ignoreCase = true) || key.equals("ip", ignoreCase = true) -> ctx.source
                key.equals("time", ignoreCase = true) -> LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                else -> lookup(ctx.json, key) ?: ""
            }
        }

    private fun firstString(json: JSONObject?, vararg keys: String): String? {
        if (json == null) return null
        for (key in keys) {
            if (!json.has(key) || json.isNull(key)) continue
            val value = json.opt(key) ?: continue
            if (value is JSONObject || value is JSONArray) continue
            val text = value.toString().trim()
            if (text.isNotEmpty()) return text
        }
        return null
    }

    private fun lookup(json: JSONObject?, path: String): String? {
        if (json == null) return null
        val parts = path.split('.')
        var current: Any? = json
        for (part in parts) {
            current = when (current) {
                is JSONObject -> if (current.has(part)) current.opt(part) else return null
                is JSONArray -> part.toIntOrNull()?.let { idx ->
                    if (idx in 0 until current.length()) current.opt(idx) else return null
                } ?: return null
                else -> return null
            } ?: return null
            if (current == JSONObject.NULL) return null
        }
        return when (current) {
            is JSONObject, is JSONArray -> current.toString()
            is String -> current
            is Double -> if (current == current.toLong().toDouble()) current.toLong().toString() else current.toString()
            else -> current?.toString()
        }
    }

    private fun compact(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim().take(500)
}
