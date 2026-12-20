package com.neoxr.notify.server

import com.neoxr.notify.data.HistoryStore
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.NotificationHelper
import com.neoxr.notify.util.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class WebhookService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { SettingsRepository.get(this) }
    private var server: WebhookServer? = null
    private var appliedKey: Triple<Int, String, String>? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var observing = false
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureServiceChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            repo.update { it.copy(serverEnabled = false) }
            stopSelf()
            return START_NOT_STICKY
        }
        repo.update { it.copy(serverEnabled = true) }
        startForeground(
            NotificationHelper.SERVICE_NOTIFICATION_ID,
            NotificationHelper.serviceNotification(this, false, repo.settings.value.port, null)
        )
        if (!observing) {
            observing = true
            observeSettings()
        }
        return START_STICKY
    }

    private fun observeSettings() {
        scope.launch {
            repo.settings.distinctUntilChangedBy {
                Triple(it.port, it.endpoint, it.token) to it.keepLanAwake
            }.collectLatest {
                delay(250)
                applySettings(it)
            }
        }
    }

    @Synchronized
    private fun applySettings(settings: AppSettings) {
        if (!observing) return
        val key = Triple(settings.port, settings.endpoint, settings.token)
        if (key != appliedKey || server == null) {
            LanSession.stopHost()
            server?.stop()
            server = null
            appliedKey = null
            ServerState.running.value = false
            ServerState.error.value = null
            try {
                val srv = WebhookServer(settings.port, settings.endpoint, settings.token) { request ->
                    handleRequest(request)
                }
                srv.rejected = { ip, status -> HistoryStore.get(this).fail(ip,"HTTP $status") }
                srv.start()
                server = srv
                appliedKey = key
                ServerState.running.value = true
                ServerState.port.value = settings.port
            } catch (e: Exception) {
                ServerState.error.value = e.message ?: "Unable to start server on port ${settings.port}"
                releaseLocks()
            }
        }
        if (server != null && settings.keepLanAwake) acquireLocks() else releaseLocks()
        updateServiceNotification(settings)
    }

    private fun updateServiceNotification(settings: AppSettings) {
        if (!ServerState.running.value) {
            startForeground(
                NotificationHelper.SERVICE_NOTIFICATION_ID,
                NotificationHelper.serviceNotification(this, false, settings.port, null)
            )
            return
        }
        startForeground(
            NotificationHelper.SERVICE_NOTIFICATION_ID,
            NotificationHelper.serviceNotification(this, true, settings.port, Network.primaryAddress())
        )
    }

    private fun handleRequest(request: WebhookRequest): WebhookResult {
        val settings = repo.settings.value
        val allowed = settings.allowList.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (allowed.isNotEmpty() && request.source !in allowed) return WebhookResult.json(403) { put("error","IP denied") }
        if (!com.neoxr.notify.notify.Traffic.allow("lan", settings.rate, request.receivedAt))
            return WebhookResult.json(429) { put("error","Rate limit") }
        val payload = runCatching { com.neoxr.notify.notify.PrivateDelivery.decode(this,request.payload) }
            .getOrElse { return WebhookResult.json(400) { put("error","Invalid encrypted payload") } }
        val headers = if (settings.inspect) org.json.JSONObject(request.headers.mapValues { (key,v) ->
            if (key.lowercase() in setOf("content-type","content-length","accept","user-agent")) v.take(180) else "[redacted]"
        }).toString() else ""
        val item = NotificationHelper.show(this, settings, payload, request.source, request.receivedAt,headers=headers)
        return WebhookResult.json(200) {
            put("ok", true)
            put("id", item.id)
            if (payload == request.payload) {
                put("title", item.title)
                put("message", item.message)
            }
            put("notified", item.delivered)
            put("status", item.error.ifBlank { "received" })
        }
    }

    private fun acquireLocks() {
        if (wakeLock == null) {
            runCatching {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Notify::webhook").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        if (wifiLock == null) {
            runCatching {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Notify::wifi")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }.also { wakeLock = null }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }.also { wifiLock = null }
    }

    @Synchronized
    override fun onDestroy() {
        observing = false
        LanSession.stopHost()
        server?.stop()
        server = null
        scope.cancel()
        releaseLocks()
        ServerState.running.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.neoxr.notify.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, WebhookService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WebhookService::class.java))
            SettingsRepository.get(context).update { it.copy(serverEnabled = false) }
            ServerState.running.value = false
        }
    }
}
