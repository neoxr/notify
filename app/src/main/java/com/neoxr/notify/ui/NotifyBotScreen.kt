package com.neoxr.notify.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.server.RoomVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private class NotifyBotApi(private val base: String, private val token: String) {
    private fun request(path: String, body: JSONObject? = null): JSONObject {
        val connection = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("HTTP $status")
            return JSONObject(raw)
        } finally {
            connection.disconnect()
        }
    }
    fun create() = request("/api/notify/session", JSONObject()).getString("token")
    fun messages() = request("/api/notify/messages").optJSONArray("messages") ?: JSONArray()
    fun send(text: String) = request("/api/notify/send", JSONObject().put("text", text)).optJSONArray("messages") ?: JSONArray()
    fun action(action: String) = request("/api/notify/action", JSONObject().put("action", action)).optJSONArray("messages") ?: JSONArray()
}

@Composable
internal fun NotifyBotScreen(onSelectMode: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val settings by SettingsRepository.get(context).settings.collectAsStateWithLifecycle()
    val vault = remember(context) { RoomVault.get(context, 3) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var rows by remember { mutableStateOf(JSONArray()) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val base = settings.workerUrl.trim()
    val configured = base.startsWith("https://")
    val messages = remember(rows) {
        (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun load() {
        busy = true
        error = ""
        try {
            rows = withContext(Dispatchers.IO) {
                require(configured) { t.tr("Set the HTTPS Worker URL in Settings first.", "Atur URL Worker HTTPS di Pengaturan terlebih dahulu.") }
                val saved = vault.read("notify-bot")
                var token = if (saved?.optString("base") == base) saved.optString("token") else ""
                if (token.isBlank()) {
                    token = NotifyBotApi(base, "").create()
                    vault.write("notify-bot", JSONObject().put("token", token).put("base", base))
                }
                try {
                    NotifyBotApi(base, token).messages()
                } catch (e: IllegalStateException) {
                    if (e.message == "HTTP 401") {
                        token = NotifyBotApi(base, "").create()
                        vault.write("notify-bot", JSONObject().put("token", token).put("base", base))
                        NotifyBotApi(base, token).messages()
                    } else throw e
                }
            }
        } catch (e: Exception) {
            error = e.message ?: t.tr("Could not load Notify Bot", "Tidak dapat memuat Notify Bot")
        } finally {
            busy = false
        }
    }

    suspend fun send(action: String?, text: String) {
        if (busy) return
        busy = true
        error = ""
        try {
            rows = withContext(Dispatchers.IO) {
                val token = vault.read("notify-bot")?.optString("token").orEmpty()
                check(token.isNotBlank()) { t.tr("Session unavailable", "Sesi belum tersedia") }
                val api = NotifyBotApi(base, token)
                if (action != null) api.action(action) else api.send(text)
            }
            if (action == null) draft = ""
        } catch (e: Exception) {
            error = e.message ?: t.tr("Message failed to send", "Pesan gagal dikirim")
        } finally {
            busy = false
        }
    }

    LaunchedEffect(base) {
        if (base.isNotBlank()) load()
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = CircleShape, color = colors.tertiary) {
                Icon(
                    painterResource(R.drawable.chat_bot),
                    null,
                    Modifier.padding(9.dp).size(22.dp),
                    tint = colors.onTertiary
                )
            }
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Notify Bot", style = MaterialTheme.typography.titleLarge)
                    Surface(shape = RoundedCornerShape(999.dp), color = colors.tertiary) {
                        Text(
                            "BOT",
                            Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.onTertiary
                        )
                    }
                }
                Text(
                    t.tr("Built-in robot · like BotFather · private chat", "Robot bawaan · seperti BotFather · chat pribadi"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
            IconButton(onClick = { scope.launch { load() } }, enabled = !busy && configured) {
                Text("↻")
            }
        }

        if (base.isBlank()) {
            Text(
                t.tr("Enter an HTTPS Worker URL in Settings to start using Notify Bot.", "Isi URL Worker HTTPS di Pengaturan untuk mulai memakai Notify Bot."),
                color = colors.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (error.isNotBlank()) {
            Text(error, color = colors.error, style = MaterialTheme.typography.bodySmall)
        }

        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            RoomDots(Modifier.matchParentSize(), !busy)
            Box(Modifier.matchParentSize().smokeEdges(18)) {
                if (messages.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            t.tr("Send a message to Notify Bot", "Kirim pesan ke Notify Bot"),
                            color = colors.onSurfaceVariant
                        )
                    }
                } else {
                    val density = LocalDensity.current
                    val botShape = remember(density) {
                        GenericShape { size, _ ->
                            with(density) {
                                val r = 10.dp.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
                                val w = size.width
                                val h = size.height
                                val joinY = (h - 14.dp.toPx()).coerceAtLeast(r)
                                moveTo(0f, r)
                                arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
                                arcTo(Rect(w - 2 * r, 0f, w, 2 * r), 270f, 90f, false)
                                arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                                lineTo(0f, h)
                                lineTo(-6.dp.toPx(), h - 2.dp.toPx())
                                lineTo(0f, joinY)
                                close()
                            }
                        }
                    }
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(top = 18.dp, bottom = 58.dp),
                        verticalArrangement = Arrangement.spacedBy(15.dp)
                    ) {
                        items(messages, key = { it.optString("id") }) { row ->
                            val mine = row.optString("sender") == "me"
                            val stamp = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                                .format(java.util.Date(row.optLong("at", System.currentTimeMillis())))
                            val bubbleColor = if (mine) colors.tertiary else if (LocalGlass.current) colors.surface.copy(.84f) else colors.surface
                            val ink = if (mine) colors.onTertiary else colors.onSurface
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = if (mine) Alignment.End else Alignment.Start
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(bottom = 3.dp, start = if (mine) 0.dp else 4.dp, end = if (mine) 4.dp else 0.dp)
                                ) {
                                    if (!mine) {
                                        Text("Notify Bot", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                        Surface(shape = RoundedCornerShape(999.dp), color = colors.tertiary.copy(alpha = 0.16f)) {
                                            Text(
                                                "BOT",
                                                Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = colors.tertiary
                                            )
                                        }
                                        Text("·", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                    }
                                    Text(stamp, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                }
                                Surface(
                                    Modifier.widthIn(max = 290.dp),
                                    shape = if (mine) RoundedCornerShape(10.dp) else botShape,
                                    color = bubbleColor,
                                    contentColor = ink,
                                    border = if (LocalGlass.current) glassEdge() else null
                                ) {
                                    Text(
                                        row.optString("text"),
                                        Modifier.padding(10.dp).animateContentSize(),
                                        color = ink
                                    )
                                }
                                val buttons = row.optJSONArray("buttons")
                                if (buttons != null && buttons.length() > 0) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(top = 6.dp)
                                    ) {
                                        for (i in 0 until buttons.length()) {
                                            val button = buttons.getJSONObject(i)
                                            OutlinedButton(
                                                onClick = { scope.launch { send(button.optString("id"), "") } },
                                                enabled = !busy,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text(button.optString("label"))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            ModeSwitch(3, busy, Modifier.align(Alignment.BottomEnd).padding(10.dp), onSelectMode = onSelectMode) {}
        }

        val fill by animateColorAsState(
            if (focused) lerp(colors.surface, colors.onSurface, .055f) else colors.surface,
            animationSpec = tween(200),
            label = "bot composer"
        )
        Row(
            Modifier.fillMaxWidth().background(fill, RoundedCornerShape(28.dp)).padding(start = 16.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(4000) },
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused }.padding(vertical = 9.dp),
                enabled = !busy && configured,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.onSurface),
                maxLines = 4,
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) {
                            Text(t.tr("Write a message to Notify Bot", "Tulis pesan ke Notify Bot"), color = colors.onSurfaceVariant)
                        }
                        inner()
                    }
                }
            )
            FilledIconButton(
                onClick = { scope.launch { send(null, draft.trim()) } },
                enabled = !busy && draft.isNotBlank() && configured,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.tertiary,
                    contentColor = colors.onTertiary
                )
            ) {
                Icon(painterResource(R.drawable.chat_plane), t.tr("Send", "Kirim"), Modifier.size(20.dp))
            }
        }
    }
}
