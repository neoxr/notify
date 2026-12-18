package com.neoxr.notify.ui

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    private val repo = "neoxr/notify"
    private val url = "https://github.com/$repo/releases/download/v1.2.0/Notify-v1.2.0.apk"
    private val cert = "ab".repeat(32)
    private val json = """{"tag_name":"v1.2.0","assets":[{"browser_download_url":"$url"}],
        "body":"Signing certificate: $cert."}"""

    @Test fun comparesReleaseAndCiBuildNumbersNumerically() {
        assertTrue(newerVersion("1.2.10", "1.2.9"))
        assertTrue(newerVersion("1.2.0.10", "1.2.0.9"))
        assertFalse(newerVersion("1.2.0", "1.2.0.0"))
        assertFalse(newerVersion("1.2.0", "1.2.0.2"))
    }

    @Test fun acceptsOnlyStableApkFromConfiguredRepository() {
        assertEquals(Release("1.2.0", url, cert), parseRelease(JSONObject(json), repo))
        assertNull(parseRelease(JSONObject(json), "other/repo"))
        assertNull(parseRelease(JSONObject(json).put("prerelease", true), repo))
        assertNull(parseRelease(JSONObject(json).put("draft", true), repo))
        assertNull(parseRelease(JSONObject(json.replace("github.com", "example.org")), repo))
    }
}
