package com.neoxr.notify.server

import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChatFeaturesTest {
    @Test fun extensionsAndAliases(){
        mapOf("audio/mpeg" to "mp3","audio/x-m4a" to "m4a","audio/ogg" to "ogg",
            "audio/opus" to "opus","audio/x-wav" to "wav","audio/flac" to "flac").forEach {(type,ext)->
            assertEquals(ext,fileExtension("recording",attachmentType("recording",type)))
        }
        assertEquals("opus",fileExtension("voice.OPUS","audio/ogg"))
        assertEquals("audio/opus",attachmentType("voice.opus","application/octet-stream"))
        assertEquals("application/octet-stream",attachmentType("file.html","text/html"))
        assertEquals("mp3",fileExtension(shortFileName("a".repeat(200)+".MP3"),""))
    }

    @Test fun transferAndAtomicSelection(){
        val dir=Files.createTempDirectory("chat").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val guest=RoomClient(room.url).join(room.code,"Guest")
            val queue=LinkedBlockingQueue<JSONObject>()
            thread(isDaemon=true){runCatching {host.events {queue.add(it)}}}
            fun last():JSONObject {
                val list=requireNotNull(queue.poll(5,TimeUnit.SECONDS)).getJSONArray("messages")
                return list.getJSONObject(list.length()-1)
            }
            assertEquals("join",last().getString("kind"))
            val counts=mutableListOf<Long>()
            val bytes=ByteArray(530000)
            val control=UploadControl()
            control.onBytes={n,total->assertEquals(bytes.size.toLong(),total);counts.add(n)}
            guest.upload(bytes.inputStream(),bytes.size.toLong(),"voice","audio/mp4; codecs=aac",true,control=control)
            assertEquals(listOf(0L,524288L,530000L),counts)
            val file=last()
            assertEquals("m4a",file.getString("ext"))
            val id=file.getString("id")
            host.send("Reply",id)
            val reply=last()
            assertEquals(id,reply.getString("quote"))
            val ids=setOf(id,reply.getString("id"))
            assertEquals(403,(runCatching {guest.removeMessages(ids,true)}.exceptionOrNull() as RoomError).status)
            host.download(id,java.io.ByteArrayOutputStream())
            guest.removeMessages(ids,false)
            assertEquals("Reply",last().getString("text"))
            host.removeMessages(ids,true)
            assertEquals("join",last().getString("kind"))
            assertEquals(404,(runCatching {guest.download(id,java.io.ByteArrayOutputStream())}.exceptionOrNull() as RoomError).status)
            host.stopEvents()
        }
    }
}
