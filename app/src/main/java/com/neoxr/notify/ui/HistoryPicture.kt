package com.neoxr.notify.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.data.*
import com.neoxr.notify.notify.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HistoryPicture(item: HistoryItem, source: String) {
    val t = LocalStrings.current
    val context = LocalContext.current
    val settings by SettingsRepository.get(context).settings.collectAsStateWithLifecycle()
    val allowed = settings.images
    val remote = source.contains("://")
    if (remote && trustedImage(source,allowed) == null) {
        Text(t.tr("Check the HTTPS address and trusted image hosts in Security & privacy.",
            "Periksa alamat HTTPS dan host gambar tepercaya di Keamanan dan privasi."),
            style=MaterialTheme.typography.bodySmall)
        return
    }
    var attempt by remember { mutableIntStateOf(0) }
    key(item.id,source,allowed,attempt) {
        var loading by remember { mutableStateOf(true) }
        var picture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
        LaunchedEffect(Unit) {
            picture = withContext(Dispatchers.IO) {
                val raw = if (source.startsWith(LOCAL_PICTURE))
                    imageSource(HistoryStore.get(context).fullPayload(item)) else source
                raw?.let { loadPicture(it,allowed) }
            }
            loading = false
        }
        val image = picture
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            image != null -> Image(image.asImageBitmap(), t.tr("Notification image","Gambar notifikasi"),
                Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Fit)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.tr("Image unavailable","Gambar tidak tersedia"),Modifier.weight(1f),
                    style=MaterialTheme.typography.bodySmall)
                if (remote) TextButton({ attempt++ }) { Text(t.tr("Retry","Coba lagi")) }
            }
        }
    }
}
