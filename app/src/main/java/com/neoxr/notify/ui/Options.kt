package com.neoxr.notify.ui

import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.neoxr.notify.data.*
import com.neoxr.notify.notify.*
import com.neoxr.notify.push.objects
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun Field(label: String,value: String,change: (String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label = { Text(label) },singleLine = true,
        shape = MaterialTheme.shapes.small,colors = notifyFieldColors())
}

@Composable
internal fun Toggle(label: String,value: Boolean,change: (Boolean)->Unit) = SwitchRow(label,value,onCheckedChange = change)

@Composable
internal fun Chips(options: List<String>, selected: String, change: (String)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { value ->
            FilterChip(selected == value,{ change(value) },{ Text(value) })
        }
    }
}

@Composable
private fun Percent(label: String, value: Int, range: ClosedFloatingPointRange<Float>, change: (Int)->Unit) {
    Text("$label · $value%")
    Slider(value.toFloat(),{ change(it.toInt()) },valueRange = range)
}

@Composable
internal fun Personalize(s: AppSettings,r: SettingsRepository) {
    val t = LocalStrings.current
    val c = LocalContext.current
    Percent(t.tr("Text size","Ukuran teks"),s.scale,80f..140f) { v -> r.update { it.copy(scale=v) } }
    Text(t.tr("Card corners","Sudut kartu"))
    val labels = listOf(t.tr("Square","Kotak"),t.tr("Soft","Lembut"),t.tr("Round","Bulat"))
    val keys = listOf("square","soft","round")
    Chips(labels,labels[keys.indexOf(s.shape).coerceAtLeast(0)]) { value -> r.update { it.copy(shape=keys[labels.indexOf(value)]) } }
    Toggle(t.tr("Widget shows latest title","Judul terbaru di widget"),s.widgetPreview) { v ->
        r.update { it.copy(widgetPreview=v) }
        NotifyWidget.refresh(c)
    }
}

@Composable
internal fun StorageControls(s: AppSettings, r: SettingsRepository) {
    val t = LocalStrings.current
    val c = LocalContext.current
    var pending by remember { mutableStateOf<AppSettings?>(null) }
    Panel(t.tr("History & storage","Riwayat dan penyimpanan")) {
        Toggle(t.tr("Compact mode","Mode ringkas"),s.compact) { v -> r.update { it.copy(compact=v) } }
        Toggle(t.tr("Exclude pins from auto-clear","Kecualikan pin dari hapus otomatis"),s.keepPins) { v ->
            r.update { it.copy(keepPins=v) }
        }
        Text(t.tr("Auto clear","Hapus otomatis"))
        val days = retentionDays.map { if (it == 0) t.tr("Never","Tidak pernah")
            else "$it " + t.tr(if (it == 1) "day" else "days","hari") }
        Chips(days,days[retentionDays.indexOf(s.retention)]) { v -> pending = s.copy(retention=retentionDays[days.indexOf(v)]) }
        Text(t.tr("Entry limit","Batas entri"))
        Chips(capacities.map { it.toString() },s.capacity.toString()) { v -> pending = s.copy(capacity=v.toInt()) }
        Text(t.tr("Never disables age cleanup. The limit still applies. Pins have priority within the limit.",
            "Pilihan ‘Tidak pernah’ menonaktifkan penghapusan berdasarkan umur. Batas jumlah tetap berlaku. Pin diprioritaskan dalam batas jumlah."),style = MaterialTheme.typography.bodySmall)
    }
    pending?.let { next ->
        val store = HistoryStore.get(c)
        val rows = store.items.value
        val count = rows.size - retain(rows,next,System.currentTimeMillis()).size
        FrostedAlertDialog(onDismissRequest = { pending=null },title = { Text(t.tr("Apply changes?","Terapkan perubahan?")) },
            text = { Text(t.tr("$count entries will be permanently removed.","$count entri akan dihapus permanen.")) },
            confirmButton = { TextButton({
                r.update { it.copy(retention=next.retention,capacity=next.capacity) }
                store.configure()
                pending=null
            }) { Text(t.applyColor) } },
            dismissButton = { TextButton({ pending=null }) { Text(t.cancelColor) } })
    }
}

