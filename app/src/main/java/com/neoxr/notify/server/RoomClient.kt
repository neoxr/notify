package com.neoxr.notify.server

import org.json.JSONObject
import java.io.*
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal fun roomOrigin(raw:String):String {
    tunnelOrigin(raw)?.let {return it}
    val uri=URI(raw.trim().trimEnd('/'))
    require(uri.scheme=="http" && uri.host!=null && localAddress(uri.host) && uri.port in 1024..65535)
    require(uri.userInfo==null && uri.query==null && uri.fragment==null && uri.path.isEmpty())
    return "http://${uri.host}:${uri.port}"
}

private val uploadTimeouts=ScheduledThreadPoolExecutor(1) { task->
    Thread(task,"notify-upload-timeout").apply {isDaemon=true}
}.apply {removeOnCancelPolicy=true;setKeepAliveTime(10,TimeUnit.SECONDS);allowCoreThreadTimeOut(true)}
internal class UploadControl(val progress:(Int)->Unit={}) {
    var onBytes:(Long,Long)->Unit={_,_->}
    @Volatile private var committing=false
    val isCancelled get()=cancelled.count==0L
    @Synchronized fun finish(){
        checkActive()
        committing=true
    }
    private val cancelled=java.util.concurrent.CountDownLatch(1)
    @Volatile private var active:Closeable?=null
    @Volatile private var source:InputStream?=null
    fun checkActive(){
        if(cancelled.count==0L)throw java.util.concurrent.CancellationException()
    }
    fun track(socket:Closeable){active=socket;checkActive()}
    fun track(input:InputStream){source=input;checkActive()}
    fun retryAfter(ms:Long){if(cancelled.await(ms,TimeUnit.MILLISECONDS))checkActive()}
    @Synchronized fun cancel(){
        if(committing || isCancelled)return
        cancelled.countDown()
        val connection=active
        val input=source
        uploadTimeouts.execute {
            runCatching {connection?.close()}
            runCatching {input?.close()}
        }
    }
}

private data class Slice(val control:UploadControl,val key:String,val offset:Long,val size:Long,val bytes:ByteArray,val length:Int,val caption:String,val album:String,val quote:String,var pending:Boolean=false)

internal class RoomError(val status:Int):IOException("HTTP $status")
internal fun roomProof(token:String,nonce:String,status:Int):String {
    val mac=javax.crypto.Mac.getInstance("HmacSHA256")
    mac.init(javax.crypto.spec.SecretKeySpec(token.toByteArray(),"HmacSHA256"))
    return java.util.Base64.getEncoder().encodeToString(mac.doFinal("notify-resume:$nonce:$status".toByteArray()))
}

internal class RoomClient(origin:String,val token:String="",val id:String="",val ticket:String="",val exit:String="") {
    @Volatile var origin=origin
        private set
    private val uri get()=URI(origin)
    var recalled:Set<String> = emptySet()
    fun profile()=JSONObject().put("mode","guest").put("origin",origin).put("token",token).put("id",id).put("ticket",ticket).put("exit",exit)
    // Probe an untrusted discovery result without forwarding the bearer token.
    fun reconnect(candidate:String):Int {
        val nonce=UUID.randomUUID().toString()
        val data=RoomClient(candidate).request("/resume",JSONObject().put("nonce",nonce).put("ticket",ticket)){input,n->
            require(n in 1..4096)
            val bytes=ByteArray(n.toInt())
            DataInputStream(input).readFully(bytes)
            JSONObject(bytes.decodeToString())
        }
        val status=data.getInt("status")
        require(java.security.MessageDigest.isEqual(roomProof(token,nonce,status).toByteArray(),data.getString("proof").toByteArray()))
        if(status==200)origin=candidate
        return status
    }
    @Volatile private var stream:Closeable?=null
    private val generation=java.util.concurrent.atomic.AtomicInteger()
    val tunneled get()=origin.startsWith("https://")
    init {
        require(origin=="http://127.0.0.1:${uri.port}" || roomOrigin(origin)==origin)
        require(token.isEmpty() || token.matches(Regex("[0-9a-f-]{36}")))
    }

