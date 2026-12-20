package com.neoxr.notify.push

import android.content.Context
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.NotificationHelper
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.HistoryStore
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

internal data class Device(val url: String, val id: String, val key: String,
    val name: String = "FCM", val icon: String = "☁", val enabled: Boolean = true, val audio:String="", val topics:String="", val pending:String="",val owner:String="") {
    fun profile(): JSONObject = JSONObject().put("url",url).put("name",name).put("icon",icon)
    fun encode(): JSONObject = profile().put("id",id).put("key",key).put("enabled",enabled).put("audio",audio).put("topics",topics).put("pending",pending).put("owner",owner)
    val webhook get() = "$url/api/webhook/${owner.ifEmpty { id }}"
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

    val devices = MutableStateFlow<List<Device>>(emptyList())
    fun find(id: String) = devices.value.firstOrNull { it.id == id }
    fun load(context: Context) {
        val list = runCatching {
            val root = JSONObject(file(context).readText())
            val rows = root.optJSONArray("connections") ?: JSONArray().put(root)
            (0 until rows.length()).map { index ->
                val json = rows.getJSONObject(index)
                Device(workerOrigin(json.getString("url")), json.getString("id"), json.getString("key"),
                    json.optString("name","FCM"),json.optString("icon","☁"),json.optBoolean("enabled",true),json.optString("audio"),json.optString("topics"),json.optString("pending"),json.optString("owner"))
            }
        }.getOrDefault(emptyList())
        devices.value = list
        device.value = list.firstOrNull()
    }

    private fun save(context: Context, list: List<Device>) {
        val tmp = File(context.noBackupFilesDir, "push.tmp")
        tmp.writeText(JSONObject().put("connections",JSONArray(list.map { it.encode() })).toString())
        Files.move(tmp.toPath(), file(context).toPath(), StandardCopyOption.ATOMIC_MOVE)
        devices.value = list
        device.value = list.firstOrNull()
        SettingsRepository.get(context).update { s ->
            val profiles = objects(s.profiles).filterNot { row -> list.any { it.url == row.optString("url") } }
            s.copy(profiles = JSONArray((list.map { it.profile() } + profiles).take(32)).toString(),
                workerUrl = list.firstOrNull()?.url ?: s.workerUrl)
        }
    }

    @Synchronized fun toggle(context: Context, d: Device) =
        save(context,devices.value.map { if (it.id == d.id) it.copy(enabled = !it.enabled) else it })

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

    private fun replace(context: Context, d:Device) = save(context, devices.value.map { if(it.id==d.id) d else it })

    @Synchronized fun sound(c:Context,id:String,uri:String) = replace(c,requireNotNull(find(id)).copy(audio=uri))

    @Synchronized fun topics(c:Context,id:String,value:String) {
        val d = requireNotNull(find(id))
        val names = value.split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()
        require(names.size <= 16 && names.all { it.matches(Regex("[A-Za-z0-9_.-]{1,48}")) })
        send(d.url+"/api/topics/"+id,"POST",d.key,JSONObject().put("topics",JSONArray(names)))
        replace(c,d.copy(topics=names.joinToString(",")))
    }

    @Synchronized fun rotate(c:Context,id:String) {
        val d = requireNotNull(find(id))
        val next = d.pending.ifBlank { UUID.randomUUID().toString() }
        replace(c,d.copy(pending=next))
        try {
            send(d.url+"/api/rotate/"+id,"POST",d.key,JSONObject().put("key",next))
        } catch (e:PushHttpError) {
            // A lost successful response can leave the server on the pending key.
            if (e.status != 401) throw e
            refresh(d.copy(key=next))
        }
        replace(c,d.copy(key=next,pending=""))
    }

    private fun token() = Tasks.await(FirebaseMessaging.getInstance().token, 30, TimeUnit.SECONDS)

    @Synchronized
    fun connect(context: Context, url: String, registration: String, name: String, icon: String) {
        require(Emoji.valid(icon))
        val origin = workerOrigin(url)
        require(devices.value.none { it.url == origin } && devices.value.size < 16)
        check(FirebaseConfig.project.value != null)
        val d = Device(origin, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
            name.trim().take(40).ifBlank { URI(origin).host }, icon)
        send(d.url + "/api/register", "POST", registration.trim(),
            JSONObject().put("id",d.id).put("key",d.key).put("token", token()))
        save(context, listOf(d) + devices.value)
        FirebaseMessaging.getInstance().isAutoInitEnabled = true
    }

    @Synchronized
    fun join(context:Context, origin:String, code:String, profile:JSONObject, label:String) {
        val url=workerOrigin(origin)
        require(devices.value.none { it.url==url } && devices.value.size<16)
        val client=FirebaseClient.decode(profile.getJSONObject("client").toString().toByteArray())
        val current=FirebaseConfig.current()
        if(current==null) FirebaseConfig.applyClient(context,client)
        else require(current.project==client.project && current.sender==client.sender)
        val id=UUID.randomUUID().toString()
        val key=UUID.randomUUID().toString()
        val result=shareRequest(url,code,JSONObject().put("action","join").put("id",id).put("key",key)
            .put("token",token()).put("label",label.trim().take(40)))
        val owner=UUID.fromString(result.getString("owner")).toString()
        val device=Device(url,id,key,profile.optString("name").take(40).ifBlank { "FCM" },
            profile.optString("icon").takeIf(Emoji::valid) ?: "☁",owner=owner)
        save(context,listOf(device)+devices.value)
        FirebaseMessaging.getInstance().isAutoInitEnabled=true
    }

    @Synchronized
    fun disconnect(context: Context, d: Device) {
        send(d.url + "/api/device/" + d.id, "DELETE", d.key)
        save(context, devices.value.filterNot { it.id == d.id })
        if (device.value == null && FirebaseConfig.project.value != null) {
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = false
            runCatching { Tasks.await(messaging.deleteToken(), 15, TimeUnit.SECONDS) }
        }
    }

    fun refresh(d: Device) = send(d.url + "/api/device/" + d.id, "PUT", d.key, JSONObject().put("token", token()))

    fun report(d: Device, event: String, state: String) {
        require(UUID.fromString(event).toString() == event && state in listOf("received","opened"))
        send(d.url + "/api/receipt/" + d.id + "/" + event + "?state=" + state, "POST",d.key)
    }
}

