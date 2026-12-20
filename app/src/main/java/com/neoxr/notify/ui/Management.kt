package com.neoxr.notify.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.neoxr.notify.notify.*
import com.neoxr.notify.push.workerOrigin
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URI
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

@Composable
internal fun SecureDelivery() {
    val c=LocalContext.current
    val t=LocalStrings.current
    var edit by remember { mutableStateOf(false) }
    Panel(t.tr("Secure delivery","Pengiriman aman")) {
        Text(t.tr("Use a shared AES-256 key for encrypted LAN and FCM messages. Set a trusted HTTPS destination for webhook buttons. These secrets stay on this device and are excluded from backups.",
            "Gunakan kunci AES-256 bersama untuk pesan LAN dan FCM terenkripsi. Atur tujuan HTTPS tepercaya untuk tombol webhook. Rahasia lokal ini tidak disertakan dalam cadangan."),style=MaterialTheme.typography.bodySmall)
        Button({ edit=true }) { Text(t.tr("Configure","Atur")) }
    }
    if (!edit) return
    val saved=remember { runCatching { PrivateDelivery.load(c) }.getOrNull() }
    var key by remember { mutableStateOf(saved?.optString("key").orEmpty()) }
    var url by remember { mutableStateOf(saved?.optString("callback").orEmpty()) }
    var required by remember { mutableStateOf(saved?.optBoolean("required")==true) }
    var error by remember { mutableStateOf(false) }
    val validKey=runCatching { Base64.getDecoder().decode(key).size==32 }.getOrDefault(false)
    AlertDialog(onDismissRequest={edit=false},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={ Text(t.tr("Delivery secrets","Kunci pengiriman")) },
        text={ Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(key,{key=it.trim()},label={Text("AES-256 · Base64")},singleLine=true,
                visualTransformation=PasswordVisualTransformation(),isError=key.isNotEmpty() && !validKey)
            Toggle(t.tr("Require encryption","Wajib terenkripsi"),required) { required=it }
            OutlinedTextField(url,{url=it.trim()},label={Text("Webhook · HTTPS")},singleLine=true,
                visualTransformation=PasswordVisualTransformation(),isError=url.isNotBlank() && !trustedHttps(url))
            Text(t.tr("Only enable callbacks for trusted senders. Each tap posts the message ID and action.",
                "Aktifkan hanya untuk pengirim tepercaya. Setiap ketukan mengirim ID pesan dan aksi."),style=MaterialTheme.typography.bodySmall)
            if(error || saved==null) Text(t.tr("Cannot access secure storage","Penyimpanan aman gagal diakses"))
        } },
        confirmButton={ Button({
            runCatching { PrivateDelivery.save(c,JSONObject().put("key",key).put("required",required).put("callback",url)) }
                .onSuccess {edit=false}.onFailure {error=true}
        },enabled=saved!=null && (validKey || (!required && key.isEmpty())) && (url.isEmpty() || trustedHttps(url))) {
            Text(t.tr("Save","Simpan"))
        } },dismissButton={ TextButton({edit=false}) {Text(t.cancelColor)} })
}

private fun admin(url:String,token:String,body:JSONObject):JSONObject {
    val conn=URI(workerOrigin(url)+"/api/admin").toURL().openConnection() as HttpsURLConnection
    try {
        conn.requestMethod="POST"
        conn.connectTimeout=10000
        conn.readTimeout=15000
        conn.instanceFollowRedirects=false
        conn.doOutput=true
        conn.setRequestProperty("Authorization","Bearer $token")
        conn.setRequestProperty("Content-Type","application/json")
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        if(conn.responseCode!=200) error("HTTP ${conn.responseCode}")
        return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
    } finally {conn.disconnect()}
}

