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
import kotlinx.coroutines.flow.stateIn
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import com.neoxr.notify.util.Network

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
    val rooms=List(3){ChatSession(it)}
    val selected=MutableStateFlow(0)
    val invitation=MutableStateFlow<Pair<String,String>?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    val unread=kotlinx.coroutines.flow.combine(rooms.map {it.unread}){it.sum()}
        .stateIn(scope,kotlinx.coroutines.flow.SharingStarted.Eagerly,0)
    val connected=kotlinx.coroutines.flow.combine(rooms.map {it.client}){clients->clients.any {it!=null}}
        .stateIn(scope,kotlinx.coroutines.flow.SharingStarted.Eagerly,false)
    fun active()=rooms.any {it.client.value!=null || it.mode.value in listOf("host","ended","guest")}
    fun ensure(c:Context)=rooms.forEach {it.ensure(c)}
    @Synchronized fun restore(c:Context):Boolean {
        // Move the pre-tabs encrypted room intact, including its files and receipts.
        val legacy=RoomVault.root(c,0)
        if(RoomVault.exists(c,0) && rooms[0].mode.value.isEmpty()){
            val data=RoomVault.get(c,0).read("profile")
            val dst=when {
                !data?.optString("tunnel").isNullOrEmpty()->1
                data?.optString("origin")?.startsWith("https://")==true->2
                else->0
            }
            if(dst!=0 && !RoomVault.root(c,dst).exists() && legacy.renameTo(RoomVault.root(c,dst)))selected.value=dst
        }
        var failure:Exception?=null
        var alive=false
        for(room in rooms)try {
            if((RoomVault.exists(c,room.slot) || room.client.value!=null) && room.restore(c))alive=true
        }catch(e:Exception){failure=e}
        failure?.let {throw it}
        return alive
    }
}

internal class ChatSession(val slot:Int) {
    val state=MutableStateFlow(RoomState())
    val unread=MutableStateFlow(0)
    @Volatile var visible=false
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var events:Job?=null
    val mode=MutableStateFlow("")
    val tunnel=MutableStateFlow("")
    val hostPort=MutableStateFlow(0)
    val notice=MutableStateFlow("")
    val offline=MutableStateFlow(false)
    private val candidates=MutableStateFlow<List<String>>(emptyList())
    private var stopDiscovery:(()->Unit)?=null
    private val retry=kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    @Volatile private var manual=""
    private fun stopSearch(){
        stopDiscovery?.invoke()
        stopDiscovery=null
        candidates.value=emptyList()
        manual=""
    }
    fun scan(origin:String){
        manual=roomOrigin(origin)
        retry.trySend(Unit)
    }
    private val pendingLock=Mutex()
    private fun flushDepartures(c:Context){
        if(!File(RoomVault.root(c,slot),"departures").exists())return
        scope.launch {
            pendingLock.withLock {
                val vault=RoomVault.get(c,slot)
                val pending=vault.read("departures") ?: return@withLock
                val sent=mutableListOf<String>()
                for(key in pending.keys()){
                    val address=pending.getString(key)
                    if(runCatching {RoomClient(address).depart(key)}.isSuccess)sent.add(key)
                }
                synchronized(this@ChatSession){
                    val latest=vault.read("departures") ?: return@synchronized
                    sent.forEach {latest.remove(it)}
                    if(latest.length()==0)vault.remove("departures") else vault.write("departures",latest)
                }
            }
        }
    }
    @Synchronized fun leave(c:Context,current:RoomClient){
        if(client.value!==current || room!=null)return
        if(current.exit.isNotEmpty()){
            val vault=RoomVault.get(c,slot)
            val pending=vault.read("departures") ?: JSONObject()
            vault.write("departures",pending.put(current.exit,current.origin))
        }
        drop(current)
        if(current.exit.isEmpty())scope.launch {runCatching {current.leave()}} else flushDepartures(c)
    }
    fun ensure(c:Context){
        flushDepartures(c)
        if(mode.value!="paused" && RoomVault.exists(c,slot) && client.value==null && room==null)
            runCatching {c.startForegroundService(Intent(c,ChatService::class.java))}
    }
    private suspend fun reconnect(c:Context,next:RoomClient):Boolean {
        val saved=next.origin
        val hint=manual
        manual=""
        val choices=(listOf(hint,saved)+if(next.tunneled)emptyList() else candidates.value).filter {it.isNotBlank()}.distinct()
        for(origin in choices){
            if(client.value!==next)return false
            val status=try{next.reconnect(origin)}catch(_:Exception){continue}
            synchronized(this){
                if(client.value!==next)return false
                if(status==401 || status==410){
                    drop(next)
                    notice.value=if(status==410)"ended" else "revoked"
                    alert(c,notice.value)
                    return false
                }
                if(status==200){
                    stopSearch()
                    if(origin!=saved)RoomVault.get(c,slot).write("profile",next.profile())
                    return true
                }
            }
        }
        return false
    }
    private var unpublish:(()->Unit)?=null
    private var context:Context?=null

