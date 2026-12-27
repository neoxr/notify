package com.neoxr.notify.server

import java.io.*
import java.nio.file.Files
import java.util.concurrent.*
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LanRoomTest {
    @Test fun inviteChatAndTransfer(){
        val dir=Files.createTempDirectory("room").toFile()
        LanRoom("127.0.0.1",dir,"chat".toByteArray()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val queue=LinkedBlockingQueue<JSONObject>()
            val reader=thread(isDaemon=true){runCatching {host.events {queue.add(it)}}}
            fun next()=requireNotNull(queue.poll(5,TimeUnit.SECONDS))
            assertEquals(1,next().getInt("people"))
            val session=RoomClient(room.url)
            val code=room.code
            assertEquals(6,code.length)
            val guest=session.join(code,"Sam")
            assertEquals("join",next().getJSONArray("messages").getJSONObject(0).getString("kind"))
            assertEquals(401,(runCatching {session.join(code,"Sam")}.exceptionOrNull() as RoomError).status)
            guest.typing(true)
            assertEquals("Sam",next().getString("typing"))
            guest.send("Hello 👋")
            val data=next()
            assertEquals("",data.getString("typing"))
            assertEquals("Hello 👋",data.getJSONArray("messages").getJSONObject(1).getString("text"))
            val file=File(dir,"sample").apply {writeBytes(ByteArray(100000){it.toByte()})}
            guest.upload(file,"test 1.png","image/png")
            val key=next().getJSONArray("messages").getJSONObject(2).getString("id")
            val dest=ByteArrayOutputStream()
            val progress=mutableListOf<Int>()
            host.download(key,dest){progress.add(it)}
            assertEquals(100,progress.last())
            assertTrue(progress.zipWithNext().all {(x,y)->x<y})
            assertArrayEquals(file.readBytes(),dest.toByteArray())
            guest.leave()
            assertEquals("leave",next().getJSONArray("messages").getJSONObject(3).getString("kind"))
            assertEquals(401,(runCatching {guest.download(key,dest)}.exceptionOrNull() as RoomError).status)
            host.stopEvents()
            reader.join(2000)
        }
        assertFalse(dir.exists())
    }
    @Test fun rejectExternalAddresses(){
        listOf("http://example.com:8080","http://127.0.0.1:1234","http://10.1.1.1:8000/test","http://10.0.0.1@evil.org:8888").forEach {
            assertTrue(runCatching {roomOrigin(it)}.isFailure)
        }
    }

    private fun denied(status:Int,op:()->Unit) {
        assertEquals(status,(runCatching {op()}.exceptionOrNull() as? RoomError)?.status)
    }

    @Test fun enforceRolesAndKick(){
        val dir=Files.createTempDirectory("roles").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val anonymous=RoomClient(room.url)
            denied(422){anonymous.join(room.code,"  HOST ")}
            val guest=anonymous.join(room.code,"Guest")
            denied(403){guest.action("promote",guest.id,true)}
            denied(403){guest.action("kick","host")}
            denied(403){guest.clear(true)}
            denied(403){guest.action("limit","1")}
            host.action("mute",guest.id,true)
            denied(403){guest.send("muted")}
            host.action("mute",guest.id,false)
            guest.send("ok")
            host.action("lock",value=true)
            denied(403){guest.send("locked")}
            host.action("promote",guest.id,true)
            guest.send("admin")
            host.action("promote",guest.id,false)
            denied(403){guest.action("lock",value=false)}
            host.action("lock",value=false)
            host.action("kick",guest.id)
            denied(401){guest.send("removed")}
            denied(403){anonymous.join(room.invite(),"Other")}
        }
    }

    @Test fun editReceiptReplyAndClear(){
        val dir=Files.createTempDirectory("messages").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val guest=RoomClient(room.url).join(room.code,"Sam")
            val queue=LinkedBlockingQueue<JSONObject>()
            val reader=thread(isDaemon=true){runCatching {host.events {queue.add(it)}}}
            fun next()=requireNotNull(queue.poll(5,TimeUnit.SECONDS))
            fun messages()=next().getJSONArray("messages")
            next()
            host.send("Hello")
            val id=messages().getJSONObject(1).getString("id")
            denied(403){guest.edit(id,"changed")}
            denied(403){guest.action("delete",id)}
            host.edit(id,"Updated")
            assertEquals("Updated",messages().getJSONObject(1).getString("text"))
            guest.action("read",id)
            assertEquals(2L,next().getJSONArray("members").getJSONObject(1).getLong("read"))
            guest.send("Reply",id)
            assertEquals(id,messages().getJSONObject(2).getString("quote"))
            host.action("delete",id)
            val remaining=messages()
            assertEquals(2,remaining.length())
            val reply=remaining.getJSONObject(1).getString("id")
            val photo=File(dir,"x").apply {writeText("test")}
            host.action("limit","1")
            assertEquals(1,next().getInt("limit"))
            denied(400){host.action("limit","5121")}
            host.upload(photo,"x.png","image/png",false,quote=reply)
            val photoRow=messages().getJSONObject(2)
            assertEquals(reply,photoRow.getString("quote"))
            val key=photoRow.getString("id")
            guest.upload(photo,"answer.pdf","application/pdf",quote=key)
            assertEquals(key,messages().getJSONObject(3).getString("quote"))
            denied(403){guest.download(key,ByteArrayOutputStream())}
            guest.download(key,ByteArrayOutputStream(),true)
            host.clear(false)
            assertEquals(0,messages().length())
            guest.download(key,ByteArrayOutputStream(),true)
            host.clear(true)
            assertEquals(0,messages().length())
            denied(404){guest.download(key,ByteArrayOutputStream(),true)}
            host.stopEvents()
            reader.join(2000)
        }
    }

    @Test fun viewOnlyTextUsesBoundedExcerpt(){
        val dir=Files.createTempDirectory("snippet").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val guest=RoomClient(room.url).join(room.code,"Guest")
            val sample=File(dir,"sample").apply {writeText("abcd".repeat(4000))}
            host.upload(sample,"a.txt","text/plain",false)
            val queue=LinkedBlockingQueue<JSONObject>()
            val reader=thread(isDaemon=true){runCatching {guest.events {queue.add(it)}}}
            val key=requireNotNull(queue.poll(5,TimeUnit.SECONDS)).getJSONArray("messages").getJSONObject(1).getString("id")
            denied(403){guest.download(key,ByteArrayOutputStream())}
            val preview=ByteArrayOutputStream()
            guest.download(key,preview,true)
            assertEquals(2048,preview.size())
            guest.stopEvents()
            reader.join(2000)
        }
    }

    @Test fun customPortHasFourOrFiveDigitsAndBindsExclusively(){
        assertEquals(0,parseRoomPort("",true))
        assertEquals(1024,parseRoomPort("1024"))
        assertEquals(65535,parseRoomPort("65535"))
        listOf("","0","443","1023","08080","65536","123456","1a34","-1234"," 8080").forEach {
            assertNull(parseRoomPort(it))
        }
        val dir=Files.createTempDirectory("port").toFile()
        val chosen=java.net.ServerSocket(0).use {busy->
            LanRoom("127.0.0.1",File(dir,"busy"),byteArrayOf(),busy.localPort).use {room->
                assertTrue(runCatching {room.start("Host")}.exceptionOrNull() is java.net.BindException)
            }
            busy.localPort
        }
        LanRoom("127.0.0.1",dir,byteArrayOf(),chosen).use {room->
            room.start("Host")
            assertEquals("http://127.0.0.1:$chosen",room.url)
            RoomClient(room.url).join(room.code,"Sam")
        }
    }

    @Test fun reconnectIdleGuestAndExpireOnlyAfterGrace(){
        val dir=Files.createTempDirectory("heartbeat").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            var now=0L
            room.clock={now}
            room.start("Host")
            val guest=RoomClient(room.url).join(room.code,"Sam")
            now+=180000
            guest.action("ping")
            now+=SESSION_GRACE_MS-1
            guest.send("still here")
            now+=SESSION_GRACE_MS+1
            denied(401){guest.action("ping")}
        }
    }

    @Test fun slicedUploadAndFailedReadsLeaveNoResidue(){
        val dir=Files.createTempDirectory("chunks").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val guest=RoomClient(room.url).join(room.code,"Sam")
            val payload=ByteArray(CHUNK_SIZE*3+111){it.toByte()}
            denied(416){guest.upload(payload.inputStream(),payload.size+1,"short.bin","application/octet-stream",true)}
            assertTrue(dir.listFiles()!!.isEmpty())
            guest.upload(payload.inputStream(),payload.size,"test.bin","application/octet-stream",true)
            val result=dir.listFiles()!!.single()
            assertArrayEquals(payload,result.readBytes())
            val original=room.url
            val host=RoomClient(original,room.host,"host")
            host.action("limit","1")
            denied(413){guest.upload(payload.inputStream(),payload.size,"large.bin","application/octet-stream",true)}
            assertEquals(1,dir.listFiles()!!.size)
        }
    }

    @Test fun diskErrorsAreNotReportedAsQuota(){
        assertEquals(500,writeStatus(IOException("Permission denied")))
        assertEquals(507,writeStatus(IOException("ENOSPC")))
        val dir=Files.createTempDirectory("write-error").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val guest=RoomClient(room.url).join(room.code,"Sam")
            assertTrue(dir.delete())
            assertTrue(dir.createNewFile())
            denied(500){guest.upload(byteArrayOf(1).inputStream(),1,"test.bin","application/octet-stream",true)}
            assertTrue(dir.delete())
            room.quotaBytes=1
            guest.upload(byteArrayOf(1).inputStream(),1,"test.bin","application/octet-stream",true)
            denied(412){guest.upload(byteArrayOf(2).inputStream(),1,"other.bin","application/octet-stream",true)}
            assertEquals(1,dir.listFiles()!!.size)
        }
    }

    @Test fun transferWhilePreviewsBusyAndRecoverMissingRoomFolder(){
        val dir=Files.createTempDirectory("busy").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val guest=RoomClient(room.url).join(room.code,"Sam")
            val payload=ByteArray(CHUNK_SIZE+75){it.toByte()}
            fun upload(client:RoomClient)=client.upload(payload.inputStream(),payload.size,"pic.png","image/png",true)
            upload(host)
            val key=dir.listFiles()!!.single().name
            val inUse=CountDownLatch(2)
            val release=CountDownLatch(1)
            room.thumbnail={_,_->inUse.countDown();release.await(10,TimeUnit.SECONDS);byteArrayOf(1)}
            val pool=Executors.newFixedThreadPool(6)
            try {
                val previews=List(2){pool.submit<ByteArray>{guest.thumbnail(key)}}
                assertTrue(inUse.await(4,TimeUnit.SECONDS))
                val writes=listOf(host,guest).map {c->pool.submit {repeat(3){upload(c)}}}
                val reads=List(2){pool.submit<ByteArray>{
                    ByteArrayOutputStream().also {guest.download(key,it)}.toByteArray()
                }}
                reads.forEach {assertArrayEquals(payload,it.get(8,TimeUnit.SECONDS))}
                writes.forEach {it.get(8,TimeUnit.SECONDS)}
                release.countDown()
                previews.forEach {assertArrayEquals(byteArrayOf(1),it.get())}
                assertEquals(7,dir.listFiles()!!.size)
                dir.listFiles()!!.forEach {assertArrayEquals(payload,it.readBytes())}
                assertTrue(dir.deleteRecursively())
                room.quotaBytes=payload.size.toLong()
                upload(guest)
                val recovered=dir.listFiles()!!.single()
                val dest=ByteArrayOutputStream()
                host.download(recovered.name,dest)
                assertArrayEquals(payload,dest.toByteArray())
                denied(404){guest.download(key,ByteArrayOutputStream())}
            }finally{release.countDown();pool.shutdownNow()}
        }
    }

    @Test fun interruptedDownloadDoesNotDuplicateBytes(){
        val bytes=ByteArray(230000){(it%251).toByte()}
        java.net.ServerSocket(0,3,java.net.InetAddress.getByName("127.0.0.1")).use {server->
            val worker=thread(isDaemon=true){
                repeat(2){attempt->
                    server.accept().use {socket->
                        val input=socket.getInputStream().bufferedReader()
                        while(!input.readLine().isNullOrBlank())Unit
                        val output=socket.getOutputStream()
                        output.write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
                        output.write(bytes,0,if(attempt==0)83119 else bytes.size)
                    }
                }
            }
            val dest=ByteArrayOutputStream()
            RoomClient("http://127.0.0.1:${server.localPort}").download(java.util.UUID.randomUUID().toString(),dest)
            worker.join(5000)
            assertArrayEquals(bytes,dest.toByteArray())
        }
    }
    @Test fun fiveGiBOffsetsAndScopedDownload(){
        val dir=Files.createTempDirectory("large").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val guest=RoomClient(room.url).join(room.code,"Guest")
            fun connection(path:String)=java.net.URL(room.url+path).openConnection() as java.net.HttpURLConnection
            fun slice(offset:Long,size:Long):Int {
                val c=connection("/file")
                c.setRequestProperty("Authorization","Bearer "+guest.token)
                c.setRequestProperty("X-Upload","a".repeat(32))
                c.setRequestProperty("X-Size",size.toString())
                c.setRequestProperty("X-Offset",offset.toString())
                c.setRequestProperty("Content-Type","video/mp4")
                c.doOutput=true
                c.outputStream.use {it.write(77)}
                return c.responseCode.also {c.disconnect()}
            }
            assertEquals(413,slice(0,100L*1048576+1))
            host.action("limit","5120")
            assertEquals(413,slice(0,FILE_LIMIT+1))
            assertEquals(200,slice(0,FILE_LIMIT))
            val file=dir.listFiles()!!.single()
            // Sparse hole between the first and last chunk keeps this boundary test disk-safe.
            RandomAccessFile(file,"rw").use {it.setLength(FILE_LIMIT-1)}
            assertEquals(200,slice(FILE_LIMIT-1,FILE_LIMIT))
            assertEquals(5368709120L,file.length())
            val c=connection("/ticket")
            c.setRequestProperty("Authorization","Bearer "+guest.token)
            c.setRequestProperty("Content-Type","application/json")
            c.doOutput=true
            c.outputStream.use {it.write(JSONObject().put("id",file.name).toString().toByteArray())}
            val url=JSONObject(c.inputStream.bufferedReader().use {it.readText()}).getString("url")
            val get=connection(url)
            get.setRequestProperty("Range","bytes=${FILE_LIMIT-2}-")
            assertEquals(206,get.responseCode)
            assertArrayEquals(byteArrayOf(0,77),get.inputStream.use {it.readBytes()})
            guest.leave()
            assertEquals(401,connection(url).responseCode)
        }
    }

    @Test fun overflowAlbumKeepsEveryId(){
        val rows=List(13){JSONObject().put("id",it).put("sender","a").put("album","album").put("type","image/jpeg")}
        val group=com.neoxr.notify.ui.chatAlbums(rows).single()
        assertEquals(rows,group)
        assertEquals(7,group.size-com.neoxr.notify.ui.albumLines(group.take(6)).flatten().size)
    }

    @Test fun mediaCaptionAndGrouping(){
        val dir=Files.createTempDirectory("album").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val group=java.util.UUID.randomUUID().toString()
            for(type in listOf("image/png","video/mp4"))host.upload(byteArrayOf(1).inputStream(),1L,"f",type,true,"Pagi + 🌤",group)
            val queue=LinkedBlockingQueue<JSONObject>()
            thread(isDaemon=true){runCatching {host.events {queue.add(it)}}}
            val items=queue.poll(5,TimeUnit.SECONDS)!!.getJSONArray("messages")
            val rows=List(items.length()){items.getJSONObject(it)}
            assertEquals("Pagi + 🌤",rows.first().getString("caption"))
            assertEquals(2,com.neoxr.notify.ui.chatAlbums(rows).single().size)
            rows.last().put("sender","other")
            assertEquals(2,com.neoxr.notify.ui.chatAlbums(rows).size)
            host.stopEvents()
        }
    }
    @Test fun clickableLinksKeepPunctuationOutside(){
        val text="Buka (https://example.org/a?q=7) dan www.example.net. javascript:alert(1) https://someone@example.com"
        val links=com.neoxr.notify.ui.chatLinks(text).toList()
        assertEquals(listOf("https://example.org/a?q=7","https://www.example.net"),links.map {it.third})
        assertEquals("www.example.net",text.substring(links[1].first,links[1].second))
    }
    @Test fun longChatTextSplitsSafelyAndFlagsOversizedMessages(){
        val long="Halo dunia ".repeat(2500)
        assertTrue(com.neoxr.notify.ui.shouldOpenFullText(long))
        val chunks=com.neoxr.notify.ui.splitChatChunks(long)
        assertTrue(chunks.size>10)
        assertTrue(chunks.all {it.length<=800})
        val emoji="A".repeat(799)+"😀"+"B".repeat(20)
        val emojiChunks=com.neoxr.notify.ui.splitChatChunks(emoji)
        assertEquals(2,emojiChunks.size)
        assertFalse(emojiChunks[0].last().isHighSurrogate())
        assertTrue(emojiChunks[1].startsWith("😀"))
        assertTrue(com.neoxr.notify.ui.shouldOpenFullText("x\n".repeat(45)))
        assertFalse(com.neoxr.notify.ui.shouldOpenFullText("Pesan singkat"))
    }
    @Test fun cancelCleansPartialAndKeepsSession(){
        val dir=Files.createTempDirectory("cancel").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val guest=RoomClient(room.url).join(room.code,"Guest")
            val control=UploadControl()
            val source=object:ByteArrayInputStream(ByteArray(CHUNK_SIZE+30)){
                override fun read(buf:ByteArray,off:Int,len:Int):Int {
                    if(pos>=CHUNK_SIZE)control.cancel()
                    return super.read(buf,off,len)
                }
            }
            val result=runCatching {
                guest.upload(source,(CHUNK_SIZE+30).toLong(),"stop.bin","application/octet-stream",true,control=control)
            }
            assertTrue(result.exceptionOrNull() is CancellationException)
            assertTrue(dir.listFiles()!!.isEmpty())
            guest.send("still connected")
            guest.upload(byteArrayOf(7).inputStream(),1,"ok.bin","application/octet-stream",true)
            assertArrayEquals(byteArrayOf(7),dir.listFiles()!!.single().readBytes())
        }
    }

    @Test fun cancelLastSliceBeforePublishAndContinueQueue(){
        val dir=Files.createTempDirectory("cancel-final").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val sender=RoomClient(room.url).join(room.code,"Guest")
            val progress=mutableListOf<Int>()
            lateinit var active:UploadControl
            active=UploadControl {
                progress.add(it)
                if(it==99)active.cancel()
            }
            val waiting=UploadControl()
            waiting.cancel()
            val bytes=ByteArray(CHUNK_SIZE*2)
            for(control in listOf(active,waiting)){
                val result=runCatching {
                    sender.upload(bytes.inputStream(),bytes.size.toLong(),"cancel.bin","application/octet-stream",true,control=control)
                }
                assertTrue(result.exceptionOrNull() is CancellationException)
                assertTrue(dir.listFiles()!!.isEmpty())
            }
            assertEquals(listOf(50,99),progress)
            sender.upload(bytes.inputStream(),bytes.size.toLong(),"keep.bin","application/octet-stream",true,control=UploadControl {progress.add(it)})
            assertEquals(listOf(50,99,50,99,100),progress)
            val host=RoomClient(room.url,room.host,"host")
            val events=LinkedBlockingQueue<JSONObject>()
            thread(isDaemon=true){runCatching {host.events {events.add(it)}}}
            val messages=requireNotNull(events.poll(5,TimeUnit.SECONDS)).getJSONArray("messages")
            host.stopEvents()
            assertEquals(listOf("keep.bin"),(0 until messages.length()).mapNotNull {messages.getJSONObject(it).optString("file").takeIf(String::isNotEmpty)})
        }
    }

    @Test fun roomSupports250Participants(){
        val dir=Files.createTempDirectory("room-250").toFile()
        val origin="https://chat.example.com"
        LanRoom("127.0.0.1",dir,byteArrayOf(),0,null,origin).use {room->
            room.start("Host")
            val port=java.net.URI(room.url).port
            fun joinAs(index:Int,code:String,name:String):Pair<Int,String> {
                val body=JSONObject().put("code",code).put("name",name).toString().toByteArray()
                val ip="${if(index<200) "198.51.100" else "203.0.113"}.${if(index<200) index+1 else index-199}"
                java.net.Socket("127.0.0.1",port).use {socket->
                    socket.soTimeout=5000
                    socket.getOutputStream().write(
                        ("POST /join HTTP/1.1\r\nHost: chat.example.com\r\nOrigin: $origin\r\nCF-Connecting-IP: $ip\r\n"+
                            "X-Forwarded-Proto: https\r\nContent-Type: application/json\r\n"+
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()+body
                    )
                    val response=socket.getInputStream().readBytes().toString(Charsets.UTF_8)
                    val status=response.lineSequence().first().split(' ')[1].toInt()
                    val json=response.substringAfter("\r\n\r\n")
                    return status to json
                }
            }
            for(i in 1 until ROOM_MEMBER_LIMIT){
                val code=room.invite()
                val (status,_)=joinAs(i,code,"Guest$i")
                assertEquals("guest $i join status",200,status)
            }
            val (overflowStatus,_)=joinAs(ROOM_MEMBER_LIMIT,room.invite(),"Guest250")
            assertEquals(409,overflowStatus)

            val host=RoomClient(room.url,room.host,"host")
            val events=LinkedBlockingQueue<JSONObject>()
            thread(isDaemon=true){runCatching {host.events {events.add(it)}}}
            val snapshot=requireNotNull(events.poll(5,TimeUnit.SECONDS))
            host.stopEvents()
            assertEquals(ROOM_MEMBER_LIMIT,snapshot.getInt("people"))
            val members=snapshot.getJSONArray("members")
            assertEquals(ROOM_MEMBER_LIMIT,members.length())
            for(i in 0 until members.length()){
                assertTrue(members.getJSONObject(i).getInt("color") in 0..6)
            }
        }
    }

    @Test fun messageLimitAllows25000Characters(){
        val dir=Files.createTempDirectory("msg-limit").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val queue=LinkedBlockingQueue<JSONObject>()
            val reader=thread(isDaemon=true){runCatching {host.events {queue.add(it)}}}
            fun next()=requireNotNull(queue.poll(5,TimeUnit.SECONDS))
            next()
            val maxText="a".repeat(25000)
            host.send(maxText)
            val sent=next().getJSONArray("messages").getJSONObject(0)
            val id=sent.getString("id")
            assertEquals(25000,sent.getString("text").length)
            denied(400){host.send("a".repeat(25001))}
            val editedText="b".repeat(25000)
            host.edit(id,editedText)
            assertEquals(25000,next().getJSONArray("messages").getJSONObject(0).getString("text").length)
            denied(400){host.edit(id,"b".repeat(25001))}
            host.stopEvents()
            reader.join(2000)
        }
    }
}