@Composable
internal fun SecurityControls(s: AppSettings, r: SettingsRepository) {
    val t = LocalStrings.current
    val c = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel(t.tr("App lock","Kunci aplikasi")) { LockControls(true) }
        Panel(t.tr("Privacy","Privasi")) {
            Toggle(t.tr("Sensitive masking","Samarkan data sensitif"),s.maskSensitive) { v ->
                r.update { it.copy(maskSensitive=v) }
                NotifyWidget.refresh(c)
            }
            Text(t.tr("Masks email, numbers and common codes in new alerts and History. Exports keep original data.",
                "Samarkan email, angka dan kode umum di notifikasi baru dan riwayat. Ekspor tetap memuat data asli."),style=MaterialTheme.typography.bodySmall)
            Toggle(t.tr("Lock when screen turns off","Kunci saat layar mati"),s.lockOnScreenOff) { v -> r.update { it.copy(lockOnScreenOff=v) } }
            Text(t.tr("Local history encrypted with Android Keystore","Riwayat lokal dienkripsi dengan Android Keystore"),style=MaterialTheme.typography.bodySmall)
            Toggle(t.tr("Hide on lock screen","Sembunyikan di layar kunci"),s.privateAlerts) { v ->
                r.update { it.copy(privateAlerts=v) }
                NotifyWidget.refresh(c)
            }
            Toggle(t.tr("Block screenshots","Blokir tangkapan layar"),s.secure) { v -> r.update { it.copy(secure=v) } }
            Text(t.tr("App lock also blocks screenshots. Lock screen privacy applies to new notifications.",
                "Kunci aplikasi juga memblokir tangkapan layar. Privasi layar kunci berlaku untuk notifikasi baru."),style=MaterialTheme.typography.bodySmall)
            Toggle(t.tr("Delivery & open receipts","Laporan diterima dan dibuka"),s.receipts) { v -> r.update { it.copy(receipts=v) } }
            Toggle(t.tr("Allow HTTPS, copy and webhook buttons","Izinkan tombol HTTPS, salin dan webhook"),s.actions) { v -> r.update { it.copy(actions=v) } }
            Field(t.tr("Trusted image hosts, comma separated","Host gambar tepercaya, pisahkan dengan koma"),s.images) { v -> r.update { it.copy(images=v) } }
        }
        SecureDelivery()
        Panel(t.tr("Request limits","Batas permintaan")) {
            Toggle(t.tr("Inspect LAN headers","Periksa header LAN"),s.inspect) { v -> r.update { it.copy(inspect=v) } }
            Text(t.tr("New requests only. Credentials are redacted.","Khusus permintaan baru. Kredensial disamarkan."),style=MaterialTheme.typography.bodySmall)
            Field(t.tr("LAN IP allowlist, comma separated","IP LAN diizinkan, pisahkan dengan koma"),s.allowList) { v -> r.update { it.copy(allowList=v) } }
            Text(t.tr("Messages/minute per connection · 0 = unlimited","Pesan/menit per koneksi · 0 = tanpa batas"))
            Chips(listOf("0","5","10","30","60","120","300"),s.rate.toString()) { v -> r.update { it.copy(rate=v.toInt()) } }
        }
    }
}

