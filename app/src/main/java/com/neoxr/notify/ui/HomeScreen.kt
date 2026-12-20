package com.neoxr.notify.ui

import androidx.compose.animation.AnimatedContent
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.push.Push
import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.notify.NotificationHelper
import com.neoxr.notify.server.ServerState
import com.neoxr.notify.server.WebhookService
import com.neoxr.notify.util.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HomeScreen(settings: AppSettings, repo: SettingsRepository, channel: Channel?, openHistory: (Long?) -> Unit, select: (Channel?) -> Unit) {
    AnimatedContent(channel, transitionSpec = { pageSlide(targetState != null) }, label = "channel") { current ->
        ChannelPage(settings, repo, current, openHistory, select)
    }
}

@Composable
private fun ChannelPage(settings: AppSettings, repo: SettingsRepository, channel: Channel?, openHistory: (Long?) -> Unit, select: (Channel?) -> Unit) {
    if(channel==Channel.Chat) { LanChat { select(it) }; return }
    val context = LocalContext.current
    val t = LocalStrings.current
    val running by ServerState.running.collectAsStateWithLifecycle()
    val activePort by ServerState.port.collectAsStateWithLifecycle()
    val error by ServerState.error.collectAsStateWithLifecycle()
    var addresses by remember { mutableStateOf(Network.cachedIpv4Addresses()) }
    LaunchedEffect(running, settings.port) {
        if (channel != Channel.Network) return@LaunchedEffect
        addresses = withContext(Dispatchers.IO) { Network.ipv4Addresses() }
    }
    val port = if (running) activePort else settings.port
    val localEndpoints = addresses.map { Network.endpointUrl(it, port, settings.endpoint) }
    val customUrl = settings.publicUrl.trim().ifBlank { null }
    val primaryUrl = customUrl ?: localEndpoints.firstOrNull()

    val manager = remember(context) { NotificationManagerCompat.from(context) }
    var allowed by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        allowed = manager.areNotificationsEnabled()
        if (allowed) denied = false
        onPauseOrDispose { }
    }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        allowed = manager.areNotificationsEnabled()
        denied = !granted
        if (granted) {
            pendingAction?.invoke()
        } else {
            Toast.makeText(context, t.notificationPermissionRequired, Toast.LENGTH_SHORT).show()
        }
        pendingAction = null
    }
    val withNotificationPermission: (() -> Unit) -> Unit = { action ->
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingAction = action
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val sendTest: () -> Unit = {
        withNotificationPermission {
            val payload =
                """{"title":"${t.testNotificationTitle}","message":"${t.testNotificationMessage}","source":"${t.testNotificationSource}"}"""
            val outcome = NotificationHelper.show(context, settings.copy(dedup = false), payload, t.testNotificationSource)
            if (!outcome.delivered && outcome.error == "blocked") {
                Toast.makeText(context, t.enableNotificationsToSee, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val devices by Push.devices.collectAsStateWithLifecycle()
        val push = devices.firstOrNull { it.enabled }
        if (channel == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NotifyLogo(38)
                Text(t.appTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                val lock = LocalLock.current
                if (lock.mode != "off") TextButton({ lock.locked = true }) { Text(t.tr("Lock now","Kunci sekarang")) }
            }
            if (!allowed) {
                val request = Build.VERSION.SDK_INT >= 33 && !denied &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                val colors = MaterialTheme.colorScheme
                Surface(shape = MaterialTheme.shapes.large, color = colors.primary.copy(alpha = .09f)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(painterResource(R.drawable.ic_notify_bell), null, Modifier.size(22.dp), tint = colors.primary)
                            Text(t.tr("Notifications are off", "Notifikasi nonaktif"), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(t.tr("Allow Notify to show alerts from LAN and FCM.",
                            "Izinkan Notify menampilkan notifikasi dari LAN dan FCM."),
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        Button(onClick = {
                            if (request) withNotificationPermission { }
                            else {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                try {
                                    context.startActivity(intent)
                                } catch (_: android.content.ActivityNotFoundException) {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:${context.packageName}")))
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (request) t.tr("Allow notifications", "Izinkan notifikasi")
                                else t.tr("Open settings", "Buka pengaturan"))
                        }
                    }
                }
            }
            Text(t.receiveTitle, style = MaterialTheme.typography.titleMedium)
            ChannelCard(Channel.Network, if (running) t.running else t.stopped, running) { select(Channel.Network) }
            ChannelCard(Channel.Fcm, if (push != null) t.connected else t.notConnected, push != null) { select(Channel.Fcm) }
            OutlinedButton(onClick = sendTest, modifier = Modifier.fillMaxWidth()) {
                Text(t.sendTestNotification)
            }
            val session by com.neoxr.notify.server.LanSession.client.collectAsStateWithLifecycle()
            ChannelCard(Channel.Chat, if(session!=null) t.tr("Open room","Buka ruang") else if(running) t.tr("Ready to host","Siap membuat ruang") else t.tr("Enable Network to host","Aktifkan Jaringan untuk membuat ruang"),session!=null) { select(Channel.Chat) }
            val history by HistoryStore.get(context).items.collectAsStateWithLifecycle()
            ActivityCard(history, settings.maskSensitive, openHistory)
            return@Column
        }

        BackButton(t.tabHome) { select(null) }
        Text(channel.title(t), style = MaterialTheme.typography.headlineMedium)
        if (channel == Channel.Fcm) {
            PushPanel()
            return@Column
        }
        ServerPanel {
            val colors = MaterialTheme.colorScheme
            val signal = if (colors.onTertiary == Color.White) lerp(colors.tertiary, Color.White, .5f) else colors.tertiary
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.server, style = MaterialTheme.typography.titleLarge)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusDot(running, signal)
                        Text(if (running) t.running else t.stopped, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("${settings.endpoint} · port $port", style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFDDDDDE))
                }
                Switch(
                    modifier = Modifier.semantics { contentDescription = t.server },
                    checked = running,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            withNotificationPermission { WebhookService.start(context) }
                        } else {
                            WebhookService.stop(context)
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = colors.tertiary,
                        checkedThumbColor = colors.onTertiary,
                        uncheckedTrackColor = Color(0xFF535359),
                        uncheckedThumbColor = Color.White,
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }
            error?.let { message ->
                Text(
                    text = "Error: $message",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFB4AB)
                )
            }
            if (!running) {
                Text(
                    text = t.enableServerHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFDDDDDE)
                )
            }
        }
        NetworkSettings(settings, repo)
        Panel(t.endpoint) {
            if (customUrl == null && localEndpoints.isEmpty()) {
                Text(
                    text = t.noLanHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (customUrl != null) {
                    Text(
                        text = t.customPublicUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    EndpointRow(customUrl)
                }
                if (localEndpoints.isNotEmpty()) {
                    if (customUrl != null) {
                        Text(
                            text = t.localUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    localEndpoints.forEach { url -> EndpointRow(url) }
                }
                if (settings.token.isNotBlank()) {
                    Text(
                        text = t.tokenActiveHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { primaryUrl?.let { shareText(context, it) } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(t.shareEndpoint)
                }
            }
        }

        Panel(t.sampleRequest) {
            val sampleUrl = primaryUrl ?: "http://<ip-perangkat>:$port${settings.endpoint}"
            val curl = buildString {
                append("curl -X POST \"").append(sampleUrl).append("\" \\\n")
                append("  -H \"Content-Type: application/json\" \\\n")
                if (settings.token.isNotBlank()) {
                    append("  -H \"X-Webhook-Token: ").append(settings.token).append("\" \\\n")
                }
                append("  -d '{\"title\":\"Hello\",\"message\":\"From the web\"}'")
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = curl,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                )
            }
            OutlinedButton(
                onClick = { copyText(context, "curl", curl) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(t.copyCurl)
            }
            Text(
                text = t.webRequestHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun EndpointRow(url: String) {
    val context = LocalContext.current
    val t = LocalStrings.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.runtime.key(url) {
                Text(
                    text = url,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())
                )
            }
            TextButton(onClick = { copyText(context, t.endpoint, url) }) {
                Icon(painterResource(R.drawable.line_copy), t.tr("Copy endpoint", "Salin alamat tujuan"),
                    Modifier.size(18.dp))
                Text(t.copy, Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun ActivityCard(history: List<HistoryItem>, masked:Boolean, open: (Long?) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val latest = history.firstOrNull()
    val muted = Color(0xFFBFC0C5)
    Surface(onClick = { open(latest?.id) }, shape = MaterialTheme.shapes.large,
        color = Coal, contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(R.drawable.line_logs, 20)
                Text(t.activity, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Surface(shape = CircleShape, color = Color.White.copy(.10f), contentColor = Color.White) {
                    Text(t.savedCount(history.size), Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
                Glyph(R.drawable.line_next, 16, muted)
            }
            androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = .14f))
            if (latest != null) {
                LiveActivity(history)
            }
            if (latest == null) {
                Text(t.emptyActivity, style = MaterialTheme.typography.bodyMedium, color = muted)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(com.neoxr.notify.data.conceal(latest.title,masked), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatTimestamp(latest.timestamp), style = MaterialTheme.typography.labelSmall, color = muted)
                    }
                    Text(com.neoxr.notify.data.conceal(latest.message,masked), style = MaterialTheme.typography.bodyMedium, color = muted,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ServerPanel(content: @Composable () -> Unit) {
    Surface(color = Coal, contentColor = Color.White, shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, Color(0xFF333336))) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
        }
    }
}

@Composable
private fun StatusDot(running: Boolean, signal: Color) {
    if (!running) {
        Box(Modifier.padding(4.dp).size(8.dp).background(Color(0xFFA6A6AC), CircleShape))
        return
    }
    val pulse = rememberInfiniteTransition(label = "server")
    val phase by pulse.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "pulse"
    )
    Canvas(Modifier.size(16.dp)) {
        drawCircle(signal.copy(alpha = .6f * (1 - phase)), (4 + phase * 4).dp.toPx())
        drawCircle(signal, 3.dp.toPx())
    }
}
