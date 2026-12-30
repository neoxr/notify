package com.neoxr.notify.server

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipInputStream

class ChatBackupTest {
    @Test fun filenameAndSanitization() {
        assertTrue(chatBackupFilename(tunnel = false, now = 1_700_000_000_000L).startsWith("Notify-chat-local-"))
        assertTrue(chatBackupFilename(tunnel = true, now = 1_700_000_000_000L).endsWith(".zip"))
        assertTrue(chatBackupFilename(tunnel = true, now = 1_700_000_000_000L).startsWith("Notify-chat-tunnel-"))
        assertEquals("a_b_c.txt", sanitizeBackupFileName("../a/b:c.txt"))
        assertEquals("file", sanitizeBackupFileName("..."))
        assertEquals("file", sanitizeBackupFileName("   "))
    }

    @Test fun exportsMessagesAndDownloadableFiles() {
        val cache = Files.createTempDirectory("chat-backup-test").toFile()
        try {
            val messages = listOf(
                JSONObject().put("id", "m1").put("sender", "host").put("name", "Host").put("text", "Halo").put("at", 1000L),
                JSONObject().put("id", "m2").put("sender", "g1").put("name", "Guest").put("file", "foto/liburan.jpg")
                    .put("type", "image/jpeg").put("size", 5L).put("download", true).put("at", 2000L),
                JSONObject().put("id", "m3").put("sender", "g1").put("name", "Guest").put("file", "rahasia.png")
                    .put("type", "image/png").put("size", 4L).put("download", false).put("at", 3000L),
                JSONObject().put("id", "m4").put("sender", "g1").put("name", "Guest").put("file", "hilang.pdf")
                    .put("type", "application/pdf").put("size", 10L).put("download", true).put("at", 4000L)
            )
            val members = listOf(
                JSONObject().put("id", "host").put("name", "Host").put("admin", true),
                JSONObject().put("id", "g1").put("name", "Guest")
            )
            val out = ByteArrayOutputStream()
            exportChatBackup(
                mode = "tunnel",
                messages = messages,
                members = members,
                output = out,
                cacheDir = cache,
                fetchFile = { id, dst ->
                    when (id) {
                        "m2" -> dst.write("hello".toByteArray())
                        "m3" -> fail("View-only file should not be fetched")
                        "m4" -> throw IOException("not found")
                    }
                },
                now = 5000L
            )

            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(out.toByteArray().inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes()
                    zip.closeEntry()
                }
            }

            assertEquals(setOf("files/m2_foto_liburan.jpg", "messages.json"), entries.keys)
            assertArrayEquals("hello".toByteArray(), entries["files/m2_foto_liburan.jpg"])

            val root = JSONObject(entries.getValue("messages.json").decodeToString())
            assertEquals(1, root.getInt("version"))
            assertEquals("tunnel", root.getString("mode"))
            assertEquals(5000L, root.getLong("exportedAt"))
            assertEquals(2, root.getJSONArray("members").length())

            val exported = root.getJSONArray("messages")
            assertEquals(4, exported.length())
            assertEquals("Halo", exported.getJSONObject(0).getString("text"))
            assertEquals("files/m2_foto_liburan.jpg", exported.getJSONObject(1).getString("backupFile"))
            assertFalse(exported.getJSONObject(2).has("backupFile"))
            assertTrue(exported.getJSONObject(3).getBoolean("backupFileMissing"))
        } finally {
            cache.deleteRecursively()
        }
    }
}
