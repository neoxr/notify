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
                        Box(Modifier.fillMaxWidth(sums[i].toFloat()/peak).fillMaxHeight().background(MaterialTheme.colorScheme.onSurface.copy(.72f),MaterialTheme.shapes.small))
                    }
                    Text(compactCount(sums[i]),style=MaterialTheme.typography.labelLarge)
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
                    Text(compactCount(list.sumOf { it.ok+it.failed+it.duplicates }), style=MaterialTheme.typography.titleMedium)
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
                    Text(compactCount(n),style=if(compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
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
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(t.tr("Last 15 minutes","15 menit terakhir"),Modifier.weight(1f),
            style=MaterialTheme.typography.labelMedium,color=Color(0xFFBDBDBD))
        val total=counts.sum()
        Text(t.tr(if(total==1) "1 notification" else "${compactCount(total)} notifications",
            "${compactCount(total)} notifikasi"),style=MaterialTheme.typography.labelLarge,color=Color.White)
    }
    val peak=counts.maxOrNull()?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth().height(38.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.Bottom) {
            counts.forEach { n ->
                val fraction=n.toFloat()/peak
                Spacer(Modifier.weight(1f).height((3+35*fraction).dp).background(
                    Color.White.copy(if(n==0) .15f else .48f+.46f*fraction), MaterialTheme.shapes.small))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween) {
            for(label in listOf(t.tr("15 min ago","15 menit lalu"),t.tr("Now","Sekarang"))) {
                Text(label,style=MaterialTheme.typography.labelSmall,color=Color(0xFFAAAAAA))
            }
        }
    }
}

internal fun compactCount(n:Int):String {
    if(n<1000) return n.toString()
    var unit=1000L
    for(suffix in listOf("K","M","B")) {
        val tenths=(n*10L+unit/2)/unit
        if(tenths<10000) {
            val decimal=if(tenths%10==0L) "" else ",${tenths%10}"
            return "${tenths/10}$decimal$suffix"
        }
        unit*=1000
    }
    return n.toString()
}
