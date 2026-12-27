package com.neoxr.notify.server

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Semaphore

internal const val CHAT_PIN_LIMIT=5
internal const val FILE_LIMIT=5L*1024*1024*1024
private const val HEARTBEAT_MS=5000L
internal const val SESSION_GRACE_MS=30*60_000L
internal const val CHUNK_SIZE=512*1024
internal fun writeStatus(error:IOException):Int =
    if(generateSequence<Throwable>(error){it.cause}.any {
        it.message.orEmpty().contains("ENOSPC") || it.message.orEmpty().contains("No space left on device",true)
    }) 507 else 500

internal const val ROOM_LIMIT=2*FILE_LIMIT
internal const val ROOM_MEMBER_LIMIT=250
internal const val ROOM_ALPHABET="ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
internal fun localAddress(ip:String):Boolean {
    val n=ip.split('.').map { it.toIntOrNull()?.takeIf { v -> v in 0..255 && v.toString()==it } ?: return false }
    return n.size==4 && (n[0]==10 || n[0]==192 && n[1]==168 || n[0]==172 && n[1] in 16..31)
}

internal fun parseRoomPort(raw:String,automatic:Boolean=false):Int? {
    if(automatic && raw.isEmpty()) return 0
    if(raw.length !in 4..5 || raw.first()=='0' || raw.any {it !in '0'..'9'})return null
    return raw.toInt().takeIf {it in 1024..65535}
}

