package com.neoxr.notify.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import com.neoxr.notify.push.validCode
import com.neoxr.notify.server.*
import com.neoxr.notify.util.Network
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URI

private fun transfer(c:Context,client:RoomClient,uri:Uri) {
    val resolver=c.contentResolver
    val name=resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if(it.moveToFirst()) it.getString(0) else null
    } ?: "file"
    val temp=File.createTempFile("chat-",".upload",c.cacheDir)
    try {
        requireNotNull(resolver.openInputStream(uri)).use {input->
            temp.outputStream().use {output->
                val buffer=ByteArray(65536)
                var count=0
                while(true) {
                    val n=input.read(buffer)
                    if(n<0) break
                    count+=n
                    if(count>FILE_LIMIT) throw RoomError(413)
                    output.write(buffer,0,n)
                }
                if(count==0) throw RoomError(400)
            }
        }
        client.upload(temp,name,resolver.getType(uri).orEmpty())
    } finally {temp.delete()}
}

@Composable
internal fun LanChat(navigate:(Channel?)->Unit) {
    val t=LocalStrings.current
    val c=LocalContext.current.applicationContext
    val client by LanSession.client.collectAsStateWithLifecycle()
    val running by ServerState.running.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    var status by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    fun run(task:()->Unit) {
        if(busy) return
        busy=true
        status=""
        scope.launch {
            try {withContext(Dispatchers.IO){task()}}
            catch(e:CancellationException){throw e}
            catch(e:Exception) {
                status=when((e as? RoomError)?.status) {
                    401 -> t.tr("Invalid or expired code.","Kode salah atau kedaluwarsa.")
                    413 -> t.tr("Maximum file size is 50 MB.","Maksimal 50 MB per file.")
                    507 -> t.tr("Room storage is full.","Penyimpanan ruang penuh.")
                    429 -> t.tr("Try again in a minute.","Coba lagi dalam satu menit.")
                    409 -> t.tr("Room is full.","Ruang penuh.")
                    else -> t.tr("Check the file, address and Wi-Fi connection.","Periksa file, alamat dan koneksi Wi-Fi.")
                }
            } finally {busy=false}
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=18.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            BackButton(t.tabHome){navigate(null)}
            Text(Channel.Chat.title(t),style=MaterialTheme.typography.titleLarge)
        }
        if(status.isNotEmpty()) Text(status,color=MaterialTheme.colorScheme.error)
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val active=client
        if(active==null) {
            var name by remember {mutableStateOf(android.os.Build.MODEL.take(32))}
            var address by remember {mutableStateOf("")}
            var code by remember {mutableStateOf("")}
            var scan by remember {mutableStateOf(false)}
            var ips by remember {mutableStateOf(emptyList<String>())}
            var ip by remember {mutableStateOf("")}
            LaunchedEffect(running) {
                ips=withContext(Dispatchers.IO){Network.ipv4Addresses(true).filter(::localAddress)}
                ip=ips.firstOrNull().orEmpty()
            }
            if(scan) QrScanner({scan=false}) {value->
                scan=false
                runCatching {
                    val key=URI(value).fragment.orEmpty()
                    require(validCode(key))
                    address=roomOrigin(value.substringBefore('#'))
                    code=key
                    status=""
                }.onFailure {status=t.tr("Invalid LAN QR","QR LAN tidak valid")}
            }
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Text(t.tr("Use trusted Wi-Fi only. Local HTTP is unencrypted. Everyone in the room can see its files and messages.",
                    "Gunakan Wi-Fi tepercaya. HTTP lokal tidak terenkripsi. Semua peserta bisa melihat pesan dan file."),style=MaterialTheme.typography.bodySmall)
                Field(t.tr("Display name","Nama tampilan"),name){name=it.take(32)}
                Panel(t.tr("Create room","Buat ruang")) {
                    Text(if(!running) t.tr("Enable Network on this phone to host a room.","Aktifkan Jaringan di HP ini untuk membuat ruang.")
                        else if(ips.isEmpty()) t.tr("Connect to Wi-Fi or enable your hotspot.","Hubungkan Wi-Fi atau aktifkan hotspot.")
                        else t.tr("Invite phones and browsers · 50 MB per file","Undang HP dan browser · 50 MB per file"),style=MaterialTheme.typography.bodyMedium)
                    if(!running) Button({navigate(Channel.Network)},Modifier.fillMaxWidth()) {Text(t.tr("Open Network","Buka Jaringan"))}
                    else {
                        if(ips.size>1) Chips(ips,ip){ip=it}
                        Button({run {LanSession.host(c,ip,name.trim())}},Modifier.fillMaxWidth(),enabled=!busy && ip.isNotEmpty() && name.isNotBlank()){
                            Text(t.tr("Start room","Mulai ruang"))
                        }
                    }
                }
                Panel(t.tr("Join room","Gabung ruang")) {
                    Text(t.tr("Guests only need the same Wi-Fi. Scan a QR or enter the room address and code.",
                        "Tamu cukup memakai Wi-Fi yang sama. Pindai QR atau masukkan alamat ruang dan kode."),style=MaterialTheme.typography.bodySmall)
                    ShareAction(R.drawable.line_scan,t.tr("Scan QR","Pindai QR"),t.tr("From the host phone","Dari HP pembuat ruang")) {scan=true}
                    Field(t.tr("Room URL","URL ruang"),address){address=it.trim().take(128)}
                    PairingInput(code){code=it}
                    val origin=runCatching {roomOrigin(if(address.startsWith("http://")) address else "http://$address")}.getOrNull()
                    Button({run {LanSession.join(c,RoomClient(requireNotNull(origin)).join(code,name.trim()))}},
                        Modifier.fillMaxWidth(),enabled=!busy && origin!=null && name.isNotBlank() && validCode(code)) {
                        Text(t.tr("Join","Gabung"))
                    }
                }
            }
        } else key(active) {
            ChatRoom(active,busy,::run)
        }
    }
}

