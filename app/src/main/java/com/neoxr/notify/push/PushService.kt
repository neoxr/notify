package com.neoxr.notify.push

import android.content.Context
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.NotificationHelper
import com.neoxr.notify.server.ServerState
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.random.Random

internal data class Device(val url: String, val id: String, val key: String) {
    val webhook get() = "$url/api/webhook/$id"
}

internal fun workerOrigin(value: String): String {
    val uri = URI(value.trim())
    require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
        uri.query == null && uri.fragment == null && uri.path in listOf("", "/"))
    return uri.toASCIIString().trimEnd('/')
}

internal class PushHttpError(val status: Int) : IOException()

internal object Push {
    val device = MutableStateFlow<Device?>(null)
    private fun file(context: Context) = File(context.noBackupFilesDir, "push.json")

    fun load(context: Context) {
        device.value = runCatching {
            val json = JSONObject(file(context).readText())
            Device(workerOrigin(json.getString("url")), json.getString("id"), json.getString("key"))
        }.getOrNull()
    }

    private fun send(url: String, method: String, bearer: String, body: JSONObject? = null) {
        val conn = URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (conn.responseCode != 204) throw PushHttpError(conn.responseCode)
        } finally {
            conn.disconnect()
        }
    }

    private fun token() = Tasks.await(FirebaseMessaging.getInstance().token, 30, TimeUnit.SECONDS)

    @Synchronized
    fun connect(context: Context, url: String, registration: String) {
        check(device.value == null)
        check(FirebaseConfig.project.value != null)
        val d = Device(workerOrigin(url), UUID.randomUUID().toString(), UUID.randomUUID().toString())
        val json = JSONObject().put("id", d.id).put("key", d.key)
        send(d.url + "/api/register", "POST", registration.trim(),
            JSONObject(json.toString()).put("token", token()))
        val tmp = File(context.noBackupFilesDir, "push.tmp")
        tmp.writeText(json.put("url", d.url).toString())
        Files.move(tmp.toPath(), file(context).toPath(), StandardCopyOption.ATOMIC_MOVE)
        device.value = d
        FirebaseMessaging.getInstance().isAutoInitEnabled = true
    }

    @Synchronized
    fun disconnect(context: Context) {
        val d = device.value ?: return
        send(d.url + "/api/device/" + d.id, "DELETE", d.key)
        Files.deleteIfExists(file(context).toPath())
        device.value = null
        if (FirebaseConfig.project.value != null) {
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = false
            runCatching { Tasks.await(messaging.deleteToken(), 15, TimeUnit.SECONDS) }
        }
    }

    fun refresh() {
        val d = device.value ?: return
        send(d.url + "/api/device/" + d.id, "PUT", d.key, JSONObject().put("token", token()))
    }
}

class RefreshPush(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try {
        Push.refresh()
        Result.success()
    } catch (e: Exception) {
        if (runAttemptCount >= 6 || (e is PushHttpError && e.status in listOf(401, 403, 404))) {
            Result.failure()
        } else Result.retry()
    }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        if (Push.device.value == null) return
        val work = OneTimeWorkRequestBuilder<RefreshPush>().setConstraints(
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        ).build()
        WorkManager.getInstance(this).enqueueUniqueWork("refresh-push", ExistingWorkPolicy.REPLACE, work)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val device = Push.device.value ?: return
        if (message.data["device"] != device.id) return
        val payload = message.data["payload"] ?: return
        val source = message.data["source"] ?: "FCM"
        val outcome = NotificationHelper.show(this, SettingsRepository.get(this).settings.value, payload, source)
        val now = System.currentTimeMillis()
        HistoryStore.get(this).add(HistoryItem(Random.nextLong(), now, outcome.title, outcome.message,
            payload, source, outcome.delivered))
        ServerState.requests.value += 1
        ServerState.lastAt.value = now
        ServerState.lastTitle.value = outcome.title
        ServerState.lastMessage.value = outcome.message
    }
}
