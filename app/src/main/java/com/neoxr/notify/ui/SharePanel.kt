package com.neoxr.notify.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.neoxr.notify.R
import com.neoxr.notify.push.*
import kotlinx.coroutines.*
import org.json.JSONObject

private fun pairingError(e:Exception,t:AppStrings)=when((e as? PushHttpError)?.status) {
    404 -> t.tr("Update the Worker to 1.5.1.","Perbarui Worker ke 1.5.1.")
    429 -> t.tr("Too many attempts. Try again in a minute.","Terlalu banyak percobaan. Coba lagi dalam satu menit.")
    410 -> t.tr("Code expired or invalid. Request a new one.","Kode kedaluwarsa atau salah. Buat kode baru.")
    409 -> t.tr("Already connected or device limit reached.","Sudah terhubung atau batas perangkat tercapai.")
    401,403 -> t.tr("Only the primary phone can share.","Hanya HP utama yang dapat berbagi.")
    else -> t.tr("Check the Worker and Firebase project.","Periksa Worker dan proyek Firebase.")
}

@Composable
private fun ShareAction(icon:Int,title:String,detail:String,click:()->Unit) {
    val colors=MaterialTheme.colorScheme
    Surface(onClick=click,shape=MaterialTheme.shapes.medium,color=colors.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(colors.surface,CircleShape),contentAlignment=Alignment.Center) {
                Glyph(icon,20)
            }
            Column(Modifier.weight(1f)) {
                Text(title,style=MaterialTheme.typography.titleSmall)
                Text(detail,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            }
            Glyph(R.drawable.line_next,16,colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun JoinPanel(legacy:(String,String,String)->Unit) {
    val c=LocalContext.current
    val t=LocalStrings.current
    val scope=rememberCoroutineScope()
    val activeProject by FirebaseConfig.project.collectAsStateWithLifecycle()
    val connected by Push.devices.collectAsStateWithLifecycle()
    var scanning by remember {mutableStateOf(false)}
    var expanded by remember {mutableStateOf(false)}
    var url by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var profile by remember {mutableStateOf<JSONObject?>(null)}
    var phone by remember {mutableStateOf(android.os.Build.MODEL.take(40))}
    var busy by remember {mutableStateOf(false)}
    var status by remember {mutableStateOf("")}
    fun parse(value:String) {
        scanning=false
        runCatching {
            require(value.length<=4096)
            val data=if(value.trimStart().startsWith("{")) JSONObject(value) else JSONObject().put("url",value)
            val origin=workerOrigin(data.getString("url"))
            require(origin.length<=512)
            if(data.has("code")) {
                val key=pairingCode(data.getString("code"))
                require(validCode(key))
                url=origin
                code=key
                status=""
                profile=null
                expanded=true
            } else {
                require(activeProject!=null)
                legacy(origin,data.optString("name").take(40),data.optString("registration"))
                status=t.tr("Check Add Worker below.","Periksa Tambah Worker di bawah.")
            }
        }.onFailure { status=t.tr("Invalid QR or Firebase setup required.","QR tidak valid atau Firebase perlu disiapkan.") }
    }
    val image=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri->
        if(uri!=null) scope.launch {
            try {
                busy=true
                val raw=withContext(Dispatchers.IO) {
                    val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    c.contentResolver.openInputStream(uri)!!.use {BitmapFactory.decodeStream(it,null,options)}
                    require(options.outWidth>0 && options.outHeight>0)
                    options.inJustDecodeBounds=false
                    options.inSampleSize=1
                    while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize>1600) options.inSampleSize*=2
                    val frame=requireNotNull(c.contentResolver.openInputStream(uri)!!.use {BitmapFactory.decodeStream(it,null,options)})
                    try {decodeQr(frame)} finally {frame.recycle()}
                }
                parse(raw)
            } catch(_:Exception){status=t.tr("No readable QR found.","QR tidak terbaca.")}
            finally {busy=false}
        }
    }
    if(scanning) QrScanner({scanning=false},::parse)
    Panel(t.tr("Link this phone","Tautkan HP ini")) {
        Text(t.tr("Receive the same webhook as another phone.","Terima notifikasi dari webhook yang sama dengan HP lain."),style=MaterialTheme.typography.bodyMedium)
        if(!expanded && !busy) {
            ShareAction(R.drawable.line_scan,t.tr("Scan QR","Pindai QR"),t.tr("Use the camera here","Gunakan kamera di aplikasi")) { scanning=true }
            ShareAction(R.drawable.line_picture,t.tr("Read QR image","Baca gambar QR"),t.tr("Choose from gallery","Pilih dari galeri")) { image.launch(arrayOf("image/*")) }
            ShareAction(R.drawable.line_code,t.tr("Pairing code","Kode pairing"),t.tr("Enter the code manually","Masukkan kode secara manual")) {expanded=true;status=""}
        }
        if(expanded && !busy) {
            val origin=runCatching { workerOrigin(url) }.getOrNull()
            val info=profile
            if(info==null) {
                Field("Worker URL",url){url=it.take(512)}
                PairingInput(code) {code=it;status=""}
                Text(t.tr("Only continue if you trust this Worker.","Lanjutkan hanya jika Worker ini tepercaya."),style=MaterialTheme.typography.bodySmall)
                Button({
                    busy=true
                    status=""
                    scope.launch {
                        try {
                            profile=withContext(Dispatchers.IO) {
                                val p=shareRequest(url,code,JSONObject().put("action","preview"))
                                FirebaseClient.decode(p.getJSONObject("client").toString().toByteArray())
                                p
                            }
                        } catch(e:Exception){status=pairingError(e,t)}
                        finally {busy=false}
                    }
                },Modifier.fillMaxWidth(),enabled=origin!=null && validCode(code)) { Text(t.tr("Review connection","Periksa koneksi")) }
            } else {
                val project=info.getJSONObject("client").getString("project")
                val same=activeProject?.let {it==project} ?: true
                val duplicate=connected.any { it.url==origin }
                Text(info.optString("name"),style=MaterialTheme.typography.titleMedium)
                Text("$origin\nFirebase · $project",style=MaterialTheme.typography.bodySmall)
                if(!same || duplicate) Text(if(duplicate) t.tr("Worker already connected.","Worker sudah terhubung.")
                    else t.tr("A different Firebase project is active.","Proyek Firebase lain sedang aktif."),color=MaterialTheme.colorScheme.error)
                Field(t.tr("This phone's name","Nama HP ini"),phone){phone=it.take(40)}
                Button({
                    busy=true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO){Push.join(c.applicationContext,url,code,info,phone)}
                            status=t.tr("Phone linked.","HP berhasil ditautkan.")
                            expanded=false; code=""; profile=null; url=""
                        } catch(e:Exception){status=pairingError(e,t);profile=null}
                        finally {busy=false}
                    }
                },Modifier.fillMaxWidth(),enabled=same && !duplicate && phone.isNotBlank()) { Text(t.tr("Link phone","Tautkan HP")) }
            }
            TextButton({profile=null;code="";url="";expanded=false;status=""}) {Text(t.cancelColor)}
        }
        if(busy) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
        if(status.isNotEmpty()) Text(status,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun SharePhone(d:Device) {
    val t=LocalStrings.current
    if(d.owner.isNotBlank()) {
        Text(t.tr("Linked phone · Shared webhook","HP tertaut · Webhook bersama"),style=MaterialTheme.typography.labelMedium)
        return
    }
    val scope=rememberCoroutineScope()
    var open by remember {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var pending by remember {mutableStateOf(false)}
    var seconds by remember {mutableIntStateOf(0)}
    var phones by remember {mutableStateOf(emptyList<JSONObject>())}
    var remove by remember {mutableStateOf<JSONObject?>(null)}
    fun request(action:String, child:String="") {
        if(busy) return
        busy=true;error=""
        scope.launch {
            try {
                val response=withContext(Dispatchers.IO) {
                    val data=JSONObject().put("action",action).put("id",d.id)
                    if(action=="invite") data.put("client",JSONObject(requireNotNull(FirebaseConfig.current()).encode().decodeToString()))
                        .put("name",d.name).put("icon",d.icon)
                    if(action=="remove") data.put("child",child)
                    shareRequest(d.url,d.key,data)
                }
                when(action) {
                    "list" -> {
                        phones=objects(response.getJSONArray("phones").toString())
                        pending=response.optBoolean("active")
                        if(!pending) code=""
                    }
                    "invite" -> {pending=true;seconds=300;code=response.getString("code")}
                    "cancel" -> {pending=false;code=""}
                    "remove" -> phones=phones.filter { it.getString("child")!=child }
                }
            } catch(e:Exception) {error=pairingError(e,t)}
            finally {busy=false}
        }
    }
    OutlinedButton({open=true;request("list")},Modifier.fillMaxWidth(),enabled=!busy) {
        Glyph(R.drawable.line_scan,18)
        Spacer(Modifier.width(8.dp))
        Text(t.tr("Share connection","Bagikan koneksi"))
    }
    if(!open) return
    LaunchedEffect(code) {
        if(code.isNotEmpty()) {
            val until=android.os.SystemClock.elapsedRealtime()+300000
            while(seconds>0) {
                delay(1000)
                seconds=((until-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0)/1000).toInt()
            }
            pending=false;code=""
        }
    }
    fun close(){open=false;code="";phones=emptyList()}
    AlertDialog(onDismissRequest={if(!busy)close()},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(t.tr("Share connection","Bagikan koneksi"))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(d.url,style=MaterialTheme.typography.bodySmall)
            if(code.isEmpty()) {
                Text(t.tr("Linked phones receive future webhook messages. Share only with trusted people.",
                    "HP tertaut akan menerima pesan webhook berikutnya. Bagikan hanya kepada orang tepercaya."))
                if(pending) TextButton({request("cancel")},enabled=!busy) {
                    Text(t.tr("Cancel pending code","Batalkan kode aktif"))
                }
                Button({request("invite")},Modifier.fillMaxWidth(),enabled=!busy && phones.size<8) {Text(t.tr("Create QR & code","Buat QR dan kode"))}
            } else {
                val bitmap=remember(code) {
                    val value=JSONObject().put("url",d.url).put("code",code).toString()
                    val grid=QRCodeWriter().encode(value,BarcodeFormat.QR_CODE,640,640)
                    Bitmap.createBitmap(IntArray(640*640){if(grid[it%640,it/640]) -16777216 else -1},640,640,Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                val c=LocalContext.current
                val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
                    if(uri!=null) scope.launch {
                        val ok=withContext(Dispatchers.IO) {
                            runCatching {
                                requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).use {
                                    bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)
                                }
                            }.getOrDefault(false)
                        }
                        android.widget.Toast.makeText(c,if(ok) t.tr("QR saved","QR disimpan") else t.tr("Save failed","Gagal menyimpan"),android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                Image(bitmap,"QR",Modifier.fillMaxWidth().aspectRatio(1f))
                CodeCells(code,false)
                Text(t.tr("One use","Sekali pakai")+" · %d:%02d".format(seconds/60,seconds%60),modifier=Modifier.align(Alignment.CenterHorizontally))
                OutlinedButton({save.launch("Notify-pairing.png")},Modifier.fillMaxWidth(),enabled=!busy) {
                    Text(t.tr("Save QR image","Simpan gambar QR"))
                }
                TextButton({request("cancel")},enabled=!busy){Text(t.tr("Cancel code","Batalkan kode"))}
            }
            if(busy) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            HorizontalDivider()
            Text(t.tr("Linked phones","HP tertaut")+" · ${phones.size}/8",style=MaterialTheme.typography.titleSmall)
            phones.forEach { row ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.optString("label"))
                        Text(formatTimestamp(row.getLong("created")),style=MaterialTheme.typography.bodySmall)
                    }
                    TextButton({remove=row},enabled=!busy){Text(t.tr("Unlink","Lepas"))}
                }
            }
        }},
        confirmButton={TextButton({close()},enabled=!busy){Text(t.tr("Done","Selesai"))}},
        dismissButton={TextButton({request("list")},enabled=!busy){Text(t.tr("Refresh","Muat ulang"))}})
    remove?.let { row ->
        AlertDialog(onDismissRequest={remove=null},title={Text(t.tr("Unlink phone?","Lepas HP?"))},text={Text(row.optString("label"))},
            confirmButton={TextButton({request("remove",row.getString("child"));remove=null}) {Text(t.tr("Unlink","Lepas"))}},
            dismissButton={TextButton({remove=null}) {Text(t.cancelColor)}})
    }
}

