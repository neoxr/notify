package com.neoxr.notify.server

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import javax.crypto.KeyGenerator

class PermanentRoomTest {
    private val root=Files.createTempDirectory("permanent").toFile()
    private val files=File(root,"files")
    private val key=KeyGenerator.getInstance("AES").apply {init(256)}.generateKey()
    private val storage=RoomStorage(root,key)
    private fun host()=LanRoom("127.0.0.1",files,byteArrayOf(),0,RoomStorage(root,key)).apply {start("Host")}
    private fun LanRoom.owner()=RoomClient(url,host,"host")
    private fun LanRoom.add(name:String)=RoomClient(url).join(invite(),name)
    private fun RoomClient.snapshot():JSONObject {
        var result:JSONObject?=null
        runCatching {events {result=it;stopEvents()}}
        return requireNotNull(result)
    }
    private fun post(url:String,body:JSONObject):Pair<Int,JSONObject> {
        val conn=URL(url).openConnection() as HttpURLConnection
        conn.requestMethod="POST"
        conn.setRequestProperty("Content-Type","application/json")
        conn.doOutput=true
        conn.outputStream.use {it.write(body.toString().toByteArray())}
        val code=conn.responseCode
        return code to if(code==200)JSONObject(conn.inputStream.bufferedReader().use {it.readText()}) else JSONObject()
    }
    @org.junit.After fun cleanup(){root.deleteRecursively()}

    @Test fun albumRecallSurvivesRestartAndLocalHide(){
        val (guest,ids)=host().use {room->
            val recipient=room.add("Receiver")
            val owner=room.owner()
            val album=java.util.UUID.randomUUID().toString()
            for(type in listOf("image/png","video/mp4","image/jpeg")){
                owner.upload("data".byteInputStream(),4,"media",type,true,"",album)
            }
            val rows=recipient.snapshot().getJSONArray("messages")
            val group=com.neoxr.notify.ui.chatAlbums(List(rows.length()){rows.getJSONObject(it)}).single {it.size==3}
            val ids=group.map {it.getString("id")}.toSet()
            assertEquals(403,(runCatching {recipient.removeMessages(ids,true)}.exceptionOrNull() as RoomError).status)
            recipient.removeMessages(ids,false)
            assertFalse(recipient.snapshot().has("recalled"))
            assertTrue(ids.all {File(files,it).exists()})
            owner.upload("more".byteInputStream(),4,"later","image/png",true,"",album)
            owner.removeMessages(ids,true)
            assertTrue(ids.none {File(files,it).exists()})
            recipient to ids
        }
        host().use {room->
            assertEquals(200,guest.reconnect(room.url))
            val snapshot=guest.snapshot()
            val deleted=snapshot.getJSONArray("recalled")
            assertEquals(ids,List(deleted.length()){deleted.getString(it)}.toSet())
            val rows=snapshot.getJSONArray("messages")
            assertEquals(listOf("later"),List(rows.length()){rows.getJSONObject(it)}.filter {it.has("file")}.map {it.getString("file")})
        }
    }

    @Test fun recallOnlyRemovesUnmodifiedCopiesFromSameSession(){
        val copies=mutableMapOf("one" to "photo","two" to "video","three" to "audio","other" to "photo")
        copies.forEach {(uri,body)->
            MediaReceipts.remember(storage,if(uri=="other")"other" else "room",if(uri=="other")"one" else uri,
                uri,MediaReceipts.checksum(body.byteInputStream()))
        }
        copies["two"]="edited"
        fun recall()=MediaReceipts.recall(RoomStorage(root,key),"room",setOf("one","two","three"),
            {copies[it]?.byteInputStream()},{copies.remove(it)!=null})
        recall()
        recall()
        assertEquals(mapOf("two" to "edited","other" to "photo"),copies)
    }

    @Test fun stopRestartAndRediscoverWithSameToken(){
        val guest=host().use {room->
            val guest=room.add("Sam")
            guest.send("persist this")
            guest.upload("file".byteInputStream(),4,"memo.txt","text/plain",true)
            room.owner().action("promote",guest.id,true)
            room.owner().action("lock",value=true)
            storage.write("profile",guest.profile())
            for(name in listOf("profile","room")){
                val body=File(root,name).readBytes().decodeToString()
                assertFalse(body.contains(guest.token))
                assertFalse(body.contains("persist this"))
            }
            guest
        }
        assertTrue(files.isDirectory)
        val saved=storage.read("profile")!!
        val restored=RoomClient(saved.getString("origin"),saved.getString("token"),saved.getString("id"),saved.getString("ticket"))
        host().use {room->
            assertEquals(200,restored.reconnect(room.url))
            assertEquals(room.url,restored.origin)
            assertEquals("",room.code)
            val state=restored.snapshot()
            assertTrue(state.getBoolean("locked"))
            assertTrue(state.getJSONArray("members").getJSONObject(1).getBoolean("admin"))
            val rows=state.getJSONArray("messages")
            assertEquals("persist this",rows.getJSONObject(1).getString("text"))
            val out=ByteArrayOutputStream()
            restored.download(rows.getJSONObject(2).getString("id"),out)
            assertEquals("file",out.toString())
        }
    }

