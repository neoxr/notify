package com.neoxr.notify.server

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.NotificationHelper
import com.neoxr.notify.util.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
            repo.settings.collect {
                delay(250)
                applySettings(repo.settings.value)
            }
        }
    }

    private fun applySettings(settings: AppSettings) {
        val key = Triple(settings.port, settings.endpoint, settings.token)
        if (key != appliedKey || server == null) {
            server?.stop()
            server = null
            appliedKey = null
            ServerState.running.value = false
            ServerState.error.value = null
            try {
                val srv = WebhookServer(settings.port, settings.endpoint, settings.token) { request ->
                    handleRequest(request)
                }
                srv.start()
                server = srv
                appliedKey = key
                ServerState.running.value = true
                ServerState.port.value = settings.port
                acquireLocks()
            } catch (e: Exception) {
                ServerState.error.value = e.message ?: "Unable to start server on port ${settings.port}"
                releaseLocks()
            }
        }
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
        val outcome = NotificationHelper.show(this, settings, request.payload, request.source)
        val item = HistoryItem(
            id = request.receivedAt * 1000 + (Math.random() * 1000).toLong(),
            timestamp = request.receivedAt,
            title = outcome.title,
            message = outcome.message,
            payload = request.payload,
            source = request.source,
            delivered = outcome.delivered
        )
        HistoryStore.get(this).add(item)
        ServerState.requests.value = ServerState.requests.value + 1
        ServerState.lastAt.value = request.receivedAt
        ServerState.lastTitle.value = outcome.title
        ServerState.lastMessage.value = outcome.message
        return WebhookResult.json(200) {
            put("ok", true)
            put("id", item.id)
            put("title", outcome.title)
            put("message", outcome.message)
            put("notified", outcome.delivered)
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

    override fun onDestroy() {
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
