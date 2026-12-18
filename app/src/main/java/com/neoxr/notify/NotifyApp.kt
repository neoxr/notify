package com.neoxr.notify

import android.app.Application
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.data.SettingsRepository

class NotifyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.neoxr.notify.push.FirebaseConfig.load(this)
        com.neoxr.notify.push.Push.load(this)
        SettingsRepository.get(this)
        HistoryStore.get(this)
    }
}
