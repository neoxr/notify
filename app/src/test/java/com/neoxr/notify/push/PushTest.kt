package com.neoxr.notify.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushTest {
    @Test fun requireHttpsOriginBeforeSendingCredentials() {
        for (url in listOf("http://example.org", "https://name@example.org", "https://example.org/path",
            "https://example.org?query", "https://example.org/#fragment", "invalid")) {
            assertTrue(runCatching { workerOrigin(url) }.isFailure)
        }
    }

    @Test fun webhookDoesNotContainDeviceKey() {
        val device = Device(workerOrigin(" https://push.example.org/ "), "device-id", "private")
        assertEquals("https://push.example.org/api/webhook/device-id", device.webhook)
    }
}
