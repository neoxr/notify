package com.neoxr.notify.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.ConfigBackup
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.RecordingBanner
import com.neoxr.notify.push.FirebaseConfig
import com.neoxr.notify.push.Push
import com.neoxr.notify.server.ServerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackupPanel(settings: AppSettings, repo: SettingsRepository) {
    val context = LocalContext.current.applicationContext
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<Uri?>(null) }
    var encrypted by remember { mutableStateOf<ByteArray?>(null) }
    var pending by remember { mutableStateOf<ConfigBackup?>(null) }
    fun feedback(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val bytes = encrypted
        encrypted = null
        if (uri != null && bytes == null) feedback(t.backupFailed)
        if (uri != null && bytes != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        require(uri.scheme == "content")
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                    }
                    feedback(t.savedBackup)
                } catch (_: Exception) {
                    feedback(t.backupFailed)
                } finally { busy = false }
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        source = uri
        asking = uri != null
    }
    Panel(t.backup) {
        Text(t.backupHint, style = MaterialTheme.typography.bodySmall)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(onClick = { source = null; asking = true },
            modifier = Modifier.fillMaxWidth(), enabled = !busy) { Text(t.exportConfig) }
        OutlinedButton(onClick = {
            runCatching { open.launch(arrayOf("*/*")) }.onFailure { feedback(t.importFailed) }
        }, modifier = Modifier.fillMaxWidth(), enabled = !busy) { Text(t.importConfig) }
    }
    if (asking) PasswordDialog(source == null, { asking = false }) { password ->
        asking = false
        busy = true
        val uri = source
        scope.launch {
            try {
                if (uri == null) {
                    encrypted = withContext(Dispatchers.IO) {
                        val backup = synchronized(Push) {
                            ConfigBackup(settings.copy(workerUrl = Push.device.value?.url ?: settings.workerUrl),
                                FirebaseConfig.current())
                        }
                        backup.encrypt(password)
                    }
                    save.launch("Notify.notify")
                } else {
                    pending = withContext(Dispatchers.IO) {
                        require(uri.scheme == "content")
                        requireNotNull(context.contentResolver.openInputStream(uri)).use {
                            ConfigBackup.decrypt(it, password)
                        }
                    }
                }
            } catch (_: Exception) {
                encrypted = null
                feedback(if (uri == null) t.backupFailed else t.decryptFailed)
            } finally {
                password.fill('\u0000')
                busy = false
            }
        }
    }
    pending?.let { backup ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(t.replaceConfig) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Firebase · ${backup.client?.project ?: t.unchanged}")
                    Text("Worker · ${backup.settings.workerUrl.ifEmpty { "—" }}")
                    Text(t.restoreHint)
                }
            },
            dismissButton = { TextButton({ pending = null }) { Text(t.cancelColor) } },
            confirmButton = {
                TextButton({
                    pending = null
                    busy = true
                    scope.launch {
                        try {
                            val ok = withContext(Dispatchers.IO) {
                                synchronized(Push) {
                                    val device = Push.device.value
                                    val client = backup.client
                                    val changing = client != null &&
                                        client.options() != FirebaseConfig.current()?.options()
                                    if (ServerState.running.value || repo.settings.value.serverEnabled ||
                                        (device != null && (changing || device.url != backup.settings.workerUrl))) {
                                        return@synchronized false
                                    }
                                    if (changing) FirebaseConfig.applyClient(context, requireNotNull(client))
                                    repo.update { backup.settings }
                                    true
                                }
                            }
                            if (ok) RecordingBanner.clear()
                            feedback(when {
                                !ok -> t.restoreBusy
                                backup.client != null && Push.device.value == null -> t.reconnect
                                else -> t.restored
                            })
                        } catch (_: Exception) { feedback(t.restoreFailed) }
                        finally { busy = false }
                    }
                }) { Text(t.importConfig) }
            })
    }
}

@Composable
private fun PasswordDialog(export: Boolean, close: () -> Unit, submit: (CharArray) -> Unit) {
    val t = LocalStrings.current
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val label = if (export) t.exportConfig else t.importConfig
    AlertDialog(onDismissRequest = close, title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (export) Text(t.passHint)
                SecretField(t.password, password) { password = it }
                if (export) {
                    SecretField(t.repeatPassword, repeat) { repeat = it }
                    if (repeat.isNotEmpty() && password != repeat) Text(t.passMismatch, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { TextButton(close) { Text(t.cancelColor) } },
        confirmButton = {
            TextButton({ submit(password.toCharArray()) },
                enabled = password.length >= 8 && password.isNotBlank() && (!export || password == repeat)) {
                Text(label)
            }
        })
}

@Composable
private fun SecretField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        colors = notifyFieldColors())
}