@Composable
internal fun WorkerAdmin(defaultUrl:String) {
    val t=LocalStrings.current
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var expanded by remember {mutableStateOf(false)}
    var url by remember {mutableStateOf(defaultUrl)}
    var token by remember {mutableStateOf("")}
    var data by remember {mutableStateOf<JSONObject?>(null)}
    var busy by remember {mutableStateOf(false)}
    var status by remember {mutableStateOf("")}
    var secret by remember {mutableStateOf("")}
    var qr by remember {mutableStateOf(false)}
    var name by remember {mutableStateOf("Notify")}
    var type by remember {mutableStateOf("pair")}
    var minutes by remember {mutableStateOf("1440")}
    var device by remember {mutableStateOf("")}
    var pending by remember {mutableStateOf<JSONObject?>(null)}
    fun submit(body:JSONObject) {
        if(busy) return
        busy=true
        status=""
        val origin=url
        val auth=token
        scope.launch {
            try {
                if(body.getString("action")!="list") {
                    val result=withContext(Dispatchers.IO){ admin(origin,auth,body) }
                    qr=body.optString("scope")=="pair"
                    secret=result.optString("token")
                }
                data=withContext(Dispatchers.IO){ admin(origin,auth,JSONObject().put("action","list")) }
            } catch(e:Exception) {
                status=e.message?.takeIf { it.startsWith("HTTP ") } ?: t.tr("Worker unavailable","Worker tidak tersedia")
            } finally {busy=false}
        }
    }
    Panel(t.tr("Worker administration","Administrasi Worker")) {
        TextButton({ expanded=!expanded; token=""; data=null; device=""; status="" },enabled=!busy) {
            Text(if(expanded) t.tr("Close session","Tutup sesi") else t.tr("Manage Worker","Kelola Worker"))
        }
        if (!expanded) return@Panel
        Text(t.tr("Use your own Worker only. ADMIN_TOKEN stays in memory until you close this session.",
            "Gunakan Worker milik sendiri. ADMIN_TOKEN disimpan di memori hingga sesi ditutup."),style=MaterialTheme.typography.bodySmall)
        OutlinedTextField(url,{url=it.trim();token=""; data=null;device=""},Modifier.fillMaxWidth(),enabled=!busy,singleLine=true,label={Text("Worker URL")})
        OutlinedTextField(token,{token=it.trim();data=null},Modifier.fillMaxWidth(),enabled=!busy,singleLine=true,label={Text("ADMIN_TOKEN")},visualTransformation=PasswordVisualTransformation())
        Button({submit(JSONObject().put("action","list"))},enabled=!busy && url.length<=512 && token.length>=32 && runCatching {workerOrigin(url)}.isSuccess) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp) else Text(t.tr("Load dashboard","Muat dasbor"))
        }
        if(status.isNotEmpty()) Text(status,color=MaterialTheme.colorScheme.error)
        val state=data ?: return@Panel
        val usage=state.optJSONObject("usage")
        Text(t.tr("Usage today · UTC","Penggunaan hari ini · UTC"),style=MaterialTheme.typography.titleMedium)
        Text(if(usage==null) t.tr("Cloudflare Analytics unavailable","Cloudflare Analytics tidak tersedia")
            else "Workers  ${usage.optLong("requests")}\nD1  ↓ ${usage.optLong("rowsRead")}   ↑ ${usage.optLong("rowsWritten")}")
        Text(t.tr("Sessions","Sesi"),style=MaterialTheme.typography.titleMedium)
        val sessions=state.getJSONArray("sessions")
        for(i in 0 until sessions.length()) {
            val row=sessions.getJSONObject(i)
            val id=row.getString("id")
            Text("$id · ${formatTimestamp(row.getLong("updated_at"))}",style=MaterialTheme.typography.bodySmall)
            Row {
                TextButton({device=if(device==id) "" else id}) {Text(if(device==id) "✓ ID" else t.tr("Scope key","Batasi kunci"))}
                TextButton({pending=JSONObject().put("action","disconnect").put("id",id)}) {Text(t.tr("Revoke session","Cabut sesi"))}
            }
        }
        HorizontalDivider()
        Text(t.tr("API keys & pairing","Kunci API dan pemasangan"),style=MaterialTheme.typography.titleMedium)
        Field(t.tr("Name","Nama"),name){name=it.take(48)}
        Chips(listOf("pair","send","receipts"),type){type=it}
        if(type!="pair") {
            Text(device.ifBlank { t.tr("All devices","Semua perangkat") })
            Field(t.tr("Lifetime in minutes","Masa berlaku dalam menit"),minutes){minutes=it.filter(Char::isDigit).take(6)}
        }
        Button({submit(JSONObject().put("action","issue").put("scope",type).put("name",name)
            .put("device",if(type=="pair") "" else device).put("minutes",minutes.toIntOrNull() ?: 0))},
            enabled=!busy && name.isNotBlank() && (type=="pair" || (minutes.toIntOrNull() ?: 0) in 1..525600)) {
            Text(if(type=="pair") t.tr("Create one-time QR","Buat QR sekali pakai") else t.tr("Issue key","Buat kunci"))
        }
        val keys=state.getJSONArray("keys")
        for(i in 0 until keys.length()) {
            val k=keys.getJSONObject(i)
            Text("${k.getString("name")} · ${k.getString("scope")} · ${formatTimestamp(k.getLong("expires"))}",style=MaterialTheme.typography.bodyMedium)
            TextButton({pending=JSONObject().put("action","revoke").put("id",k.getString("id"))}) {Text(t.tr("Revoke","Cabut"))}
        }
        HorizontalDivider()
        Text(t.tr("Webhook logs","Log webhook"),style=MaterialTheme.typography.titleMedium)
        val logs=state.getJSONArray("logs")
        if(logs.length()==0) Text("—")
        for(i in 0 until logs.length()) {
            val row=logs.getJSONObject(i)
            val code=row.getInt("status")
            Text("${formatTimestamp(row.getLong("at"))}  ·  ${row.getString("device").take(8)}  ·  HTTP $code",
                color=if(code>=400) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.bodySmall)
        }
    }
    pending?.let { body ->
        AlertDialog(onDismissRequest={pending=null},title={Text(t.tr("Revoke access?","Cabut akses?"))},
            text={Text(body.getString("id"))},confirmButton={Button({pending=null;submit(body)},enabled=!busy){Text(t.tr("Revoke","Cabut"))}},
            dismissButton={TextButton({pending=null}){Text(t.cancelColor)}})
    }
    if(secret.isNotEmpty()) AlertDialog(onDismissRequest={secret=""},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(if(qr) t.tr("Pair once · 5 min","Sekali pakai · 5 menit") else t.tr("Copy now","Salin sekarang"))},
        text={
            if(qr) {
                val code=remember(secret){
                    val value=JSONObject().put("url",url).put("name",name).put("registration",secret)
                    val matrix=QRCodeWriter().encode(value.toString(),BarcodeFormat.QR_CODE,512,512,mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
                    val pixels=IntArray(512*512){if(matrix[it%512,it/512]) -16777216 else -1}
                    Bitmap.createBitmap(pixels,512,512,Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                Image(code,"QR",Modifier.fillMaxWidth().aspectRatio(1f))
            } else Text(secret,style=MaterialTheme.typography.bodySmall)
        },confirmButton={TextButton({secret=""}) {Text("OK")}},
        dismissButton={TextButton({copyText(c,"API key",secret)}){Text(t.copy)}})
}
