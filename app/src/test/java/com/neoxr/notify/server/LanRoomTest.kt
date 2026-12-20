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
}