    private fun <T> request(path:String,json:JSONObject?=null,part:Slice?=null,filename:String="",mime:String="",allowSave:Boolean=true,
                            read:(InputStream,Long)->T):T {
        val uri=this.uri
        val payload=json?.toString()?.toByteArray()
        val length=part?.length?.toLong() ?: payload?.size?.toLong() ?: 0L
        require(length in 0..FILE_LIMIT.toLong())
        val type=if(part==null) "application/json" else mime.substringBefore(';').trim().takeIf {it.matches(Regex("[a-zA-Z0-9.+-]+/[a-zA-Z0-9.+-]+"))} ?: "application/octet-stream"
        val method=if(part!=null || payload!=null) "POST" else "GET"
        val fields=buildMap<String,String> {
            put("Content-Type",type)
            if(token.isNotBlank())put("Authorization","Bearer $token")
            if(path=="/events")put("X-Presence","1")
            if(!allowSave)put("X-Download","0")
            if(part!=null){
                put("X-Upload",part.key)
                put("X-Offset",part.offset.toString())
                put("X-Size",part.size.toString())
                put("X-File-Name",URLEncoder.encode(shortFileName(filename),"UTF-8"))
                if(part.offset+part.length==part.size){
                    put("X-Defer","1")
                    if(part.caption.isNotBlank())put("X-Caption",URLEncoder.encode(part.caption,"UTF-8"))
                    if(part.quote.matches(Regex("[a-f0-9-]{36}")))put("X-Quote",part.quote)
                    if(part.album.matches(Regex("[a-f0-9-]{32,36}")))put("X-Album",part.album)
                }
            }
        }
        if(uri.scheme=="https"){
            val conn=uri.resolve(path).toURL().openConnection() as javax.net.ssl.HttpsURLConnection
            val handle=Closeable {conn.disconnect()}
            try{
                conn.instanceFollowRedirects=false
                conn.useCaches=false
                conn.connectTimeout=10000
                conn.readTimeout=if(part!=null)60000 else 30000
                conn.requestMethod=method
                conn.setRequestProperty("Accept-Encoding","identity")
                fields.forEach { (key,value)->conn.setRequestProperty(key,value) }
                if(path=="/sync")stream=handle
                part?.control?.track(handle)
                if(method=="POST"){
                    conn.doOutput=true
                    conn.setFixedLengthStreamingMode(length.toInt())
                    val alarm=uploadTimeouts.schedule({conn.disconnect()},60,TimeUnit.SECONDS)
                    try{conn.outputStream.use {out->
                        if(part!=null)out.write(part.bytes,0,part.length) else out.write(requireNotNull(payload))
                    }}finally{alarm.cancel(false)}
                }
                val status=conn.responseCode
                if(status==202 && part!=null)part.pending=true else if(status!=200)throw RoomError(status)
                val size=conn.getHeaderField("X-Notify-Length")?.toLongOrNull() ?: conn.contentLengthLong
                return conn.inputStream.buffered().use {read(it,size)}
            }finally{
                if(stream===handle)stream=null
                conn.disconnect()
            }
        }
        val head=buildString {
            append("$method $path HTTP/1.1\r\nHost: ${uri.authority}\r\nConnection: close\r\n")
            fields.forEach { (key,value)->append("$key: $value\r\n") }
            append("Content-Length: $length\r\n\r\n")
        }
        return Socket().use {socket->
            part?.control?.track(socket)
            if(path=="/events") stream=socket
            socket.connect(InetSocketAddress(uri.host,uri.port),if(path=="/resume" || path=="/depart")1800 else 5000)
            socket.soTimeout=if(path=="/resume" || path=="/depart")3000 else if(part!=null)60000 else 45000
            val out=socket.getOutputStream()
            out.write(head.toByteArray())
            if(payload!=null) out.write(payload)
            if(part!=null){
                val alarm=uploadTimeouts.schedule({runCatching {socket.close()};Unit},60,TimeUnit.SECONDS)
                try {out.write(part.bytes,0,part.length)} finally {alarm.cancel(false)}
            }
            out.flush()
            val input=socket.getInputStream().buffered()
            val headers=StringBuilder()
            while(!headers.endsWith("\r\n\r\n")) {
                val byte=input.read()
                if(byte<0 || headers.length>=16384) throw IOException()
                headers.append(byte.toChar())
            }
            val status=headers.toString().substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException()
            if(status==202 && part!=null)part.pending=true else if(status!=200) throw RoomError(status)
            val size=headers.lines().firstOrNull {it.startsWith("Content-Length:",true)}?.substringAfter(':')?.trim()?.toLongOrNull() ?: -1L
            read(input,size)
        }
    }