@Composable
private fun CodeCells(code:String,focused:Boolean) {
    val colors=MaterialTheme.colorScheme
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        repeat(8) { index ->
            if(index==4) Spacer(Modifier.width(3.dp))
            val active=focused && index==code.length.coerceAtMost(7)
            Box(Modifier.weight(1f).height(46.dp)
                .background(colors.surfaceVariant,shape)
                .border(1.dp,colors.onSurface.copy(alpha=if(active) .26f else .07f),shape),
                contentAlignment=Alignment.Center) {
                Text(code.getOrNull(index)?.toString().orEmpty(),style=MaterialTheme.typography.titleMedium,
                    fontFamily=FontFamily.Monospace,maxLines=1)
            }
        }
    }
}

@Composable
private fun PairingInput(code:String,update:(String)->Unit) {
    val t=LocalStrings.current
    val label=t.tr("Pairing code · 8 characters","Kode pairing · 8 karakter")
    val interaction=remember {MutableInteractionSource()}
    val focused by interaction.collectIsFocusedAsState()
    Text(label,style=MaterialTheme.typography.labelLarge)
    BasicTextField(code,{ value ->
        val next=pairingCode(value)
        if(next.length<=8 && next.all {it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"}) update(next)
    },Modifier.fillMaxWidth().semantics {contentDescription=label},
        singleLine=true,interactionSource=interaction,
        keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Characters,keyboardType=KeyboardType.Ascii),
        textStyle=androidx.compose.ui.text.TextStyle(color=Color.Transparent),
        cursorBrush=SolidColor(Color.Transparent),
        decorationBox={inner ->
            Box {
                CodeCells(code,focused)
                Box(Modifier.matchParentSize()) {inner()}
            }
        })
}
