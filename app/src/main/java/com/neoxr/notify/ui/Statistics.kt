package com.neoxr.notify.ui
import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.data.Metrics
import com.neoxr.notify.data.Count
import androidx.compose.ui.graphics.Color
import java.time.LocalDate

@Composable internal fun Statistics() {
    val t = LocalStrings.current
    val c = LocalContext.current
    val rows by Metrics.rows.collectAsStateWithLifecycle()
    val periods = listOf(t.tr("Daily","Harian"),t.tr("Weekly","Mingguan"),t.tr("Monthly","Bulanan"))
    var period by remember { mutableIntStateOf(0) }
    var source by remember { mutableStateOf("") }
    val all = t.tr("All","Semua")
    val today = LocalDate.now()
    val dates = (6L downTo 0L).map { n -> when(period) {
        1 -> today.minusDays(today.dayOfWeek.value-1L).minusWeeks(n)
        2 -> today.withDayOfMonth(1).minusMonths(n)
        else -> today.minusDays(n)
    } }
    val data = rows.filter { (source.isEmpty() || it.source==source) && it.date >= dates.first() }
    val sums = dates.mapIndexed { i,start -> data.filter { it.date >= start && it.date < (dates.getOrNull(i+1) ?: today.plusDays(1)) }
        .sumOf { it.ok+it.failed+it.duplicates } }
    val peak = sums.maxOrNull()?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Panel(t.tr("Notification activity","Aktivitas notifikasi")) {
            Chips(periods,periods[period]) { period=periods.indexOf(it) }
            Chips(listOf(all)+rows.map { it.source }.distinct(),source.ifEmpty { all }) { source=if (it==all) "" else it }
            Text(t.tr("Period start · total attempts","Awal periode · jumlah percobaan"),style=MaterialTheme.typography.labelMedium)
            dates.forEachIndexed { i,date ->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(date.toString(),style=MaterialTheme.typography.labelMedium)
                    Box(Modifier.weight(1f).height(10.dp).background(MaterialTheme.colorScheme.surfaceVariant,MaterialTheme.shapes.small)) {
                        Box(Modifier.fillMaxWidth(sums[i].toFloat()/peak).fillMaxHeight().background(MaterialTheme.colorScheme.tertiary,MaterialTheme.shapes.small))
                    }
                    Text(sums[i].toString(),style=MaterialTheme.typography.labelLarge)
                }
            }
            SummaryTiles(data)
        }
        Panel(t.tr("By source","Per sumber")) {
            val groups = data.groupBy { it.source }.entries.sortedByDescending { entry ->
                entry.value.sumOf { it.ok + it.failed + it.duplicates }
            }
            if (groups.isEmpty()) Text(t.tr("No activity yet","Belum ada aktivitas"))
            groups.forEachIndexed { index, (name, list) ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style=MaterialTheme.typography.titleSmall)
                    Text(list.sumOf { it.ok+it.failed+it.duplicates }.toString(), style=MaterialTheme.typography.titleMedium)
                }
                SummaryTiles(list, true)
            }
            Text(t.tr("Local counts since v1.4. No message bodies.","Hitungan lokal mulai v1.4 tanpa isi pesan."),style=MaterialTheme.typography.bodySmall)
            var confirm by remember { mutableStateOf(false) }
            Button({confirm=true}) { Text(t.tr("Reset statistics","Reset statistik")) }
            if (confirm) FeedbackSheet(t.tr("Reset statistics?","Reset statistik?"),{confirm=false},{ Metrics.clear(c); source=""; confirm=false })
        }
    }
}

@Composable
private fun SummaryTiles(rows:List<Count>, compact:Boolean=false) {
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    val labels = listOf(t.tr("Delivered","Terkirim"),t.tr("Failed","Gagal"),t.tr("Duplicates","Duplikat"))
    val colors = listOf(Color(0xFF20B486),palette.error,Color(0xFFEBA538))
    val counts = listOf(rows.sumOf { it.ok },rows.sumOf { it.failed },rows.sumOf { it.duplicates })
    Row(Modifier.fillMaxWidth().height(5.dp), horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        if (counts.sum()==0) Spacer(Modifier.fillMaxSize().background(palette.surfaceVariant,MaterialTheme.shapes.small))
        counts.forEachIndexed { i, n ->
            if (n>0) Spacer(Modifier.weight(n.toFloat()).fillMaxHeight().background(colors[i],MaterialTheme.shapes.small))
        }
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        counts.forEachIndexed { i,n ->
            Column(Modifier.weight(1f).fillMaxHeight().background(colors[i].copy(alpha=if(compact) .06f else .11f),
                MaterialTheme.shapes.small).padding(horizontal=6.dp,vertical=if(compact) 7.dp else 12.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Spacer(Modifier.size(7.dp).background(colors[i],androidx.compose.foundation.shape.CircleShape))
                    Text(n.toString(),style=if(compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
                }
                Text(labels[i],style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun LiveActivity(items:List<com.neoxr.notify.data.HistoryItem>) {
    val t=LocalStrings.current
    var minute by remember { mutableLongStateOf(System.currentTimeMillis()/60000) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        val job=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            while(true) {
                minute=System.currentTimeMillis()/60000
                kotlinx.coroutines.delay(60000-System.currentTimeMillis()%60000)
            }
        }
        onPauseOrDispose {job.cancel()}
    }
    val counts=remember(items,minute) {
        IntArray(15).also { values ->
            for (row in items) {
                val index=minute-row.timestamp/60000
                if(index in 0..14L) values[14-index.toInt()]++
            }
        }
    }
    Text(t.tr("Live · last 15 min","Langsung · 15 menit terakhir")+"   "+counts.sum(),
        style=MaterialTheme.typography.labelMedium,color=Color(0xFFBFC0C5))
    val peak=counts.maxOrNull()?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth().height(34.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.Bottom) {
        counts.forEach { n ->
            Spacer(Modifier.weight(1f).height((3+31*n/peak).dp).background(
                if(n==0) Color.White.copy(.14f) else Color(0xFF61D5B1),MaterialTheme.shapes.small))
        }
    }
}