    fun checkTunnel(expected:String)=request("/tunnel"){input,size->
        require(size in 1..256)
        val bytes=ByteArray(size.toInt())
        DataInputStream(input).readFully(bytes)
        JSONObject(bytes.decodeToString()).getString("epoch")==expected
    }

    fun permanent(op:String):String=request("/permanent",JSONObject().put("op",op)){input,n->
        require(n in 1..4096)
        val bytes=ByteArray(n.toInt())
        DataInputStream(input).readFully(bytes)
        val key=JSONObject(bytes.decodeToString()).optString("link")
        if(key.isEmpty()) "" else "$origin/r/$key"
    }
    fun join(code:String,name:String,link:String?=null,device:String?=null):RoomClient=request("/join",JSONObject().put("installation",device).put("link",link).put("code",code).put("name",name).put("android",true)) {input,n->
        require(n in 1..4096)
        val bytes=ByteArray(n.toInt())
        DataInputStream(input).readFully(bytes)
        val data=JSONObject(bytes.decodeToString())
        RoomClient(origin,data.getString("token"),data.getString("id"),data.optString("ticket"),data.optString("exit"))
    }
    fun stopEvents() { generation.incrementAndGet();runCatching { stream?.close() } }
    fun events(onData:(JSONObject)->Unit) {
        if(tunneled){
            val current=generation.get()
            var cursor=""
            while(generation.get()==current){
                val data=request("/sync",JSONObject().put("cursor",cursor)){input,size->
                    require(size in 1L..(16L*1024*1024))
                    val bytes=ByteArray(size.toInt())
                    DataInputStream(input).readFully(bytes)
                    JSONObject(bytes.decodeToString())
                }
                if(generation.get()!=current)return
                cursor=data.getString("cursor")
                if(data.has("members"))onData(data)
            }
            return
        }
        request("/events") {input,_->
            val line=ByteArrayOutputStream()
            val buffer=ByteArray(16384)
            while(true) {
                val n=input.read(buffer)
                if(n<0) break
                for(i in 0 until n) {
                    if(buffer[i].toInt()==10) {
                        if(line.size()>0) {
                            val data=JSONObject(line.toString("UTF-8"))
                            if(data.has("heartbeat")) action("ping",data.getString("heartbeat"))
                            else onData(data)
                        }
                        line.reset()
                    } else {
                        require(line.size()<16*1024*1024)
                        line.write(buffer[i].toInt())
                    }
                }
            }
        }
    }
    fun edit(key:String,text:String)=request("/edit",JSONObject().put("id",key).put("text",text)){_,_->Unit}
    fun removeMessages(ids:Set<String>,everyone:Boolean)=request("/action",JSONObject()
        .put("op",if(everyone)"deleteMany" else "hideMany").put("ids",org.json.JSONArray(ids.toList()))){_,_->Unit}
    fun clear(all:Boolean)=request("/clear",JSONObject().put("all",all)){_,_->Unit}
    fun typing(active:Boolean)=request("/typing",JSONObject().put("active",active)){_,_->Unit}
    fun updateProfile(name:String,photo:String)=request("/action",JSONObject()
        .put("op","profile").put("name",name).put("avatar",photo)){_,_->Unit}
    fun action(op:String,key:String="",value:Boolean=false)=request("/action",JSONObject()
        .put("op",op).put("id",key).put("value",value)){_,_->Unit}
    fun send(text:String,quote:String="")=request("/message",JSONObject().put("text",text).put("quote",quote)){_,_->Unit}
    fun depart(handle:String)=request("/depart",JSONObject().put("exit",handle)){_,_->Unit}
    fun leave()=request("/leave",JSONObject()){_,_->Unit}
    fun upload(file:File,name:String,mime:String,save:Boolean=true,caption:String="",album:String="",control:UploadControl=UploadControl(),quote:String="") {
        val length=file.length()
        if(length==0L)throw RoomError(400)
        if(length>FILE_LIMIT)throw RoomError(413)
        file.inputStream().use {upload(it,length,name,mime,save,caption,album,control,quote)}
    }