    fun read(c:Context) {
        unread.value=0
        c.getSystemService(NotificationManager::class.java).cancel(8712+slot)
    }
    private fun alert(c:Context,kind:String) {
        if(visible && kind!="ended") return
        runCatching { c.getSystemService(NotificationManager::class.java).notify(8712+slot,chatNotification(c,kind,slot)) }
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
    private val recalls=Mutex()

    // Only incoming media created in Notify's configured folder is managed by the room.
    val downloadProgress=MutableStateFlow<Map<String,Int>>(emptyMap())
    fun launchSave(block:suspend ()->Unit){scope.launch {block()}}
    fun saveDownload(c:Context,next:RoomClient,row:JSONObject,target:android.net.Uri,managed:Boolean){
        val id=row.getString("id")
        val track=managed && row.optString("sender")!=next.id &&
            row.optString("type").substringBefore('/') in setOf("image","video","audio")
        val digest=if(track)java.security.MessageDigest.getInstance("SHA-256") else null
        downloadProgress.update {it+(id to 0)}
        try {
            requireNotNull(c.contentResolver.openOutputStream(target,"wt")).use {out->
                next.download(id,if(digest==null)out else java.security.DigestOutputStream(out,digest)){percent->
                    downloadProgress.update {it+(id to percent)}
                }
            }
        }finally{
            downloadProgress.update {it-id}
        }
        if(digest!=null){
            val hash=java.util.Base64.getEncoder().encodeToString(digest.digest())
            MediaReceipts.remember(RoomVault.get(c,slot),next.token,id,target.toString(),hash)
        }
        synchronized(this){
            if(id in next.recalled){
                if(track)cleanDownloads(c,next,setOf(id))
            }else saved(next,id,target)
        }
    }

    private fun cleanDownloads(c:Context,next:RoomClient,ids:Set<String>){
        scope.launch {
            recalls.withLock {
                runCatching {
                    MediaReceipts.recall(RoomVault.get(c,slot),next.token,ids,{value->
                        c.contentResolver.openInputStream(android.net.Uri.parse(value))
                    },{value->
                        android.provider.DocumentsContract.deleteDocument(c.contentResolver,android.net.Uri.parse(value))
                    })
                }
            }
        }
    }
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
                    saveDownload(c,next,row,target,true)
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
    private fun observe(c:Context,next:RoomClient,restoring:Boolean=false){
        offline.value=false
        notice.value=""
        context=c.applicationContext
        client.value=next
        if(!restoring)runCatching {c.startForegroundService(Intent(c,ChatService::class.java))}
        events=scope.launch {
            var seen:Set<String>?=null
            var failures=0
            var verify=restoring && next.id!="host" && next.ticket.isNotEmpty()
            while(isActive && client.value===next){
                var rejected=false
                try {
                    if(verify && !reconnect(c,next))throw java.io.IOException("Host offline")
                    next.events {data->
                        synchronized(this@ChatSession){
                            if(client.value!==next) return@events
                            failures=0
                            offline.value=false
                            val items=data.optJSONArray("messages")
                            val rows=if(items==null) state.value.rows else mergeChatRows(state.value.rows,items)
                            if(items!=null){
                                data.optJSONArray("recalled")?.let {list->
                                    val ids=(0 until list.length()).map {list.getString(it)}.toSet()
                                    val fresh=ids-next.recalled
                                    next.recalled=ids
                                    if(fresh.isNotEmpty()){
                                        savedFiles.update {it-fresh}
                                        cleanDownloads(c,next,fresh)
                                    }
                                }
                                val active=RoomAudio.track.value?.id
                                if(active!=null && rows.none {it.optString("id")==active})RoomAudio.removed(next,active)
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
                            state.value=RoomState(rows,data.getInt("people"),data.optString("typing"),true,
                                List(members.length()){members.getJSONObject(it)},data.optBoolean("locked"),data.optInt("limit",100))
                        }
                    }
                } catch(e:Exception) {
                    rejected=e is RoomError && e.status==401
                }
                synchronized(this@ChatSession){
                    if(client.value!==next) return@launch
                    state.value=state.value.copy(connected=false,typing="")
                    offline.value=true
                    verify=next.id!="host" && next.ticket.isNotEmpty()
                    if(rejected && !verify && next.id!="host"){
                        drop(next)
                        notice.value="revoked"
                        return@launch
                    }
                    if(verify && !next.tunneled && stopDiscovery==null)stopDiscovery=discover(c){found->
                        candidates.value=found
                        if(found.isNotEmpty())retry.trySend(Unit)
                    }
                }
                val wait=1000L shl failures.coerceAtMost(4)
                if(verify)withTimeoutOrNull(wait){retry.receive()} else delay(wait)
                failures++
            }
        }
    }
    private fun disconnect(stopService:Boolean=true){
        stopSearch()
        offline.value=false
        savedFiles.value=emptyMap()
        automatic.value=emptySet()
        events?.cancel()
        events=null
        client.value?.let(RoomAudio::detach)
        client.value?.stopEvents()
        client.value=null
        state.value=RoomState()
        context?.let {read(it);if(stopService && !LanSession.active())it.stopService(Intent(it,ChatService::class.java))}
        context=null
    }
    val client=MutableStateFlow<RoomClient?>(null)
    val invitation=MutableStateFlow("")
    @Volatile private var room:LanRoom?=null

    private fun detachServer(){
        unpublish?.invoke()
        unpublish=null
        room?.close()
        room=null
        invitation.value=""
    }
    private fun bind(c:Context,ip:String,name:String,port:Int,kind:String,restoring:Boolean,publicUrl:String){
        val vault=RoomVault.get(c,slot)
        val folder=File(vault.root,"files")
        val next=LanRoom(ip,folder,c.assets.open("chat.html").use {it.readBytes()},port,vault,publicUrl)
        next.onEnd={token->
            synchronized(this@ChatSession){
                if(room!==next || !next.isAdmin(token))false else {stopHost();true}
            }
        }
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
            val theme=resolveTheme(settings.themeMode,c.resources.configuration.uiMode and 48 == 32)
            JSONObject().put("lang",stringsFor(settings.language).language).put("dark",theme.dark)
                .put("accent","#%06X".format(accent.toArgb() and 0xffffff))
                .put("ink","#%06X".format(accent.foreground().toArgb() and 0xffffff))
                .put("glass",theme.blur).put("amoled",settings.themeMode=="amoled").put("system",settings.systemFont).toString()
        }
        try {
            if(kind=="ended")next.serveEnded() else next.start(name)
            vault.write("profile",JSONObject().put("mode",kind).put("ip",ip).put("tunnel",publicUrl)
                .put("port",java.net.URI(next.url).port).put("name",name))
        }catch(e:Exception){next.close();throw e}
        room=next
        mode.value=kind
        tunnel.value=publicUrl
        hostPort.value=java.net.URI(next.url).port
        if(publicUrl.isEmpty())unpublish=advertise(c,next.url)
        if(kind!="ended"){
            invitation.value=next.code
            observe(c,RoomClient(next.url,next.host,"host"),restoring)
        }
    }
    @Synchronized fun host(c:Context,ip:String,name:String,port:Int,publicUrl:String="") {
        check(client.value==null)
        if(publicUrl.isEmpty())require(localAddress(ip))
        else require(tunnelOrigin(publicUrl)==publicUrl && port!=0)
        val vault=RoomVault.get(c,slot)
        val old=vault.read("profile")
        check(old==null || old.getString("mode")=="ended")
        if(port==SettingsRepository.get(c).settings.value.port)throw java.net.BindException()
        detachServer()
        bind(c,if(publicUrl.isEmpty())ip else "127.0.0.1",name,port,"host",false,publicUrl)
    }
    // Called by the foreground service on start and while waiting for LAN after boot.
    @Synchronized fun restore(c:Context):Boolean {
        if(client.value?.id?.let {it!="host"}==true){
            if(offline.value)retry.trySend(Unit)
            return true
        }
        if(room?.tunnel?.isNotEmpty()==true)return true
        val ips=Network.ipv4Addresses(true).filter(::localAddress)
        if(room?.ip in ips)return true
        if(room!=null){detachServer();disconnect(false)}
        val vault=RoomVault.get(c,slot)
        val data=vault.read("profile") ?: return false
        val kind=data.getString("mode")
        tunnel.value=data.optString("tunnel")
        hostPort.value=data.optInt("port")
        mode.value=kind
        if(kind=="paused")return false
        if(kind=="guest"){
            observe(c,RoomClient(data.getString("origin"),data.getString("token"),data.getString("id"),data.getString("ticket"),data.optString("exit")),true)
            return true
        }
        if(kind=="ended"){
            vault.remove("room")
            File(vault.root,"files").deleteRecursively()
        }
        if(tunnel.value.isNotEmpty()){
            // Keep the configured port stable. cloudflared cannot follow a random fallback.
            bind(c,"127.0.0.1",data.optString("name"),data.getInt("port"),kind,true,tunnel.value)
            return true
        }
        val ip=data.optString("ip").takeIf {it in ips} ?: ips.firstOrNull() ?: return true
        val port=data.getInt("port")
        val requested=if(port==SettingsRepository.get(c).settings.value.port)0 else port
        try{bind(c,ip,data.optString("name"),requested,kind,true,"")}
        catch(_:java.net.BindException){bind(c,ip,data.optString("name"),0,kind,true,"")}
        return true
    }
    fun checkTunnel():Boolean {
        val active=room ?: return false
        return active.tunnel.isNotEmpty() && RoomClient(active.tunnel).checkTunnel(active.epoch) && active===room
    }
    @Synchronized fun invite(){invitation.value=room?.invite().orEmpty()}
    @Synchronized fun pause(c:Context){
        val vault=RoomVault.get(c,slot)
        val profile=requireNotNull(vault.read("profile"))
        check(profile.getString("mode")=="host")
        vault.write("profile",profile.put("mode","paused"))
        mode.value="paused"
        detachServer()
        disconnect()
        if(!LanSession.active())c.stopService(Intent(c,ChatService::class.java))
    }
    @Synchronized fun resumeHost(c:Context,port:Int?=null,publicUrl:String=tunnel.value){
        val vault=RoomVault.get(c,slot)
        val profile=requireNotNull(vault.read("profile"))
        check(profile.getString("mode")=="paused")
        require(publicUrl.isEmpty() || tunnelOrigin(publicUrl)==publicUrl)
        profile.put("tunnel",publicUrl)
        if(port!=null){
            if(port==SettingsRepository.get(c).settings.value.port)throw java.net.BindException()
            profile.put("port",port)
        }
        vault.write("profile",profile.put("mode","host"))
        tunnel.value=publicUrl
        mode.value="host"
        c.startForegroundService(Intent(c,ChatService::class.java))
    }
    @Synchronized fun stopHost() {
        val current=room ?: return
        val c=context ?: return
        val vault=RoomVault.get(c,slot)
        val profile=requireNotNull(vault.read("profile"))
        check(profile.getString("mode")=="host")
        // A status-only listener lets offline members learn of dissolution.
        vault.write("profile",profile.put("mode","ended").put("name",""))
        mode.value="ended"
        invitation.value=""
        disconnect(false)
        current.end()
    }
    @Synchronized fun stopResponder(c:Context){
        if(mode.value!="ended")return
        detachServer()
        RoomVault.get(c,slot).remove("profile")
        mode.value=""
        if(!LanSession.active())c.stopService(Intent(c,ChatService::class.java))
    }
    @Synchronized fun join(c:Context,next:RoomClient) {
        val vault=RoomVault.get(c,slot)
        check(client.value==null && vault.read("profile")?.getString("mode") in listOf(null,"ended"))
        detachServer()
        vault.write("profile",next.profile())
        mode.value="guest"
        observe(c,next)
    }
    @Synchronized fun drop(current:RoomClient) {
        if(client.value===current && room==null) {
            context?.let {RoomVault.get(it,slot).remove("profile")}
            mode.value=""
            disconnect()
        }
    }
}
