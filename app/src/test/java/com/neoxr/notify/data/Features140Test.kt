package com.neoxr.notify.data

import org.junit.Test
import org.junit.Assert.*

class Features140Test {
    private val row=HistoryItem(7,100,"Hello","Payment","{}","FCM",delivered=true)
    @Test fun maskingCanBeDisabled() {
        val sample="Order from dummy@example.org +62 812-3456-7890 OTP 238145"
        assertEquals(sample,conceal(sample,false))
        val safe=conceal(sample,true)
        assertFalse(safe.contains("@example"))
        assertFalse(safe.contains("238145"))
        assertFalse(safe.contains("3456"))
        assertEquals("Hello",conceal("Hello",true))
    }
    @Test fun pinProtectionOnlyAffectsPinned() {
        val pinned=row.copy(pinned=true)
        val settings=AppSettings(retention=1,keepPins=true)
        assertEquals(listOf(pinned),retain(listOf(row,pinned),settings,864000000L))
        assertTrue(retain(listOf(pinned),settings.copy(keepPins=false),864000000L).isEmpty())
    }
    @Test fun historyMetadataRoundTrip() {
        val saved=row.copy(bookmarked=true,latency=678)
        assertEquals(saved,HistoryItem.fromJson(saved.toJson()))
        assertEquals(-1L,HistoryItem.fromJson(row.toJson().apply { remove("latency") }).latency)
    }
    @Test fun privacyPreferencesPersist() {
        val settings=AppSettings(maskSensitive=true,lockOnScreenOff=true,keepPins=true,defaultTimeout=60)
        assertEquals(settings,AppSettings.fromJson(settings.toJson()))
        assertFalse(AppSettings.fromJson("{}").maskSensitive)
    }
}
