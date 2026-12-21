package com.neoxr.notify.server

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.ui.*
import android.app.NotificationManager
import android.content.Intent
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

internal data class RoomState(val rows:List<JSONObject> = emptyList(),val people:Int=1,val typing:String="",val connected:Boolean=false, val members:List<JSONObject> = emptyList(),val locked:Boolean=false,val limit:Int=100)

// Messages from the LAN protocol are flat, read-only snapshots.
internal fun mergeChatRows(previous:List<JSONObject>,items:org.json.JSONArray):List<JSONObject>{
    val byId=previous.associateBy {it.getString("id")}
    val rows=List(items.length()){index->
        val next=items.getJSONObject(index)
        val old=byId[next.getString("id")]
        if(old!=null && old.length()==next.length() &&
            next.keys().asSequence().all {old.has(it) && old.opt(it)==next.opt(it)}) old else next
    }
    return if(rows==previous)previous else rows
}

internal object LanSession {
    val state=MutableStateFlow(RoomState())
    val unread=MutableStateFlow(0)
    @Volatile var visible=false
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var events:Job?=null
    private var unpublish:(()->Unit)?=null
    private var context:Context?=null

    fun read(c:Context) {
        unread.value=0
        c.getSystemService(NotificationManager::class.java).cancel(8712)
    }
    private fun alert(c:Context,kind:String) {
        if(visible && kind!="ended") return
        runCatching { c.getSystemService(NotificationManager::class.java).notify(8712,chatNotification(c,kind)) }
    }
    val automatic=MutableStateFlow<Set<String>>(emptySet())
    val savedFiles=MutableStateFlow<Map<String,android.net.Uri>>(emptyMap())
    fun saved(session:RoomClient,id:String,uri:android.net.Uri){
        if(client.value===session)savedFiles.update {it+ (id to uri)}
    }
    fun missing(id:String,uri:android.net.Uri){
        savedFiles.update {if(it[id]==uri)it-id else it}
    }
    private val downloads=Mutex()
    fun autoSave(id:String,enabled:Boolean){
        automatic.update {if(enabled) it+id else it-id}
    }
    private fun receive(c:Context,next:RoomClient,row:JSONObject){
        val sender=row.getString("sender")
        if(!row.has("file") || !row.optBoolean("download",true) || sender==next.id || sender !in automatic.value)return
        scope.launch {
            downloads.withLock {
                if(client.value!==next || sender !in automatic.value)return@withLock
                var dest:android.net.Uri?=null
                try {
                    val target=requireNotNull(folderFile(c,row.getString("file"),row.getString("type")))
                    dest=target
                    requireNotNull(c.contentResolver.openOutputStream(target,"wt")).use {next.download(row.getString("id"),it)}
                    saved(next,row.getString("id"),target)
                } catch(_:Exception){
                    dest?.let {runCatching {android.provider.DocumentsContract.deleteDocument(c.contentResolver,it)}}
                    val t=stringsFor(SettingsRepository.get(c).settings.value.language)
                    withContext(Dispatchers.Main){
                        android.widget.Toast.makeText(c,t.tr("Save failed","Gagal menyimpan"),android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    private fun observe(c:Context,next:RoomClient){
        context=c.applicationContext
        client.value=next
        runCatching {c.startForegroundService(Intent(c,ChatService::class.java))}
        events=scope.launch {
            runCatching {next.call("register")}
            var seen:Set<String>?=null
            var failures=0
            var offlineSince=0L
            while(isActive && client.value===next){
                var rejected=false
                try {
                    next.events {data->
                        synchronized(this@LanSession){
                            if(client.value!==next) return@events
                            failures=0
                            offlineSince=0L
                            val items=data.optJSONArray("messages")
                            val rows=if(items==null) state.value.rows else mergeChatRows(state.value.rows,items)
                            if(items!=null){
                                val previous=seen
                                if(previous!=null) rows.filter {it.has("file") && it.optString("id") !in previous}.forEach {receive(c,next,it)}
                                if(previous!=null && !visible){
                                    val count=rows.count {!it.has("kind") && it.getString("id") !in previous && it.getString("sender")!=next.id}
                                    if(count>0)unread.update {it+count}
                                }
                                if(previous!=null) rows.lastOrNull {it.getString("id") !in previous && it.getString("sender")!=next.id}?.let {
                                    alert(c,if(it.has("file")) "file" else it.optString("kind"))
                                }
                                seen=rows.mapTo(mutableSetOf()){it.getString("id")}
                            }
                            if(!data.optBoolean("invited") && room?.code=="") invitation.value=""
                            val members=data.getJSONArray("members")
                            LanCall.sync(c.applicationContext,next,data.optJSONObject("call"),members)
                            state.value=RoomState(rows,data.getInt("people"),data.optString("typing"),true,
                                List(members.length()){members.getJSONObject(it)},data.optBoolean("locked"),data.optInt("limit",100))
                        }
                    }
                } catch(e:Exception) {
                    rejected=e is RoomError && e.status==401
                }
                synchronized(this@LanSession){
                    if(client.value!==next) return@launch
                    state.value=state.value.copy(connected=false,typing="")
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(offlineSince==0L)offlineSince=now
                    if((rejected || now-offlineSince>SESSION_GRACE_MS) && next.id!="host"){
                        drop(next)
                        alert(c,"ended")
                        return@launch
                    }
                }
                delay(1000L shl failures.coerceAtMost(4))
                failures++
            }
        }
    }
    private fun disconnect(){
        savedFiles.value=emptyMap()
        automatic.value=emptySet()
        events?.cancel()
        events=null
        client.value?.let(LanCall::detach)
        client.value?.let(RoomAudio::detach)
        client.value?.stopEvents()
        client.value=null
        state.value=RoomState()
        context?.let {read(it);it.stopService(Intent(it,ChatService::class.java))}
        context=null
    }
    val client=MutableStateFlow<RoomClient?>(null)
    val invitation=MutableStateFlow("")
    @Volatile private var room:LanRoom?=null

    @Synchronized fun host(c:Context,ip:String,name:String,port:Int) {
        check(room==null && client.value==null && localAddress(ip))
        if(port==SettingsRepository.get(c).settings.value.port) throw java.net.BindException()
        val folder=File(c.noBackupFilesDir,"chat-${UUID.randomUUID()}")
        val next=LanRoom(ip,folder,c.assets.open("chat.html").use {it.readBytes()},port)
        next.thumbnail=::chatThumbnail
        next.resource={path->c.assets.open(path).use {it.readBytes()}}
        next.font={path->
            when(path){
                "/OFL.txt" -> c.assets.open("plusjakartasans-OFL.txt")
                else -> c.assets.open(if(path=="/regular.ttf") "jakarta_regular.ttf" else "jakarta_bold.ttf")
            }.use {it.readBytes()}
        }
        next.style={
            val settings=SettingsRepository.get(c).settings.value
            val accent=resolveAccent(settings.accent)
            val dark=when(settings.themeMode){
                "dark","amoled" -> true
                "light" -> false
                else -> c.resources.configuration.uiMode and 48 == 32
            }
            JSONObject().put("lang",stringsFor(settings.language).language).put("dark",dark)
                .put("accent","#%06X".format(accent.toArgb() and 0xffffff))
                .put("ink","#%06X".format(accent.foreground().toArgb() and 0xffffff))
                .put("glass",settings.themeMode=="glass").put("amoled",settings.themeMode=="amoled").put("system",settings.systemFont).toString()
        }
        try { next.start(name) } catch(e:Exception) {next.close();throw e}
        room=next
        unpublish=advertise(c,next.url)
        invitation.value=next.code
        observe(c,RoomClient(next.url,next.host,"host"))
    }
    @Synchronized fun invite(){invitation.value=room?.invite().orEmpty()}
    @Synchronized fun stopHost() {
        val current=room ?: return
        unpublish?.invoke()
        unpublish=null
        room=null
        disconnect()
        invitation.value=""
        current.close()
    }
    @Synchronized fun join(c:Context,next:RoomClient) {
        check(room==null && client.value==null)
        observe(c,next)
    }
    @Synchronized fun drop(current:RoomClient) {
        if(client.value===current && room==null) {
            disconnect()
        }
    }
}
