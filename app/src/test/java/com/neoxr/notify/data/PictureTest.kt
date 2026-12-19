package com.neoxr.notify.data

import com.neoxr.notify.notify.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PictureTest {
    @Test fun allowedHostsAreExact() {
        val url = "https://telegra.ph/file/example.jpg"
        assertNotNull(trustedImage(url,"example.org, TELEGRA.PH"))
        listOf(url.replace("https:", "http:"),url.replace("ph/","ph.other/"),
            url.replace("ph/","ph:8080/"), url.replace("ph/","ph@other.org/")).forEach {
            assertNull(trustedImage(it,"telegra.ph"))
        }
        assertNull(trustedImage(url,""))
    }

    @Test fun supportsRawAndTypedBase64() {
        val bytes = byteArrayOf(-1,-40,-1)
        assertArrayEquals(bytes,inlineImage("/9j/"))
        assertArrayEquals(bytes,inlineImage("data:image/jpeg;base64,/9j/"))
        for (invalid in listOf("data:text/html;base64,/9j/", "!!!invalid", "A".repeat(1048577)))
            assertTrue(runCatching { inlineImage(invalid) }.isFailure)
    }

    @Test fun largeImageKeepsHistoryJsonIntact() {
        val data = JSONObject().put("title","Test").put("image","AAAA".repeat(18000))
        val raw = data.toString()
        val saved = historyPayload(raw,data)
        assertEquals("Test",JSONObject(saved).getString("title"))
        assertTrue(imageSource(saved)!!.startsWith(LOCAL_PICTURE))
        assertFalse(displayPayload(raw).contains("AAAA"))
        assertNull(imageSource("invalid"))
        assertEquals(saved,historyPayload(raw,JSONObject(raw)))
    }

    @Test fun clearKeepsPinsUnlessExplicitlyIncluded() {
        val item = HistoryItem(1,1,"A","B","{}","LAN",delivered=true)
        val pin = item.copy(id=2,pinned=true)
        assertEquals(listOf(pin),afterClear(listOf(item,pin),false))
        assertTrue(afterClear(listOf(item,pin),true).isEmpty())
    }
}
