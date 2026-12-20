package com.neoxr.notify.ui

import com.neoxr.notify.data.*
import com.neoxr.notify.notify.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class Release150Test {
    @Test fun checksStrictJsonAndLineNumbers() {
        assertNull(invalidLine("""{"ok":true,"array":[null,2.5e-3,{"title":"💬"}]}"""))
        assertEquals(3,invalidLine("{\n\"key\":1,\n}"))
        assertEquals(2,invalidLine("{\nfoo:false}"))
        for (bad in listOf("[]","{}x","", """{"x":01}""","""{"x":"\z"}""","""{"x":.1}"""))
            assertNotNull(invalidLine(bad))
    }
    @Test fun readsSenderEnvelopeAndRejectsTampering() {
        val key=Base64.getEncoder().encodeToString(ByteArray(32){1})
        val data=JSONObject("""{"alg":"A256GCM","iv":"14xI108bE2zVBnOc","encrypted":"yxduo5PgsFDOC4FslnCUrkqyC0BNOjn9O3qfA28N/kyuAQ=="}""")
        assertEquals("test",JSONObject(decryptEnvelope(data,key)).getString("message"))
        data.put("iv","24xI108bE2zVBnOc")
        assertTrue(runCatching {decryptEnvelope(data,key)}.isFailure)
    }
    @Test fun linksOnlyAllowHttps() {
        assertFalse(trustedHttps("http://example.org"))
        assertFalse(trustedHttps("https://user:pwd@example.org/path"))
        assertEquals("https://example.org",firstLink("**news** https://example.org"))
    }
    @Test fun categoryAndProfiles() {
        val s=AppSettings(rules="""[{"source":"FCM","category":"billing","vibrate":"0,150","titleTemplate":"Sale","color":"#123456"}]""")
        val payload=JSONObject("""{"category":"billing"}""")
        val matched=alertOptions(s,payload,"FCM",11)
        assertEquals("Sale",matched.titleTemplate)
        assertEquals("billing",matched.channelName)
        assertEquals("0,150",matched.pattern)
        assertEquals("",alertOptions(s,payload,"LAN",11).channelName)
        val quiet=alertOptions(s.copy(alertProfile="Silent"),payload,"FCM",11)
        assertFalse(quiet.sound || quiet.vibrate)
    }
    @Test fun upgradeAndRoundTrip() {
        val old=AppSettings.fromJson("{}")
        assertFalse(old.critical || old.richText || old.inspect)
        val updated=old.copy(alertProfile="Personal",richText=true,inspect=true,critical=true)
        assertEquals(updated,AppSettings.fromJson(updated.toJson()))
        val row=HistoryItem(1,10,"a","b","{}","source",openedAt=90,headers="{}",delivered=true)
        assertEquals(row,HistoryItem.fromJson(row.toJson()))
    }
}