internal fun objects(raw: String): List<JSONObject> = runCatching {
    val list = JSONArray(raw)
    (0 until minOf(list.length(),32)).map { list.getJSONObject(it) }
}.getOrDefault(emptyList())

class Receipt(context: Context, params: WorkerParameters): Worker(context,params) {
    override fun doWork(): Result {
        val d = Push.find(inputData.getString("device").orEmpty()) ?: return Result.success()
        if (!d.enabled || !SettingsRepository.get(applicationContext).settings.value.receipts) return Result.success()
        return try {
            Push.report(d,inputData.getString("event")!!,inputData.getString("state")!!)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount >= 3 || e is PushHttpError && e.status in 400..404) Result.failure() else Result.retry()
        }
    }
    companion object {
        internal fun report(context: Context, item: HistoryItem, state: String) {
            if (item.event.isBlank() || item.device.isBlank()) return
            val job = OneTimeWorkRequestBuilder<Receipt>()
                .setInputData(workDataOf("device" to item.device,"event" to item.event,"state" to state))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(context).enqueueUniqueWork("receipt-${item.event}-$state",ExistingWorkPolicy.KEEP,job)
        }
    }
}

class RefreshPush(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try {
        val failures = Push.devices.value.mapNotNull { runCatching { Push.refresh(it) }.exceptionOrNull() }
        failures.firstOrNull()?.let { throw it }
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
        val device = Push.find(message.data["device"] ?: return)?.takeIf { it.enabled } ?: return
        val payload = message.data["payload"] ?: return
        val source = "FCM · " + device.name
        val s = SettingsRepository.get(this).settings.value
        if (!com.neoxr.notify.notify.Traffic.allow(device.id,s.rate,System.currentTimeMillis())) {
            HistoryStore.get(this).fail(source,"HTTP 429")
            return
        }
        runCatching {
            NotificationHelper.show(this,s,com.neoxr.notify.notify.PrivateDelivery.decode(this,payload),source,device = device.id,event = message.data["event"].orEmpty(),
                latency = (message.data["sentAt"]?.toLongOrNull() ?: message.sentTime).let { sent ->
                    if (sent > 0) (System.currentTimeMillis()-sent).coerceAtLeast(0) else -1
                })
        }.onFailure { HistoryStore.get(this).fail(source,"FCM delivery failed") }
    }
}
