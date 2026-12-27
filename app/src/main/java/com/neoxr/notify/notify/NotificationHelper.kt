package com.neoxr.notify.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import com.neoxr.notify.R
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.conceal
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.server.WebhookService
import com.neoxr.notify.ui.MainActivity
import com.neoxr.notify.util.Template

object NotificationHelper {
    const val SERVICE_CHANNEL_ID = "notify_service"
    const val SERVICE_NOTIFICATION_ID = 1001
    private const val WEBHOOK_CHANNEL_PREFIX = "wh_"

    const val OPEN_HISTORY = "com.neoxr.notify.OPEN_HISTORY"
    private val lastId = java.util.concurrent.atomic.AtomicLong()

    private val icons = mapOf(
        "bell" to R.drawable.ic_notify_bell,
        "chat" to R.drawable.ic_notify_chat,
        "check" to R.drawable.ic_notify_check,
        "alert" to R.drawable.ic_notify_alert,
        "star" to R.drawable.ic_notify_star,
        "download" to R.drawable.ic_notify_download
    )

    val iconKeys: List<String> = icons.keys.toList()

    fun iconRes(key: String): Int = icons[key] ?: R.drawable.ic_notify_bell

    fun parseColor(hex: String, fallback: Int = 0xFF3B82F6.toInt()): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    fun ensureServiceChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(SERVICE_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                "Server status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the webhook receiver running"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun serviceNotification(
        context: Context,
        running: Boolean,
        port: Int,
        address: String?
    ): Notification {
        ensureServiceChannel(context)
        val text = if (running) {
            "Listening on ${address ?: "this device"}:$port"
        } else {
            "Starting webhook receiver…"
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(context, WebhookService::class.java).apply {
            action = WebhookService.ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            context, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_bell)
            .setContentTitle(if (running) "Notify server active" else "Notify server starting")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    fun channelId(settings: AppSettings): String {
        val fingerprint = listOf(
            settings.importance,
            settings.sound,
            settings.vibrate,
            settings.ledColor
        ).joinToString("|")
        val custom = if (settings.sound && settings.soundUri.isNotBlank()) "|" + settings.soundUri else ""
        val extra = settings.pattern + if (settings.privateAlerts) "private" else ""
        return WEBHOOK_CHANNEL_PREFIX + Integer.toHexString((fingerprint + custom + extra + settings.channelName).hashCode())
    }

    fun syncChannel(context: Context, settings: AppSettings): String {
        val nm = context.getSystemService(NotificationManager::class.java)
        val audio = settings.soundUri.takeIf { settings.sound && it.startsWith("content://") }
            ?.let(Uri::parse)?.takeIf { uri ->
                runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } == true }
                    .getOrDefault(false)
            }
        val id = channelId(if (audio == null) settings.copy(soundUri = "") else settings)
        if (nm == null) return id

        if (nm.getNotificationChannel(id) == null) {
            val existing = nm.notificationChannels.filter { it.id.startsWith(WEBHOOK_CHANNEL_PREFIX) }
            if (existing.size >= 64) {
                val active = nm.activeNotifications.map { it.notification.channelId }.toSet()
                existing.firstOrNull { it.id !in active }?.let { nm.deleteNotificationChannel(it.id) }
                if (existing.all { it.id in active }) return existing.first().id
            }
            val importance = when (settings.importance.coerceIn(2, 5)) {
                2 -> NotificationManager.IMPORTANCE_LOW
                3 -> NotificationManager.IMPORTANCE_DEFAULT
                else -> NotificationManager.IMPORTANCE_HIGH
            }
            val channel = NotificationChannel(id, settings.channelName.ifBlank { "Webhook alerts" }, importance).apply {
                description = "Notifications for incoming webhook payloads"
                enableVibration(settings.vibrate)
                if (settings.vibrate) {
                    vibrationPattern = vibration(settings.pattern) ?: longArrayOf(0, 200, 120, 200)
                }
                enableLights(true)
                lightColor = parseColor(settings.ledColor)
                if (settings.sound) {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    setSound(audio ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), attrs)
                } else {
                    setSound(null, null)
                }
                lockscreenVisibility = if (settings.privateAlerts) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
        return id
    }

    fun show(
        context: Context,
        base: AppSettings,
        payload: String,
        source: String,
        timestamp: Long = System.currentTimeMillis(),
        device: String = "",
        event: String = "",
        latency: Long = -1,
        scheduled: Boolean = false,
        headers:String = "",
        reminder:HistoryItem? = null
    ): HistoryItem {
        val id = reminder?.id ?: lastId.updateAndGet { maxOf(it + 1, timestamp * 1000) }
        val data = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
        val hour = java.time.LocalTime.now().hour
        val audio = com.neoxr.notify.push.Push.find(device)?.audio.orEmpty()
        val settings = alertOptions(if (audio.isEmpty()) base else base.copy(soundUri=audio), data, source, hour)
        val image = (data.opt("image") as? String)?.trim().orEmpty()
        val display = if (image.isNotEmpty()) displayPayload(payload) else payload
        val saved = historyPayload(payload,data)
        val title = Template.renderTitle(settings.titleTemplate, display, source).take(512)
        val message = Template.renderBody(settings.bodyTemplate, display, source).take(25000)
        val store = HistoryStore.get(context)
        fun result(delivered: Boolean, error: String = "") =
            HistoryItem(id, timestamp, title, message, saved, source, error = error,
                device = device, event = event, headers=headers, latency = latency, delivered = delivered)
        if (base.dedup && !scheduled && store.items.value.any {
                it.source == source && it.payload == (if (it.hasAttachment) saved else payload) && timestamp - it.timestamp in 0..60000 && it.error.isEmpty()
            }) return result(false, "duplicate").also { com.neoxr.notify.data.Metrics.record(context,it) }
        val due = dueTime(data)
        if (!scheduled && base.scheduling && due != null && due > timestamp) {
            ScheduledAlert.enqueue(context,due,payload,source,device,event)
            return result(false,"scheduled")
        }
        val channelId = syncChannel(context, settings)

        val canNotify = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        fun record(delivered: Boolean): HistoryItem {
            if (reminder!=null) {
                if (delivered) CriticalJob.enqueue(context,id)
                return reminder
            }
            val item = result(delivered, if (delivered) "" else "blocked")
            store.add(item, if (saved != payload && item.hasAttachment && image.isNotBlank()) payload else null)
            if (delivered && base.critical && data.optBoolean("critical")) CriticalJob.enqueue(context,id)
            if (base.receipts && event.isNotBlank()) com.neoxr.notify.push.Receipt.report(context,item,"received")
            return item
        }
        val manager = NotificationManagerCompat.from(context)
        if (!canNotify || !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(channelId)?.importance == 0) return record(false)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = OPEN_HISTORY
            this.data = Uri.parse("notify://history/$id")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(context, 0, openIntent, PendingIntent.FLAG_IMMUTABLE)
        val visibleTitle = conceal(title,base.maskSensitive)
        val visibleBody = conceal(message,base.maskSensitive)
        val bigText = buildString {
            append(visibleBody)
            if (!base.maskSensitive && settings.showRaw && payload.isNotBlank()) {
                append("\n\n")
                append(Template.pretty(display))
            }
        }
        val priority = when (settings.importance.coerceIn(2, 5)) {
            2 -> NotificationCompat.PRIORITY_LOW
            3 -> NotificationCompat.PRIORITY_DEFAULT
            4 -> NotificationCompat.PRIORITY_HIGH
            else -> NotificationCompat.PRIORITY_MAX
        }

        val rich = settings.richText && !base.maskSensitive
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(iconRes(settings.icon))
            .setContentTitle(visibleTitle)
            .setContentText(if (rich) styled(visibleBody) else visibleBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (rich) styled(bigText.take(5000)) else bigText))
            .setColor(parseColor(settings.ledColor))
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(if (settings.privateAlerts) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(contentIntent)
        val key = data.optString("id").take(128)
        val tag = if (key.isBlank()) id.toString() else {
            val stable = device.ifBlank { source }
            java.util.UUID.nameUUIDFromBytes("$stable:$key".toByteArray()).toString()
        }
        val group = data.optString("group").ifBlank { if (settings.grouping) data.optString("category").ifBlank { source } else "" }
        if (group.isNotBlank()) builder.setGroup("notify:$device:" + group.take(128))
        val progress = data.optJSONObject("progress")
        if (progress != null) {
            val max = progress.optInt("max",100).coerceAtLeast(1)
            builder.setProgress(max,progress.optInt("current").coerceIn(0,max),progress.optBoolean("indeterminate"))
                .setOnlyAlertOnce(true)
        }
        builder.setOngoing(data.optBoolean("persistent"))
        val timeout = data.optLong("timeout",base.defaultTimeout.toLong()).coerceIn(0,604800)
        if (timeout > 0) builder.setTimeoutAfter(timeout * 1000)
        if (!base.maskSensitive && settings.actions) data.optJSONArray("actions")?.let { list ->
            for (index in 0 until minOf(3,list.length())) {
                val action = list.optJSONObject(index) ?: continue
                val intent = actionIntent(context,action,id,index) ?: continue
                val label = action.optString("label").take(32)
                if (label.isNotBlank()) builder.addAction(0,label,intent)
            }
        }
        if (rich && settings.actions && (data.optJSONArray("actions")?.length() ?: 0) < 3) firstLink(message)?.let { url ->
            val link = JSONObject().put("type","url").put("value",url)
            actionIntent(context,link,id,4)?.let { builder.addAction(0,Uri.parse(url).host,it) }
        }
        val large = data.optString("large_icon").ifBlank { data.optString("icon").takeIf { it.startsWith("https://") || it.startsWith("data:") || it.length > 64 }.orEmpty() }
        if (!base.maskSensitive && large.isNotBlank()) loadPicture(large,base.images)?.let {
            builder.setLargeIcon(android.graphics.Bitmap.createScaledBitmap(it,128,128,true))
        }
        if (!base.maskSensitive && image.isNotEmpty()) {
            loadPicture(image,base.images)?.let {
                builder.setStyle(NotificationCompat.BigPictureStyle().bigPicture(it).setSummaryText(message))
            }
        }
        val delivered = try {
            manager.notify(tag, 0, builder.build())
            true
        } catch (_: SecurityException) { false }
        if (delivered && settings.alertProfile!="Silent" && !(base.quiet && quietAt(base.quietStart,base.quietEnd,hour)) &&
            !(base.privateAlerts && context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked)) {
            Speech.play(context,base,conceal(spoken(base,data,title,message),base.maskSensitive))
        }
        return record(delivered)
    }
}
