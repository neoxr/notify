package com.neoxr.notify.notify

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import com.neoxr.notify.R
import com.neoxr.notify.data.*
import com.neoxr.notify.server.ServerState
import com.neoxr.notify.push.Push
import com.neoxr.notify.ui.MainActivity

class NotifyWidget: AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) { refresh(c) }
    companion object {
        fun refresh(c: Context) {
            val manager = AppWidgetManager.getInstance(c) ?: return
            val component = ComponentName(c, NotifyWidget::class.java)
            if (manager.getAppWidgetIds(component).isEmpty()) return
            val rows = HistoryStore.get(c).items.value
            val s = SettingsRepository.get(c).settings.value
            val unlocked = c.getSharedPreferences("local-lock",0).getString("mode","off") == "off"
            val title = if (!s.maskSensitive && s.widgetPreview && unlocked && !s.privateAlerts) rows.firstOrNull()?.title else null
            val today = Metrics.rows.value.filter { it.date == java.time.LocalDate.now() }
            val stats = "✓ ${today.sumOf { it.ok }}   × ${today.sumOf { it.failed }}   ≈ ${today.sumOf { it.duplicates }}"
            val text = stats + "\n" + (title ?: if (s.language=="id") "${rows.size} tersimpan" else "${rows.size} saved")
            val views = RemoteViews(c.packageName, R.layout.notify_widget)
            views.setTextViewText(R.id.widgetText,"Notify   ·   LAN ${if (ServerState.running.value) "●" else "○"}   FCM ${Push.devices.value.count { it.enabled }}\n$text")
            views.setOnClickPendingIntent(R.id.widgetText, PendingIntent.getActivity(c,15,Intent(c,MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(component,views)
        }
    }
}
