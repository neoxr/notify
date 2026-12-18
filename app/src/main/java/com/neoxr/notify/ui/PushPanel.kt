package com.neoxr.notify.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.push.Push
import com.neoxr.notify.push.PushHttpError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PushPanel() {
    val context = LocalContext.current.applicationContext
    val t = LocalStrings.current
    val current by Push.device.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf("") }
    var registration by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf<Boolean?>(null) }
    val busy = connecting != null
    connecting?.let { FeedbackSheet(if (it) t.connecting else t.disconnecting) }
    val scope = rememberCoroutineScope()
    Panel("Firebase Cloud Messaging") {
        if (!Push.available(context)) {
            Text(t.pushUnavailable)
            return@Panel
        }
        Text(t.pushHint, style = MaterialTheme.typography.bodyMedium)
        val device = current
        if (device == null) {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Worker URL") }, enabled = !busy, colors = notifyFieldColors(),
                shape = MaterialTheme.shapes.small)
            OutlinedTextField(registration, { registration = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(t.pushRegistration) }, enabled = !busy, colors = notifyFieldColors(),
                visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.small)
        } else {
            Text(device.webhook, style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ copyText(context, "Webhook", device.webhook) }, Modifier.fillMaxWidth()) {
                Text(t.copy)
            }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            connecting = device == null
            error = ""
            val origin = url
            val secret = registration
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        if (device == null) Push.connect(context, origin, secret) else Push.disconnect(context)
                    }
                    registration = ""
                } catch (e: PushHttpError) {
                    error = if (e.status == 401) t.pushUnauthorized else "HTTP ${e.status}"
                } catch (_: IllegalArgumentException) {
                    error = t.pushUrlError
                } catch (_: Exception) {
                    error = t.pushError
                } finally {
                    connecting = null
                }
            }
        }, enabled = !busy && (device != null || (url.isNotBlank() && registration.isNotBlank())),
            modifier = Modifier.fillMaxWidth()) {
            Text(if (device != null) t.pushDisconnect else t.pushConnect)
        }
    }
}
