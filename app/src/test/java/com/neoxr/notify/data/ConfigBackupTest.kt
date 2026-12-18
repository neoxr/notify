package com.neoxr.notify.data

import com.neoxr.notify.push.FirebaseClient
import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class ConfigBackupTest {
    private val password = "coba-🔒-sandi".toCharArray()
    private val client = FirebaseClient("demo-notify", "12345", "1:12345:android:abc123", "A" + "0".repeat(38))
    private val settings = AppSettings(token = "secret-lan-token", workerUrl = "https://example.com",
        recordingBanner = true, serverEnabled = true, soundUri = "content://local/song", language = "id")
    private val backup = ConfigBackup(settings, client)

    @Test fun roundTrip() {
        val data = backup.encrypt(password)
        assertFalse(data.contentEquals(backup.encrypt(password)))
        for (secret in listOf(settings.token, client.project, client.apiKey, settings.workerUrl)) {
            assertFalse(data.decodeToString().contains(secret))
        }
        val restored = ConfigBackup.decrypt(data.inputStream(), password)
        assertEquals(settings.copy(serverEnabled = false, recordingBanner = false, soundUri = ""), restored.settings)
        assertArrayEquals(client.encode(), restored.client!!.encode())
    }

    @Test fun rejectWrongPasswordAndTampering() {
        val data = backup.encrypt(password)
        assertThrows(AEADBadTagException::class.java) {
            ConfigBackup.decrypt(data.inputStream(), "wrongpassword".toCharArray())
        }
        data[40] = (data[40].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { ConfigBackup.decrypt(data.inputStream(), password) }
    }

    @Test fun rejectInvalidInput() {
        for (data in listOf(ByteArray(5), ByteArray(1024 * 1024 + 1), ByteArray(72))) {
            assertThrows(IllegalArgumentException::class.java) { ConfigBackup.decrypt(data.inputStream(), password) }
        }
        assertThrows(IllegalArgumentException::class.java) { backup.encrypt("short".toCharArray()) }
    }

    @Test fun networkOnly() {
        val data = ConfigBackup(AppSettings(), null).encrypt(password)
        assertNull(ConfigBackup.decrypt(data.inputStream(), password).client)
    }
}