    @Test fun onlyAdminsPinFiveAndDeletionFreesSlot(){
        val ids=host().use {room->
            val owner=room.owner()
            val guest=room.add("Member")
            repeat(6){guest.send("Message $it")}
            val rows=owner.snapshot().getJSONArray("messages")
            val ids=(1..6).map {rows.getJSONObject(it).getString("id")}
            assertEquals(403,(runCatching {guest.action("pin",ids.first(),true)}.exceptionOrNull() as RoomError).status)
            ids.take(5).forEach {owner.action("pin",it,true)}
            assertEquals(409,(runCatching {owner.action("pin",ids.last(),true)}.exceptionOrNull() as RoomError).status)
            guest.updateProfile("New name","")
            guest.leave()
            ids
        }
        host().use {room->
            val owner=room.owner()
            val rows=owner.snapshot().getJSONArray("messages")
            assertTrue((1..5).all {rows.getJSONObject(it).getBoolean("pinned") && rows.getJSONObject(it).getString("name")=="New name"})
            owner.removeMessages(setOf(ids.first()),true)
            owner.action("pin",ids.last(),true)
            owner.action("pin",ids.last(),false)
            val updated=room.owner().snapshot().getJSONArray("messages")
            assertEquals(4,(0 until updated.length()).count {updated.getJSONObject(it).optBoolean("pinned")})
        }
    }

    @Test fun leaveRevokeAndKickArePerDeviceEvenAfterRestart(){
        val guests=host().use {room->
            val people=(1..4).map {room.add("device$it")}
            assertEquals(4,people.map {it.token}.distinct().size)
            people[0].leave()
            room.owner().action("revoke",people[1].id)
            room.owner().action("kick",people[2].id)
            val events=room.owner().snapshot().getJSONArray("messages")
            for((index,kind) in listOf("revoke","kick").withIndex()){
                val event=events.getJSONObject(events.length()-2+index)
                assertEquals(kind,event.getString("kind"))
                assertEquals("Host",event.getString("actor"))
                assertEquals("device${index+2}",event.getString("name"))
            }
            people
        }
        host().use {room->
            guests.take(3).forEach {assertEquals(401,it.reconnect(room.url))}
            assertEquals(200,guests.last().reconnect(room.url))
            assertEquals(2,guests.last().snapshot().getJSONArray("members").length())
        }
    }

    @Test fun silentWifiLossExpiresPresenceButKeepsTrust(){
        host().use {room->
            val time=java.util.concurrent.atomic.AtomicLong()
            room.clock={time.get()}
            val guest=room.add("Phone")
            val owner=room.owner()
            fun open()=(URL(room.url+"/events").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Authorization","Bearer "+guest.token)
                setRequestProperty("X-Presence","1")
                readTimeout=3000
            }.inputStream.bufferedReader()
            fun checkPhone(expected:Boolean){
                val state=owner.snapshot()
                assertEquals(if(expected)2 else 1,state.getInt("people"))
                val members=state.getJSONArray("members")
                assertEquals(2,members.length())
                val phone=(0 until members.length()).map {members.getJSONObject(it)}.single {it.getString("id")==guest.id}
                assertEquals(expected,phone.getBoolean("online"))
            }
            open().use {stream->
                stream.readLine()
                checkPhone(true)
                time.set(5000)
                owner.send("one")
                val beat=JSONObject(stream.readLine()).getString("heartbeat")
                guest.action("ping",beat)
                time.set(16000)
                checkPhone(true)
                owner.send("two")
                // A different device or a server write cannot renew this socket.
                owner.action("ping",beat)
                time.set(20001)
                checkPhone(false)
            }
            assertEquals(200,guest.reconnect(room.url))
            open().use {it.readLine();checkPhone(true)}
        }
    }

    @Test fun idleIsNotLeaveAndAnotherHostCannotClaimDevice(){
        host().use {room->
            var time=0L
            room.clock={time}
            val guest=room.add("offline")
            time+=SESSION_GRACE_MS*100
            guest.action("ping")
            val other=RoomStorage(File(root,"other"),KeyGenerator.getInstance("AES").generateKey())
            LanRoom("127.0.0.1",File(other.root,"files"),byteArrayOf(),0,other).use {unknown->
                unknown.start("Other")
                assertTrue(runCatching {guest.reconnect(unknown.url)}.isFailure)
                assertEquals(room.url,guest.origin)
            }
            assertEquals(200,guest.reconnect(room.url))
        }
    }

