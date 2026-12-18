package com.neoxr.notify.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class HistoryItem(
    val id: Long,
    val timestamp: Long,
    val title: String,
    val message: String,
    val payload: String,
    val source: String,
    val delivered: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("timestamp", timestamp)
        put("title", title)
        put("message", message)
        put("payload", payload)
        put("source", source)
        put("delivered", delivered)
    }

    companion object {
        fun fromJson(o: JSONObject): HistoryItem = HistoryItem(
            id = o.optLong("id"),
            timestamp = o.optLong("timestamp"),
            title = o.optString("title"),
            message = o.optString("message"),
            payload = o.optString("payload"),
            source = o.optString("source"),
            delivered = o.optBoolean("delivered", true)
        )
    }
}

class HistoryStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("notify_history", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<HistoryItem>> = _items.asStateFlow()

    private fun load(): List<HistoryItem> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(HistoryItem.fromJson(it)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(items: List<HistoryItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    fun add(item: HistoryItem) {
        val next = (listOf(item) + _items.value).take(MAX_ITEMS)
        persist(next)
        _items.value = next
    }

    @Synchronized
    fun remove(id: Long) {
        val next = _items.value.filterNot { it.id == id }
        persist(next)
        _items.value = next
    }

    @Synchronized
    fun clear() {
        persist(emptyList())
        _items.value = emptyList()
    }

    companion object {
        private const val KEY = "items_v1"
        private const val MAX_ITEMS = 200

        @Volatile
        private var instance: HistoryStore? = null

        fun get(context: Context): HistoryStore =
            instance ?: synchronized(this) {
                instance ?: HistoryStore(context.applicationContext).also { instance = it }
            }
    }
}
