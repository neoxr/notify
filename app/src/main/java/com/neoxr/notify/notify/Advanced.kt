package com.neoxr.notify.notify

import android.app.*
import android.content.*
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.style.*
import androidx.work.*
import com.neoxr.notify.data.*
import com.neoxr.notify.push.Push
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.*
import javax.net.ssl.HttpsURLConnection

internal object PrivateDelivery {
    private fun file(c:Context) = File(c.noBackupFilesDir,"delivery.v1")
    fun load(c:Context):JSONObject = file(c).let { if (it.exists()) JSONObject(LocalVault.read(it)) else JSONObject() }
    fun save(c:Context, options:JSONObject) = LocalVault.write(file(c),options.toString())
    fun decode(c:Context,payload:String):String {
        val envelope = runCatching { JSONObject(payload) }.getOrNull()
        val options = load(c)
        if (envelope == null || !envelope.has("encrypted")) {
            require(!options.optBoolean("required"))
            return payload
        }
        return decryptEnvelope(envelope,options.getString("key"))
    }
}

internal fun decryptEnvelope(data:JSONObject,key:String):String {
    val decoder = Base64.getDecoder()
    val secret = decoder.decode(key)
    val nonce = decoder.decode(data.getString("iv"))
    require(secret.size==32 && nonce.size==12 && data.getString("alg")=="A256GCM")
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(secret,"AES"),GCMParameterSpec(128,nonce))
    cipher.updateAAD("Notify/v1".toByteArray())
    return cipher.doFinal(decoder.decode(data.getString("encrypted"))).decodeToString().also { JSONObject(it) }
}

internal fun trustedHttps(url:String):Boolean = runCatching {
    val uri = URI(url)
    uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null && uri.fragment==null
}.getOrDefault(false)

private val tokens = Regex("""\*\*([^*\n]{1,500})\*\*|_([^_\n]{1,500})_|`([^`\n]{1,500})`|https://[^\s<>]{1,1024}""")
internal fun styled(message:String):CharSequence {
    val output = SpannableStringBuilder()
    var start = 0
    for (m in tokens.findAll(message).take(64)) {
        output.append(message,start,m.range.first)
        val span = when {
            m.groups[1]!=null -> StyleSpan(Typeface.BOLD)
            m.groups[2]!=null -> StyleSpan(Typeface.ITALIC)
            m.groups[3]!=null -> TypefaceSpan("monospace")
            else -> UnderlineSpan()
        }
        val text = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: m.value
        output.append(text,span,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        start = m.range.last+1
    }
    return output.append(message,start,message.length)
}
internal fun firstLink(message:String) = tokens.findAll(message).map { it.value }.firstOrNull(::trustedHttps)

class PostAction: BroadcastReceiver() {
    override fun onReceive(c:Context,intent:Intent) {
        if (c.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        val id = intent.data?.lastPathSegment?.toLongOrNull() ?: return
        val index = intent.getIntExtra("index",-1)
        if (index !in 0..2) return
        val work = OneTimeWorkRequestBuilder<CallbackJob>()
            .setInputData(workDataOf("id" to id,"index" to index)).build()
        WorkManager.getInstance(c).enqueueUniqueWork("callback-$id",ExistingWorkPolicy.KEEP,work)
    }
}

class CallbackJob(c:Context,p:WorkerParameters):Worker(c,p) {
    override fun doWork():Result = try {
        val c=applicationContext
        val s=SettingsRepository.get(c).settings.value
        require(s.actions && !s.maskSensitive && !c.getSystemService(KeyguardManager::class.java).isDeviceLocked)
        val item=HistoryStore.get(c).items.value.first { it.id==inputData.getLong("id",0) }
        val data=JSONObject(item.payload)
        val action=data.getJSONArray("actions").getJSONObject(inputData.getInt("index",-1))
        require(action.getString("type")=="webhook")
        val url=PrivateDelivery.load(c).getString("callback")
        require(trustedHttps(url))
        val conn=URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            conn.requestMethod="POST"
            conn.instanceFollowRedirects=false
            conn.doOutput=true
            conn.connectTimeout=10000
            conn.readTimeout=10000
            conn.setRequestProperty("Content-Type","application/json")
            val body=JSONObject().put("id",data.optString("id").take(128)).put("action",action.getString("value").take(128))
                .put("notification",item.id.toString())
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            require(conn.responseCode in 200..299)
        } finally { conn.disconnect() }
        HistoryStore.get(c).change(item.id) { it.copy(read=true,openedAt=System.currentTimeMillis()) }
        Result.success()
    } catch (_:Exception) {
        HistoryStore.get(applicationContext).fail("Callback","POST failed")
        Result.failure()
    }
}

class CriticalJob(c:Context,p:WorkerParameters):Worker(c,p) {
    override fun doWork():Result {
        val c=applicationContext
        val s=SettingsRepository.get(c).settings.value
        val item=HistoryStore.get(c).items.value.firstOrNull { it.id==inputData.getLong("id",0) }
        if (s.critical && item!=null && !item.read && (item.device.isBlank() || Push.find(item.device)?.enabled==true)) {
            runCatching {
                NotificationHelper.show(c,s,HistoryStore.get(c).fullPayload(item),item.source,device=item.device,scheduled=true,reminder=item)
            }
        }
        return Result.success()
    }
    companion object {
        fun enqueue(c:Context,id:Long) {
            val job=OneTimeWorkRequestBuilder<CriticalJob>().setInitialDelay(15,TimeUnit.MINUTES)
                .setInputData(workDataOf("id" to id)).build()
            WorkManager.getInstance(c).enqueue(job)
        }
    }
}