@Composable
internal fun AlertControls(s: AppSettings, r: SettingsRepository) {
    val t = LocalStrings.current
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Panel(t.tr("Delivery","Pengiriman")) {
            Text(t.tr("Dismiss notifications after (seconds) · 0 = never","Tutup notifikasi setelah (detik) · 0 = tidak pernah"))
            Chips(listOf("0","10","30","60","300","3600"),s.defaultTimeout.toString()) { v -> r.update { it.copy(defaultTimeout=v.toInt()) } }
            Text(t.tr("Notification profile","Profil notifikasi"))
            Chips(listOf("Default","Work","Personal","Server","Silent"),s.alertProfile) { value ->
                r.update { it.copy(alertProfile=value) }
            }
            Text(t.tr("Work uses normal priority without default vibration. Personal uses high priority. Server uses maximum priority. Silent also mutes speech.",
                "Work memakai prioritas normal tanpa getaran bawaan. Personal tinggi, Server maksimum, Silent juga mematikan suara TTS."),style=MaterialTheme.typography.bodySmall)
            Toggle(t.tr("Rich text","Teks berformat"),s.richText) { v -> r.update { it.copy(richText=v) } }
            Toggle(t.tr("Repeat critical alerts until read","Ulangi notifikasi kritis hingga dibaca"),s.critical) { v -> r.update { it.copy(critical=v) } }
            Text(t.tr("critical: true · approximately every 15 minutes, subject to Android battery restrictions.",
                "critical: true · sekitar tiap 15 menit, mengikuti batas baterai Android."),style=MaterialTheme.typography.bodySmall)
            Toggle(t.tr("Group by source","Kelompokkan per sumber"),s.grouping) { v -> r.update { it.copy(grouping=v) } }
            Toggle(t.tr("Skip duplicates for 60 seconds","Abaikan duplikat selama 60 detik"),s.dedup) { v -> r.update { it.copy(dedup=v) } }
            Toggle(t.tr("Allow scheduled alerts","Izinkan notifikasi terjadwal"),s.scheduling) { v -> r.update { it.copy(scheduling=v) } }
            Field(t.tr("Vibration (ms)","Getaran (ms)"),s.pattern) { v -> r.update { it.copy(pattern=v) } }
            Text("0,200,120,200",color = if (s.pattern.isNotEmpty() && vibration(s.pattern)==null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            Toggle(t.tr("Quiet hours","Jam senyap"),s.quiet) { v -> r.update { it.copy(quiet=v) } }
            if (s.quiet) {
                val hours = (0..23).map { "$it:00" }
                Text(t.tr("Start","Mulai"))
                Chips(hours,"${s.quietStart}:00") { v -> r.update { it.copy(quietStart=hours.indexOf(v)) } }
                Text(t.tr("End","Selesai"))
                Chips(hours,"${s.quietEnd}:00") { v -> r.update { it.copy(quietEnd=hours.indexOf(v)) } }
            }
        }
        Panel(t.tr("Notification rules","Aturan notifikasi")) {
            val rules = objects(s.rules)
            var source by remember { mutableStateOf("") }
            var category by remember { mutableStateOf("") }
            var pattern by remember { mutableStateOf("") }
            var title by remember { mutableStateOf("") }
            var body by remember { mutableStateOf("") }
            var keyword by remember { mutableStateOf("") }
            var color by remember { mutableStateOf(s.ledColor) }
            var icon by remember { mutableStateOf("bell") }
            var priority by remember { mutableStateOf("normal") }
            var silent by remember { mutableStateOf(false) }
            Text(t.tr("First matching rule wins. Leave one filter blank to match any value.",
                "Aturan pertama yang cocok berlaku. Kosongkan satu filter untuk semua nilai."),style=MaterialTheme.typography.bodySmall)
            rules.forEach { rule ->
                Text(listOf("source","category","contains","priority","color").map { rule.optString(it) }
                    .filter { it.isNotBlank() }.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                TextButton({ r.update { it.copy(rules=JSONArray(rules-rule).toString()) } }) { Text(t.delete) }
            }
            Field(t.tr("Source contains","Sumber mengandung"),source) { source=it }
            Field(t.tr("Payload contains","Payload mengandung"),keyword) { keyword=it }
            Field(t.tr("Category channel","Kanal kategori"),category) { category=it.take(40) }
            Field(t.tr("Title template · {{title}}","Templat judul · {{title}}"),title) { title=it.take(200) }
            Field(t.tr("Body template · {{message}}","Templat isi · {{message}}"),body) { body=it.take(500) }
            Field(t.tr("Vibration · 0,200,120,200","Getaran · 0,200,120,200"),pattern) { pattern=it.take(64) }
            if (pattern.isNotBlank() && pattern!="false" && vibration(pattern)==null) Text(t.tr("Invalid pattern","Pola tidak valid"),color=MaterialTheme.colorScheme.error)
            Field("HEX",color) { color=it }
            Chips(NotificationHelper.iconKeys,icon) { icon=it }
            Chips(listOf("low","normal","high","max"),priority) { priority=it }
            Text(t.tr("Uses the current notification sound when saved.","Menggunakan suara notifikasi saat aturan disimpan."),style=MaterialTheme.typography.bodySmall)
            Toggle(t.tr("Silent","Senyap"),silent) { silent=it }
            Button({
                val row = JSONObject().put("source",source).put("contains",keyword).put("color",color).put("icon",icon)
                    .put("category",category.trim()).put("vibrate",pattern).put("titleTemplate",title).put("bodyTemplate",body)
                    .put("soundUri",s.soundUri).put("priority",priority).put("sound",if (silent) "silent" else "custom")
                r.update { it.copy(rules=JSONArray(rules+row).toString()) }
                source=""; keyword=""; category=""; title=""; body=""; pattern=""
            },enabled = rules.size < 32 && (source.isNotBlank() || keyword.isNotBlank() || category.isNotBlank()) && (pattern.isBlank() || pattern=="false" || vibration(pattern)!=null) && color.matches(Regex("#[a-fA-F0-9]{6}"))) {
                Text(t.tr("Add rule","Tambah aturan"))
            }
        }
    }
}

@Composable
internal fun VoiceControls(s: AppSettings,r: SettingsRepository) {
    val c = LocalContext.current
    val t = LocalStrings.current
    var voices by remember { mutableStateOf(emptyList<android.speech.tts.Voice>()) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(c.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) voices = engine?.voices?.sortedBy { it.name }.orEmpty()
        }
        onDispose { engine?.shutdown(); engine=null }
    }
    Panel("Text to Speech") {
        Toggle(t.tr("Read notifications aloud","Bacakan notifikasi"),s.tts) { v -> r.update { it.copy(tts=v) } }
        Text(t.tr("Voices marked ☁ need a network connection. Custom tts text overrides title and message.",
            "Suara bertanda ☁ memerlukan jaringan. Teks tts khusus menggantikan judul dan pesan."),style=MaterialTheme.typography.bodySmall)
        val languages = listOf("") + (listOf("id","en") + voices.map { it.locale.language }).distinct().filter { it.isNotBlank() }
        val labels = languages.map { it.ifBlank { t.themeSystem } }
        Chips(labels,s.speechLang.ifBlank { t.themeSystem }) { v -> r.update { it.copy(speechLang=languages[labels.indexOf(v)],voice="") } }
        val matching = voices.filter { it.locale.language == s.speechLang.ifBlank { java.util.Locale.getDefault().language } }
        val names = listOf("Default") + matching.map { it.name + if (it.isNetworkConnectionRequired) " ☁" else "" }
        Chips(names,names[matching.indexOfFirst { it.name==s.voice }+1]) { v ->
            r.update { it.copy(voice=matching.getOrNull(names.indexOf(v)-1)?.name.orEmpty()) }
        }
        Percent(t.tr("Rate","Kecepatan"),s.speed,50f..200f) { v -> r.update { it.copy(speed=v) } }
        Percent(t.tr("Pitch","Nada"),s.pitch,50f..200f) { v -> r.update { it.copy(pitch=v) } }
        Percent("Volume",s.volume,0f..100f) { v -> r.update { it.copy(volume=v) } }
        Toggle(t.tr("Read title","Baca judul"),s.speakTitle) { v -> r.update { it.copy(speakTitle=v) } }
        Toggle(t.tr("Read message","Baca pesan"),s.speakBody) { v -> r.update { it.copy(speakBody=v) } }
        Toggle(t.tr("Headset only","Hanya headset"),s.headset) { v -> r.update { it.copy(headset=v) } }
        OutlinedButton({
            r.update { it.resetSpeech() }
            Toast.makeText(c,t.tr("Speech settings reset","Pengaturan TTS direset"),Toast.LENGTH_SHORT).show()
        }, Modifier.fillMaxWidth()) { Text(t.tr("Reset TTS settings","Reset pengaturan TTS")) }
        Button({ Speech.play(c,s,t.testNotificationMessage) {
            Toast.makeText(c,t.tr("Check voice data and audio output","Periksa data suara dan keluaran audio"),Toast.LENGTH_LONG).show()
        } }) { Text(t.tr("Test voice","Uji suara")) }
    }
}
