package com.neoxr.notify.server

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class CallRegistryTest {
    private var now=0L
    private val calls=CallRegistry {now}.apply {listOf("a","b","c").forEach {register(it)}}
    private val id=UUID.randomUUID().toString()
    private fun send(actor:String,op:String,peer:String="b",allowed:Boolean=true)=calls.update(actor,
        JSONObject().put("op",op).put("id",id).put("peer",peer).put("sdp","v=0\r\n$op")){allowed}

    @Test fun restrictsRolesAndNegotiationOrder(){
        assertEquals(403,send("a","dial",allowed=false))
        assertEquals(404,send("a","dial","web"))
        assertEquals(200,send("a","dial"))
        assertEquals(409,send("c","dial"))
        assertEquals(403,send("a","accept"))
        assertEquals(403,send("a","offer"))
        assertEquals(404,send("c","hangup"))
        assertEquals(200,send("b","accept"))
        assertEquals(409,send("b","answer"))
        assertEquals(403,send("b","offer"))
        assertEquals(200,send("a","offer"))
        assertEquals("v=0\r\noffer",calls.snapshot("b")?.getString("sdp"))
        assertNull(calls.snapshot("c"))
        assertEquals(200,send("b","answer"))
        assertEquals("v=0\r\nanswer",calls.snapshot("a")?.getString("sdp"))
        calls.leave("b")
        assertNull(calls.snapshot("a"))
        assertFalse(calls.available("b"))
    }
    @Test fun declinesAndTimeouts(){
        assertEquals(200,send("a","dial"))
        assertEquals(200,send("b","hangup"))
        assertNull(calls.snapshot("a"))
        assertEquals(200,send("a","dial"))
        now+=41000
        assertTrue(calls.expire())
        assertNull(calls.snapshot("b"))
        assertEquals(200,send("a","dial"))
        assertEquals(200,send("b","accept"))
        now+=46000
        assertTrue(calls.expire())
        assertNull(calls.snapshot("a"))
    }
    @Test fun roomDeliversOnlyPrivateSignalsWhileMessagesContinue(){
        LanRoom("127.0.0.1",Files.createTempDirectory("calls").toFile(),byteArrayOf()).use {room->
            room.start("Host")
            val host=RoomClient(room.url,room.host,"host")
            val guest=RoomClient(room.url).join(room.code,"Guest")
            val web=RoomClient(room.url).join(room.invite(),"Web")
            host.call("register")
            guest.call("register")
            fun events(c:RoomClient)=LinkedBlockingQueue<JSONObject>().also {queue->
                thread(isDaemon=true){runCatching {c.events {queue.add(it)}}}
            }
            fun next(queue:LinkedBlockingQueue<JSONObject>)=requireNotNull(queue.poll(5,TimeUnit.SECONDS))
            val a=events(host)
            val b=events(guest)
            val w=events(web)
            next(a);next(b);next(w)
            fun update():Pair<JSONObject,JSONObject>{
                assertFalse(next(w).has("call"))
                return next(a) to next(b)
            }
            host.call("dial",id,guest.id,true)
            val ringing=update()
            assertTrue(ringing.first.getJSONObject("call").getBoolean("caller"))
            assertTrue(ringing.second.getJSONObject("call").getBoolean("video"))
            guest.call("accept",id)
            assertTrue(update().first.getJSONObject("call").getBoolean("accepted"))
            host.call("offer",id,sdp="v=0\r\nprivate")
            assertEquals("v=0\r\nprivate",update().second.getJSONObject("call").getString("sdp"))
            guest.call("answer",id,sdp="v=0\r\nanswer")
            assertEquals("v=0\r\nanswer",update().first.getJSONObject("call").getString("sdp"))
            web.send("still here")
            assertTrue(update().second.getJSONArray("messages").toString().contains("still here"))
            guest.call("hangup",id)
            assertFalse(update().first.has("call"))
            listOf(host,guest,web).forEach {it.stopEvents()}
        }
    }
}
