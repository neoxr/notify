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
            host.download(key,dest)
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
            assertEquals(2,messages().length())
            val photo=File(dir,"x").apply {writeText("test")}
            host.action("limit","1")
            assertEquals(1,next().getInt("limit"))
            denied(400){host.action("limit","201")}
            host.upload(photo,"x.png","image/png",false)
            val key=messages().getJSONObject(2).getString("id")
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
}
