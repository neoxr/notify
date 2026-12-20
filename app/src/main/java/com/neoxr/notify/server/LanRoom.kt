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

internal const val FILE_LIMIT=50*1024*1024
internal const val ROOM_LIMIT=200L*1024*1024
internal const val ROOM_ALPHABET="ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
internal fun localAddress(ip:String):Boolean {
    val n=ip.split('.').map { it.toIntOrNull()?.takeIf { v -> v in 0..255 && v.toString()==it } ?: return false }
    return n.size==4 && (n[0]==10 || n[0]==192 && n[1]==168 || n[0]==172 && n[1] in 16..31)
}

internal class LanRoom(val ip:String,private val folder:File,private val page:ByteArray):Closeable {
    private val server=WebhookServer(0,"/",""){WebhookResult(404,"")}.apply {room=this@LanRoom}
    private val random=SecureRandom()
    private val sessions=mutableMapOf<String,Pair<String,String>>()
    private val attempts=mutableMapOf<String,Pair<Long,Int>>()
    private val history=ArrayDeque<JSONObject>()
    private val monitor=java.lang.Object()
    private val streams=Semaphore(8)
    private val transfers=Semaphore(3)
    private val typing=mutableMapOf<String,Long>()
    private val lastSeen=mutableMapOf<String,Long>()
    private var revision=0L
    private fun changed(){revision++;monitor.notifyAll()}
    private fun presence(user:Pair<String,String>,kind:String) {
        record(JSONObject().put("id",UUID.randomUUID().toString()).put("sender",user.first)
            .put("name",user.second).put("kind",kind).put("at",System.currentTimeMillis()))
    }
    private fun leave(token:String){
        lastSeen.remove(token)
        sessions.remove(token)?.let {presence(it,"leave")}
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
        history.addLast(row)
        while(history.size>100) {
            val old=history.removeFirst()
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
        attempts.entries.removeAll {now-it.value.first>=60000}
        val previous=attempts[ip] ?: (now to 0)
        if(previous.second>=8 || attempts.size>=128) return 429 to "{}"
        attempts[ip]=previous.first to previous.second+1
        if(code.isEmpty() || now>=expires || data.optString("code")!=code) return 401 to "{}"
        if(sessions.size>=7) return 409 to "{}"
        val name=data.optString("name").trim().take(32)
        if(name.isEmpty()) return 400 to "{}"
        val token=UUID.randomUUID().toString()
        val id=UUID.randomUUID().toString()
        sessions[token]=id to name
        code=""
        lastSeen[token]=now
        presence(id to name,"join")
        200 to JSONObject().put("token",token).put("id",id).toString()
    }

    private fun events(token:String,out:OutputStream) {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").toByteArray())
        var seen=-1L
        var lastMessage=""
        while(!stopped) {
            val packet=synchronized(monitor) {
                if(seen==revision) monitor.wait(if(typing.isEmpty()) 15000L else 1800L)
                if(stopped) return
                val now=System.currentTimeMillis()
                if(token!=host && token in sessions) lastSeen[token]=now
                lastSeen.filterValues {now-it>75000}.keys.forEach(::leave)
                if(typing.entries.removeAll {it.value<=now}) changed()
                if(code.isNotBlank() && expires<=now){code="";changed()}
                if(stopped || token !in sessions) return
                if(seen==revision) "" else {
                    seen=revision
                    val last=history.lastOrNull()?.getString("id") ?: "empty"
                    val data=JSONObject()
                    if(last!=lastMessage) data.put("messages",JSONArray(history.toList()))
                    lastMessage=last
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
                "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob: data:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n"+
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
            val text=json()?.optString("text")?.trim().orEmpty()
            if(text.length !in 1..4000) return reply(400)
            record(row.put("text",text))
            return reply(200)
        }
        if(!transfers.tryAcquire()) return reply(503)
        try {
            if(path=="/file" && method=="POST") {
                if(length==0) return reply(400)
                val name=runCatching { URLDecoder.decode(h["x-file-name"] ?: "file","UTF-8") }.getOrNull()
                    ?.filter { it>=' ' && it!='/' && it!='\\' }?.take(150)?.trim('.',' ')?.ifEmpty { "file" } ?: return reply(400)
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
                    val mime=h["content-type"]?.substringBefore(';')?.lowercase()
                    val type=mime?.takeIf { it in setOf("image/jpeg","image/png","image/webp","image/gif","video/mp4","video/webm","audio/mpeg","audio/ogg","audio/mp4","audio/wav") } ?: "application/octet-stream"
                    record(row.put("file",name).put("size",length).put("type",type))
                    saved=true
                    return reply(200)
                } finally {
                    if(!saved) { file.delete(); synchronized(monitor) {total-=length} }
                }
            }
            if(path.startsWith("/file/") && method=="GET") {
                val key=path.removePrefix("/file/")
                val entry=synchronized(monitor){history.find {it.has("size") && it.getString("id")==key}} ?: return reply(404)
                val file=File(folder,key)
                if(!file.isFile) return reply(404)
                val filename=URLEncoder.encode(entry.getString("file"),"UTF-8").replace("+","%20")
                header(200,file.length(),entry.getString("type"),"Content-Disposition: attachment; filename*=UTF-8''$filename\r\n")
                file.inputStream().use {it.copyTo(out,65536)}
                return
            }
            reply(404)
        } finally {transfers.release()}
    }
}
