package com.neoxr.notify.server

import java.net.Socket
import java.net.URI
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TunnelTest {
    @Test fun permanentLinksAreStrict(){
        val key="a".repeat(32)
        assertEquals(origin to key, permanentInvite("$origin/r/$key"))
        for(url in listOf("http://chat.example.com/r/$key","$origin/r/","$origin/r/$key?extra","$origin/r/$key/","https://user@chat.example.com/r/$key")) assertNull(permanentInvite(url))
    }
    private val origin="https://chat.example.com"
    @Test fun cloudInviteRequiresTrustedFormat(){
        assertEquals(origin,cloudOrigin("chat.example.com/"))
        assertEquals(origin to "A2BC99",cloudInvitation("chat.example.com/#a2bc99"))
        assertNull(cloudOrigin("http://chat.example.com"))
        assertEquals(origin to "A2BC99",cloudInvitation(" https://CHAT.example.com/#a2bc99 "))
        for(link in listOf(origin,"$origin/#123456","$origin/path#A2BC99","$origin/#A2BC99#X",
            "http://192.168.1.2:7777/#A2BC99","https://user@chat.example.com/#A2BC99")){
            assertNull(link,cloudInvitation(link))
        }
    }
    @Test fun validateModes(){
        assertEquals(origin,roomOrigin("https://CHAT.example.com:443/"))
        assertEquals("https://one.trycloudflare.com",roomOrigin("https://one.trycloudflare.com"))
        assertEquals("http://192.168.1.7:8080",roomOrigin("http://192.168.1.7:8080"))
        for(url in listOf("https://localhost","https://127.0.0.1","https://room.local","https://[::1]",
            "https://user@chat.example.com","$origin/path","$origin#invite","$origin?code","$origin:444","http://chat.example.com")){
            assertTrue(url,runCatching {roomOrigin(url)}.isFailure)
        }
    }

    @Test fun onlyTrustForwardingFromConfiguredTunnel(){
        val local="http://127.0.0.1:8080"
        val h=mapOf("host" to "chat.example.com","cf-connecting-ip" to "203.0.113.1","x-forwarded-proto" to "https","origin" to origin)
        assertEquals("203.0.113.1",roomPeer("127.0.0.1",local,origin,h))
        assertNull(roomPeer("127.0.0.1",local,"",h))
        assertNull(roomPeer("192.168.0.5",local,origin,h))
        for(bad in listOf("host" to "other.example.com","origin" to "https://other.example.com","x-forwarded-proto" to "http"))
            assertNull(roomPeer("127.0.0.1",local,origin,h+bad))
    }

    @Test fun proxyBodyIsBounded(){
        val raw="2\r\nab\r\n3\r\ncde\r\n0\r\n\r\n"
        assertEquals("abcde",tunnelBody(raw.byteInputStream(),5).decodeToString())
        for(bad in listOf(raw,"Z\r\n","1\r\na\r\n","-1\r\n","0\r\ntrailer")){
            assertTrue(runCatching {tunnelBody(bad.byteInputStream(),4)}.isFailure)
        }
    }

    @Test fun tunnelJoinSyncAndLocalHost(){
        val dir=Files.createTempDirectory("tunnel").toFile()
        LanRoom("127.0.0.1",dir,byteArrayOf(),0,null,origin).use {room->
            room.start("Host")
            val owner=RoomClient(room.url,room.host,"host")
            fun post(path:String,body:JSONObject,token:String=""):JSONObject {
                val bytes=body.toString().toByteArray()
                return Socket("127.0.0.1",URI(room.url).port).use {socket->
                    socket.soTimeout=3000
                    socket.getOutputStream().apply {
                        write(("POST /$path HTTP/1.1\r\nHost: chat.example.com\r\nOrigin: $origin\r\n"+
                            "CF-Connecting-IP: 203.0.113.7\r\nX-Forwarded-Proto: https\r\nAuthorization: Bearer $token\r\n"+
                            "Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\n\r\n").toByteArray())
                        write(bytes)
                        flush()
                    }
                    val response=socket.getInputStream().bufferedReader().readText()
                    assertTrue(response.take(50),response.startsWith("HTTP/1.1 200"))
                    JSONObject(response.substringAfter("\r\n\r\n"))
                }
            }
            val guest=post("join",JSONObject().put("code",room.code).put("name","Guest"))
            val token=guest.getString("token")
            post("action",JSONObject().put("op","profile").put("name","NewGuest").put("avatar","data:image/jpeg;base64,/9j/AA=="),token)
            val initial=post("sync",JSONObject(),token)
            assertTrue(initial.getJSONArray("members").toString().contains("NewGuest"))
            owner.send("Hello")
            val update=post("sync",JSONObject().put("cursor",initial.getString("cursor")),token)
            assertEquals("Hello",update.getJSONArray("messages").getJSONObject(1).getString("text"))
            owner.typing(true)
            val presence=post("sync",JSONObject().put("cursor",update.getString("cursor")),token)
            assertEquals("Host",presence.getString("typing"))
            assertFalse(presence.has("messages"))
        }
    }
}
