package com.neoxr.notify.data

import android.content.Context
import java.io.File
import com.neoxr.notify.notify.LOCAL_PICTURE
import com.neoxr.notify.notify.historyPayload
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
    val read: Boolean = false,
    val pinned: Boolean = false,
    val error: String = "",
    val device: String = "",
    val event: String = "",
    val delivered: Boolean
) {
    internal val hasAttachment = payload.contains(LOCAL_PICTURE)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("timestamp", timestamp)
        put("title", title)
        put("message", message)
        put("payload", payload)
        put("source", source)
        put("read", read)
        put("pinned", pinned)
        put("error", error)
        put("device", device)
        put("event", event)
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
            read = o.optBoolean("read"),
            pinned = o.optBoolean("pinned"),
            error = o.optString("error"),
            device = o.optString("device"),
            event = o.optString("event"),
            delivered = o.optBoolean("delivered", true)
        )
    }
}

internal fun afterClear(rows: List<HistoryItem>, includePinned: Boolean): List<HistoryItem> =
    if (includePinned) emptyList() else rows.filter { it.pinned }

internal fun markAllRead(rows: List<HistoryItem>) =
    rows.map { if (it.read) it else it.copy(read = true) }

val retentionDays = listOf(0, 1, 3, 7, 14, 30)
val capacities = listOf(50, 100, 200, 500, 1000)
fun retain(rows: List<HistoryItem>, settings: AppSettings, now: Long): List<HistoryItem> {
    val days = settings.retention
    val cutoff = if (days in 1..30) now - days * 86400000L else Long.MIN_VALUE
    val limit = settings.capacity.coerceIn(50, 1000)
    val fresh = if (rows.none { it.timestamp <= cutoff }) rows else rows.filter { it.timestamp > cutoff }
    val kept = if (fresh.size <= limit) fresh else fresh.sortedByDescending { it.pinned }.take(limit)
    for (i in 1 until kept.size) {
        if (kept[i].timestamp > kept[i - 1].timestamp) return kept.sortedByDescending { it.timestamp }
    }
    return kept
}

class PruneHistory(context: Context, params: androidx.work.WorkerParameters) : androidx.work.Worker(context, params) {
    override fun doWork(): Result {
        HistoryStore.get(applicationContext).prune()
        return Result.success()
    }
}

class HistoryStore private constructor(private val context: Context) {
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
        val json = items.joinToString(separator = ",", prefix = "[", postfix = "]") { it.toJson().toString() }
        prefs.edit().putString(KEY, json).apply()
    }

    @Synchronized
    fun edit(change: (List<HistoryItem>) -> List<HistoryItem>) {
        val next = retain(change(_items.value), SettingsRepository.get(context).settings.value, System.currentTimeMillis())
        if (next == _items.value) return
        persist(next)
        val previous = _items.value
        _items.value = next
        if (previous.any { it.hasAttachment }) {
            val ids = next.mapTo(HashSet()) { it.id }
            previous.filter { it.id !in ids && it.hasAttachment }.forEach { attachment(it).delete() }
        }
        if (previous.isEmpty() != next.isEmpty()) scheduleCleanup()
        if (previous.size != next.size || previous.firstOrNull()?.title != next.firstOrNull()?.title)
            com.neoxr.notify.notify.NotifyWidget.refresh(context)
    }

    @Synchronized
    fun configure() {
        prune()
        scheduleCleanup()
    }

    private fun scheduleCleanup() {
        val manager = androidx.work.WorkManager.getInstance(context)
        if (_items.value.isEmpty() || SettingsRepository.get(context).settings.value.retention == 0) {
            manager.cancelUniqueWork("notify-prune")
        } else {
            val request = androidx.work.PeriodicWorkRequestBuilder<PruneHistory>(6, java.util.concurrent.TimeUnit.HOURS).build()
            manager.enqueueUniquePeriodicWork("notify-prune", androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    fun prune() = edit { it }
    private fun attachment(item: HistoryItem) = File(context.noBackupFilesDir, "picture-${item.id}.json")

    fun fullPayload(item: HistoryItem): String {
        if (!item.hasAttachment) return item.payload
        return runCatching {
            val raw = attachment(item).readText()
            require(historyPayload(raw, JSONObject(raw)) == item.payload)
            raw
        }.getOrDefault(item.payload)
    }

    @Synchronized
    fun add(item: HistoryItem, original: String? = null) {
        if (original != null) runCatching { attachment(item).writeText(original) }
        edit { listOf(item) + it }
        if (original != null && _items.value.none { it.id == item.id }) attachment(item).delete()
    }
    fun remove(id: Long) = edit { rows -> rows.filterNot { it.id == id } }
    fun change(id: Long, fn: (HistoryItem) -> HistoryItem) = edit { rows -> rows.map { if (it.id == id) fn(it) else it } }
    fun clear(includePinned: Boolean) = edit { afterClear(it,includePinned) }
    fun fail(source: String, reason: String) {
        add(HistoryItem(kotlin.random.Random.nextLong(), System.currentTimeMillis(), "Webhook", reason, "{}", source,
            error = reason, delivered = false))
    }

    companion object {
        private const val KEY = "items_v1"

        @Volatile
        private var instance: HistoryStore? = null

        fun get(context: Context): HistoryStore =
            instance ?: synchronized(this) {
                instance ?: HistoryStore(context.applicationContext).also { instance = it }
            }
    }
}