    @Test fun endDeletesFilesAndRejectsReturningOfflineMembers(){
        val guest=host().use {room->
            val member=room.add("offline")
            member.upload("data".byteInputStream(),4,"item.txt","text/plain",true)
            room.end()
            assertFalse(files.exists())
            assertNull(storage.read("room"))
            assertEquals(410,member.reconnect(room.url))
            assertTrue(runCatching {member.send("after")}.isFailure)
            member
        }
        LanRoom("127.0.0.1",files,byteArrayOf(),0,storage).use {responder->
            responder.serveEnded()
            assertEquals(410,guest.reconnect(responder.url))
        }
        host().use {newRoom->
            assertEquals(410,guest.reconnect(newRoom.url))
            assertEquals(0,newRoom.owner().snapshot().getJSONArray("messages").length())
        }
    }

    @Test fun reinstallOnSamePortInvalidatesBrowserTicketAndAllowsPairing(){
        val original=host()
        val port=java.net.URI(original.url).port
        val join=JSONObject().put("name","Web").put("code",original.code)
        val old=original.use {post(it.url+"/join",join).second.getString("ticket")}
        val fresh=RoomStorage(File(root,"fresh"),KeyGenerator.getInstance("AES").generateKey())
        LanRoom("127.0.0.1",File(fresh.root,"files"),byteArrayOf(),port,fresh).use {room->
            room.start("New host")
            val body=JSONObject().put("ticket",old)
            assertEquals(401,post(room.url+"/resume",body).first)
            assertEquals(404,post(room.url+"/resume",body.put("nonce","probe")).first)
            val paired=post(room.url+"/join",join.put("code",room.code))
            assertEquals(200,paired.first)
            assertEquals(200,post(room.url+"/resume",JSONObject().put("ticket",paired.second.getString("ticket"))).first)
        }
    }

    @Test fun browserTicketRestoresAndExpiresOnRevokeOrEnd(){
        val browser=host().use {room->
            post(room.url+"/join",JSONObject().put("code",room.code).put("name","Web")).second
        }
        val body=JSONObject().put("ticket",browser.getString("ticket"))
        assertFalse(body.toString().contains(browser.getString("token")))
        host().use {room->
            assertEquals(browser.getString("id"),post(room.url+"/resume",body).second.getString("id"))
            room.owner().action("revoke",browser.getString("id"))
            assertEquals(401,post(room.url+"/resume",body).first)
            room.end()
            assertEquals(410,post(room.url+"/resume",body).first)
        }
    }

    @Test fun oldestFilesAndHistoryAreBounded(){
        host().use {room->
            room.quotaBytes=5
            val member=room.add("Sam")
            for(name in listOf("one","two"))member.upload(name.byteInputStream(),3,name,"text/plain",true)
            assertEquals("two",files.listFiles()!!.single().readText())
            repeat(103){member.send("row $it")}
            assertEquals(0,files.listFiles()!!.size)
        }
        host().use {room->
            val rows=room.owner().snapshot().getJSONArray("messages")
            assertEquals(100,rows.length())
            assertEquals("row 3",rows.getJSONObject(0).getString("text"))
        }
    }

    @Test fun onlyAdminsCanDissolveAndEndInvalidatesEveryone(){
        host().use {room->
            val admin=room.add("Sam")
            val other=room.add("Guest")
            assertEquals(403,(runCatching {admin.action("end")}.exceptionOrNull() as RoomError).status)
            room.owner().action("promote",admin.id,true)
            admin.action("end")
            assertEquals(410,other.reconnect(room.url))
            assertEquals(410,admin.reconnect(room.url))
            assertNull(storage.read("room"))
        }
    }

    @Test fun delayedExitCannotResumeOrRevokeAnotherDevice(){
        val guests=host().use {room->room.add("one") to room.add("two")}
        host().use {room->
            val exit=guests.first.exit
            assertEquals(403,post(room.url+"/resume",JSONObject().put("ticket",exit)).first)
            val anonymous=RoomClient(room.url)
            anonymous.depart(exit)
            anonymous.depart(exit)
            assertEquals(401,guests.first.reconnect(room.url))
            assertEquals(200,guests.second.reconnect(room.url))
        }
    }

    @Test fun tamperedEncryptedProfileIsRejected(){
        storage.write("profile",JSONObject().put("id","not plaintext"))
        val file=File(root,"profile")
        val data=file.readBytes()
        data[data.lastIndex]=(data.last().toInt() xor 1).toByte()
        file.writeBytes(data)
        assertTrue(runCatching {storage.read("profile")}.isFailure)
    }
}