@Composable
private fun ColumnScope.ChatRoom(client:RoomClient,busy:Boolean,execute:(()->Unit)->Unit) {
    val c=LocalContext.current.applicationContext
    val t=LocalStrings.current
    val host=client.id=="host"
    val invite by LanSession.invitation.collectAsStateWithLifecycle()
    val state by LanSession.state.collectAsStateWithLifecycle()
    val messages=state.rows
    val connected=state.connected
    val people=state.people
    var show by remember {mutableStateOf(host && invite.isNotEmpty())}
    LaunchedEffect(invite){if(invite.isEmpty()) show=false}
    val scope=rememberCoroutineScope()
    var lastTyped by remember {mutableLongStateOf(0L)}
    var qr by remember {mutableStateOf(true)}
    var text by remember {mutableStateOf("")}
    var end by remember {mutableStateOf(false)}
    var download by remember {mutableStateOf("")}
    val list=rememberLazyListState()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) execute {transfer(c,client,uri)}
    }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        val id=download
        if(uri!=null && id.isNotBlank()) execute {
            requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).use {client.download(id,it)}
        }
    }
    LifecycleResumeEffect(client) {
        LanSession.visible=true
        LanSession.read(c)
        onPauseOrDispose {LanSession.visible=false}
    }
    LaunchedEffect(messages.lastOrNull()?.optString("id")) {if(messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)}
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(if(connected) t.tr("$people in room","$people peserta") else t.tr("Connecting…","Menghubungkan…"),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        if(host) TextButton({LanSession.invite();show=true}) {Text(t.tr("Invite","Undang"))}
        TextButton({end=true}) {Text(if(host)t.tr("End room","Tutup ruang") else t.tr("Leave","Keluar"),color=MaterialTheme.colorScheme.error)}
    }
    if(end) AlertDialog(onDismissRequest={end=false},
        title={Text(if(host)t.tr("End room and delete shared files?","Tutup ruang dan hapus file bersama?") else t.tr("Leave room?","Keluar dari ruang?"))},
        confirmButton={Button({end=false;execute {
            if(host) LanSession.stopHost() else {LanSession.drop(client);runCatching {client.leave()}}
        }},enabled=!busy){Text(t.tr("Confirm","Konfirmasi"))}},
        dismissButton={TextButton({end=false}){Text(t.cancelColor)}})
    if(host && show) AlertDialog(onDismissRequest={show=false},title={Text(t.tr("Invite to room","Undang ke ruang"))},
        properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            EndpointRow(client.origin)
            val labels=listOf("QR",t.tr("Pairing code","Kode pairing"))
            Chips(labels,labels[if(qr)0 else 1]){qr=it==labels[0]}
            if(qr) InviteQr("${client.origin}/#$invite") else CodeCells(invite,false)
            Text(t.tr("Open the address in a browser or use Notify. One guest per invite, valid for 5 minutes.",
                "Buka alamat di browser atau pakai Notify. Satu tamu per undangan, berlaku 5 menit."),style=MaterialTheme.typography.bodySmall)
        }},confirmButton={Button({show=false}){Text(t.tr("Done","Selesai"))}},
        dismissButton={TextButton({LanSession.invite()}){Text(t.tr("New code","Kode baru"))}})
    if(messages.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
        Text(t.tr("Send a message or attach a file","Kirim pesan atau lampirkan file"),color=MaterialTheme.colorScheme.onSurfaceVariant)
    } else LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        items(messages,key={it.getString("id")}) {row->
            if(row.has("kind")){
                val name=row.optString("name")
                Text(if(row.optString("kind")=="join") t.tr("$name joined","$name bergabung") else t.tr("$name left","$name keluar"),
                    Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                return@items
            }
            val mine=row.getString("sender")==client.id
            Row(Modifier.fillMaxWidth(),horizontalArrangement=if(mine) Arrangement.End else Arrangement.Start) {
                Surface(Modifier.widthIn(max=290.dp),shape=MaterialTheme.shapes.large,
                    color=if(mine) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(row.optString("name")+" · "+formatTimestamp(row.optLong("at")),style=MaterialTheme.typography.labelSmall)
                        if(row.has("file")) {
                            if(row.optString("type").startsWith("image/")) {
                                var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                                val image=preview
                                if(image!=null) Image(image.asImageBitmap(),row.getString("file"),Modifier.heightIn(max=220.dp).clip(MaterialTheme.shapes.medium))
                                else TextButton({execute {preview=loadPhoto(c,client,row.getString("id"))}},enabled=!busy) {
                                    Text(t.tr("View photo","Lihat foto"))
                                }
                            }
                            Text(row.getString("file"),maxLines=2,overflow=TextOverflow.Ellipsis)
                            TextButton({download=row.getString("id");save.launch(row.getString("file"))},enabled=!busy) {
                                Glyph(if(row.optString("type").startsWith("image/")) R.drawable.line_picture else R.drawable.ic_notify_download,18)
                                Text("  "+t.tr("Save","Simpan")+" · "+android.text.format.Formatter.formatFileSize(c,row.getLong("size")))
                            }
                        } else androidx.compose.foundation.text.selection.SelectionContainer {Text(row.getString("text"))}
                    }
                }
            }
        }
    }
    if(state.typing.isNotBlank()){
        var step by remember {mutableIntStateOf(0)}
        LaunchedEffect(Unit){while(isActive){delay(280);step=(step+1)%3}}
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Text(t.tr("${state.typing} is typing","${state.typing} sedang mengetik"),style=MaterialTheme.typography.labelMedium,modifier=Modifier.weight(1f,false),maxLines=1)
            repeat(3){i->
                val opacity by androidx.compose.animation.core.animateFloatAsState(if(i==step) 1f else .25f,label="typing")
                Box(Modifier.size(5.dp).alpha(opacity).background(MaterialTheme.colorScheme.onSurface,androidx.compose.foundation.shape.CircleShape))
            }
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        IconButton({picker.launch(arrayOf("*/*"))},enabled=connected && !busy) {Text("+",style=MaterialTheme.typography.headlineMedium)}
        OutlinedTextField(text,{
            text=it.take(4000)
            val now=android.os.SystemClock.elapsedRealtime()
            val active=text.isNotBlank()
            if(connected && (!active || now-lastTyped>=1800)){
                lastTyped=if(active) now else 0
                scope.launch(Dispatchers.IO){runCatching {client.typing(active)}}
            }
        },Modifier.weight(1f),maxLines=4,placeholder={Text(t.tr("Message","Pesan"))},colors=notifyFieldColors(),shape=MaterialTheme.shapes.large)
        Button({val body=text;execute {client.send(body);if(text==body){text="";lastTyped=0}}},enabled=connected && !busy && text.isNotBlank()) {Text(t.tr("Send","Kirim"))}
    }
}

private fun loadPhoto(c:Context,client:RoomClient,key:String):android.graphics.Bitmap {
    val file=File.createTempFile("chat-",".preview",c.cacheDir)
    try {
        file.outputStream().use {client.download(key,it)}
        val options=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
        android.graphics.BitmapFactory.decodeFile(file.path,options)
        require(options.outWidth>0 && options.outHeight>0)
        while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1)>768)
            options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
        options.inJustDecodeBounds=false
        return requireNotNull(android.graphics.BitmapFactory.decodeFile(file.path,options))
    } finally {file.delete()}
}
