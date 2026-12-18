package com.zlyvo.notify.server

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zlyvo.notify.data.SettingsRepository

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        val settings = SettingsRepository.get(context).settings.value
        if (settings.autoStart && settings.serverEnabled) {
            runCatching { WebhookService.start(context) }
        }
    }
}
