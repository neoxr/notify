package com.neoxr.notify.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import org.json.JSONArray
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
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
    FrostedAlertDialog(onDismissRequest={edit=false},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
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
    var loadedAt by remember {mutableLongStateOf(0L)}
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
                loadedAt=System.currentTimeMillis()
                if(body.optString("action")=="disconnect" && device==body.optString("id"))device=""
            } catch(e:Exception) {
                status=e.message?.takeIf { it.startsWith("HTTP ") } ?: t.tr("Worker unavailable","Worker tidak tersedia")
            } finally {busy=false}
        }
    }
    Panel(t.tr("Worker administration","Administrasi Worker")) {
        Button({ expanded=!expanded; token=""; data=null; device=""; status="" },Modifier.fillMaxWidth(),enabled=!busy) {
            Text(if(expanded) t.tr("Close session","Tutup sesi") else t.tr("Manage Worker","Kelola Worker"))
        }
        if (!expanded) return@Panel
        if(data==null){
            Text(t.tr("Use your own Worker only. ADMIN_TOKEN stays in memory until you close this session.",
                "Gunakan Worker milik sendiri. ADMIN_TOKEN disimpan di memori hingga sesi ditutup."),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(url,{url=it.trim();token="";device=""},Modifier.fillMaxWidth(),enabled=!busy,singleLine=true,
                shape=MaterialTheme.shapes.medium,colors=notifyFieldColors(),label={Text("Worker URL")})
            OutlinedTextField(token,{token=it.trim()},Modifier.fillMaxWidth(),enabled=!busy,singleLine=true,
                shape=MaterialTheme.shapes.medium,colors=notifyFieldColors(),label={Text("ADMIN_TOKEN")},visualTransformation=PasswordVisualTransformation())
            Button({submit(JSONObject().put("action","list"))},Modifier.fillMaxWidth(),
                enabled=!busy && url.length<=512 && token.length>=32 && runCatching {workerOrigin(url)}.isSuccess) {
                if(busy) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                else Text(t.tr("Load dashboard","Muat dasbor"))
            }
        }
        if(status.isNotEmpty()) Text(status,color=MaterialTheme.colorScheme.error)
        val state=data ?: return@Panel
        val usage=state.optJSONObject("usage")
        val sessions=state.optJSONArray("sessions") ?: JSONArray()
        val keys=state.optJSONArray("keys") ?: JSONArray()
        val logs=state.optJSONArray("logs") ?: JSONArray()
        val colors=MaterialTheme.colorScheme
        var section by remember {mutableIntStateOf(0)}
        var showForm by remember {mutableStateOf(false)}
        var filter by remember {mutableIntStateOf(0)}
        var limit by remember(section,filter,state){mutableIntStateOf(5)}
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)){
                Text(URI(url).host.orEmpty(),style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(t.tr("Updated","Diperbarui")+" · "+formatTimestamp(loadedAt),style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            }
            TextButton({submit(JSONObject().put("action","list"))},enabled=!busy){
                if(busy) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp) else Text(t.tr("Refresh","Muat ulang"))
            }
        }
        DashboardBox {
            Text(t.tr("Usage today · UTC","Penggunaan hari ini · UTC"),style=MaterialTheme.typography.labelMedium)
            if(usage==null) Text(t.tr("Cloudflare Analytics unavailable","Cloudflare Analytics tidak tersedia"),
                style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            else {
                DashboardMetric(t.tr("Worker requests","Permintaan Worker"),usage,"requests",true)
                HorizontalDivider(color=colors.onSurface.copy(alpha=.09f))
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    Box(Modifier.weight(1f)){DashboardMetric(t.tr("D1 rows read","Baris D1 dibaca"),usage,"rowsRead")}
                    Box(Modifier.weight(1f)){DashboardMetric(t.tr("D1 rows written","Baris D1 ditulis"),usage,"rowsWritten")}
                }
            }
        }
        val tabs=listOf(t.tr("Sessions","Sesi")+" · "+sessions.length(),"API · "+keys.length(),"Log · "+logs.length())
        Chips(tabs,tabs[section]){section=tabs.indexOf(it)}
        val rows=remember(section,state,filter){
            val source=when(section){0->sessions;1->keys;else->logs}
            List(source.length()){source.optJSONObject(it)}.filterNotNull().filter {
                section!=2 || filter==0 || (it.optInt("status")>=400)==(filter==2)
            }
        }
        if(section==1){
            OutlinedButton({showForm=!showForm},Modifier.fillMaxWidth(),enabled=!busy){
                Text(if(showForm)t.cancelColor else t.tr("API keys & pairing","Kunci API dan pemasangan"))
            }
            if(showForm) DashboardBox {
                Field(t.tr("Name","Nama"),name){name=it.take(48)}
                Chips(listOf("pair","send","receipts"),type){type=it}
                if(type!="pair"){
                    if(device.isBlank()) Text(t.tr("All devices","Semua perangkat"))
                    else {
                        EndpointRow(device)
                        TextButton({device=""}){Text(t.tr("All devices","Semua perangkat"))}
                    }
                    Field(t.tr("Lifetime in minutes","Masa berlaku dalam menit"),minutes){minutes=it.filter(Char::isDigit).take(6)}
                }
                Button({submit(JSONObject().put("action","issue").put("scope",type).put("name",name)
                    .put("device",if(type=="pair") "" else device).put("minutes",minutes.toIntOrNull() ?: 0))},
                    Modifier.fillMaxWidth(),enabled=!busy && name.isNotBlank() && (type=="pair" || (minutes.toIntOrNull() ?: 0) in 1..525600)) {
                    Text(if(type=="pair") t.tr("Create one-time QR","Buat QR sekali pakai") else t.tr("Issue key","Buat kunci"))
                }
            }
        }
        if(section==2){
            Text(t.tr("Webhook logs","Log webhook")+" · "+t.tr("Last 7 days","7 hari terakhir"),style=MaterialTheme.typography.labelLarge)
            val filters=listOf(t.tr("All","Semua"),t.tr("Success","Berhasil"),t.tr("Errors","Galat"))
            Chips(filters,filters[filter]){filter=filters.indexOf(it)}
        }
        if(rows.isEmpty()) DashboardBox {
            Text(when(section){
                0 -> t.tr("No registered devices","Belum ada perangkat terdaftar")
                1 -> t.tr("No active keys","Belum ada kunci aktif")
                else -> t.tr("No matching events","Tidak ada log yang cocok")
            },style=MaterialTheme.typography.bodySmall)
        }
        rows.take(limit).forEach {row->
            val id=row.optString("id")
            DashboardBox {
                when(section){
                    0 -> {
                        Text(t.tr("Updated","Diperbarui")+" · "+formatTimestamp(row.optLong("updated_at")),style=MaterialTheme.typography.labelMedium)
                        EndpointRow(id)
                        Row(Modifier.horizontalScroll(rememberScrollState())){
                            TextButton({device=id;type="send";section=1;showForm=true},enabled=!busy){Text(t.tr("Scope key","Batasi kunci"))}
                            TextButton({pending=JSONObject().put("action","disconnect").put("id",id)},enabled=!busy){
                                Text(t.tr("Revoke session","Cabut sesi"),color=colors.error)
                            }
                        }
                    }
                    1 -> {
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text(row.optString("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                            DashboardTag(row.optString("scope"))
                        }
                        Text(t.tr("Expires","Kedaluwarsa")+" · "+formatTimestamp(row.optLong("expires")),style=MaterialTheme.typography.bodySmall)
                        if(row.optString("device").isNotBlank())EndpointRow(row.optString("device"))
                        TextButton({pending=JSONObject().put("action","revoke").put("id",id)},enabled=!busy){Text(t.tr("Revoke","Cabut"),color=colors.error)}
                    }
                    else -> {
                        val code=row.optInt("status")
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            DashboardTag("HTTP $code",code>=400)
                            Text(formatTimestamp(row.optLong("at")),style=MaterialTheme.typography.labelSmall)
                        }
                        EndpointRow(row.optString("device"))
                    }
                }
            }
        }
        if(limit<rows.size)TextButton({limit+=5},Modifier.fillMaxWidth()){
            Text(t.tr("Show more","Tampilkan lagi")+" · "+(rows.size-limit))
        }
    }
    pending?.let { body ->
        FrostedAlertDialog(onDismissRequest={pending=null},title={Text(t.tr("Revoke access?","Cabut akses?"))},
            text={Text(body.getString("id"))},confirmButton={Button({pending=null;submit(body)},enabled=!busy){Text(t.tr("Revoke","Cabut"))}},
            dismissButton={TextButton({pending=null}){Text(t.cancelColor)}})
    }
    if(secret.isNotEmpty()) FrostedAlertDialog(onDismissRequest={secret=""},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(if(qr) t.tr("Pair once · 5 min","Sekali pakai · 5 menit") else t.tr("Copy now","Salin sekarang"))},
        text={
            if(qr) {
                InviteQr(JSONObject().put("url",url).put("name",name).put("registration",secret).toString())
            } else Text(secret,style=MaterialTheme.typography.bodySmall)
        },confirmButton={TextButton({secret=""}) {Text("OK")}},
        dismissButton={TextButton({copyText(c,"API key",secret)}){Text(t.copy)}})
}

@Composable private fun DashboardBox(content:@Composable ColumnScope.()->Unit) {
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.52f)){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
}

@Composable private fun DashboardTag(label:String,error:Boolean=false){
    val c=MaterialTheme.colorScheme
    Surface(shape=MaterialTheme.shapes.small,color=if(error)c.errorContainer else c.tertiary,
        contentColor=if(error)c.onErrorContainer else c.onTertiary){
        Text(label,Modifier.padding(horizontal=9.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium)
    }
}

@Composable private fun DashboardMetric(label:String,usage:JSONObject,key:String,large:Boolean=false){
    val value=if(usage.isNull(key))"—" else java.text.NumberFormat.getIntegerInstance().format(usage.optLong(key))
    Column {
        Text(value,Modifier.horizontalScroll(rememberScrollState()),style=if(large)MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,maxLines=1)
        Text(label,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
