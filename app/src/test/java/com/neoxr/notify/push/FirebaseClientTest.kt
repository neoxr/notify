package com.neoxr.notify.push

import org.junit.Assert.*
import org.junit.Test

class FirebaseClientTest {
    private val pkg = "com.neoxr.notify"
    private val key = "A" + "x".repeat(38)
    private val json = """{
        "project_info":{"project_id":"test-notify","project_number":"12345"},
        "client":[
          {"client_info":{"android_client_info":{"package_name":"other.app"}}},
          {"client_info":{"android_client_info":{"package_name":"$pkg"},
             "mobilesdk_app_id":"1:12345:android:abc123"},
           "api_key":[{"current_key":"$key"}]}
        ]}"""

    @Test fun choosesMatchingAndroidClientAndRestoresOnlyRequiredFields() {
        val client = FirebaseClient.parse(json.byteInputStream(), pkg)
        val bytes = client.encode()
        assertFalse(bytes.decodeToString().contains("other.app"))
        val restored = FirebaseClient.decode(bytes)
        assertEquals("test-notify", restored.project)
        assertEquals("12345", restored.sender)
        assertEquals("1:12345:android:abc123", restored.appId)
        assertEquals(key, restored.apiKey)
    }

    @Test fun rejectsWrongPackagePrivateKeyMalformedAndOversizedFiles() {
        for (input in listOf(json.replace(pkg, "bad.app"), json.replace(key, "bad"),
            json.replace("1:12345:", "1:456:"), json.replaceFirst("{", """{"private_key":"invalid","""),
            """{"type":"service_account"}""", "not json", json + " ".repeat(524288))) {
            assertTrue(runCatching { FirebaseClient.parse(input.byteInputStream(), pkg) }.isFailure)
        }
    }
}
