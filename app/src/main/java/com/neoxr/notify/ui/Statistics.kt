package com.neoxr.notify.ui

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
            Text(t.tr("Delivered · Failed · Duplicates","Terkirim · Gagal · Duplikat"))
            Text("${data.sumOf { it.ok }}  ·  ${data.sumOf { it.failed }}  ·  ${data.sumOf { it.duplicates }}",style=MaterialTheme.typography.headlineSmall)
        }
        Panel(t.tr("By source","Per sumber")) {
            data.groupBy { it.source }.forEach { (name,list) ->
                Text(name,style=MaterialTheme.typography.titleMedium)
                Text("${list.sumOf { it.ok }}  ·  ${list.sumOf { it.failed }}  ·  ${list.sumOf { it.duplicates }}")
            }
            Text(t.tr("Local counts since v1.4. No message bodies.","Hitungan lokal mulai v1.4 tanpa isi pesan."),style=MaterialTheme.typography.bodySmall)
            var confirm by remember { mutableStateOf(false) }
            TextButton({confirm=true}) { Text(t.tr("Reset statistics","Reset statistik")) }
            if (confirm) FeedbackSheet(t.tr("Reset statistics?","Reset statistik?"),{confirm=false},{ Metrics.clear(c); confirm=false })
        }
    }
}
