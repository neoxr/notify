package com.neoxr.notify.ui

import android.app.NotificationManager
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
    val header = "Authorization: Bearer YOUR_TOKEN"
    fun shell(value: String) = "'" + value.replace("'", "'\\''") + "'"
    return when (language) {
        "JavaScript" -> """await fetch($endpoint, {
  method: "POST",
  headers: {"Authorization":"Bearer YOUR_TOKEN","Content-Type":"application/json"},
  body: $body
})"""
        "Python" -> """import requests
print(requests.post($endpoint, headers={"Authorization":"Bearer YOUR_TOKEN","Content-Type":"application/json"}, data=$body.encode(), timeout=15).text)"""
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
 req.Header.Set("Authorization","Bearer YOUR_TOKEN")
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
    var json by remember { mutableStateOf("""{"title":"Notify","message":"Hello","id":"demo","progress":{"current":75,"max":100}}""") }
    var language by remember { mutableStateOf("cURL") }
    var status by remember { mutableStateOf("") }
    val parsed = remember(json) { runCatching { JSONObject(json) }.getOrNull() }
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Panel(t.tr("Diagnostics","Diagnostik")) {
            Text("Android · " + if (c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) "✓" else "✕")
            Text("LAN · " + if (active) t.running else t.stopped)
            Text("Firebase · " + (FirebaseConfig.project.value ?: "—"))
            Text("FCM · ${devices.count { it.enabled }}/${devices.size}")
            Text(t.tr("Saved results","Hasil tersimpan")+"   ✓ ${history.count { it.delivered }}   × ${history.count { !it.delivered }}")
            if (devices.isNotEmpty()) OutlinedButton({
                status="…"
                scope.launch {
                    status=withContext(Dispatchers.IO) {
                        devices.joinToString("\n") { d ->
                            d.name + if (runCatching { Push.refresh(d) }.isSuccess) " ✓" else " ✕"
                        }
                    }
                }
            }) { Text(t.tr("Test Workers","Uji Worker")) }
            if (status.isNotEmpty()) Text(status)
        }
        Panel("Payload Playground") {
            OutlinedTextField(json,{ if (it.length <= 16000) json=it },Modifier.fillMaxWidth(),minLines=4,maxLines=10,
                colors=notifyFieldColors(),label={Text("JSON")},isError=parsed==null)
            if (parsed == null) Text(t.tr("Expected a JSON object","Masukkan objek JSON"),color=MaterialTheme.colorScheme.error)
            else {
                Text(Template.renderTitle(s.titleTemplate,json,"Playground"),style=MaterialTheme.typography.titleMedium)
                Text(Template.renderBody(s.bodyTemplate,json,"Playground"),maxLines=5)
                Row {
                    TextButton({ json=parsed.toString(2) }) { Text("Format") }
                    TextButton({ copyText(c,"JSON",json) }) { Text(t.copy) }
                    TextButton({
                        scope.launch(Dispatchers.IO) {
                            runCatching { NotificationHelper.show(c,s,json,"Playground") }
                                .onFailure { HistoryStore.get(c).fail("Playground","Invalid payload") }
                        }
                    }) { Text(t.tr("Send","Kirim")) }
                }
            }
        }
        Panel(t.tr("API documentation","Dokumentasi API")) {
            Text(t.tr("POST a JSON object. Replace YOUR_TOKEN with your LAN token or Worker WEBHOOK_TOKEN. FCM data must fit 4 KB.",
                "Kirim objek JSON dengan POST. Ganti YOUR_TOKEN dengan token LAN atau WEBHOOK_TOKEN Worker. Data FCM maksimal 4 KB."))
            Text(t.tr("Same id updates a notification. timeout uses seconds. schedule accepts UTC ISO 8601 or Unix time. Enable optional features in Settings first.",
                "ID sama memperbarui notifikasi. timeout dalam detik. schedule menerima ISO 8601 UTC atau waktu Unix. Aktifkan fitur opsional di Pengaturan."))
            Text("title · message · id · group · icon · color · priority · sound · vibrate · timeout · persistent · progress · schedule · image · actions · tts · receipt",style=MaterialTheme.typography.bodySmall)
            val names = listOf("LAN") + devices.mapIndexed { i,d -> "${i+1} · ${d.name}" }
            Chips(names,names.getOrElse(destination){ "LAN" }) { destination=names.indexOf(it) }
            TextButton({ copyText(c,"URL",url) }) { Text(url) }
            Chips(listOf("cURL","JavaScript","Python","PHP","Go"),language) { language=it }
            val sample = sampleRequest(language,url,json)
            Text(sample,style=MaterialTheme.typography.bodySmall)
            OutlinedButton({ copyText(c,language,sample) },enabled=parsed!=null) { Text(t.copy) }
        }
    }
}