internal class LanRoom @JvmOverloads constructor(val ip:String,private val folder:File,private val page:ByteArray,port:Int=0,private val store:RoomStorage?=null,val tunnel:String=""):Closeable {
    init {require(tunnel.isEmpty() || (ip=="127.0.0.1" && tunnelOrigin(tunnel)==tunnel))}
    init {require(port==0 || port in 1024..65535)}
    private val server=WebhookServer(port,"/",""){WebhookResult(404,"")}.apply {room=this@LanRoom}
    private val random=SecureRandom()
    private val avatars=mutableMapOf<String,String>()
    private val sessions=mutableMapOf<String,Pair<String,String>>()
    private val attempts=mutableMapOf<String,Pair<Long,Int>>()
    var font: (String)->ByteArray = {byteArrayOf()}
    internal var quotaBytes=ROOM_LIMIT
    var thumbnail:(File,String)->ByteArray? = {_,_->null}
    private val previews=object:LinkedHashMap<String,ByteArray>(12,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,ByteArray>?)=size>12
    }
    var resource: (String)->ByteArray = {byteArrayOf()}
    var clock:()->Long = {System.nanoTime()/1_000_000L}
    var style: ()->String = {"{}"}
    private var serial=0L
    private var contentVersion=0L
    private val hiddenThrough=mutableMapOf<String,Long>()
    private data class Partial(val key:String,val file:File,val size:Long,var touched:Long,var pending:JSONObject?=null)
    // Ignore late slices even if cancellation arrived before the first slice.
    private val cancelled=linkedMapOf<Pair<String,String>,Long>()
    private val partials=mutableMapOf<String,Partial>()
    private fun discard(token:String) {
        partials.remove(token)?.file?.delete()
    }
    // Unfinished uploads are not delivered files. Account only for bytes already staged.
    private var inFlight=0L
    private fun fits(size:Long,except:String?=null):Boolean =
        total + inFlight + size + partials.entries.sumOf {if(it.key==except)0L else it.value.file.length()} <= quotaBytes
    private fun reserve(size:Long,except:String?=null):Boolean {
        if(fits(size,except))return true
        if(store==null || size>quotaBytes)return false
        // Do not evict history for a request that cannot fit even in an empty room.
        val reclaimable=history.sumOf {if(it.optBoolean("pinned"))0L else it.optLong("size")}
        // Stage first. A cancelled or failed upload must not erase earlier files.
        return fits(size-reclaimable,except)
    }
    private fun expireIdle(){
        val now=clock()
        // An open TCP socket can outlive Wi-Fi. Expire only its presence, never the trusted session.
        if(store!=null && listeners.values.removeAll { stream ->
            val stale=stream.token!=host && if(stream.heartbeat) now-stream.ack>=3*HEARTBEAT_MS
                else now-(lastSeen[stream.token] ?: stream.ack)>=50000L
            if(stale)runCatching {stream.socket.close()}
            stale
        })changed()
        if(tunnelSeen.entries.removeAll {now-it.value>=20000L})changed()
        cancelled.entries.removeAll {it.value<=now}
        partials.filterValues {now-it.touched>120_000}.keys.forEach(::discard)
        if(store==null)lastSeen.filterValues {now-it>SESSION_GRACE_MS}.keys.forEach(::leave)
    }
    // Explicit recalls only. Local hides and quota eviction must never erase recipients' downloads.
    private val recalled=ArrayDeque<String>()
    private fun recall(id:String){
        recalled.addLast(id)
        if(recalled.size>512)recalled.removeFirst()
        previews.remove(id)
        tickets.entries.removeAll {it.value.file==id}
        File(folder,id).delete()
    }
    private val history=ArrayDeque<JSONObject>()
    private val monitor=java.lang.Object()
    private val streams=Semaphore(ROOM_MEMBER_LIMIT+1)
    private data class Ticket(val session:String,val file:String,val ip:String,val preview:Boolean,val until:Long)
    private val tickets=linkedMapOf<String,Ticket>()
    private val downloads=Semaphore(3,true)
    private val uploads=Semaphore(2,true)
    private val thumbnails=Semaphore(2,true)

    // Called under monitor. Rebuild only this active room and retire missing attachments.
    private fun ensureFolder():Boolean {
        if(stopped || retired)return false
        if(folder.isDirectory)return true
        if(!folder.mkdirs() && !folder.isDirectory)return false
        partials.clear()
        previews.clear()
        if(history.removeAll {it.has("size")}){
            total=0
            contentVersion++
            changed()
        }
        return true
    }
    private val typing=mutableMapOf<String,Long>()
    private val lastSeen=mutableMapOf<String,Long>()
    private var revision=0L
    private val admins=mutableSetOf("host")
    private val muted=mutableSetOf<String>()
    private val deviceTypes=mutableMapOf<String,String>()
    private val addresses=mutableMapOf<String,String>()
    private val blocked=mutableSetOf<String>()
    private val hidden=mutableMapOf<String,MutableSet<String>>()
    private val readThrough=mutableMapOf<String,Long>()
    private val palette=mutableMapOf("host" to 0)
    private var locked=false
    @Volatile private var limit=100
    private fun canPost(id:String)=id in admins || (!locked && id !in muted)
    private class Listener(val token:String,val socket:Socket,val heartbeat:Boolean,var ack:Long)
    private val listeners=mutableMapOf<String,Listener>()
    private val tunnelSeen=mutableMapOf<String,Long>()
    val epoch=UUID.randomUUID().toString()
    private fun online(token:String)=token==host || token in tunnelSeen || listeners.values.any {it.token==token}
    private fun members()=JSONArray(sessions.map {(token,user)->
        val (id,name)=user
        JSONObject().put("id",id).put("name",name).put("avatar",avatars[id]).put("admin",id in admins).put("muted",id in muted)
            .put("color",palette[id]).put("read",readThrough[id] ?: 0L)
            .put("online",online(token)).put("device",deviceTypes[id] ?: "Android")
    })
    private fun action(token:String,data:JSONObject):Int=synchronized(monitor) {
        val actor=sessions[token]?.first ?: return 401
        val key=data.optString("id")
        val op=data.optString("op")
        when(op){
            "profile" -> {
                val name=data.optString("name").trim()
                if(name.length !in 1..32 || name.any {it.isISOControl()})return 400
                if(sessions.values.any {it.first!=actor && it.second.equals(name,true)})return 422
                val photo=data.optString("avatar")
                if(photo.isNotEmpty() && (photo.length>12000 || !photo.matches(Regex("data:image/jpeg;base64,/9j/[A-Za-z0-9+/]+=*"))))return 400
                if(photo.isEmpty())avatars.remove(actor) else avatars[actor]=photo
                sessions[token]=actor to name
                // Keep the most recent name available after the author leaves.
                history.forEach { if(it.optBoolean("pinned") && it.optString("sender")==actor)it.put("name",name) }
            }
            "limit" -> {
                if(actor!="host")return 403
                val mb=key.toIntOrNull() ?: return 400
                if(mb !in 1..5120)return 400
                limit=mb
            }
            "ping" -> {
                listeners[key]?.takeIf {it.token==token && it.heartbeat}?.ack=clock()
                return 200
            }
            "read" -> {
                val seq=history.find {it.getString("id")==key}?.getLong("seq") ?: return 404
                if(seq>(readThrough[actor] ?: 0L)){readThrough[actor]=seq;changed(true)}
                return 200
            }
            "lock" -> {
                if(actor !in admins) return 403
                locked=data.optBoolean("value")
                typing.clear()
            }
            "pin" -> {
                if(actor !in admins)return 403
                val row=history.find {it.optString("id")==key && !it.has("kind")} ?: return 404
                if(data.optBoolean("value")){
                    if(!row.optBoolean("pinned") && history.count {it.optBoolean("pinned")}>=CHAT_PIN_LIMIT)return 409
                    sessions.values.find {it.first==row.optString("sender")}?.let {row.put("name",it.second)}
                    row.put("pinned",true)
                }else row.remove("pinned")
            }
            "kick","revoke","mute","promote" -> {
                val target=sessions.entries.find {it.value.first==key} ?: return 404
                if(actor !in admins || key=="host" || actor==key || (actor!="host" && (key in admins || op=="promote"))) return 403
                val enabled=data.optBoolean("value")
                when(op){
                    "revoke" -> {leave(target.key,op,sessions.getValue(token).second);code=""}
                    "kick" -> {
                        addresses[target.key]?.let { blocked.add(it) }
                        leave(target.key,op,sessions.getValue(token).second)
                        code=""
                    }
                    "mute" -> {
                        if(key in admins) return 403
                        if(enabled) muted.add(key) else muted.remove(key)
                        typing.remove(key)
                    }
                    else -> if(enabled){admins.add(key);muted.remove(key)}else admins.remove(key)
                }
            }
            "finishUpload" -> {
                if(history.any {it.optString("upload")==key && it.optString("sender")==actor && it.has("upload")})return 200
                if(!canPost(actor))return 403
                val part=partials[token]?.takeIf {it.key==key} ?: return 409
                val row=part.pending ?: return 409
                if(part.file.length()!=part.size)return 409
                publish(token,part,row)
                return 200
            }
            "cancelUpload" -> {
                if(!key.matches(Regex("[a-f0-9]{32}")))return 400
                if(cancelled.size>=128)cancelled.remove(cancelled.keys.first())
                cancelled[token to key]=clock()+120000L
                if(partials[token]?.key==key) discard(token)
                return 200
            }
            "delete","hide","deleteMany","hideMany" -> {
                val ids=if(op.endsWith("Many")){
                    val list=data.optJSONArray("ids") ?: return 400
                    if(list.length() !in 1..100)return 400
                    (0 until list.length()).map {list.optString(it)}.toSet()
                } else setOf(key)
                val messages=history.filter {it.getString("id") in ids && !it.has("kind")}
                if(messages.size!=ids.size)return 404
                if(op.startsWith("hide"))hidden.getOrPut(token){mutableSetOf()}.addAll(ids)
                else {
                    if(actor !in admins && messages.any {it.getString("sender")!=actor})return 403
                    for(msg in messages){
                        history.remove(msg)
                        if(msg.has("size")){
                            total-=msg.getLong("size")
                            val fileId=msg.getString("id")
                            recall(fileId)
                        }
                    }
                }
            }
            else -> return 400
        }
        contentVersion++
        changed(true)
        200
    }
    private fun changed(save:Boolean=false){
        if(save)persist()
        revision++
        monitor.notifyAll()
    }
    private fun presence(user:Pair<String,String>,kind:String,actor:String?=null) {
        record(JSONObject().put("id",UUID.randomUUID().toString()).put("sender",user.first)
            .put("name",user.second).put("actor",actor).put("kind",kind).put("at",System.currentTimeMillis()))
    }
    private fun leave(token:String,kind:String="leave",actor:String?=null){
        discard(token)
        hiddenThrough.remove(token)
        tunnelSeen.remove(token)
        lastSeen.remove(token)
        hidden.remove(token)
        addresses.remove(token)
        // Keep the short-lived handle distinguishable from a forged URL.
        // It no longer resolves to any session (HTTP 401).
        tickets.entries.filter {it.value.session==token}.forEach {it.setValue(it.value.copy(session=""))}
        sessions.remove(token)?.let {
            avatars.remove(it.first)
            val id=it.first
            deviceTypes.remove(id)
            typing.remove(id)
            admins.remove(id);muted.remove(id);palette.remove(id);readThrough.remove(id)
            presence(it,kind,actor)
        }
    }
    private var total=0L
    private var expires=0L
    @Volatile private var stopped=false
    @Volatile var code=""
        private set
    private var identity=UUID.randomUUID().toString()
    @Volatile private var retired=false
    var host=UUID.randomUUID().toString()
        private set
    private fun persist(){
        if(store==null || stopped || retired)return
        val devices=JSONArray()
        for((token,user) in sessions){
            val id=user.first
            devices.put(JSONObject().put("key",token).put("id",id).put("name",user.second).put("avatar",avatars[id]).put("device",deviceTypes[id] ?: "Android")
                .put("color",palette[id]).put("admin",id in admins).put("muted",id in muted)
                .put("read",readThrough[id] ?: 0L).put("address",addresses[token])
                .put("cutoff",hiddenThrough[token] ?: 0L).put("hidden",JSONArray(hidden[token].orEmpty())))
        }
        store.write("room",JSONObject().put("identity",identity).put("serial",serial)
            .put("locked",locked).put("limit",limit).put("blocked",JSONArray(blocked))
            .put("recalled",JSONArray(recalled.toList())).put("devices",devices).put("rows",JSONArray(history.toList())))
    }
    private fun restore(data:JSONObject){
        identity=data.getString("identity")
        serial=data.getLong("serial")
        locked=data.getBoolean("locked")
        limit=data.getInt("limit")
        data.optJSONArray("recalled")?.let {ids->repeat(ids.length()){recalled.addLast(ids.getString(it))}}
        val deny=data.getJSONArray("blocked")
        repeat(deny.length()){blocked.add(deny.getString(it))}
        val devices=data.getJSONArray("devices")
        repeat(devices.length()){
            val d=devices.getJSONObject(it)
            val id=d.getString("id")
            val token=d.getString("key")
            if(id=="host")host=token
            sessions[token]=id to d.getString("name")
            if(d.has("avatar"))avatars[id]=d.getString("avatar")
            deviceTypes[id]=d.getString("device")
            palette[id]=d.getInt("color")
            if(d.getBoolean("admin"))admins.add(id)
            if(d.getBoolean("muted"))muted.add(id)
            readThrough[id]=d.getLong("read")
            if(d.has("address"))addresses[token]=d.getString("address")
            hiddenThrough[token]=d.getLong("cutoff")
            val ids=d.getJSONArray("hidden")
            hidden[token]=MutableList(ids.length()){i->ids.getString(i)}.toMutableSet()
        }
        check(host in sessions)
        val rows=data.getJSONArray("rows")
        val keep=mutableSetOf<String>()
        repeat(rows.length()){
            val row=rows.getJSONObject(it)
            if(row.has("size")){
                val file=File(folder,row.getString("id"))
                if(!file.isFile || file.length()!=row.getLong("size"))return@repeat
                keep.add(file.name)
                total+=file.length()
            }
            history.addLast(row)
        }
        folder.listFiles()?.filterNot {it.name in keep}?.forEach {it.delete()}
    }
    // Only encrypted tickets leave the host for durable browser storage.
    private fun credentials(token:String,device:String):JSONObject {
        val result=JSONObject().put("token",token).put("id",sessions.getValue(token).first)
        if(store!=null){
            result.put("ticket",store.seal(JSONObject().put("room",identity).put("token",token).put("device",device)))
            // Offline leave can only remove this membership, never resume it.
            result.put("exit",store.seal(JSONObject().put("room",identity).put("device","exit").put("id",sessions.getValue(token).first)))
        }
        return result
    }
    private fun resume(data:JSONObject):Pair<Int,String> = synchronized(monitor){
        val ticket=runCatching {store?.open(data.getString("ticket"))}.getOrNull() ?: return 404 to "{}"
        if(ticket.optString("device")=="exit")return 403 to "{}"
        val token=ticket.getString("token")
        val status=when {
            retired || ticket.getString("room")!=identity -> 410
            token !in sessions -> 401
            else -> 200
        }
        if(ticket.getString("device")=="android"){
            val nonce=data.optString("nonce")
            if(nonce.length!=36)return 400 to "{}"
            return 200 to JSONObject().put("status",status).put("proof",roomProof(token,nonce,status)).toString()
        }
        if(status!=200)return status to "{}"
        200 to credentials(token,"web").toString()
    }
    var onEnd:((String)->Boolean)?=null
    fun isAdmin(token:String):Boolean=synchronized(monitor){
        !stopped && !retired && sessions[token]?.first in admins
    }
    fun serveEnded(){
        retired=true
        server.start()
    }
    fun end(){
        synchronized(monitor){
            retired=true
            sessions.clear()
            host=""
            addresses.clear()
            hidden.clear()
            hiddenThrough.clear()
            lastSeen.clear()
            admins.clear()
            muted.clear()
            blocked.clear()
            deviceTypes.clear()
            palette.clear()
            cancelled.clear()
            typing.clear()
            readThrough.clear()
            listeners.clear()
            tickets.clear()
            history.clear()
            previews.clear()
            partials.clear()
            code=""
            store?.remove("room")
            monitor.notifyAll()
        }
        check(folder.deleteRecursively())
    }
    val url get()="http://$ip:${server.boundPort}"
    fun start(name:String) {
        require(folder.mkdirs() || folder.isDirectory)
        val saved=store?.read("room")
        if(saved!=null)restore(saved) else sessions[host]="host" to name.take(32)
        if(saved==null)invite()
        server.start()
        synchronized(monitor){persist()}
    }
    fun invite():String=synchronized(monitor) {
        code=buildString {repeat(6){append(ROOM_ALPHABET[random.nextInt(32)])}}
        expires=System.currentTimeMillis()+300000
        changed()
        code
    }
    override fun close() {
        stopped=true
        server.stop()
        synchronized(monitor) {sessions.clear();history.clear();monitor.notifyAll()}
        if(store==null)folder.deleteRecursively()
    }

    private fun record(row:JSONObject)=synchronized(monitor) {
        check(!stopped)
        typing.remove(row.getString("sender"))
        row.put("color",palette[row.optString("sender")] ?: 0)
        if(row.optString("sender") in admins)row.put("admin",true)
        history.addLast(row.put("seq",++serial))
        contentVersion++
        while(history.size>100 || (store!=null && total>quotaBytes && history.isNotEmpty())) {
            val old=history.firstOrNull {!it.optBoolean("pinned")} ?: break
            history.remove(old)
            hidden.values.forEach {it.remove(old.getString("id"))}
            if(old.has("size")) {
                previews.remove(old.getString("id"))
                total-=old.getLong("size")
                File(folder,old.getString("id")).delete()
            }
        }
        changed(true)
    }

    private fun join(ip:String,data:JSONObject):Pair<Int,String> = synchronized(monitor) {
        if(retired || stopped)return 410 to "{}"
        val now=System.currentTimeMillis()
        expireIdle()
        if(ip in blocked)return 403 to "{}"
        attempts.entries.removeAll {now-it.value.first>=60000}
        val previous=attempts[ip] ?: (now to 0)
        if(previous.second>=8 || attempts.size>=ROOM_MEMBER_LIMIT*2) return 429 to "{}"
        attempts[ip]=previous.first to previous.second+1
        if(code.isEmpty() || now>=expires || data.optString("code")!=code) return 401 to "{}"
        if(sessions.size>=ROOM_MEMBER_LIMIT) return 409 to "{}"
        val name=data.optString("name").trim().take(32)
        if(sessions.values.any {it.second.equals(name,true)}) return 422 to "{}"
        if(name.isEmpty()) return 400 to "{}"
        val token=UUID.randomUUID().toString()
        val id=UUID.randomUUID().toString()
        deviceTypes[id]=if(data.optBoolean("android"))"Android" else "Web"
        addresses[token]=ip
        palette[id]=(1..6).minBy {color -> palette.values.count {it==color}}
        sessions[token]=id to name
        code=""
        lastSeen[token]=clock()
        presence(id to name,"join")
        200 to credentials(token,if(data.optBoolean("android"))"android" else "web").toString()
    }

    // Called under monitor. Both transports use identical history visibility and permissions.
    private fun snapshot(token:String,includeMessages:Boolean):JSONObject {
        val data=JSONObject().put("members",members()).put("locked",locked).put("limit",limit)
        if(includeMessages){
            val cutoff=hiddenThrough[token] ?: 0L
            data.put("messages",JSONArray(history.filter {it.getLong("seq")>cutoff && it.optString("id") !in hidden[token].orEmpty()}))
            if(recalled.isNotEmpty())data.put("recalled",JSONArray(recalled.toList()))
        }
        val peer=sessions.values.firstOrNull {it.first in typing && it!=sessions[token]}
        return data.put("typing",peer?.second.orEmpty())
            .put("people",if(store==null)sessions.size else sessions.keys.count(::online))
            .put("invited",code.isNotBlank() && System.currentTimeMillis()<expires)
    }

    // Finite responses work even through tunnels that buffer streaming HTTP.
    private fun sync(token:String,cursor:String):JSONObject?=synchronized(monitor){
        if(token !in sessions || stopped)return null
        if(tunnelSeen.put(token,clock())==null)changed()
        fun current()="$epoch/$revision/$contentVersion"
        if(cursor==current())monitor.wait(if(typing.isEmpty())7000L else 1800L)
        if(stopped || token !in sessions)return null
        val now=System.currentTimeMillis()
        if(typing.entries.removeAll {it.value<=now})changed()
        if(code.isNotBlank() && expires<=now){code="";changed()}
        if(cursor==current())return JSONObject().put("cursor",cursor)
        val full=!cursor.startsWith("$epoch/") || cursor.substringAfterLast('/')!=contentVersion.toString()
        snapshot(token,full).put("cursor",current())
    }

    private fun events(id:String,listener:Listener,out:OutputStream) {
        val token=listener.token
        var nextBeat=clock()+HEARTBEAT_MS
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").toByteArray())
        var seen=-1L
        var sentVersion=-1L
        var lastRecall:String?=null
        while(!stopped) {
            val packet=synchronized(monitor) {
                if(seen==revision && id in listeners){
                    val idle=if(typing.isEmpty()) 15000L else 1800L
                    val wait=when {
                        listener.heartbeat -> minOf(idle,nextBeat-clock())
                        store!=null && (tunnelSeen.isNotEmpty() || listeners.values.any {it.token!=host}) -> minOf(idle,HEARTBEAT_MS)
                        else -> idle
                    }
                    if(wait>0)monitor.wait(wait)
                }
                if(stopped) return
                val now=System.currentTimeMillis()
                expireIdle()
                if(typing.entries.removeAll {it.value<=now}) changed()
                if(code.isNotBlank() && expires<=now){code="";changed()}
                if(stopped || token !in sessions || id !in listeners) return
                val beat=if(listener.heartbeat && clock()>=nextBeat){
                    nextBeat=clock()+HEARTBEAT_MS
                    JSONObject().put("heartbeat",id).toString()
                }else ""
                if(seen==revision) beat else {
                    val prefix=if(beat.isEmpty()) "" else beat+"\n"
                    seen=revision
                    val data=snapshot(token,sentVersion!=contentVersion)
                    if(lastRecall==recalled.lastOrNull())data.remove("recalled")
                    lastRecall=recalled.lastOrNull()
                    sentVersion=contentVersion
                    prefix+data.toString()
                }
            }
            out.write((packet+"\n").toByteArray())
            out.flush()
        }
    }

    fun serve(socket:Socket,method:String,path:String,h:Map<String,String>,input:InputStream,out:OutputStream) {
        fun header(status:Int,length:Long,type:String,extra:String="") {
            val text="HTTP/1.1 $status ${when(status){200->"OK";202->"Accepted";206->"Partial Content";else->"Error"}}\r\nContent-Length: $length\r\nContent-Type: $type\r\n"+
                "Cache-Control: no-store, no-transform\r\nX-Notify-Length: $length\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n"+
                "Content-Security-Policy: default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' blob: data:; media-src 'self' blob:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n"+
                extra+"Connection: close\r\n\r\n"
            out.write(text.toByteArray())
        }
        fun reply(status:Int,value:String="{}") {
            val bytes=value.toByteArray()
            header(status,bytes.size.toLong(),"application/json")
            out.write(bytes)
        }
        val remote=roomPeer(socket.inetAddress.hostAddress ?: return reply(403),url,tunnel,h) ?: return reply(403)
        val forwarded=h.containsKey("cf-connecting-ip")
        val decoded=if("transfer-encoding" in h){
            if(!forwarded || method!="POST" || "content-length" in h ||
                !h["transfer-encoding"].equals("chunked",true))return reply(403)
            val cap=if(path=="/file" && "x-upload" in h)CHUNK_SIZE else 262144
            runCatching {tunnelBody(input,cap)}.getOrElse {return reply(400)}
        }else null
        if(forwarded && method=="GET" && path=="/tunnel")return reply(200,JSONObject().put("epoch",epoch).toString())
        if(forwarded && path=="/events")return reply(404)
        if(method=="GET" && path=="/") {
            header(200,page.size.toLong(),"text/html; charset=utf-8")
            out.write(page)
            return
        }
        if(method=="GET" && path=="/style") return reply(200,style())
        if(method=="GET" && path in setOf("/regular.ttf","/bold.ttf","/OFL.txt")){
            val bytes=font(path)
            header(200,bytes.size.toLong(),if(path.endsWith("txt")) "text/plain" else "font/ttf")
            out.write(bytes)
            return
        }
        if(method=="GET" && path in setOf("/plyr/plyr.min.js","/plyr/plyr.css","/plyr/plyr.svg","/plyr/LICENSE.md")){
            val bytes=resource(path.drop(1))
            val type=when(path.substringAfterLast('.')){
                "js" -> "application/javascript"
                "css" -> "text/css"
                "svg" -> "image/svg+xml"
                else -> "text/plain"
            }
            header(200,bytes.size.toLong(),type)
            out.write(bytes)
            return
        }
        val length=decoded?.size ?: h["content-length"]?.toIntOrNull() ?: 0
        if(length !in 0..(200*1048576)) return reply(413)
        fun json():JSONObject?=runCatching {
            require(length in 1..262144 && h["content-type"]?.startsWith("application/json")==true)
            val bytes=decoded ?: ByteArray(length).also {DataInputStream(input).readFully(it)}
            JSONObject(bytes.decodeToString())
        }.getOrNull()
        if(path=="/depart" && method=="POST"){
            val data=json() ?: return reply(400)
            val exit=runCatching {store?.open(data.getString("exit"))}.getOrNull() ?: return reply(404)
            if(exit.optString("device")!="exit")return reply(403)
            synchronized(monitor){
                if(!retired && exit.getString("room")==identity){
                    val key=sessions.entries.find {it.value.first==exit.getString("id")}?.key
                    if(key!=null && key!=host)leave(key)
                }
            }
            return reply(200)
        }
        if(path=="/resume" && method=="POST"){
            val data=json() ?: return reply(400)
            val result=resume(data)
            // Older web clients retry 404 forever. Discovery probes still need an unknown-host response.
            if(result.first==404 && !data.has("nonce")){
                header(401,2,"application/json","X-Notify-Session: expired\r\n")
                out.write("{}".toByteArray())
                return
            }
            return reply(result.first,result.second)
        }
        if(path=="/join" && method=="POST") {
            val result=join(remote,json() ?: return reply(400))
            return reply(result.first,result.second)
        }
        // Consume bounded request bodies even when the transfer queue is busy. Closing a
        // socket with an unread body can reset the connection before the client sees HTTP status.
        val chunk=if(path=="/file" && method=="POST" && h.containsKey("x-upload")){
            if(length !in 1..CHUNK_SIZE)return reply(413)
            socket.soTimeout=60000
            decoded ?: ByteArray(length).also {DataInputStream(input).readFully(it)}
        } else null
        // Browsers cannot set Authorization on native downloads or on video range requests.
        val ticket=if(method=="GET" && path.startsWith("/stream/")){
            synchronized(monitor){tickets[path.removePrefix("/stream/")]?.takeIf {it.ip==remote && it.until>clock()}}
                ?: return reply(403)
        }else null
        val token=ticket?.session ?: h["authorization"]?.removePrefix("Bearer ") ?: return reply(401)
        val user=synchronized(monitor){
            expireIdle()
            sessions[token]?.also {
                if(token!=host){
                    lastSeen[token]=clock()
                    addresses[token]=remote
                }
            }
        } ?: return reply(401)
        if(path=="/sync" && method=="POST" && forwarded){
            val cursor=json()?.optString("cursor") ?: return reply(400)
            if(!streams.tryAcquire())return reply(503)
            val data=try {sync(token,cursor)}finally {streams.release()}
            return if(data==null)reply(401) else reply(200,data.toString())
        }
        if(path=="/ticket" && method=="POST"){
            val data=json() ?: return reply(400)
            val id=data.optString("id")
            val preview=data.optBoolean("preview")
            val handle=UUID.randomUUID().toString()
            synchronized(monitor){
                val row=history.find {it.has("size") && it.optString("id")==id} ?: return reply(404)
                if(preview && row.optString("type")=="application/octet-stream")return reply(403)
                if(!preview && !row.optBoolean("download",true))return reply(403)
                tickets.entries.removeAll {it.value.until<=clock()}
                if(tickets.size>=512)tickets.remove(tickets.keys.first())
                tickets[handle]=Ticket(token,id,remote,preview,clock()+if(preview)1800000L else 120000L)
            }
            return reply(200,JSONObject().put("url","/stream/"+handle).toString())
        }
        if(path=="/events" && method=="GET") {
            if(!streams.tryAcquire()) return reply(503)
            val id=UUID.randomUUID().toString()
            val listener=Listener(token,socket,store!=null && token!=host && h["x-presence"]=="1",clock())
            synchronized(monitor){
                val wasOnline=online(token)
                listeners[id]=listener
                if(store!=null && !wasOnline)changed()
            }
            try {events(id,listener,out)} finally {
                synchronized(monitor){
                    if(listeners.remove(id)!=null && store!=null && !online(token))changed()
                }
                streams.release()
            }
            return
        }
        if(path=="/leave" && method=="POST" && token!=host) {
            synchronized(monitor){leave(token)}
            return reply(200)
        }
        if(method=="POST" && path=="/action"){
            val command=json() ?: return reply(400)
            if(command.optString("op")=="end"){
                if(!isAdmin(token))return reply(403)
                val accepted=onEnd?.invoke(token) ?: run {end();true}
                return reply(if(accepted)200 else 403)
            }
            return reply(action(token,command))
        }
        if(method=="POST" && path in setOf("/edit","/message","/file","/typing") && !synchronized(monitor){canPost(user.first)})return reply(403)
        if(method=="POST" && path=="/clear"){
            val all=json()?.optBoolean("all") ?: return reply(400)
            if(all && token!=host) return reply(403)
            synchronized(monitor){
                if(all){
                    history.forEach {
                        if(it.has("size")) {
                            recall(it.getString("id"))
                            total-=it.getLong("size")
                        }
                    }
                    previews.clear()
                    history.clear()
                    hidden.clear()
                    partials.keys.toList().forEach(::discard)
                } else hiddenThrough[token]=serial
                contentVersion++
                changed(true)
            }
            return reply(200)
        }
        if(method=="POST" && path=="/edit"){
            val data=json() ?: return reply(400)
            val text=data.optString("text").trim()
            if(text.length !in 1..25000) return reply(400)
            val status=synchronized(monitor){
                val original=history.find {it.getString("id")==data.optString("id")}
                when{
                    original==null || !original.has("text") -> 404
                    original.getString("sender")!=user.first -> 403
                    else -> {
                        original.put("text",text).put("edited",true)
                        typing.remove(user.first)
                        contentVersion++
                        changed(true)
                        200
                    }
                }
            }
            return reply(status)
        }
        if(path=="/typing" && method=="POST"){
            val active=json()?.optBoolean("active") ?: return reply(400)
            synchronized(monitor){
                if(active) {
                    if(typing.put(user.first,System.currentTimeMillis()+4000)==null) changed()
                } else if(typing.remove(user.first)!=null) changed()
            }
            return reply(200)
        }
        val id=UUID.randomUUID().toString()
        val row=JSONObject().put("id",id).put("sender",user.first).put("name",user.second).put("at",System.currentTimeMillis())
        fun attachQuote(quoted:String){
            if(quoted.isEmpty())return
            synchronized(monitor){
                if(quoted !in hidden[token].orEmpty() && history.any {
                    it.optString("id")==quoted && !it.has("kind") && it.getLong("seq")>(hiddenThrough[token] ?: 0L)
                })row.put("quote",quoted)
            }
        }
        if(path=="/message" && method=="POST") {
            val data=json() ?: return reply(400)
            val text=data.optString("text").trim()
            attachQuote(data.optString("quote"))
            if(text.length !in 1..25000) return reply(400)
            synchronized(monitor){
                if(token !in sessions || !canPost(user.first))return reply(403)
                record(row.put("text",text))
            }
            return reply(200)
        }
        val transfers=when {
            method=="POST" -> uploads
            path.startsWith("/thumb/") -> thumbnails
            else -> downloads
        }
        if(!transfers.tryAcquire(1200,java.util.concurrent.TimeUnit.MILLISECONDS))return reply(503)
        try {
            if(path=="/file" && method=="POST") {
                if(forwarded && chunk==null)return reply(400)
                if(length>limit*1048576L)return reply(413)
                if(length==0) return reply(400)
                val name=runCatching { URLDecoder.decode(h["x-file-name"] ?: "file","UTF-8") }.getOrNull()
                    ?.filter { it>=' ' && it!='/' && it!='\\' }?.let(::shortFileName)?.trim('.',' ')?.ifEmpty { "file" } ?: return reply(400)
                attachQuote(h["x-quote"].orEmpty())
                row.put("download",h["x-download"]!="0")
                val type=attachmentType(name,h["content-type"].orEmpty())
                row.put("ext",fileExtension(name,type).take(16))
                if(chunk!=null){
                    val key=h.getValue("x-upload")
                    val offset=h["x-offset"]?.toLongOrNull() ?: return reply(400)
                    val size=h["x-size"]?.toLongOrNull() ?: return reply(400)
                    if(size>limit*1048576L)return reply(413)
                    if(!key.matches(Regex("[a-f0-9]{32}")) || size !in 1..FILE_LIMIT || length>524288 || offset !in 0..(size-length)) return reply(400)
                    if(offset+length==size && (type.startsWith("image/") || type.startsWith("video/"))){
                        val caption=runCatching {URLDecoder.decode(h["x-caption"].orEmpty(),"UTF-8")}.getOrNull() ?: return reply(400)
                        if(caption.length>512)return reply(400)
                        if(caption.isNotBlank())row.put("caption",caption.trim())
                        h["x-album"]?.takeIf {it.matches(Regex("[a-f0-9-]{32,36}"))}?.let {row.put("album",it)}
                    }
                    val result=appendPart(token,user.first,key,offset,size,chunk,h["x-defer"]=="1",row.put("file",name).put("type",type))
                    return reply(result)
                }
                synchronized(monitor) {
                    if(stopped)return reply(503)
                    if(!ensureFolder())return reply(500)
                    if(!reserve(length.toLong())) return reply(412)
                    inFlight+=length
                }
                val file=File(folder,id)
                var saved=false
                try {
                    socket.soTimeout=30000
                    var left=length
                    val buf=ByteArray(65536)
                    file.outputStream().use { dest ->
                        while(left>0) {
                            val read=input.read(buf,0,minOf(left,buf.size))
                            if(read<=0) throw EOFException()
                            dest.write(buf,0,read)
                            left-=read
                        }
                    }
                    synchronized(monitor){
                        if(token !in sessions || !canPost(user.first)) return reply(403)
                        total+=length
                        record(row.put("file",name).put("size",length).put("type",type))
                    }
                    saved=true
                    return reply(200)
                } catch(e:java.net.SocketTimeoutException){
                    return reply(408)
                } catch(e:IOException){
                    if(saved || e is EOFException || e is java.net.SocketException)throw e
                    return reply(writeStatus(e))
                } finally {
                    synchronized(monitor){inFlight-=length}
                    if(!saved)file.delete()
                }
            }
            if(path.startsWith("/thumb/") && method=="GET"){
                val key=path.removePrefix("/thumb/")
                val entry=synchronized(monitor){history.find {it.has("size") && it.getString("id")==key}} ?: return reply(404)
                val mime=entry.optString("type")
                if(!mime.startsWith("image/") && !mime.startsWith("video/"))return reply(404)
                val bytes=synchronized(monitor){previews[key]}
                    ?: runCatching {thumbnail(File(folder,key),mime)}.getOrNull() ?: return reply(404)
                synchronized(monitor){
                    if(entry !in history)return reply(404)
                    previews[key]=bytes
                }
                header(200,bytes.size.toLong(),"image/jpeg")
                out.write(bytes)
                return
            }
            if((ticket!=null || path.startsWith("/file/") || path.startsWith("/preview/")) && method=="GET") {
                val key=ticket?.file ?: path.substringAfter("/file/").removePrefix("/preview/")
                val entry=synchronized(monitor){history.find {it.has("size") && it.getString("id")==key}} ?: return reply(404)
                if(!entry.optBoolean("download",true) && ticket?.preview!=true && !path.startsWith("/preview/")) return reply(403)
                val file=File(folder,key)
                if(!file.isFile) return reply(404)
                if(path.startsWith("/preview/") && entry.optString("type")=="application/octet-stream") {
                    val bytes=ByteArray(minOf(file.length(),2048L).toInt())
                    DataInputStream(file.inputStream()).use {it.readFully(bytes)}
                    val text=bytes.decodeToString()
                    val snippet=if(text.any {it=='\u0000' || it=='\uFFFD'})
                        bytes.take(64).joinToString(" "){"%02X".format(it)} else text
                    val preview=snippet.toByteArray()
                    header(200,preview.size.toLong(),"text/plain; charset=utf-8")
                    out.write(preview)
                    return
                }
                val filename=URLEncoder.encode(entry.getString("file"),"UTF-8").replace("+","%20")
                val totalBytes=file.length()
                val range=h["range"]?.let {Regex("bytes=([0-9]+)-([0-9]*)").matchEntire(it)}
                val start=range?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val end=minOf(totalBytes-1,range?.groupValues?.get(2)?.toLongOrNull() ?: Long.MAX_VALUE)
                if(start>end || (h.containsKey("range") && range==null))return reply(416)
                val disposition=if(ticket?.preview==true)"inline" else "attachment"
                val extra="Accept-Ranges: bytes\r\nContent-Disposition: $disposition; filename*=UTF-8''$filename\r\n"+
                    (if(range==null)"" else "Content-Range: bytes $start-$end/$totalBytes\r\n")
                file.inputStream().use {source->
                    source.channel.position(start)
                    var left=end-start+1
                    header(if(range==null)200 else 206,left,entry.getString("type"),extra)
                    val buffer=ByteArray(65536)
                    while(left>0){
                        if(!file.isFile)return
                        val n=source.read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
                        if(n<0)break
                        out.write(buffer,0,n)
                        left-=n
                    }
                }
                return
            }
            reply(404)
        } finally {transfers.release()}
    }

    private fun publish(token:String,part:Partial,row:JSONObject){
        partials.remove(token)
        total+=part.size
        record(row.put("id",part.file.name).put("upload",part.key).put("size",part.size))
    }
    // A retry of an acknowledged slice must not append its bytes twice.
    private fun appendPart(token:String,sender:String,key:String,offset:Long,size:Long,bytes:ByteArray,defer:Boolean,row:JSONObject):Int =
        synchronized(monitor) {
            if(stopped || token !in sessions) return 401
            if(!canPost(sender)) return 403
            if((token to key) in cancelled)return 409
            if(!ensureFolder())return 500
            if(history.any {it.optString("upload")==key && it.getString("sender")==sender}) return 200
            val now=clock()
            if(partials[token]?.key!=key){
                if(offset!=0L) return 409
                discard(token)
                if(!reserve(size)) return 412
                partials[token]=Partial(key,File(folder,UUID.randomUUID().toString()),size,now)
            }
            val part=partials.getValue(token)
            if(part.size!=size) return 409
            if(!reserve(size,token)){discard(token);return 412}
            part.touched=now
            val written=part.file.length()
            if(written>=offset+bytes.size) return if(part.pending!=null)202 else 200
            if(written!=offset) return 409
            try {
                RandomAccessFile(part.file,"rw").use {out->
                    out.seek(written)
                    out.write(bytes)
                }
            } catch(e:IOException){
                val status=writeStatus(e)
                // Never acknowledge a partial slice. A retry must start at the same offset.
                if(status==507 || runCatching {
                    RandomAccessFile(part.file,"rw").use {it.setLength(written)}
                }.isFailure) discard(token)
                return status
            }
            if(part.file.length()==size.toLong()){
                // Staged clients can still cancel while the last HTTP response is in flight.
                if(defer){part.pending=row;return 202}
                publish(token,part,row)
            }
            200
        }
}
