package com.neoxr.notify.server

import com.neoxr.notify.ui.albumLines
import com.neoxr.notify.ui.panLimit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class ChatChangesTest {
    @Test fun oddAlbumsUseOneWideRowAndNoEmptyCells(){
        for(n in 2..6){
            val photos=(1..n).toList()
            val rows=albumLines(photos)
            assertEquals(photos,rows.flatten())
            assertEquals(if(n%2==1)1 else 2,rows.first().size)
            assertTrue(rows.drop(1).all {it.size==2})
        }
        assertEquals(listOf(listOf(1),listOf(2,3)),albumLines(listOf(1,2,3)))
    }

    @Test fun fittedImageDoesNotPanIntoEmptySpace(){
        assertEquals(0f,panLimit(800f,400f,1f))
        assertEquals(0f,panLimit(800f,400f,2f))
        assertEquals(100f,panLimit(800f,400f,2.5f))
        assertEquals(300f,panLimit(400f,400f,2.5f))
    }

    @Test fun snapshotReusesUnchangedMessagesOnSendEditAndDelete(){
        fun snapshot(vararg texts:String)=JSONArray().apply {
            texts.forEachIndexed {i,text->put(JSONObject().put("id","m$i").put("text",text))}
        }
        val rows=mergeChatRows(emptyList(),snapshot("A","B"))
        assertSame(rows,mergeChatRows(rows,snapshot("A","B")))
        val added=mergeChatRows(rows,snapshot("A","B","C"))
        assertSame(rows[0],added[0])
        assertSame(rows[1],added[1])
        val edited=mergeChatRows(added,snapshot("A","D","C"))
        assertNotSame(added[1],edited[1])
        assertSame(added[2],edited[2])
        val left=mergeChatRows(edited,JSONArray().put(JSONObject(edited.last().toString())))
        assertSame(added[2],left.single())
    }

    @Test fun chatWorksBeforeDuringAndAfterWebhookListener(){
        val dir=Files.createTempDirectory("independent-lan").toFile()
        val webhook=WebhookServer(0,"/hook","token"){WebhookResult(200,"ok")}
        LanRoom("127.0.0.1",dir,byteArrayOf()).use {room->
            room.start("Host")
            val guest=RoomClient(room.url).join(room.code,"Guest")
            guest.send("Before")
            try{
                webhook.start()
                guest.send("During")
            }finally{webhook.stop()}
            guest.send("After")
            guest.leave()
        }
    }
}
