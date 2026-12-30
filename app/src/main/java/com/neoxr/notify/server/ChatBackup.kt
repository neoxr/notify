package com.neoxr.notify.server

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun chatBackupFilename(tunnel: Boolean, now: Long = System.currentTimeMillis()): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
    val mode = if (tunnel) "tunnel" else "local"
    return "Notify-chat-$mode-$stamp.zip"
}

internal fun sanitizeBackupFileName(raw: String): String {
    val cleaned = raw.trim()
        .map { ch -> if (ch.code < 32 || ch in "/\\:*?\"<>|") '_' else ch }
        .joinToString("")
        .trimStart('.', '_')
        .take(120)
    return cleaned.ifBlank { "file" }
}

internal fun exportChatBackup(
    mode: String,
    messages: List<JSONObject>,
    members: List<JSONObject>,
    output: OutputStream,
    cacheDir: File,
    fetchFile: (String, OutputStream) -> Unit,
    now: Long = System.currentTimeMillis()
) {
    ZipOutputStream(BufferedOutputStream(output)).use { zip ->
        val exported = JSONArray()
        for (row in messages) {
            val copy = JSONObject(row.toString())
            val id = row.optString("id")
            if (row.has("file") && row.optBoolean("download", true) && id.isNotBlank()) {
                val entryName = "files/${id}_${sanitizeBackupFileName(row.optString("file"))}"
                val temp = File.createTempFile("chat-backup-", ".tmp", cacheDir)
                val ok = try {
                    temp.outputStream().use { out -> fetchFile(id, out) }
                    zip.putNextEntry(ZipEntry(entryName))
                    temp.inputStream().use { input -> input.copyTo(zip, 65536) }
                    zip.closeEntry()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                } finally {
                    temp.delete()
                }
                if (ok) copy.put("backupFile", entryName) else copy.put("backupFileMissing", true)
            }
            exported.put(copy)
        }
        val root = JSONObject()
            .put("version", 1)
            .put("mode", mode)
            .put("exportedAt", now)
            .put("members", JSONArray(members.map { JSONObject(it.toString()) }))
            .put("messages", exported)
        zip.putNextEntry(ZipEntry("messages.json"))
        zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}
