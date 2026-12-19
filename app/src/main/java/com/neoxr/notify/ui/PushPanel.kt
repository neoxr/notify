package com.neoxr.notify.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.push.*
import com.neoxr.notify.push.Emoji
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
internal fun PushPanel() {
    val c = LocalContext.current.applicationContext
    val t = LocalStrings.current
    val list by Push.devices.collectAsStateWithLifecycle()
    val repo = SettingsRepository.get(c)
    val settings by repo.settings.collectAsStateWithLifecycle()
    val project by FirebaseConfig.project.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf(if (list.isEmpty()) settings.workerUrl else "") }
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("☁") }
    var registration by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun run(label: String, action: () -> Unit) {
        busy = label
        status = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                status = "✓ $label"
            } catch (e: PushHttpError) {
                status = if (e.status == 401) t.pushUnauthorized else "HTTP ${e.status}"
            } catch (_: Exception) {
                status = if (label == t.importClient) t.importFailed else t.pushError
            } finally { busy = "" }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run(t.importClient) { FirebaseConfig.importClient(c,uri) }
    }
    fun readQr(b: android.graphics.Bitmap) {
            val pixels = IntArray(b.width*b.height)
            b.getPixels(pixels,0,b.width,0,0,b.width,b.height)
            val value = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width,b.height,pixels)))).text
            val row = runCatching { JSONObject(value) }.getOrNull()
            url = workerOrigin(row?.getString("url") ?: value)
            name = row?.optString("name").orEmpty().take(40)
            registration = row?.optString("registration").orEmpty()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { b ->
        if (b != null) run("QR") { readQr(b) }
    }
    val qr = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run("QR") {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it,null,options) }
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize > 1600) options.inSampleSize *= 2
            val b = c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it,null,options) }!!
            readQr(b)
        }
    }
    if (busy.isNotEmpty()) FeedbackSheet(busy)
    Panel("Firebase Cloud Messaging") {
        Text(t.pushHint, style = MaterialTheme.typography.bodyMedium)
        project?.let { Text("Firebase · $it") }
        Text(t.tr("One active Firebase project. Workers must use the same project and separate databases.",
            "Satu proyek Firebase aktif. Gunakan Worker dengan proyek yang sama dan database terpisah."),style = MaterialTheme.typography.bodySmall)
        if (list.isEmpty()) {
            Text(t.firebaseHint,style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ picker.launch(arrayOf("*/*")) },Modifier.fillMaxWidth()) {
                Text(if (project == null) t.importClient else t.replaceClient)
            }
            objects(settings.clients).filter { it.optString("project") != project }.forEach { row ->
                TextButton({ run(t.importClient) { FirebaseConfig.applyClient(c,FirebaseClient.decode(row.toString().toByteArray())) } }) {
                    Text("Firebase · " + row.optString("project"))
                }
            }
        }
        if (status.isNotEmpty()) Text(status)
    }
    list.forEach { d ->
        Panel("${d.icon} ${d.name}") {
            Toggle(t.connected,d.enabled) { run(d.name) { Push.toggle(c,d) } }
            Text(d.webhook,style = MaterialTheme.typography.bodySmall)
            TextButton({ copyText(c,"Webhook",d.webhook) }) { Text(t.copy) }
            OutlinedButton({ run("FCM") { Push.refresh(d) } },Modifier.fillMaxWidth()) {
                Text(t.tr("Test & refresh token","Uji dan perbarui token"))
            }
            TextButton({ run(t.disconnecting) { Push.disconnect(c,d) } }) { Text(t.pushDisconnect) }
        }
    }
    if (project != null) Panel(t.tr("Add Worker","Tambah Worker")) {
        objects(settings.profiles).filter { row -> list.none { it.url == row.optString("url") } }.forEach { row ->
            TextButton({
                url = row.optString("url")
                name = row.optString("name")
                icon = row.optString("icon").takeIf(Emoji::valid) ?: "☁"
                registration = ""
            }) { Text("↻ " + row.optString("name") + " · " + row.optString("url")) }
        }
        OutlinedButton({ runCatching { camera.launch(null) }.onFailure { status=t.tr("Camera unavailable","Kamera tidak tersedia") } }) {
            Text(t.tr("Scan QR with camera","Pindai QR dengan kamera"))
        }
        OutlinedButton({ qr.launch(arrayOf("image/*")) }) { Text(t.tr("Read QR image","Baca gambar QR")) }
        Field(t.tr("Name","Nama"),name) { name = it.take(40) }
        val validIcon = Emoji.valid(icon)
        OutlinedTextField(icon, { icon = it.take(64) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Emoji") }, isError = !validIcon,
            supportingText = { Text(t.tr("Enter exactly one emoji","Masukkan tepat satu emoji")) },
            colors = notifyFieldColors())
        Chips(listOf("☁","⚡","🔔","⭐","💬"),icon) { icon = it }
        Field("Worker URL",url) { url = it; registration = "" }
        OutlinedTextField(registration,{ registration = it },Modifier.fillMaxWidth(),singleLine = true,
            label = { Text(t.pushRegistration) },visualTransformation = PasswordVisualTransformation(),colors = notifyFieldColors())
        Text(t.tr("Check the domain before connecting.","Periksa domain sebelum menghubungkan."))
        Button({
            val key = registration
            registration = ""
            run(t.connecting) { Push.connect(c,url,key,name,icon); url = ""; name = "" }
        },Modifier.fillMaxWidth(),enabled = validIcon && busy.isEmpty() && registration.isNotBlank() && url.isNotBlank()) { Text(t.pushConnect) }
        if (status.isNotEmpty()) Text(status)
    }
}
