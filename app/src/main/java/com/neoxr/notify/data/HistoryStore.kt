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
    val bookmarked: Boolean = false,
    val openedAt: Long = 0,
    val headers:String = "",
    val latency: Long = -1,
    val deletedAt: Long = 0,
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
        put("bookmarked", bookmarked)
        put("openedAt",openedAt)
        put("headers",headers)
        put("latency", latency)
        put("deletedAt", deletedAt)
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
            bookmarked = o.optBoolean("bookmarked"),
            openedAt = o.optLong("openedAt"),
            headers = o.optString("headers"),
            deletedAt = o.optLong("deletedAt"),
            latency = o.optLong("latency",-1),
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
    val fresh = if (rows.none { it.timestamp <= cutoff && !(settings.keepPins && it.pinned) }) rows else rows.filter { it.timestamp > cutoff || settings.keepPins && it.pinned }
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
    private val file = File(context.noBackupFilesDir,"history.v1")
    private val _trash = MutableStateFlow<List<HistoryItem>>(emptyList())
    val trash = _trash.asStateFlow()
    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())
    val items = _items.asStateFlow()
    var unavailable = false
        private set

    init {
        try {
            val encrypted = file.exists()
            val raw = if (encrypted) LocalVault.read(file) else prefs.getString(KEY,null) ?: "[]"
            val arr = JSONArray(raw)
            val rows = List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                HistoryItem.fromJson(o).copy(deletedAt = if (encrypted) o.optLong("deletedAt") else 0)
            }
            _items.value = rows.filter { it.deletedAt == 0L }
            _trash.value = rows.filter { it.deletedAt > 0 }
            if (!encrypted && rows.isNotEmpty()) {
                for (item in rows.filter { it.hasAttachment }) {
                    val legacy = File(context.noBackupFilesDir,"picture-${item.id}.json")
                    if (legacy.exists()) LocalVault.write(attachment(item),legacy.readText())
                }
                persist(rows)
                check(LocalVault.read(file).isNotEmpty())
            }
            if (prefs.contains(KEY)) prefs.edit().remove(KEY).commit()
            rows.filter { it.hasAttachment }.forEach { File(context.noBackupFilesDir,"picture-${it.id}.json").delete() }
        } catch (_: Exception) { unavailable = true }
    }

    private fun persist(rows: List<HistoryItem>) {
        LocalVault.write(file,rows.joinToString(",", "[", "]") { it.toJson().toString() })
    }

    @Synchronized
    private fun update(nextRows: List<HistoryItem>, bin: List<HistoryItem>) {
        if (unavailable) return
        val now = System.currentTimeMillis()
        val previous = _items.value
        val oldTrash = _trash.value
        val next = retain(nextRows, SettingsRepository.get(context).settings.value, now)
        val keep = bin.filter { now-it.deletedAt < 7*86400000L && next.none { row -> row.id == it.id } }.take(100)
        if (next == previous && keep == oldTrash) return
        val all = next + keep
        persist(all)
        _items.value = next
        _trash.value = keep
        val ids = all.mapTo(HashSet()) { it.id }
        (previous + oldTrash).filter { it.hasAttachment && it.id !in ids }.forEach { attachment(it).delete() }
        if (previous.isEmpty() != next.isEmpty() || oldTrash.isEmpty() != keep.isEmpty()) scheduleCleanup()
        if (previous.size != next.size || previous.firstOrNull()?.title != next.firstOrNull()?.title)
            com.neoxr.notify.notify.NotifyWidget.refresh(context)
    }

    @Synchronized fun edit(change: (List<HistoryItem>) -> List<HistoryItem>) = update(change(_items.value),_trash.value)
    @Synchronized fun discard(ids: Set<Long>) {
        val (removed,left) = _items.value.partition { it.id in ids }
        update(left,removed.map { it.copy(deletedAt=System.currentTimeMillis()) } + _trash.value)
    }
    @Synchronized fun restore(id:Long): Boolean {
        val row = _trash.value.find { it.id == id } ?: return false
        val candidate = row.copy(deletedAt=0)
        val retained = retain(listOf(candidate)+_items.value,SettingsRepository.get(context).settings.value,System.currentTimeMillis())
        if (candidate !in retained || retained.size <= _items.value.size) return false
        update(retained,_trash.value.filterNot { it.id == id })
        return true
    }
    @Synchronized fun erase(id:Long? = null) = update(_items.value,_trash.value.filter { id != null && it.id != id })

    @Synchronized fun configure() {
        prune()
        scheduleCleanup()
    }

    private fun scheduleCleanup() {
        val manager = androidx.work.WorkManager.getInstance(context)
        if (_trash.value.isEmpty() && (_items.value.isEmpty() || SettingsRepository.get(context).settings.value.retention == 0)) {
            manager.cancelUniqueWork("notify-prune")
        } else {
            val request = androidx.work.PeriodicWorkRequestBuilder<PruneHistory>(6, java.util.concurrent.TimeUnit.HOURS).build()
            manager.enqueueUniquePeriodicWork("notify-prune", androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    fun prune() = edit { it }
    private fun attachment(item: HistoryItem) = File(context.noBackupFilesDir, "picture-${item.id}.vault")

    fun fullPayload(item: HistoryItem): String {
        if (!item.hasAttachment) return item.payload
        return runCatching {
            val raw = LocalVault.read(attachment(item))
            require(historyPayload(raw, JSONObject(raw)) == item.payload)
            raw
        }.getOrDefault(item.payload)
    }

    @Synchronized
    fun add(item: HistoryItem, original: String? = null) {
        Metrics.record(context,item)
        if (original != null) runCatching { LocalVault.write(attachment(item),original) }
        edit { listOf(item) + it }
        if (original != null && _items.value.none { it.id == item.id }) attachment(item).delete()
    }
    fun remove(id: Long) = discard(setOf(id))
    fun change(id: Long, fn: (HistoryItem) -> HistoryItem) = edit { rows -> rows.map { if (it.id == id) fn(it) else it } }
    @Synchronized fun clear(includePinned: Boolean) = discard(_items.value.filter { includePinned || !it.pinned }.map { it.id }.toSet())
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
