package com.neoxr.notify.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.rememberCoroutineScope
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.NotificationHelper
import com.neoxr.notify.notify.imageSource
import com.neoxr.notify.notify.displayPayload
import com.neoxr.notify.push.Receipt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.data.markAllRead
import com.neoxr.notify.data.conceal
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.AlertDialog
import com.neoxr.notify.notify.ScheduledAlert
import java.time.LocalDate
import com.neoxr.notify.util.Template

@Composable
fun HistoryScreen(target: Long?, clearTarget: () -> Unit) {
    val context = LocalContext.current
    val store = remember { HistoryStore.get(context) }
    val items by store.items.collectAsStateWithLifecycle()
    val t = LocalStrings.current

    val settings by SettingsRepository.get(context).settings.collectAsStateWithLifecycle()
    var filters by remember(target) { mutableStateOf(false) }
    var query by remember(target) { mutableStateOf("") }
    var mode by remember(target) { mutableStateOf(0) }
    var selecting by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(setOf<Long>()) }
    var deleting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bin by store.trash.collectAsStateWithLifecycle()
    var from by remember { mutableStateOf<LocalDate?>(null) }
    var until by remember { mutableStateOf<LocalDate?>(null) }
    fun calendar(initial:LocalDate?,set:(LocalDate)->Unit) {
        val d = initial ?: LocalDate.now()
        android.app.DatePickerDialog(context,{ _,y,m,day -> set(LocalDate.of(y,m+1,day)) },d.year,d.monthValue-1,d.dayOfMonth).show()
    }
    val labels = listOf(t.tr("All","Semua"), t.tr("Pinned","Disematkan"),t.tr("Unread","Belum dibaca"),
        t.tr("Delivered","Terkirim"),t.tr("Errors","Gagal"),"FCM",t.tr("Today","Hari ini"),t.tr("Bookmarks","Markah"),t.tr("Trash","Sampah"))
    val rows = remember(items,bin,query,mode,from,until,settings.maskSensitive) {
        val zone = java.time.ZoneId.systemDefault()
        val today = if (mode == 6) java.time.LocalDate.now(zone) else null
        (if (mode==8) bin else items).filter { item ->
            val textMatch = query.isEmpty() || conceal(item.title,settings.maskSensitive).contains(query,true) ||
                conceal(item.message,settings.maskSensitive).contains(query,true) || item.source.contains(query,true)
            val date = if (from!=null || until!=null || today != null || !textMatch)
                java.time.Instant.ofEpochMilli(item.timestamp).atZone(zone).toLocalDate() else null
            val match = textMatch || date?.toString()?.contains(query) == true
            match && (from == null || date!! >= from!!) && (until == null || date!! <= until!!) && when(mode) {
                1 -> item.pinned
                2 -> !item.read
                3 -> item.delivered
                4 -> !item.delivered
                5 -> item.source.startsWith("FCM")
                6 -> date == today
                7 -> item.bookmarked
                else -> true
            }
        }.sortedByDescending { it.pinned }
    }
    var export by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(export) }
                }.isSuccess
            }
            export = ""
            android.widget.Toast.makeText(context, if (ok) t.tr("Saved","Disimpan") else t.backupFailed,android.widget.Toast.LENGTH_SHORT).show()
        } else export = ""
    }
    val trashHint=t.tr("Moved to Trash for up to 7 days (100 latest entries).","Masuk Sampah hingga 7 hari (100 entri terbaru).")
    if (deleting) FeedbackSheet(t.confirmDelete,description=trashHint,dismiss={deleting=false},delete={
        store.discard(chosen)
        chosen=emptySet(); selecting=false; deleting=false
    })
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()) {
        Text(t.tabHistory, Modifier.weight(1f).padding(start = 20.dp, top = 16.dp, bottom = 16.dp),
            style = MaterialTheme.typography.headlineMedium)
        TextButton({ filters = !filters }) { Text(t.tr("Filter","Filter")) }
        if (mode != 8) TextButton({ selecting = !selecting; chosen=emptySet() }) { Text(if (selecting) t.cancelColor else t.tr("Select","Pilih")) }
        }
        if (filters) Column(Modifier.padding(horizontal=20.dp)) {
            Toggle(t.tr("Compact mode","Mode ringkas"),settings.compact){v->SettingsRepository.get(context).update {it.copy(compact=v)}}
            Field(t.tr("Title, message, source or YYYY-MM-DD","Judul, pesan, sumber atau YYYY-MM-DD"),query) { query=it }
            Chips(labels,labels[mode]) { mode=labels.indexOf(it); selecting=false; chosen=emptySet() }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({ calendar(from) { from=it; if (until!=null && until!! < it) until=null } }) { Text(from?.toString() ?: t.tr("From","Mulai")) }
                TextButton({ calendar(until) { until=it; if (from!=null && from!! > it) from=null } }) { Text(until?.toString() ?: t.tr("Through","Sampai")) }
                TextButton({ from=null; until=null; query=""; mode=0 }) { Text(t.tr("Reset","Reset")) }
            }
            Row {
                listOf("JSON","CSV").forEach { format ->
                    TextButton({
                        val selected = if (selecting) rows.filter { it.id in chosen } else rows
                        export = if (format=="JSON") JSONArray(selected.map { it.toJson().removePrivate() }).toString(2)
                            else historyCsv(selected)
                        save.launch("Notify-history."+format.lowercase())
                    }) { Text("↓ $format") }
                }
                Text(t.tr("Unencrypted","Tanpa enkripsi"),style=MaterialTheme.typography.labelSmall)
            }
        }
        if (selecting) Row {
            TextButton({ chosen=rows.map { it.id }.toSet() }) { Text(labels.first()) }
            TextButton({ deleting=true },enabled=chosen.isNotEmpty()) { Text(t.delete+" (${chosen.size})") }
        }
        if (store.unavailable) Text(t.tr("History storage unavailable","Penyimpanan riwayat tidak tersedia"))
        if (mode==8) {
            var purge by remember { mutableStateOf<Long?>(null) }
            var empty by remember { mutableStateOf(false) }
            Text(trashHint,Modifier.padding(horizontal=20.dp))
            TextButton({empty=true},enabled=bin.isNotEmpty()) { Text(t.tr("Empty trash","Kosongkan sampah")) }
            if (empty || purge!=null) FeedbackSheet(t.confirmDelete,{empty=false;purge=null},{
                store.erase(purge); empty=false; purge=null
            })
            LazyColumn(contentPadding=PaddingValues(horizontal=20.dp)) {
                items(rows,key={it.id}) { row ->
                    Text(conceal(row.title,settings.maskSensitive),style=MaterialTheme.typography.titleMedium)
                    Text(conceal(row.message,settings.maskSensitive),maxLines=2)
                    Row {
                        TextButton({
                            if (!store.restore(row.id)) android.widget.Toast.makeText(context,
                                t.tr("Increase the history limit or retention first.","Naikkan batas atau masa simpan riwayat dulu."),android.widget.Toast.LENGTH_LONG).show()
                        }) { Text(t.tr("Restore","Pulihkan")) }
                        TextButton({purge=row.id}) { Text(t.delete) }
                    }
                }
            }
        } else HistoryList(rows, settings.maskSensitive, items.any { !it.read }, store, target, clearTarget, settings.compact, if (selecting) chosen else null) { id ->
            chosen = if (id in chosen) chosen-id else chosen+id
        }
    }
}

