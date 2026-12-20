package com.neoxr.notify.ui

import android.app.NotificationManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import com.neoxr.notify.notify.alertOptions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.data.*
import com.neoxr.notify.notify.NotificationHelper
import com.neoxr.notify.push.*
import com.neoxr.notify.server.ServerState
import com.neoxr.notify.util.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun sampleRequest(language: String, url: String, json: String): String {
    val endpoint = JSONObject.quote(url)
    val body = JSONObject.quote(json)
    val header = "Authorization: Bearer WEBHOOK_TOKEN"
    fun shell(value: String) = "'" + value.replace("'", "'\\''") + "'"
    return when (language) {
        "JavaScript" -> """await fetch($endpoint, {
  method: "POST",
  headers: {"Authorization":"Bearer WEBHOOK_TOKEN","Content-Type":"application/json"},
  body: $body
})"""
        "Python" -> """import requests
print(requests.post($endpoint, headers={"Authorization":"Bearer WEBHOOK_TOKEN","Content-Type":"application/json"}, data=$body.encode(), timeout=15).text)"""
        "PHP" -> """<?php
${'$'}ch = curl_init(${endpoint.replace("$","\\$")});
curl_setopt_array(${'$'}ch, [
 CURLOPT_POST => true,
 CURLOPT_HTTPHEADER => ["$header", "Content-Type: application/json"],
 CURLOPT_POSTFIELDS => ${body.replace("$","\\$")}
]);
curl_exec(${'$'}ch);"""
        "Go" -> """package main
import ("net/http"; "strings"; "fmt")
func main(){
 req,err := http.NewRequest("POST", $endpoint, strings.NewReader($body))
 if err != nil { panic(err) }
 req.Header.Set("Authorization","Bearer WEBHOOK_TOKEN")
 req.Header.Set("Content-Type","application/json")
 res,err := http.DefaultClient.Do(req)
 if err != nil { panic(err) }
 defer res.Body.Close()
 fmt.Println(res.Status)
}"""
        else -> "curl -X POST ${shell(url)} -H '$header' -H 'Content-Type: application/json' --data-raw ${shell(json)}"
    }
}

