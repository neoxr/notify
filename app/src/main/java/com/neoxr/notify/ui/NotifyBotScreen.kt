package com.neoxr.notify.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.server.RoomVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private class NotifyBotApi(private val base:String,private val token:String){
    private fun request(path:String,body:JSONObject?=null):JSONObject{
        val connection=URL(base.trimEnd('/')+path).openConnection() as HttpURLConnection
        try{
            connection.connectTimeout=10000
            connection.readTimeout=15000
            connection.requestMethod=if(body==null) "GET" else "POST"
            connection.setRequestProperty("Accept","application/json")
            if(token.isNotBlank())connection.setRequestProperty("Authorization","Bearer $token")
            if(body!=null){
                connection.doOutput=true
                connection.setRequestProperty("Content-Type","application/json")
                connection.outputStream.use {it.write(body.toString().toByteArray())}
            }
            val status=connection.responseCode
            val stream=if(status in 200..299)connection.inputStream else connection.errorStream
            val raw=stream?.bufferedReader()?.use {it.readText()}.orEmpty()
            if(status !in 200..299)throw IllegalStateException("HTTP $status")
            return JSONObject(raw)
        }finally{connection.disconnect()}
    }
    fun create()=request("/api/notify/session",JSONObject()).getString("token")
    fun messages()=request("/api/notify/messages").optJSONArray("messages")?:JSONArray()
    fun send(text:String)=request("/api/notify/send",JSONObject().put("text",text)).optJSONArray("messages")?:JSONArray()
    fun action(action:String)=request("/api/notify/action",JSONObject().put("action",action)).optJSONArray("messages")?:JSONArray()
}

@Composable
internal fun NotifyBotScreen(){
    val context=LocalContext.current
    val settings by SettingsRepository.get(context).settings.collectAsStateWithLifecycle()
    val vault=remember(context){RoomVault.get(context,3)}
    val scope=rememberCoroutineScope()
    var rows by remember {mutableStateOf(JSONArray())}
    var draft by remember {mutableStateOf("")}
    var error by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    val base=settings.workerUrl.trim()
    suspend fun load(){
        busy=true;error=""
        try{
            rows=withContext(Dispatchers.IO){
                require(base.startsWith("https://")){"Atur URL Worker HTTPS di Pengaturan terlebih dahulu."}
                val saved=vault.read("notify-bot")
                var token=if(saved?.optString("base")==base)saved.optString("token") else ""
                if(token.isBlank()){
                    token=NotifyBotApi(base,"").create()
                    vault.write("notify-bot",JSONObject().put("token",token).put("base",base))
                }
                NotifyBotApi(base,token).messages()
            }
        }catch(e:Exception){error=e.message?: "Tidak dapat memuat Notify Bot"}
        finally{busy=false}
    }
    suspend fun send(action:String?,text:String){
        if(busy)return
        busy=true;error=""
        try{
            rows=withContext(Dispatchers.IO){
                val token=vault.read("notify-bot")?.optString("token").orEmpty()
                check(token.isNotBlank()){"Sesi belum tersedia"}
                val api=NotifyBotApi(base,token)
                if(action!=null)api.action(action) else api.send(text)
            }
            draft=""
        }catch(e:Exception){error=e.message?: "Pesan gagal dikirim"}
        finally{busy=false}
    }
    LaunchedEffect(base){if(base.isNotBlank())load()}
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.primaryContainer){
                Icon(painterResource(R.drawable.ic_notify_bell),null,Modifier.padding(10.dp).size(24.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)){
                Text("Notify Bot",style=MaterialTheme.typography.titleLarge)
                Text("Asisten bawaan · chat pribadi",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick={scope.launch {load()}},enabled=!busy){Text("↻")}
        }
        if(base.isBlank())Text("Isi URL Worker HTTPS di Pengaturan untuk mulai memakai Notify Bot.",color=MaterialTheme.colorScheme.error)
        if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
            items((0 until rows.length()).map {rows.getJSONObject(it)}.toList(),key={it.optString("id")}){
                val row=it
                val mine=row.optString("sender")=="me"
                Column(Modifier.fillMaxWidth(),horizontalAlignment=if(mine)Alignment.End else Alignment.Start){
                    Surface(color=if(mine)MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(16.dp)){
                        Text(row.optString("text"),Modifier.widthIn(max=300.dp).padding(horizontal=14.dp,vertical=10.dp),
                            color=if(mine)MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val buttons=row.optJSONArray("buttons")
                    if(buttons!=null)Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.padding(top=6.dp)){
                        for(i in 0 until buttons.length()){
                            val button=buttons.getJSONObject(i)
                            OutlinedButton(onClick={scope.launch {send(button.optString("id"),"")}},enabled=!busy,
                                contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp)){Text(button.optString("label"))}
                        }
                    }
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(draft,{draft=it},Modifier.weight(1f),placeholder={Text("Tulis pesan…")},singleLine=true,enabled=!busy && base.isNotBlank())
            Button(onClick={scope.launch {send(null,draft)}},enabled=!busy && draft.isNotBlank() && base.isNotBlank()){Text("Kirim")}
        }
    }
}
