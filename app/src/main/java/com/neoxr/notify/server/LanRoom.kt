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

internal const val FILE_LIMIT=200*1024*1024
internal const val ROOM_LIMIT=200L*1024*1024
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

internal class LanRoom @JvmOverloads constructor(val ip:String,private val folder:File,private val page:ByteArray,port:Int=0):Closeable {
    init {require(port==0 || port in 1024..65535)}
    private val server=WebhookServer(port,"/",""){WebhookResult(404,"")}.apply {room=this@LanRoom}
    private val random=SecureRandom()
    private val sessions=mutableMapOf<String,Pair<String,String>>()
    private val attempts=mutableMapOf<String,Pair<Long,Int>>()
    var font: (String)->ByteArray = {byteArrayOf()}
    var style: ()->String = {"{}"}
    private var serial=0L
    private var contentVersion=0L
    private val hiddenThrough=mutableMapOf<String,Long>()
    private data class Partial(val key:String,val file:File,val size:Int,var touched:Long)
    private val partials=mutableMapOf<String,Partial>()
    private fun discard(token:String) {
        partials.remove(token)?.let {total-=it.size;it.file.delete()}
    }
    private val history=ArrayDeque<JSONObject>()
    private val monitor=java.lang.Object()
    private val streams=Semaphore(8)
    private val transfers=Semaphore(3)
    private val typing=mutableMapOf<String,Long>()
    private val lastSeen=mutableMapOf<String,Long>()
    private var revision=0L
    private val admins=mutableSetOf("host")
    private val muted=mutableSetOf<String>()
    private val addresses=mutableMapOf<String,String>()
    private val blocked=mutableSetOf<String>()
    private val hidden=mutableMapOf<String,MutableSet<String>>()
    private val readThrough=mutableMapOf<String,Long>()
    private val palette=mutableMapOf("host" to 0)
    private var locked=false
    @Volatile private var limit=50
    private fun canPost(id:String)=id in admins || (!locked && id !in muted)
    private fun members()=JSONArray(sessions.values.map {(id,name)->
        JSONObject().put("id",id).put("name",name).put("admin",id in admins).put("muted",id in muted)
            .put("color",palette[id]).put("read",readThrough[id] ?: 0L)
    })
    private fun action(token:String,data:JSONObject):Int=synchronized(monitor) {
        val actor=sessions[token]?.first ?: return 401
        val key=data.optString("id")
        val op=data.optString("op")
        when(op){
            "limit" -> {
                if(actor!="host")return 403
                val mb=key.toIntOrNull() ?: return 400
                if(mb !in 1..200)return 400
                limit=mb
            }
            "ping" -> return 200
            "read" -> {
                val seq=history.find {it.getString("id")==key}?.getLong("seq") ?: return 404
                if(seq>(readThrough[actor] ?: 0L)){readThrough[actor]=seq;changed()}
                return 200
            }
            "lock" -> {
                if(actor !in admins) return 403
                locked=data.optBoolean("value")
                typing.clear()
            }
            "kick","mute","promote" -> {
                val target=sessions.entries.find {it.value.first==key} ?: return 404
                if(actor !in admins || key=="host" || actor==key || (actor!="host" && (key in admins || op=="promote"))) return 403
                val enabled=data.optBoolean("value")
                when(op){
                    "kick" -> {
                        addresses[target.key]?.let { blocked.add(it) }
                        leave(target.key)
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
            "delete","hide","react" -> {
                val msg=history.find {it.getString("id")==key && !it.has("kind")} ?: return 404
                when(op){
                    "hide" -> hidden.getOrPut(token){mutableSetOf()}.add(key)
                    "delete" -> {
                        if(msg.getString("sender")!=actor && actor !in admins) return 403
                        history.remove(msg)
                        if(msg.has("size")){
                            total-=msg.getLong("size")
                            File(folder,key).delete()
                        }
                    }
                    else -> {
                        if(!canPost(actor))return 403
                        val emoji=data.optString("emoji")
                        if(emoji !in setOf("👍","❤️","😂","😮","😢","🙏"))return 400
                        val reactions=msg.optJSONObject("reactions") ?: JSONObject()
                        if(reactions.optString(actor)==emoji) reactions.remove(actor) else reactions.put(actor,emoji)
                        msg.put("reactions",reactions)
                    }
                }
            }
            else -> return 400
        }
        contentVersion++
        changed()
        200
    }
    private fun changed(){revision++;monitor.notifyAll()}
    private fun presence(user:Pair<String,String>,kind:String) {
        record(JSONObject().put("id",UUID.randomUUID().toString()).put("sender",user.first)
            .put("name",user.second).put("kind",kind).put("at",System.currentTimeMillis()))
    }
    private fun leave(token:String){
        discard(token)
        hiddenThrough.remove(token)
        lastSeen.remove(token)
        hidden.remove(token)
        addresses.remove(token)
        sessions.remove(token)?.let {
            val id=it.first
            admins.remove(id);muted.remove(id);palette.remove(id);readThrough.remove(id)
            presence(it,"leave")
        }
    }
    private var total=0L
    private var expires=0L
    @Volatile private var stopped=false
    @Volatile var code=""
        private set
    val host=UUID.randomUUID().toString()
    val url get()="http://$ip:${server.boundPort}"
    fun start(name:String) {
        require(folder.mkdirs() || folder.isDirectory)
        sessions[host]="host" to name.take(32)
        invite()
        server.start()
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
        folder.deleteRecursively()
    }

    private fun record(row:JSONObject)=synchronized(monitor) {
        check(!stopped)
        typing.remove(row.getString("sender"))
        row.put("color",palette[row.optString("sender")] ?: 0)
        if(row.optString("sender") in admins)row.put("admin",true)
        history.addLast(row.put("seq",++serial))
        contentVersion++
        while(history.size>100) {
            val old=history.removeFirst()
            hidden.values.forEach {it.remove(old.getString("id"))}
            if(old.has("size")) {
                total-=old.getLong("size")
                File(folder,old.getString("id")).delete()
            }
        }
        revision++
        monitor.notifyAll()
    }

    private fun join(ip:String,data:JSONObject):Pair<Int,String> = synchronized(monitor) {
        val now=System.currentTimeMillis()
        if(ip in blocked)return 403 to "{}"
        attempts.entries.removeAll {now-it.value.first>=60000}
        val previous=attempts[ip] ?: (now to 0)
        if(previous.second>=8 || attempts.size>=128) return 429 to "{}"
        attempts[ip]=previous.first to previous.second+1
        if(code.isEmpty() || now>=expires || data.optString("code")!=code) return 401 to "{}"
        if(sessions.size>=7) return 409 to "{}"
        val name=data.optString("name").trim().take(32)
        if(sessions.values.any {it.second.equals(name,true)}) return 422 to "{}"
        if(name.isEmpty()) return 400 to "{}"
        val token=UUID.randomUUID().toString()
        val id=UUID.randomUUID().toString()
        addresses[token]=ip
        palette[id]=(1..6).first {it !in palette.values}
        sessions[token]=id to name
        code=""
        lastSeen[token]=now
        presence(id to name,"join")
        200 to JSONObject().put("token",token).put("id",id).toString()
    }

    private fun events(token:String,out:OutputStream) {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").toByteArray())
        var seen=-1L
        var sentVersion=-1L
        while(!stopped) {
            val packet=synchronized(monitor) {
                if(seen==revision) monitor.wait(if(typing.isEmpty()) 15000L else 1800L)
                if(stopped) return
                val now=System.currentTimeMillis()
                if(token!=host && token in sessions) lastSeen[token]=now
                partials.filterValues {now-it.touched>120000}.keys.forEach(::discard)
                lastSeen.filterValues {now-it>75000}.keys.forEach(::leave)
                if(typing.entries.removeAll {it.value<=now}) changed()
                if(code.isNotBlank() && expires<=now){code="";changed()}
                if(stopped || token !in sessions) return
                if(seen==revision) "" else {
                    seen=revision
                    val data=JSONObject().put("members",members()).put("locked",locked).put("limit",limit)
                    if(sentVersion!=contentVersion) {
                        val cutoff=hiddenThrough[token] ?: 0L
                        data.put("messages",JSONArray(history.filter {it.getLong("seq")>cutoff && it.optString("id") !in hidden[token].orEmpty()}))
                        sentVersion=contentVersion
                    }
                    val peer=sessions.values.firstOrNull {it.first in typing && it!=sessions[token]}
                    data.put("typing",peer?.second.orEmpty())
                        .put("people",sessions.size).put("invited",code.isNotBlank() && System.currentTimeMillis()<expires).toString()
                }
            }
            out.write((packet+"\n").toByteArray())
            out.flush()
        }
    }

    fun serve(socket:Socket,method:String,path:String,h:Map<String,String>,input:InputStream,out:OutputStream) {
        fun header(status:Int,length:Long,type:String,extra:String="") {
            val text="HTTP/1.1 $status ${if(status==200) "OK" else "Error"}\r\nContent-Length: $length\r\nContent-Type: $type\r\n"+
                "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n"+
                "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob: data:; media-src blob:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n"+
                extra+"Connection: close\r\n\r\n"
            out.write(text.toByteArray())
        }
        fun reply(status:Int,value:String="{}") {
            val bytes=value.toByteArray()
            header(status,bytes.size.toLong(),"application/json")
            out.write(bytes)
        }
        val remote=socket.inetAddress.hostAddress ?: return reply(403)
        if((!localAddress(remote) && remote!="127.0.0.1") || h["host"]!=url.removePrefix("http://") ||
            (h["origin"]!=null && h["origin"]!=url) || h.containsKey("transfer-encoding")) return reply(403)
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
        val length=h["content-length"]?.toIntOrNull() ?: 0
        if(length !in 0..FILE_LIMIT) return reply(413)
        fun json():JSONObject?=runCatching {
            require(length in 1..24576 && h["content-type"]?.startsWith("application/json")==true)
            val bytes=ByteArray(length)
            DataInputStream(input).readFully(bytes)
            JSONObject(bytes.decodeToString())
        }.getOrNull()
        if(path=="/join" && method=="POST") {
            val result=join(remote,json() ?: return reply(400))
            return reply(result.first,result.second)
        }
        val token=h["authorization"]?.removePrefix("Bearer ") ?: return reply(401)
        val user=synchronized(monitor){sessions[token]} ?: return reply(401)
        if(path=="/events" && method=="GET") {
            if(!streams.tryAcquire()) return reply(503)
            try {events(token,out)} finally {streams.release()}
            return
        }
        if(path=="/leave" && method=="POST" && token!=host) {
            synchronized(monitor){leave(token)}
            return reply(200)
        }
        if(method=="POST" && path=="/action")return reply(action(token,json() ?: return reply(400)))
        if(method=="POST" && path in setOf("/edit","/message","/file","/typing") && !synchronized(monitor){canPost(user.first)})return reply(403)
        if(method=="POST" && path=="/clear"){
            val all=json()?.optBoolean("all") ?: return reply(400)
            if(all && token!=host) return reply(403)
            synchronized(monitor){
                if(all){
                    history.forEach {
                        if(it.has("size")) {
                            File(folder,it.getString("id")).delete()
                            total-=it.getLong("size")
                        }
                    }
                    history.clear()
                    hidden.clear()
                    partials.keys.toList().forEach(::discard)
                } else hiddenThrough[token]=serial
                contentVersion++
                changed()
            }
            return reply(200)
        }
        if(method=="POST" && path=="/edit"){
            val data=json() ?: return reply(400)
            val text=data.optString("text").trim()
            if(text.length !in 1..4000) return reply(400)
            val status=synchronized(monitor){
                val original=history.find {it.getString("id")==data.optString("id")}
                when{
                    original==null || !original.has("text") -> 404
                    original.getString("sender")!=user.first -> 403
                    else -> {
                        original.put("text",text).put("edited",true)
                        typing.remove(user.first)
                        contentVersion++
                        changed()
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
        if(path=="/message" && method=="POST") {
            val data=json() ?: return reply(400)
            val text=data.optString("text").trim()
            val quoted=data.optString("quote")
            if(quoted.isNotBlank() && synchronized(monitor){history.any {it.getString("id")==quoted}})row.put("quote",quoted)
            if(text.length !in 1..4000) return reply(400)
            record(row.put("text",text))
            return reply(200)
        }
        if(!transfers.tryAcquire()) return reply(503)
        try {
            if(path=="/file" && method=="POST") {
                if(length>limit*1048576)return reply(413)
                if(length==0) return reply(400)
                val name=runCatching { URLDecoder.decode(h["x-file-name"] ?: "file","UTF-8") }.getOrNull()
                    ?.filter { it>=' ' && it!='/' && it!='\\' }?.take(150)?.trim('.',' ')?.ifEmpty { "file" } ?: return reply(400)
                row.put("download",h["x-download"]!="0")
                val mime=h["content-type"]?.substringBefore(';')?.lowercase()
                val type=mime?.takeIf { it in setOf("image/jpeg","image/png","image/webp","image/gif","video/mp4","video/webm","audio/mpeg","audio/ogg","audio/mp4","audio/wav","audio/x-wav","audio/webm","audio/aac","audio/flac","audio/x-m4a","video/quicktime","video/3gpp","image/avif") } ?: "application/octet-stream"
                if(h.containsKey("x-upload")){
                    val key=h.getValue("x-upload")
                    val offset=h["x-offset"]?.toIntOrNull() ?: return reply(400)
                    val size=h["x-size"]?.toIntOrNull() ?: return reply(400)
                    if(size>limit*1048576)return reply(413)
                    if(!key.matches(Regex("[a-f0-9]{32}")) || size !in 1..FILE_LIMIT || length>524288 || offset !in 0..(size-length)) return reply(400)
                    val bytes=ByteArray(length)
                    socket.soTimeout=60000
                    DataInputStream(input).readFully(bytes)
                    val result=appendPart(token,user.first,key,offset,size,bytes,row.put("file",name).put("type",type))
                    return reply(result)
                }
                synchronized(monitor) {
                    if(stopped || total+length>ROOM_LIMIT) return reply(507)
                    total+=length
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
                        record(row.put("file",name).put("size",length).put("type",type))
                    }
                    saved=true
                    return reply(200)
                } finally {
                    if(!saved) { file.delete(); synchronized(monitor) {total-=length} }
                }
            }
            if((path.startsWith("/file/") || path.startsWith("/preview/")) && method=="GET") {
                val key=path.substringAfter("/file/").removePrefix("/preview/")
                val entry=synchronized(monitor){history.find {it.has("size") && it.getString("id")==key}} ?: return reply(404)
                if(!entry.optBoolean("download",true) && !path.startsWith("/preview/")) return reply(403)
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
                header(200,file.length(),entry.getString("type"),"Content-Disposition: attachment; filename*=UTF-8''$filename\r\n")
                file.inputStream().use {it.copyTo(out,65536)}
                return
            }
            reply(404)
        } finally {transfers.release()}
    }

    // A retry of an acknowledged slice must not append its bytes twice.
    private fun appendPart(token:String,sender:String,key:String,offset:Int,size:Int,bytes:ByteArray,row:JSONObject):Int =
        synchronized(monitor) {
            if(stopped || token !in sessions) return 401
            if(!canPost(sender)) return 403
            if(history.any {it.optString("upload")==key && it.getString("sender")==sender}) return 200
            val now=System.currentTimeMillis()
            if(partials[token]?.key!=key){
                if(offset!=0) return 409
                discard(token)
                if(total+size>ROOM_LIMIT) return 507
                partials[token]=Partial(key,File(folder,UUID.randomUUID().toString()),size,now)
                total+=size
            }
            val part=partials.getValue(token)
            if(part.size!=size) return 409
            part.touched=now
            val written=part.file.length()
            if(written>=offset+bytes.size) return 200
            if(written!=offset.toLong()) return 409
            try {
                FileOutputStream(part.file,true).use {it.write(bytes)}
            } catch(e:IOException){
                discard(token)
                return 507
            }
            if(part.file.length()==size.toLong()){
                partials.remove(token)
                record(row.put("id",part.file.name).put("upload",key).put("size",size))
            }
            200
        }
}
