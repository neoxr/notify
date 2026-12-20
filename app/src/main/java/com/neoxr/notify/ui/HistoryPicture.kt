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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HistoryPicture(item: HistoryItem?, source: String) {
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
    key(item?.id,source,allowed,attempt) {
        var loading by remember { mutableStateOf(true) }
        var picture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
        var problem by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            if (item==null) kotlinx.coroutines.delay(550)
            val result = withContext(Dispatchers.IO) {
                val raw = if (item != null && source.startsWith(LOCAL_PICTURE))
                    imageSource(HistoryStore.get(context).fullPayload(item)) else source
                pictureResult(raw.orEmpty(),allowed)
            }
            picture=result.getOrNull()
            val error=result.exceptionOrNull()
            problem = when {
                error is java.net.SocketTimeoutException -> t.tr("Image request timed out","Waktu unduh gambar habis")
                error?.message=="size" -> t.tr("Image exceeds 2 MiB","Gambar melebihi 2 MiB")
                error?.message?.startsWith("HTTP ")==true -> error.message.orEmpty()
                error is java.io.IOException -> t.tr("Check the image connection","Periksa koneksi gambar")
                else -> t.tr("Invalid image, Base64 or dimensions","Gambar, Base64 atau dimensi tidak valid")
            }
            loading = false
        }
        val image = picture
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            image != null -> Column(Modifier.fillMaxWidth().padding(top=10.dp),horizontalAlignment=Alignment.CenterHorizontally) { Image(image.asImageBitmap(), t.tr("Notification image","Gambar notifikasi"),
                Modifier.heightIn(max=320.dp).clip(MaterialTheme.shapes.large),
                contentScale = ContentScale.Fit)
                SaveImage(image)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problem,Modifier.weight(1f),
                    style=MaterialTheme.typography.bodySmall)
                if (remote) TextButton({ attempt++ }) { Text(t.tr("Retry","Coba lagi")) }
            }
        }
    }
}

@Composable private fun SaveImage(image:android.graphics.Bitmap) {
    val c=LocalContext.current
    val t=LocalStrings.current
    val scope=rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val name="Notify-${System.currentTimeMillis()}.png"
    fun save(target:android.net.Uri?) {
        saving=true
        scope.launch {
            val ok=withContext(Dispatchers.IO) {
                val resolver=c.contentResolver
                var pending:android.net.Uri?=null
                runCatching {
                    val uri=target ?: folderFile(c,name,"image/png") ?: run {
                        require(android.os.Build.VERSION.SDK_INT >= 29)
                        val values=android.content.ContentValues().apply {
                            put("_display_name",name)
                            put("mime_type","image/png")
                            put("relative_path","Pictures/Notify")
                            put("is_pending",1)
                        }
                        requireNotNull(resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)).also { pending=it }
                    }
                    requireNotNull(resolver.openOutputStream(uri)).use { check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)) }
                    if (pending!=null) check(resolver.update(uri,android.content.ContentValues().apply { put("is_pending",0) },null,null)>0)
                }.onFailure { pending?.let { runCatching { resolver.delete(it,null,null) } } }.isSuccess
            }
            saving=false
            android.widget.Toast.makeText(c,if(ok) t.tr("Image saved","Gambar disimpan") else t.tr("Save failed","Gagal menyimpan"),android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val picker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/png")) { if(it!=null) save(it) }
    TextButton({ if(android.os.Build.VERSION.SDK_INT>=29 || tree(c)!=null) save(null) else picker.launch(name) },enabled=!saving) {
        if(saving) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp) else Text(t.tr("Save image","Simpan gambar"))
    }
}
