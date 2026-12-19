package com.neoxr.notify.notify

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.work.*
import com.neoxr.notify.data.*
import com.neoxr.notify.push.Push
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

internal fun readPicture(input: java.io.InputStream, length: Int): Pair<ByteArray, Int> {
    val limit = 2 * 1024 * 1024
    require(length <= limit)
    var buffer = ByteArray(if (length > 0) length else 16 * 1024)
    var size = 0
    while (true) {
        if (size == buffer.size) {
            val extra = input.read()
            if (extra < 0) break
            require(size < limit)
            buffer = buffer.copyOf((size * 2).coerceAtMost(limit))
            buffer[size++] = extra.toByte()
        }
        val n = input.read(buffer, size, buffer.size - size)
        if (n < 0) break
        size += n
    }
    require(size > 0)
    return buffer to size
}

internal fun downloadPicture(raw: String, allowed: String): Bitmap? = runCatching {
    val uri = URI(raw)
    require(uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1,443))
    require(!uri.host.isNullOrBlank() && allowed.split(",").any { it.trim().equals(uri.host, true) })
    val conn = uri.toURL().openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.readTimeout = 3000
        conn.connectTimeout = 3000
        require(conn.responseCode == 200 && conn.contentType?.startsWith("image/") == true)
        val (buffer, size) = conn.inputStream.use { readPicture(it, conn.contentLength) }
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(buffer, 0, size, opt)
        require(opt.outHeight in 1..8192 && opt.outWidth in 1..8192)
        opt.inJustDecodeBounds = false
        while (maxOf(opt.outHeight,opt.outWidth)/opt.inSampleSize.coerceAtLeast(1) > 768)
            opt.inSampleSize = opt.inSampleSize.coerceAtLeast(1)*2
        BitmapFactory.decodeByteArray(buffer,0,size,opt)
    } finally { conn.disconnect() }
}.getOrNull()

internal fun actionIntent(c: Context, item: JSONObject, id: Long, index: Int): PendingIntent? {
    val value = item.optString("value").take(2048)
    if (value.isBlank()) return null
    val intent = when (item.optString("type")) {
        "url" -> {
            val uri = Uri.parse(value)
            if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
            Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        "copy" -> Intent(c, CopyAction::class.java).setData(Uri.parse("notify://copy/$id/$index")).putExtra("value", value)
        else -> return null
    }
    return if (item.optString("type") == "copy") PendingIntent.getBroadcast(c, index, intent, PendingIntent.FLAG_IMMUTABLE)
        else PendingIntent.getActivity(c, index, intent, PendingIntent.FLAG_IMMUTABLE)
}

class CopyAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        val value = intent.getStringExtra("value") ?: return
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Notify", value))
    }
}

class ScheduledAlert(context: Context, params: WorkerParameters) : Worker(context,params) {
    override fun doWork(): Result {
        val c = applicationContext
        val file = File(c.noBackupFilesDir, "alert-$id")
        if (!file.exists()) return Result.failure()
        return try {
            val json = JSONObject(file.readText())
            val s = SettingsRepository.get(c).settings.value
            val device = json.getString("device")
            if (s.scheduling && (device.isEmpty() || Push.find(device)?.enabled == true)) {
                NotificationHelper.show(c,s,json.getString("payload"),json.getString("source"),
                    device = device, event = json.getString("event"), scheduled = true)
            }
            Result.success()
        } finally { file.delete() }
    }

    companion object {
        fun enqueue(c: Context, time: Long, payload: String, source: String, device: String, event: String) {
            require(time - System.currentTimeMillis() <= TimeUnit.DAYS.toMillis(365))
            require(payload.toByteArray().size <= 65536)
            val dir = c.noBackupFilesDir
            require(dir.listFiles()?.count { it.name.startsWith("alert-") } ?: 0 < 200)
            val job = OneTimeWorkRequestBuilder<ScheduledAlert>().setInitialDelay(
                (time - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).build()
            File(dir,"alert-${job.id}").writeText(JSONObject().put("payload",payload).put("source",source)
                .put("device",device).put("event",event).toString())
            WorkManager.getInstance(c).enqueue(job)
        }
    }
}

internal object Traffic {
    private val windows = mutableMapOf<String, Pair<Long,Int>>()
    @Synchronized fun allow(key: String, max: Int, now: Long): Boolean {
        if (max <= 0) return true
        val window = windows[key]?.takeIf { now - it.first in 0 until 60000L } ?: (now to 0)
        if (window.second >= max) return false
        windows[key] = window.first to window.second + 1
        return true
    }
}