@Composable
private fun HistoryList(items: List<HistoryItem>, masked:Boolean, hasUnread: Boolean, store: HistoryStore, target: Long?, clearTarget: () -> Unit,
    compact: Boolean, selected: Set<Long>?, choose: (Long) -> Unit) {
    val t = LocalStrings.current
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var pendingDelete by remember { mutableStateOf<(() -> Unit)?>(null) }
    var clearAll by remember { mutableStateOf(false) }
    var includePinned by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val context = LocalContext.current
    fun read(item: HistoryItem, value: Boolean) {
        store.change(item.id) { it.copy(read=value,openedAt=if(value && it.openedAt==0L) System.currentTimeMillis() else it.openedAt) }
        if (value && !item.read && SettingsRepository.get(context).settings.value.receipts)
            Receipt.report(context,item,"opened")
    }
    val index = if (target == null) -1 else items.indexOfFirst { it.id == target }
    LaunchedEffect(target, index >= 0) {
        if (target == null) return@LaunchedEffect
        pendingDelete = null
        expandedId = null
        if (index >= 0) {
            read(items[index],true)
            list.scrollToItem(index)
            kotlinx.coroutines.delay(6500)
        } else {
            // The notification may have been tapped just before the history write completed.
            kotlinx.coroutines.delay(600)
            android.widget.Toast.makeText(context, t.missingAlert, android.widget.Toast.LENGTH_SHORT).show()
        }
        clearTarget()
    }
    pendingDelete?.let { action ->
        FeedbackSheet(if (clearAll) t.confirmClear else t.confirmDelete,
            dismiss = { pendingDelete = null },
            delete = {
                pendingDelete = null
                action()
            }, description=t.tr("Moved to Trash for up to 7 days (100 latest entries).","Masuk Sampah hingga 7 hari (100 entri terbaru)."), options = {
                if (clearAll) SwitchRow(
                    title = t.tr("Include pinned notifications","Sertakan notifikasi yang disematkan"),
                    subtitle = t.tr("Off keeps pinned entries.","Matikan untuk menyimpan entri yang disematkan."),
                    checked = includePinned,
                    onCheckedChange = { includePinned = it }
                )
            })
    }
    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = t.noWebhooksTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = t.noWebhooksSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = t.notificationCount(items.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                // Bulk marking changes local state without reporting unopened messages as opened.
                TextButton(onClick = { store.edit(::markAllRead) }, enabled = hasUnread) {
                    Text(t.tr("Read all","Baca semua"))
                }
                TextButton(onClick = {
                    clearAll = true
                    includePinned = false
                    pendingDelete = { expandedId = null; store.clear(includePinned) }
                }) {
                    Text(t.clearAll, color = MaterialTheme.colorScheme.error)
                }
            }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    HistoryCard(
                        item = item, masked = masked,
                        compact = compact,
                        selected = selected?.contains(item.id),
                        pin = { store.change(item.id) { it.copy(pinned=!it.pinned) } },
                        toggleRead = { read(item,!item.read) },
                        highlighted = item.id == target,
                        expanded = expandedId == item.id,
                        onToggle = {
                            if (selected != null) choose(item.id) else {
                                if (expandedId != item.id) read(item,true)
                                expandedId = if (expandedId == item.id) null else item.id
                            }
                        },
                        onDelete = {
                            clearAll = false
                            pendingDelete = {
                                if (expandedId == item.id) expandedId = null
                                store.remove(item.id)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    item: HistoryItem, masked:Boolean,
    compact: Boolean,
    selected: Boolean?,
    pin: () -> Unit,
    toggleRead: () -> Unit,
    highlighted: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val image = remember(item.payload) { imageSource(item.payload) }
    var actions by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (highlighted) lerp(colors.surface, colors.tertiary, .18f) else colors.surface,
        label = "history highlight")
    Card(
        border = if (highlighted) BorderStroke(2.dp, colors.tertiary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(item.id) {
                var drag = 0f
                detectHorizontalDragGestures(onDragStart = { drag=0f },onDragEnd = {
                    if (kotlin.math.abs(drag) > 48.dp.toPx()) actions = !actions
                }) { change, amount -> drag+=amount; change.consume() }
            }.clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null, onClick = onToggle),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = background),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.animateContentSize(androidx.compose.animation.core.tween(235)).padding(if (compact && !expanded) 10.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if(compact && !expanded) 3.dp else 6.dp)
        ) {
            if (highlighted) {
                Surface(color = colors.tertiary, contentColor = colors.onTertiary, shape = MaterialTheme.shapes.small) {
                    Text(t.selectedAlert, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected != null) Checkbox(selected,null)
                if(compact && !expanded && image!=null) Glyph(com.neoxr.notify.R.drawable.line_picture,16,colors.onSurfaceVariant)
                Text(
                    text = (if (item.pinned) "★ " else "") + (if (!item.read) "● " else "") + (if (item.bookmarked) "🔖 " else "") + conceal(item.title,masked),
                    style = if(compact && !expanded)MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatTimestamp(item.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = conceal(item.message,masked),
                style = if(compact && !expanded)MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
            if(!compact || expanded || item.error.isNotEmpty() || !item.delivered) Row(verticalAlignment = Alignment.CenterVertically) {
                if (image != null) {
                    Glyph(com.neoxr.notify.R.drawable.line_picture, 16, colors.onSurfaceVariant)
                    Text(t.tr("Image","Gambar"),Modifier.padding(start=4.dp,end=10.dp),
                        style=MaterialTheme.typography.labelMedium,color=colors.onSurface)
                }
                Text(
                    text = buildString {
                        append(t.fromLabel(item.source))
                        if (item.latency >= 0) append(" · ${item.latency} ms")
                        if (item.error.isNotEmpty()) append(" · " + item.error)
                        if (!item.delivered) append(t.notNotifiedSuffix)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
            if (expanded && !masked && image != null) HistoryPicture(item,image)
            if (expanded || actions) Row(Modifier.horizontalScroll(rememberScrollState())) {
                var snooze by remember { mutableStateOf(false) }
                if (snooze) GlassAlertDialog(onDismissRequest={snooze=false},
                    title={ Text(t.tr("Remind me in","Ingatkan lagi dalam")) },
                    text={ Column { for (n in listOf(5,10,30,60)) TextButton({
                        snooze=false
                        val result = runCatching {
                            val store=HistoryStore.get(context)
                            ScheduledAlert.enqueue(context,System.currentTimeMillis()+60000L*n,store.fullPayload(item),
                                item.source,item.device,"",true)
                        }
                        android.widget.Toast.makeText(context,if (result.isSuccess) "$n min" else t.tr("Cannot schedule reminder","Gagal menjadwalkan"),android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("$n min") } } },
                    confirmButton={ TextButton({snooze=false}) { Text(t.cancelColor) } })
                TextButton(pin) { Text(if (item.pinned) t.tr("Unpin","Lepas pin") else "Pin") }
                TextButton({HistoryStore.get(context).change(item.id) { it.copy(bookmarked=!it.bookmarked) }}) {
                    Text(if (item.bookmarked) t.tr("Unbookmark","Hapus markah") else t.tr("Bookmark","Tandai"))
                }
                TextButton({snooze=true}) { Text(t.tr("Snooze","Tunda")) }
                TextButton(toggleRead) { Text(if (item.read) t.tr("Unread","Belum dibaca") else t.tr("Read","Dibaca")) }
                if (!masked) TextButton({
                    scope.launch {
                        val raw = withContext(Dispatchers.IO) { HistoryStore.get(context).fullPayload(item) }
                        if (raw.length > 400000 || runCatching { copyText(context,t.webhookPayloadLabel,raw) }.isFailure)
                            android.widget.Toast.makeText(context,t.tr("Payload too large for the clipboard",
                                "Payload terlalu besar untuk disalin"),android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text(t.copy) }
                TextButton({
                    scope.launch(Dispatchers.IO) {
                        val s = SettingsRepository.get(context).settings.value
                        runCatching { NotificationHelper.show(context,s.copy(dedup=false,scheduling=false),HistoryStore.get(context).fullPayload(item),"Replay") }
                    }
                }) { Text(t.tr("Replay","Putar ulang")) }
                TextButton(onDelete) { Text(t.delete) }
            }
            if (expanded && !masked) {
                Text(t.tr("Delivery timeline","Linimasa pengiriman"), style=MaterialTheme.typography.titleSmall)
                if (item.latency >= 0) Text(t.tr("Sent","Dikirim")+" · "+formatTimestamp(item.timestamp-item.latency))
                Text(t.tr("Received","Diterima")+" · "+formatTimestamp(item.timestamp))
                if (item.openedAt>0) Text(t.tr("Read","Dibaca")+" · "+formatTimestamp(item.openedAt))
                Text(t.tr("Request inspector","Inspektur permintaan"),style=MaterialTheme.typography.titleSmall)
                if (item.headers.isNotBlank()) Text(Template.pretty(item.headers),fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = remember(item.payload) { Template.pretty(displayPayload(item.payload)) },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}

private fun org.json.JSONObject.removePrivate() = apply { remove("device"); remove("event") }

internal fun historyCsv(rows: List<HistoryItem>): String {
    fun escape(value: String): String {
        val prefix = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'" else ""
        return "\"" + prefix + value.replace("\"", "\"\"") + "\""
    }
    return "timestamp,title,message,source,delivered,payload\r\n" + rows.joinToString("\r\n") {
        listOf(it.timestamp.toString(),it.title,it.message,it.source,it.delivered.toString(),it.payload)
            .joinToString(",") { field -> escape(field) }
    }
}