@Composable
private fun StatusLine(label: String, value: String, ok: Boolean) {
    val palette = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).background(if (ok) Color(0xFF25B88D) else palette.onSurfaceVariant.copy(.5f),CircleShape))
        Text(label,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
        Text(value,style=MaterialTheme.typography.labelLarge,color=palette.onSurfaceVariant,
            modifier=Modifier.widthIn(max=166.dp),maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun Diagnostics(devices: List<Device>, active: Boolean, history: List<HistoryItem>) {
    val c = LocalContext.current
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val project by FirebaseConfig.project.collectAsStateWithLifecycle()
    var testing by remember { mutableStateOf(false) }
    val health = remember { c.getSharedPreferences("worker-health",0) }
    var results by remember(devices) { mutableStateOf(devices.mapNotNull { d ->
        health.getLong(d.id,0).takeIf { it>0 }?.let { d.id to (health.getLong(d.id+"-ms",0) to it) }
    }.toMap()) }
    val palette = MaterialTheme.colorScheme
    val count = history.count { it.delivered }
    Panel(t.tr("Diagnostics","Diagnostik")) {
        val granted = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            listOf(t.tr("Delivered","Terkirim") to count,t.tr("Failed","Gagal") to history.size-count).forEach { (label,n) ->
                Surface(Modifier.weight(1f),shape=MaterialTheme.shapes.medium,color=palette.background) {
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(label,style=MaterialTheme.typography.labelMedium,color=palette.onSurfaceVariant)
                        Text(n.toString(),style=MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
        StatusLine(t.tr("Notifications","Notifikasi"),if (granted) t.tr("Allowed","Diizinkan") else t.tr("Blocked","Diblokir"),granted)
        StatusLine("LAN",if (active) t.running else t.stopped,active)
        StatusLine("Firebase",project ?: "—",project!=null)
        StatusLine("FCM", "${devices.count { it.enabled }} / ${devices.size}",devices.any { it.enabled })
        if (devices.isNotEmpty()) {
            HorizontalDivider(color=palette.outlineVariant)
            Text(t.tr("Worker health · last successful test","Kesehatan Worker · tes terakhir berhasil"),style=MaterialTheme.typography.labelMedium)
            devices.forEach { device ->
                val measurement = results[device.id]
                val ok = measurement?.let { it.first >= 0 }
                val status = when (ok) {
                    true -> "${measurement?.first} ms · " + formatTimestamp(requireNotNull(measurement).second)
                    false -> t.tr("Failed","Gagal") + (measurement?.second?.takeIf { it>0 }?.let { " · "+formatTimestamp(it) } ?: "")
                    null -> if (testing) t.tr("Testing…","Menguji…") else if (device.enabled) t.connected else t.tr("Paused","Dijeda")
                }
                StatusLine("${device.icon} ${device.name}",status,ok ?: (!testing && device.enabled))
            }
            Button({
                testing=true
                results=emptyMap()
                scope.launch {
                    try {
                        coroutineScope {
                            devices.forEach { d ->
                                launch {
                                    val start = android.os.SystemClock.elapsedRealtime()
                                    val success = withContext(Dispatchers.IO) { runCatching { Push.refresh(d) }.isSuccess }
                                    val elapsed = android.os.SystemClock.elapsedRealtime() - start
                                    val last = if(success) System.currentTimeMillis() else health.getLong(d.id,0)
                                    if (success) health.edit().putLong(d.id,last).putLong(d.id+"-ms",elapsed).apply()
                                    results = results + (d.id to Pair(if (success) elapsed else -1L,last))
                                }
                            }
                        }
                    } finally { testing=false }
                }
            },Modifier.fillMaxWidth(),enabled=!testing) {
                if (testing) {
                    CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(if(testing) t.tr("Testing Workers…","Menguji Worker…") else t.tr("Test Workers","Uji Worker"))
            }
        }
    }
}

@Composable
private fun NotificationPreview(s: AppSettings, json: String, parsed: JSONObject) {
    val t = LocalStrings.current
    val options = alertOptions(s,parsed,"Playground",java.time.LocalTime.now().hour)
    val accent = Color(NotificationHelper.parseColor(options.ledColor))
    val palette = MaterialTheme.colorScheme
    Text(t.tr("Live preview","Pratinjau langsung"),style=MaterialTheme.typography.labelLarge,color=palette.onSurfaceVariant)
    Surface(Modifier.fillMaxWidth(),color=palette.background,shape=MaterialTheme.shapes.large,shadowElevation=2.dp) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Box(Modifier.size(28.dp).background(accent,CircleShape),contentAlignment=Alignment.Center) {
                    Glyph(NotificationHelper.iconRes(options.icon),17,accent.foreground())
                }
                Text("Notify",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(t.tr("Now","Sekarang"),style=MaterialTheme.typography.labelMedium,color=palette.onSurfaceVariant)
            }
            Text(conceal(Template.renderTitle(s.titleTemplate,json,"Playground"),s.maskSensitive),style=MaterialTheme.typography.titleMedium,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(conceal(Template.renderBody(s.bodyTemplate,json,"Playground"),s.maskSensitive),style=MaterialTheme.typography.bodyMedium,
                maxLines=5,overflow=TextOverflow.Ellipsis,color=palette.onSurfaceVariant)
            if (!s.maskSensitive) com.neoxr.notify.notify.imageSource(json)?.let { HistoryPicture(null,it) }
            parsed.optJSONObject("progress")?.let { progress ->
                val max = progress.optInt("max",100).coerceAtLeast(1)
                val n = progress.optInt("current").coerceIn(0,max)
                if (progress.optBoolean("indeterminate")) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator({ n.toFloat()/max },Modifier.weight(1f),color=palette.primary)
                    Text("${100L*n/max}%",style=MaterialTheme.typography.labelMedium)
                }
            }
            if (s.actions) parsed.optJSONArray("actions")?.let { actions ->
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    for (i in 0 until minOf(actions.length(),3)) Text(actions.optJSONObject(i)?.optString("label").orEmpty(),
                        style=MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun DeveloperTools(s: AppSettings) {
    val c = LocalContext.current
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val devices by Push.devices.collectAsStateWithLifecycle()
    val active by ServerState.running.collectAsStateWithLifecycle()
    val history by HistoryStore.get(c).items.collectAsStateWithLifecycle()
    var network by remember { mutableStateOf("127.0.0.1") }
    LaunchedEffect(Unit) { network = withContext(Dispatchers.IO) { Network.primaryAddress() ?: "127.0.0.1" } }
    val lan = Network.endpointUrl(network,s.port,s.endpoint)
    val endpoints = listOf(lan) + devices.map { it.webhook }
    var destination by remember { mutableStateOf(0) }
    val url = endpoints.getOrElse(destination) { lan }
    var json by remember { mutableStateOf(JSONObject("""{"title":"Notify","message":"Hello","id":"demo","progress":{"current":75,"max":100}}""").toString(2)) }
    var language by remember { mutableStateOf("cURL") }
    val line = remember(json) { invalidLine(json) }
    val parsed = remember(json) { if(line!=null) null else runCatching { JSONObject(json) }.getOrNull() }
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Diagnostics(devices,active,history)
        Panel("Payload Playground") {
            val inputColors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor=editorBackground,unfocusedContainerColor=editorBackground,errorContainerColor=editorBackground,
                focusedBorderColor=Color.Transparent,unfocusedBorderColor=Color.Transparent,cursorColor=Color.White)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("payload.json",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(if (parsed == null) t.tr("Invalid JSON","JSON tidak valid") else "✓ JSON",
                    color=if (parsed == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style=MaterialTheme.typography.labelMedium)
            }
            TemplateLibrary(json,parsed!=null) { json=it }
            OutlinedTextField(json,{ if (it.length <= 16000) json=it },Modifier.fillMaxWidth(),minLines=4,maxLines=9,
                colors=inputColors,textStyle=codeStyle,visualTransformation=JsonColors,
                shape=MaterialTheme.shapes.medium,isError=parsed==null)
            if (parsed == null) Text(t.tr("Line ${line ?: 1} · Expected valid JSON object","Baris ${line ?: 1} · Masukkan objek JSON yang valid"),color=MaterialTheme.colorScheme.error)
            else {
                NotificationPreview(s,json,parsed)
                Row {
                    TextButton({ json=parsed.toString(2) }) { Text("Format") }
                    TextButton({ copyText(c,"JSON",json) }) { Text(t.copy) }
                    TextButton({
                        scope.launch(Dispatchers.IO) {
                            runCatching { NotificationHelper.show(c,s.copy(dedup=false),json,"Playground") }
                                .onFailure { HistoryStore.get(c).fail("Playground","Invalid payload") }
                        }
                    }) { Text(t.tr("Send","Kirim")) }
                }
            }
        }
        Panel(t.tr("API documentation","Dokumentasi API")) {
            Text(t.tr("POST a JSON object. Replace WEBHOOK_TOKEN with your Worker or LAN token. FCM data must fit 4 KB.",
                "Kirim objek JSON dengan POST. Ganti WEBHOOK_TOKEN dengan token Worker atau LAN. Data FCM maksimal 4 KB."))
            Text(t.tr("For image, use a trusted HTTPS URL, raw Base64 or data:image/png;base64,… Use URLs for photos sent through FCM.",
                "Isi image dengan URL HTTPS tepercaya, Base64 langsung atau data:image/png;base64,… Gunakan URL untuk foto lewat FCM."))
            Text(t.tr("Same id updates a notification. timeout uses seconds. schedule accepts UTC ISO 8601 or Unix time. Enable optional features in Settings first.",
                "ID sama memperbarui notifikasi. timeout dalam detik. schedule menerima ISO 8601 UTC atau waktu Unix. Aktifkan fitur opsional di Pengaturan."))
            HorizontalDivider()
            Text(t.tr("Endpoint","Alamat tujuan"), style=MaterialTheme.typography.labelLarge)
            val names = listOf("LAN") + devices.mapIndexed { i,d -> "${i+1} · ${d.name}" }
            Chips(names,names.getOrElse(destination){ "LAN" }) { destination=names.indexOf(it) }
            EndpointRow(url)
            Chips(listOf("cURL","JavaScript","Python","PHP","Go"),language) { language=it }
            val sample = sampleRequest(language,url,json)
            CodeEditor(language,sample,parsed!=null)
            Text(t.tr("Payload fields","Kolom payload"),style=MaterialTheme.typography.labelLarge)
            Text("title · message · id · group · category · icon · large_icon · color · priority · sound · vibrate · timeout · persistent · progress · schedule · image · actions · tts · receipt",
                color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
        }
    }
}
