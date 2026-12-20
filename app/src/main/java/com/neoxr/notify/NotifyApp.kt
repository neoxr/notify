package com.neoxr.notify

import android.app.Application
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import com.neoxr.notify.notify.NotifyWidget
import com.neoxr.notify.push.Push
import com.neoxr.notify.server.ServerState
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.data.SettingsRepository

class NotifyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val staleRooms=listOf(cacheDir,noBackupFilesDir).flatMap { dir ->
            dir.listFiles().orEmpty().filter { it.name.startsWith("chat-") }
        }
        CoroutineScope(Dispatchers.IO).launch { staleRooms.forEach { it.deleteRecursively() } }
        com.neoxr.notify.push.FirebaseConfig.load(this)
        com.neoxr.notify.push.Push.load(this)
        SettingsRepository.get(this)
        com.neoxr.notify.data.Metrics.load(this)
        HistoryStore.get(this).configure()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            combine(ServerState.running,Push.devices,com.neoxr.notify.data.Metrics.rows) { _, _, _ -> Unit }.collect { NotifyWidget.refresh(this@NotifyApp) }
        }
    }
}