    fun upload(input:InputStream,size:Int,name:String,mime:String,save:Boolean)=
        upload(input,size.toLong(),name,mime,save)

    fun upload(input:InputStream,size:Long,name:String,mime:String,save:Boolean,caption:String="",album:String="",control:UploadControl=UploadControl(),quote:String="") {
        require(size in 1..FILE_LIMIT)
        val key=UUID.randomUUID().toString().replace("-","")
        val buffer=ByteArray(minOf(CHUNK_SIZE.toLong(),size).toInt())
        control.track(input)
        val source=DataInputStream(input)
        control.onBytes(0,size)
        var offset=0L
        try {
            while(offset<size){
                control.checkActive()
                val count=minOf(buffer.size.toLong(),size-offset).toInt()
                try {
                    source.readFully(buffer,0,count)
                    if(offset+count==size && source.read()!=-1)throw RoomError(416)
                }catch(e:RoomError){throw e}
                catch(_:IOException){throw RoomError(416)}
                val slice=Slice(control,key,offset,size,buffer,count,caption,album,quote)
                var attempt=0
                while(true){
                    try {
                        request("/file",part=slice,filename=name,mime=mime,allowSave=save){_,_->Unit}
                        break
                    } catch(e:IOException) {
                        control.checkActive()
                        if(attempt>=3 || e is RoomError && e.status !in listOf(408,500,503))throw e
                        control.retryAfter(400L shl attempt++)
                    }
                }
                offset+=count
                control.onBytes(offset,size)
                control.progress((offset*100/size).toInt().coerceAtMost(99))
                if(offset==size){
                    control.finish()
                    control.progress(100)
                    if(slice.pending)retryRead {action("finishUpload",key)}
                }
            }
        } catch(e:Exception) {
            runCatching {action("cancelUpload",key)}
            control.checkActive()
            throw e
        }
    }
    private fun <T> retryRead(block:()->T):T {
        var attempts=0
        while(true) {
            try {return block()}
            catch(e:IOException){
                if(attempts>=3 || e is RoomError && e.status !in listOf(408,503))throw e
                Thread.sleep(300L shl attempts++)
            }
        }
    }
    fun thumbnail(key:String):ByteArray{
        require(key.matches(Regex("[0-9a-f-]{36}")))
        return retryRead {request("/thumb/$key"){input,n->
            require(n in 1..1048576)
            ByteArray(n.toInt()).also {DataInputStream(input).readFully(it)}
        }}
    }
    fun download(key:String,destination:OutputStream,preview:Boolean=false,onProgress:((Int)->Unit)?=null) {
        require(key.matches(Regex("[0-9a-f-]{36}")))
        var written=0L
        var percent=-1
        val buf=ByteArray(65536)
        retryRead {
            request(if(preview) "/preview/$key" else "/file/$key") {input,size->
                require(size in 1..FILE_LIMIT.toLong() && size>=written)
                // On reconnect, skip the prefix already committed to a non-seekable destination.
                var offset=0L
                while(offset<size) {
                    val n=input.read(buf,0,minOf(buf.size.toLong(),size-offset).toInt())
                    if(n<=0) throw EOFException()
                    val skip=(written-offset).coerceIn(0L,n.toLong()).toInt()
                    if(skip<n){
                        try { destination.write(buf,skip,n-skip) }
                        catch(e:IOException){throw RoomError(if(writeStatus(e)==507)509 else 510)}
                        written+=n-skip
                        val progress=(written*100L/size).toInt()
                        if(progress!=percent){
                            percent=progress
                            onProgress?.invoke(percent)
                        }
                    }
                    offset+=n
                }
            }
        }
    }
}
