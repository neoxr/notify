package com.neoxr.notify.data

import com.neoxr.notify.notify.*
import com.neoxr.notify.ui.historyCsv
import com.neoxr.notify.ui.sampleRequest
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*

class AdvancedTest {
    private val day = 86400000L
    private val row = HistoryItem(1,day,"Title","Text","{}","FCM",delivered=true)

    @Test fun defaultsAndExplicitChoices() {
        for (s in listOf(AppSettings(), AppSettings.fromJson("{}"))) {
            assertEquals(3, s.retention)
            assertTrue(s.dedup)
        }
        val previous = AppSettings.fromJson(AppSettings(retention=0,dedup=false).toJson())
        assertEquals(0,previous.retention)
        assertFalse(previous.dedup)
    }
    @Test fun readAllPreservesDetailsAndOrder() {
        val rows = listOf(row.copy(pinned=true), row.copy(id=2,read=true), row.copy(id=3,error="blocked"))
        val result = markAllRead(rows)
        assertEquals(rows.map { it.copy(read=true) },result)
        assertEquals(result,markAllRead(result))
    }
    @Test fun exactRetentionIncludingThreeDays() {
        assertEquals(listOf(0,1,3,7,14,30),retentionDays)
        val rows = (1L..5L).map { row.copy(id=it,timestamp=it*day) }
        assertEquals(5,retain(rows,AppSettings(retention=0),100*day).size)
        assertEquals(listOf(5L,4L,3L),retain(rows,AppSettings(retention=3),5*day).map { it.id })
        assertEquals(0,retain(rows,AppSettings(retention=3),8*day).size)
    }
    @Test fun imageBuffersRespectActualSizeAndLimit() {
        val small = byteArrayOf(1,2,3,4)
        assertArrayEquals(small, readPicture(small.inputStream(), small.size).first)
        val (bytes, size) = readPicture(small.inputStream(), 1)
        assertArrayEquals(small, bytes.copyOf(size))
        val limit = 2 * 1024 * 1024
        assertEquals(limit, readPicture(ByteArray(limit).inputStream(), -1).second)
        assertTrue(runCatching { readPicture(ByteArray(limit+1).inputStream(), -1) }.isFailure)
    }
    @Test fun noOpCleanupReusesSortedHistory() {
        val rows = (1000L downTo 1L).map { row.copy(id=it,timestamp=it) }
        val settings = AppSettings(capacity=1000)
        assertSame(rows, retain(rows, settings, 2000))
        assertEquals(rows, retain(rows.reversed(), settings, 2000))
    }
    @Test fun pinsHavePriorityWithinLimit() {
        val rows = (1L..80L).map { row.copy(id=it,timestamp=it*day,pinned=it==1L) }.reversed()
        val saved = retain(rows,AppSettings(capacity=50,retention=0),80*day)
        assertEquals(50,saved.size)
        assertTrue(saved.last().pinned)
        assertEquals(saved.last(),HistoryItem.fromJson(saved.last().toJson()))
    }
    @Test fun selectiveBackupProtectsDeviceIdentity() {
        val code="secure-test".toCharArray()
        val s=AppSettings(token="local",profiles="""[{"url":"https://example.org"}]""",retention=3,tts=true)
        val out=ConfigBackup(s,null,listOf(row.copy(device="device",event="event")),network=false,firebase=false)
        val restored=ConfigBackup.decrypt(out.encrypt(code).inputStream(),code)
        assertEquals("",restored.settings.token)
        assertEquals("[]",restored.settings.profiles)
        assertEquals("existing",restored.restore(AppSettings(token="existing")).token)
        assertEquals(row,restored.history.single())
        assertEquals(3,restored.settings.retention)
    }
    @Test fun overnightQuietAndTtsGate() {
        val data=JSONObject("""{"priority":"max","tts":"custom","sound":"default"}""")
        val s=AppSettings(quiet=true,quietStart=22,quietEnd=6)
        assertFalse(alertOptions(s,data,"FCM",1).vibrate)
        assertFalse(alertOptions(s,data,"FCM",22).sound)
        assertEquals(5,alertOptions(s,data,"FCM",6).importance)
        assertEquals("",spoken(s,data,"a","b"))
        assertEquals("custom",spoken(s.copy(tts=true),data,"a","b"))
        assertEquals("",spoken(s.copy(tts=true),data.put("tts",false),"a","b"))
    }
    @Test fun rulesScheduleAndVibration() {
        val s=AppSettings(rules="""[{"source":"FCM","contains":"paid","color":"#aaffdd","icon":"check","priority":"low"}]""")
        val data=JSONObject("""{"message":"PAID","schedule":"2030-01-01T00:00:00Z"}""")
        assertEquals("#aaffdd",alertOptions(s,data,"FCM · Shop",12).ledColor)
        assertEquals(s.ledColor,alertOptions(s,data,"LAN",12).ledColor)
        assertEquals(1893456000000L,dueTime(data))
        assertArrayEquals(longArrayOf(0,250),vibration("[0,250]"))
        assertNull(vibration("0,999999"))
        assertNull(vibration("0,-5"))
    }
    @Test fun rateLimitAndExport() {
        assertTrue(Traffic.allow("sample",1,0))
        assertFalse(Traffic.allow("sample",1,59000))
        assertTrue(Traffic.allow("sample",1,60000))
        assertTrue(historyCsv(listOf(row.copy(title="=formula"))).contains("'=formula"))
        for (lang in listOf("cURL","Go","JavaScript","Python","PHP"))
            assertTrue(sampleRequest(lang,"https://example.com","{}").contains("WEBHOOK_TOKEN"))
    }
}
