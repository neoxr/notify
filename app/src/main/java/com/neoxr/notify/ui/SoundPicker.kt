package com.neoxr.notify.ui

import android.content.ContentResolver
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun ContentResolver.audioName(uri: Uri): String {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val extractor = MediaExtractor()
    try {
        openAssetFileDescriptor(uri, "r")!!.use { extractor.setDataSource(it) }
        require((0 until extractor.trackCount).any {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        })
    } finally {
        extractor.release()
    }
    return query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
}

@Composable
internal fun SoundPicker(settings: AppSettings, repo: SettingsRepository) {
    val resolver = LocalContext.current.contentResolver
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun change(uri: Uri?) {
        failed = false
        busy = true
        scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { uri?.let { resolver.audioName(it) }.orEmpty() }
                val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
                if (uri != null) resolver.takePersistableUriPermission(uri, read)
                val previous = repo.settings.value.soundUri
                val next = uri?.toString().orEmpty()
                repo.update { it.copy(soundUri = next, soundName = name, preset = "custom") }
                if (previous.isNotEmpty() && previous != next &&
                    com.neoxr.notify.push.objects(repo.settings.value.rules).none { it.optString("soundUri")==previous } &&
                    com.neoxr.notify.push.Push.devices.value.none { it.audio==previous }) {
                    runCatching { resolver.releasePersistableUriPermission(Uri.parse(previous), read) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) change(uri)
    }
    Text(settings.soundName.ifBlank { t.defaultSound }, style = MaterialTheme.typography.bodySmall,
        maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (failed) Text(t.audioError, color = MaterialTheme.colorScheme.error)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    OutlinedButton(onClick = {
        runCatching { picker.launch(arrayOf("audio/*")) }.onFailure { failed = true }
    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(t.chooseSound) }
    if (settings.soundUri.isNotBlank()) {
        TextButton({ change(null) }, Modifier.fillMaxWidth(), enabled = !busy) { Text(t.resetSound) }
    }
}
