package com.neoxr.notify.data

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal data class Count(val date: LocalDate, val source:String, val ok:Int, val failed:Int, val duplicates:Int)
internal object Metrics {
    val rows = MutableStateFlow<List<Count>>(emptyList())
    private fun file(c:Context) = File(c.noBackupFilesDir,"metrics.v1")
    @Synchronized fun load(c:Context) {
        if (!file(c).exists()) return
        runCatching {
            val arr = JSONArray(LocalVault.read(file(c)))
            rows.value = List(arr.length()) { i ->
                val a = arr.getJSONArray(i)
                Count(LocalDate.parse(a.getString(0)),a.getString(1),a.getInt(2),a.getInt(3),a.getInt(4))
            }
        }
    }
    @Synchronized fun record(c:Context,item:HistoryItem) {
        val source = if (item.source.startsWith("FCM")) item.source.take(70) else "LAN / Local"
        val day = Instant.ofEpochMilli(item.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        val prev = rows.value.find { it.date == day && it.source == source } ?: Count(day,source,0,0,0)
        val next = when {
            item.error == "duplicate" -> prev.copy(duplicates=prev.duplicates+1)
            item.delivered -> prev.copy(ok=prev.ok+1)
            else -> prev.copy(failed=prev.failed+1)
        }
        val oldest = LocalDate.now().minusDays(365)
        rows.value = listOf(next) + rows.value.filter { it != prev && it.date >= oldest }
        runCatching {
            val json = JSONArray()
            for (r in rows.value) json.put(JSONArray().put(r.date.toString()).put(r.source).put(r.ok).put(r.failed).put(r.duplicates))
            LocalVault.write(file(c),json.toString())
        }
    }
    @Synchronized fun clear(c:Context) { file(c).delete(); rows.value = emptyList() }
}
