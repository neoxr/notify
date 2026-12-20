package com.neoxr.notify.ui

import com.neoxr.notify.push.*
import org.junit.Assert.*
import org.junit.Test

class SharingTest {
    @Test fun abbreviatedTotals() {
        for ((n,label) in mapOf(0 to "0",999 to "999",1000 to "1K",1500 to "1,5K",12500 to "12,5K",
            999950 to "1M",1250000 to "1,3M",Int.MAX_VALUE to "2,1B")) assertEquals(label,compactCount(n))
    }
    @Test fun pairingInput() {
        assertEquals("ABCDEFGHJKLM2345",pairingCode("abcd efgh-jklm 2345"))
        assertTrue(validCode("ABCDEFGHJKLM2345"))
        for (bad in listOf("ABCD","ABCD0FGHJKLM2345","ABCD1FGHJKLM2345","ABCDEFGHJKLM23456"))
            assertFalse(validCode(bad))
    }
    @Test fun sameWebhookSeparateCredentials() {
        val d=Device("https://worker.example","child","private",owner="original")
        assertEquals("https://worker.example/api/webhook/original",d.webhook)
        assertEquals("child",d.encode().getString("id"))
        assertFalse(d.profile().has("key"))
        assertEquals("https://worker.example/api/webhook/child",d.copy(owner="").webhook)
    }
}
