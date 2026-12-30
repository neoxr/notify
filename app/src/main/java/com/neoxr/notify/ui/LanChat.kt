package com.neoxr.notify.ui

import androidx.media3.common.util.UnstableApi

import androidx.compose.ui.unit.sp
import com.neoxr.notify.server.RoomAudio
import android.content.Context
import androidx.compose.animation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.neoxr.notify.data.SettingsRepository
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
import com.neoxr.notify.push.validCode
import com.neoxr.notify.server.*
import com.neoxr.notify.util.Network
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URI

internal data class AttachmentInfo(val name:String,val bytes:Long?,val mime:String)
internal fun attachmentInfo(c:Context,uri:Uri):AttachmentInfo {
    val resolver=c.contentResolver
    val mime=runCatching {resolver.getType(uri)}.getOrNull().orEmpty()
    return runCatching {
        resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use {
            if(!it.moveToFirst())return@use null
            val name=it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val size=it.getColumnIndex(OpenableColumns.SIZE)
            AttachmentInfo(if(name>=0)it.getString(name) ?: "file" else "file",
                if(size>=0 && !it.isNull(size))it.getLong(size).takeIf {n->n>0} else null,mime)
        }
    }.getOrNull() ?: AttachmentInfo("file",null,mime)
}

private class OutgoingFile(val uri:Uri,val info:AttachmentInfo,val allow:Boolean,val album:String,val caption:String,val quote:String){
    var completed by mutableStateOf(false)
    var visible by mutableStateOf(true)
    var failed by mutableStateOf(false)
    var percent by mutableIntStateOf(0)
    var sent by mutableLongStateOf(0L)
    var total by mutableLongStateOf(info.bytes ?: 0L)
    var control=newControl()
    private fun newControl()=UploadControl {percent=it}.also {job->
        job.onBytes={done,size->sent=done;total=size}
    }
    fun retry(){
        sent=0
        percent=0
        control=newControl()
        failed=false
    }
}

private fun deleteEditedMedia(c:Context,uri:Uri):Boolean {
    if(uri.scheme!="content" || uri.authority!=c.packageName+".updates")return false
    val name=runCatching {attachmentInfo(c,uri).name}.getOrNull() ?: return false
    if(!name.startsWith("edited_") && !name.startsWith("trimmed_"))return false
    val directory=File(c.cacheDir,"media-edits")
    val file=File(directory,name)
    if(!runCatching {file.canonicalFile.parentFile==directory.canonicalFile}.getOrDefault(false))return false
    return file.delete() || !file.exists()
}

private fun transfer(c:Context,client:RoomClient,uri:Uri,allow:Boolean,caption:String,album:String,control:UploadControl,quote:String) {
    control.checkActive()
    val info=attachmentInfo(c,uri)
    val limit=LanSession.rooms.first {it.client.value===client}.state.value.limit*1048576L
    if((info.bytes ?: 0)>limit)throw RoomError(413)
    val source=try {c.contentResolver.openInputStream(uri)}catch(_:java.io.IOException){null}
    if(source==null)throw RoomError(416)
    source.use {input->
        control.track(input)
        if(info.bytes!=null){
            client.upload(input,info.bytes,info.name,info.mime,allow,caption,album,control,quote)
            return
        }
        // Only providers without a declared size need local staging.
        val temp=try {File.createTempFile("chat-",".upload",c.cacheDir)}
            catch(e:java.io.IOException){throw RoomError(if(writeStatus(e)==507) 509 else 510)}
        try {
            try {
                temp.outputStream().use {output->
                    val buffer=ByteArray(65536)
                    var count=0L
                    while(true){
                        control.checkActive()
                        val n=try {input.read(buffer)}catch(_:java.io.IOException){throw RoomError(416)}
                        if(n<0)break
                        count+=n
                        if(count>limit)throw RoomError(413)
                        output.write(buffer,0,n)
                    }
                }
            }catch(e:RoomError){throw e}
            catch(e:java.io.IOException){throw RoomError(if(writeStatus(e)==507) 509 else 510)}
            client.upload(temp,info.name,info.mime,allow,caption,album,control,quote)
        }finally {temp.delete()}
    }
}

@Composable
internal fun LanChat() {
    val slot by LanSession.selected.collectAsStateWithLifecycle()
    AnimatedContent(targetState=slot,transitionSpec={pageSlide(targetState>initialState)},label="chat mode"){
        RoomPage(LanSession.rooms[it])
    }
}

@Composable private fun RoomPage(session:ChatSession) {
    val cloud=session.slot==2
    val tunnel=session.slot==1
    val t=LocalStrings.current
    val c=LocalContext.current.applicationContext
    val client by session.client.collectAsStateWithLifecycle()
    val mode by session.mode.collectAsStateWithLifecycle()
    val configured by session.tunnel.collectAsStateWithLifecycle()

    var publicUrl by remember(mode,configured){mutableStateOf(if(mode=="paused")configured else "")}
    val endpoint=remember(publicUrl){if(cloud)cloudOrigin(publicUrl) else tunnelOrigin(publicUrl)}
    val notice by session.notice.collectAsStateWithLifecycle()
    // An active invite can outlive the tab. Only creating a room or tapping Invite opens it.
    val inviteDialog=remember {mutableStateOf(false)}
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
                status=if(e is java.net.BindException) t.tr("Port already in use. Choose another port or leave it blank.","Port sudah dipakai. Pilih port lain atau kosongkan.")
                    else when((e as? RoomError)?.status) {
                    401 -> if(client==null)t.tr("Invalid or expired code.","Kode salah atau kedaluwarsa.") else t.tr("Session ended. Rejoin the room.","Sesi berakhir. Gabung ulang ke ruang.")
                    400 -> t.tr("Empty file or invalid request.","File kosong atau permintaan tidak valid.")
                    408 -> t.tr("Upload timed out.","Waktu unggah habis.")
                    412 -> t.tr("Room quota reached (10 GiB). Delete shared files or send a smaller file.","Kuota ruang 10 GiB tercapai. Hapus file bersama atau kirim file lebih kecil.")
                    416 -> t.tr("Cannot read the file. Save it locally and select it again.","File tidak terbaca. Simpan di HP lalu pilih ulang.")
                    500 -> t.tr("The host could not write this file.","HP pembuat ruang gagal menulis file.")
                    503 -> t.tr("Transfers are busy. Retry shortly.","Transfer sedang sibuk. Coba lagi sebentar.")
                    509 -> t.tr("This phone has no free space.","Penyimpanan HP ini penuh.")
                    510 -> t.tr("Cannot create a local temporary file.","Gagal membuat file sementara di HP.")
                    413 -> t.tr("File exceeds the room limit.","Ukuran file melebihi batas ruang.")
                    403 -> t.tr("Access denied","Akses ditolak")
                    415 -> t.tr("View only requires supported media.","Lihat saja memerlukan format media yang didukung.")
                    422 -> t.tr("Name already taken","Nama sudah dipakai")
                    507 -> t.tr("The host device has no free space.","Penyimpanan HP pembuat ruang penuh.")
                    429 -> t.tr("Try again in a minute.","Coba lagi dalam satu menit.")
                    409 -> if(client==null)t.tr("Room is full.","Ruang penuh.") else t.tr("Upload expired. Select the file again.","Unggahan kedaluwarsa. Pilih ulang file.")
                    else -> when(e){
                        is SecurityException,is java.io.FileNotFoundException -> t.tr("File access denied. Select it again.","Akses file ditolak. Pilih ulang file.")
                        is java.net.SocketTimeoutException -> t.tr("Connection timed out. Check the network.","Koneksi habis waktu. Periksa jaringan.")
                        is RoomError -> "HTTP ${e.status}"
                        is java.io.IOException -> t.tr("Lost connection to the host. Check the network.","Koneksi ke pembuat ruang terputus. Periksa jaringan.")
                        else -> t.tr("Unable to complete this action.","Tindakan gagal.")
                    }
                }
            } finally {busy=false}
        }
    }
    fun joinGuest(origin:String,code:String,name:String,link:String?=null){
        val device=if(cloud){
            val prefs=c.getSharedPreferences("cloud-installations",0)
            prefs.getString(origin,null) ?: java.util.UUID.randomUUID().toString().also {
                prefs.edit().putString(origin,it).apply()
            }
        }else null
        session.join(c,RoomClient(origin).join(code,name,link,device))
    }
    if(cloud){
        val pending by LanSession.invitation.collectAsStateWithLifecycle()
        val locked=LocalLock.current.locked
        LaunchedEffect(pending,busy,locked){
            val link=pending ?: return@LaunchedEffect
            if(!busy && !locked && LanSession.invitation.compareAndSet(link,null)){
                publicUrl=link.first
                run {
                    if(session.client.value==null && RoomVault.exists(c,2))session.restore(c)
                    val old=session.client.value
                    if(old!=null){
                        if(old.origin!=link.first)throw IllegalStateException("Cloud session")
                        if(old.reconnect(link.first)==200)return@run
                        session.drop(old)
                    }
                    val guest="Guest-"+java.util.UUID.randomUUID().toString().take(6)
                    joinGuest(link.first,"",guest,link.second)
                }
            }
        }
    }
    val lobby=client==null
    val page=if(lobby)Modifier.padding(horizontal=20.dp) else Modifier.padding(horizontal=18.dp,vertical=10.dp)
    Column(Modifier.fillMaxSize().then(page),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(lobby) Text(Channel.Chat.title(t),Modifier.padding(top=16.dp),style=MaterialTheme.typography.headlineMedium)
        val tabs=listOf(t.tr("Local","Lokal"),"Tunnel","Cloud")
        if(lobby)Chips(tabs,tabs[session.slot]){if(!busy)LanSession.selected.value=tabs.indexOf(it)}
        if(status.isNotEmpty()) Text(status,color=MaterialTheme.colorScheme.error)
        if(busy && client==null) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
        val active=client
        if(active==null && mode in listOf("paused","host","guest")){
            val previousPort by session.hostPort.collectAsStateWithLifecycle()
            var custom by remember(tunnel,previousPort){mutableStateOf(if(tunnel && previousPort>0)previousPort.toString() else "")}
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=16.dp)){
                Panel(t.tr("Permanent room","Ruang permanen")){
                    if(mode=="paused"){

                        if(tunnel)TunnelAddress(publicUrl){publicUrl=it}
                        if(!tunnel)Text(t.tr("Server stopped. Leave port blank to reuse the previous port.","Server mati. Kosongkan port untuk memakai port sebelumnya."))
                        PortField(custom,true,false,tunnel){custom=it}
                        if(tunnel)parseRoomPort(custom)?.let {TunnelCommand(it)}
                        Button({run {session.resumeHost(c,custom.toIntOrNull(),if(tunnel)requireNotNull(endpoint) else "")}},enabled=!busy && (!tunnel || endpoint!=null) && ((!tunnel && custom.isBlank()) || parseRoomPort(custom)!=null)){
                            Text(t.tr("Start server","Aktifkan server"))
                        }
                    }else{
                        Text(if(configured.isNotEmpty())t.tr("Starting tunnel origin… Check the port.","Menyiapkan server tunnel… Periksa port.") else t.tr("Connecting… Waiting for LAN","Menyambungkan… Menunggu LAN"))
                        if(mode=="host")TextButton({run {session.pause(c)}}){
                            Glyph(R.drawable.chat_stop_server,19)
                            Spacer(Modifier.width(8.dp))
                            Text(t.tr("Stop server","Matikan server"))
                        }
                    }
                }
            }
        }else if(active==null) {
            if(notice.isNotEmpty())Text(if(notice=="ended")t.tr("Room dissolved","Ruang sudah dibubarkan") else t.tr("Access revoked","Akses dicabut"))
            if(mode=="ended")TextButton({run {session.stopResponder(c)}}){
                Text(t.tr("Stop notifying offline devices","Berhenti memberi tahu perangkat offline"))
            }

            val remote=cloud || tunnel
            var name by remember {mutableStateOf(android.os.Build.MODEL.take(32))}
            var address by remember {mutableStateOf("")}
            var port by remember {mutableStateOf("")}
            val prefs=remember {c.getSharedPreferences("chatAppearance",Context.MODE_PRIVATE)}
            var custom by remember(tunnel){mutableStateOf(if(tunnel)prefs.getString("tunnelPort","8788").orEmpty() else prefs.getString("port","").orEmpty())}
            val settings by SettingsRepository.get(c).settings.collectAsStateWithLifecycle()
            val chosen=parseRoomPort(custom,!tunnel)
            val taken=chosen==settings.port
            var rooms by remember {mutableStateOf(listOf<String>())}
            DisposableEffect(remote){
                val stop=if(!remote)discover(c){rooms=it} else null
                onDispose {stop?.invoke()}
            }
            var code by remember {mutableStateOf("")}
            var scan by remember {mutableStateOf(false)}
            var ips by remember {mutableStateOf(emptyList<String>())}
            var ip by remember {mutableStateOf("")}
            LifecycleResumeEffect(Unit) {
                val refresh=scope.launch {
                    ips=withContext(Dispatchers.IO){Network.ipv4Addresses(true).filter(::localAddress)}
                    if(ip !in ips)ip=ips.firstOrNull().orEmpty()
                }
                onPauseOrDispose {refresh.cancel()}
            }
            if(scan) QrScanner({scan=false}) {value->
                if(!scan || busy)return@QrScanner
                scan=false
                runCatching {
                    if(cloud)permanentInvite(value)?.let {LanSession.invitation.value=it;return@QrScanner}
                    val key=URI(value).fragment.orEmpty()
                    require(validCode(key))
                    val target=roomOrigin(value.substringBefore('#'))
                    require(target.startsWith("https://")==remote)
                    if(remote)publicUrl=target else {
                        address=target
                        port=URI(target).port.toString()
                    }
                    code=key
                    val display=name.trim().ifBlank {"Guest-"+java.util.UUID.randomUUID().toString().take(5)}
                    name=display
                    run {joinGuest(target,key,display)}
                }.onFailure {status=t.tr("Invalid QR or wrong connection mode","QR salah atau mode koneksi tidak cocok")}
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                if(cloud){
                    CloudAddress(publicUrl){value->
                        permanentInvite(value)?.let {LanSession.invitation.value=it;return@CloudAddress}
                        val invite=cloudInvitation(value)
                        publicUrl=invite?.first ?: value
                        if(invite!=null)code=invite.second
                        status=""
                    }
                }else if(tunnel)TunnelAddress(publicUrl){publicUrl=it;status=""}
                else Text(t.tr("Use trusted Wi-Fi only. Local HTTP is unencrypted. Everyone in the room can see its files and messages.",
                    "Gunakan Wi-Fi tepercaya. HTTP lokal tidak terenkripsi. Semua peserta bisa melihat pesan dan file."),style=MaterialTheme.typography.bodySmall)
                Field(t.tr("Display name","Nama tampilan"),name){name=it.take(32)}
                if(!cloud)Panel(t.tr("Create room","Buat ruang")) {
                    Text(t.tr("Keeps 100 entries and 10 GiB. Oldest entries are removed first. Restarts automatically after reboot.",
                        "Menyimpan 100 entri dan 10 GiB. Entri terlama dihapus lebih dulu. Server aktif kembali setelah HP dinyalakan."),style=MaterialTheme.typography.bodySmall)
                    if(!tunnel)Text(if(ips.isEmpty()) t.tr("Connect to Wi-Fi or enable your hotspot.","Hubungkan Wi-Fi atau aktifkan hotspot.")
                        else t.tr("Invite phones and browsers · 100 MiB per file","Undang HP dan browser · 100 MiB per file"),style=MaterialTheme.typography.bodyMedium)
                    if(!tunnel && ips.size>1) Chips(ips,ip){ip=it}
                    PortField(custom,true,taken,tunnel){custom=it;status=""}
                    if(tunnel && chosen!=null && !taken)TunnelCommand(chosen)
                    Button({val raw=custom;run {
                        session.host(c,ip,name.trim(),requireNotNull(chosen),if(tunnel)requireNotNull(endpoint) else "")
                        inviteDialog.value=true
                        prefs.edit().putString(if(tunnel)"tunnelPort" else "port",raw).apply()
                    }},Modifier.fillMaxWidth(),enabled=!busy && chosen!=null && !taken && (if(tunnel)endpoint!=null else ip.isNotEmpty()) && name.isNotBlank()){
                        Text(t.tr("Start room","Mulai ruang"))
                    }
                }
                Panel(t.tr("Join room","Gabung ruang")) {
                    if(cloud)Text(t.tr("Scan the web invite or paste the invite link. You can also enter the Worker URL and six-character code.",
                        "Pindai QR dari web atau tempel tautan undangan. Bisa juga pakai URL Worker dan kode enam karakter."),style=MaterialTheme.typography.bodySmall)
                    else if(tunnel)Text(t.tr("Scan the host QR or use the HTTPS URL above and the pairing code.","Pindai QR host atau gunakan URL HTTPS di atas dan kode pairing."),style=MaterialTheme.typography.bodySmall)
                    else Text(t.tr("Guests only need the same Wi-Fi. Scan a QR or enter the port and code.",
                        "Tamu cukup memakai Wi-Fi yang sama. Pindai QR atau masukkan port dan kode."),style=MaterialTheme.typography.bodySmall)
                    ShareAction(R.drawable.line_scan,t.tr("Scan QR","Pindai QR"),if(cloud)t.tr("From LTC Chat Cloud","Dari LTC Chat Cloud") else t.tr("From the host phone","Dari HP pembuat ruang")) {if(!busy)scan=true}
                    if(!remote)PortField(port,false,false){port=it;address="";status=""}
                    val matches=rooms.filter {it.endsWith(":$port")}
                    val origin=if(remote)endpoint else address.ifEmpty {matches.singleOrNull().orEmpty()}.ifBlank {null}
                    if(!remote && origin!=null) Text(origin,style=MaterialTheme.typography.labelMedium)
                    else if(!remote)Text(t.tr("Looking for a room… Use QR if discovery is blocked.","Mencari ruang… Gunakan QR jika pencarian diblokir."),style=MaterialTheme.typography.bodySmall)
                    PairingInput(code){code=it}
                    Button({run {joinGuest(requireNotNull(origin),code,name.trim())}},
                        Modifier.fillMaxWidth(),enabled=!busy && (remote || parseRoomPort(port)!=null) && origin!=null && name.isNotBlank() && validCode(code)) {
                        Text(t.tr("Join","Gabung"))
                    }
                }
            }
        } else key(active) {
            ChatRoom(session,active,busy,inviteDialog,::run)
        }
    }
}

internal fun chatAlbums(rows:List<JSONObject>):List<List<JSONObject>> {
    val groups=mutableListOf<MutableList<JSONObject>>()
    fun visual(r:JSONObject)=r.optString("type").substringBefore('/') in listOf("image","video")
    for(row in rows){
        val last=groups.lastOrNull()
        val prev=last?.lastOrNull()
        if(last!=null && prev!=null && visual(prev) && visual(row) &&
            prev.optString("sender")==row.optString("sender") && prev.optString("quote")==row.optString("quote") &&
            ((row.has("album") && row.optString("album")==prev.optString("album")) ||
                row.optLong("at")-prev.optLong("at") in 0L..60000L))last.add(row)
        else groups.add(mutableListOf(row))
    }
    return groups
}

internal fun shouldFollowTail(
    tail:Long?, previous:Long, away:Boolean, following:Boolean, mine:Boolean, blocked:Boolean
):Boolean = tail!=null && tail>previous && !blocked && (previous<0 || !away || following || mine)

@OptIn(ExperimentalFoundationApi::class,ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
private fun ColumnScope.ChatRoom(session:ChatSession,client:RoomClient,busy:Boolean,inviteDialog:MutableState<Boolean>,execute:(()->Unit)->Unit) {
    val c=LocalContext.current.applicationContext
    val t=LocalStrings.current
    val host=client.id=="host"
    val configured by session.tunnel.collectAsStateWithLifecycle()
    val shareUrl=if(host && configured.isNotEmpty())configured else client.origin
    val invite by session.invitation.collectAsStateWithLifecycle()
    val state by session.state.collectAsStateWithLifecycle()
    val messages=state.rows
    val pins=remember(messages){messages.filter {it.optBoolean("pinned")}}
    var selecting by remember {mutableStateOf(false)}
    var picked by remember {mutableStateOf(emptySet<String>())}
    var confirmBatch by remember {mutableStateOf(false)}
    val selectable=remember(messages){messages.filterNot {it.has("kind")}.map {it.getString("id")}.toSet()}
    fun stopSelecting(){selecting=false;picked=emptySet();confirmBatch=false}
    androidx.activity.compose.BackHandler(selecting){stopSelecting()}
    LaunchedEffect(selectable){
        picked=picked.intersect(selectable)
        if(picked.isEmpty())confirmBatch=false
    }
    val groups=remember(messages,selecting){if(selecting)messages.map {listOf(it)} else chatAlbums(messages)}
    val connected=state.connected
    val offline by session.offline.collectAsStateWithLifecycle()
    var rescan by remember {mutableStateOf(false)}
    if(rescan)QrScanner({rescan=false}){raw->
        rescan=false
        runCatching {session.scan(raw.substringBefore('#'))}.onFailure {
            android.widget.Toast.makeText(c,t.tr("Invalid LAN QR","QR LAN tidak valid"),android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val people=state.people
    var show by inviteDialog
    LaunchedEffect(invite){if(invite.isEmpty()) show=false}
    val scope=rememberCoroutineScope()
    var lastTyped by remember {mutableLongStateOf(0L)}
    var qr by remember {mutableStateOf(true)}
    val textState=remember {mutableStateOf("")}
    var end by remember {mutableStateOf(false)}
    var dissolve by remember {mutableStateOf(false)}
    var panel by remember {mutableStateOf("")}
    var selected by remember {mutableStateOf(emptyList<String>())}
    var quote by remember {mutableStateOf("")}
    var sending by remember {mutableStateOf(emptyList<OutgoingFile>())}
    DisposableEffect(client){onDispose {sending.forEach {it.control.cancel()}}}
    var upload by remember {mutableStateOf(listOf<Uri>())}
    var allow by remember {mutableStateOf(true)}
    var latency by remember {mutableLongStateOf(-1L)}
    val self=state.members.find {it.optString("id")==client.id}
    val admin=host || self?.optBoolean("admin")==true
    val writable=connected && (admin || (!state.locked && self?.optBoolean("muted")!=true))
    val byId=remember(messages){messages.associateBy {it.getString("id")}}
    var resumed by remember {mutableStateOf(false)}
    val appLock=LocalLock.current
    val list=rememberLazyListState()
    val away by remember {derivedStateOf {list.canScrollForward}}
    LaunchedEffect(resumed,appLock.locked,connected,away,messages.lastOrNull()?.optString("id")){
        if(!away && resumed && connected && !appLock.locked && messages.isNotEmpty())withContext(Dispatchers.IO){
            runCatching {client.action("read",messages.last().getString("id"))}
        }
    }
    LaunchedEffect(resumed,connected){
        while(resumed && connected && isActive){
            latency=withContext(Dispatchers.IO) {
                val start=android.os.SystemClock.elapsedRealtime()
                runCatching {client.action("ping");android.os.SystemClock.elapsedRealtime()-start}.getOrDefault(-1L)
            }
            delay(15000)
        }
    }
    val colors=MaterialTheme.colorScheme
    var permanent by remember(client){mutableStateOf<String?>(null)}
    val linkTitle=t.tr("Permanent invite link","Tautan undangan permanen")
    if(admin && permanent!=null)AlertDialog(onDismissRequest={permanent=null},
        title={Text(linkTitle)},text={EndpointRow(permanent.orEmpty())},
        confirmButton={TextButton({permanent=null}){Text(t.tr("Close","Tutup"))}},
        dismissButton={TextButton({execute {client.permanent("revoke");permanent=null}},enabled=!busy){
            Text(t.tr("Revoke link","Cabut tautan"),color=MaterialTheme.colorScheme.error)
        }})
    var menu by remember {mutableStateOf(false)}
    var clear by remember {mutableStateOf(false)}
    var everyone by remember {mutableStateOf(false)}
    var editing by remember {mutableStateOf("")}
    var draft by remember {mutableStateOf("")}
    LaunchedEffect(messages){
        if(quote !in byId)quote=""
        if(editing.isNotEmpty() && messages.none {it.optString("id")==editing}) {
            editing=""
            textState.value=draft
        }
    }
    var albumPlaying by remember {mutableStateOf(false)}
    fun albumPlayer(show:Boolean){
        albumPlaying=show
        if(show)scope.launch {list.stopScroll()}
    }
    var showMedia by remember {mutableStateOf(false)}
    val documents=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()){
            if(upload.isEmpty())allow=true
            upload=(upload+uris).distinct()
        }
    }
    fun chooseFiles(){
        documents.launch(arrayOf("*/*"))
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()){uris->
        if(uris.isNotEmpty()){
            allow=true
            upload=uris
        }
    }
    val backupLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){uri->
        if(uri!=null){
            val snapshotMessages=state.rows
            val snapshotMembers=state.members
            val modeName=if(session.slot==1) "tunnel" else "local"
            execute {
                val localFilesDir=if(host) File(RoomVault.get(c,session.slot).root,"files") else null
                requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).use {out->
                    exportChatBackup(
                        mode=modeName,
                        messages=snapshotMessages,
                        members=snapshotMembers,
                        output=out,
                        cacheDir=c.cacheDir,
                        fetchFile={id,dst->
                            val localFile=localFilesDir?.let {File(it,id)}?.takeIf {it.isFile}
                            if(localFile!=null) localFile.inputStream().use {it.copyTo(dst,65536)}
                            else client.download(id,dst)
                        }
                    )
                }
                scope.launch(Dispatchers.Main){
                    android.widget.Toast.makeText(c,t.tr("Chat backup saved","Cadangan chat disimpan"),android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    fun sendBatch(files:List<OutgoingFile>){
        execute {
            var failure:Exception?=null
            for(item in files){
                if(item.control.isCancelled){if(deleteEditedMedia(c,item.uri))item.visible=false;continue}
                try {
                    transfer(c,client,item.uri,item.allow,item.caption,item.album,item.control,item.quote)
                    item.completed=true
                    deleteEditedMedia(c,item.uri)
                }catch(e:Exception){
                    if(item.control.isCancelled){if(deleteEditedMedia(c,item.uri))item.visible=false;continue}
                    if(e is CancellationException){
                        if(deleteEditedMedia(c,item.uri))item.visible=false
                        throw e
                    }
                    item.failed=true
                    if(deleteEditedMedia(c,item.uri))item.visible=false
                    if(failure==null)failure=e
                }
            }
            failure?.let {throw it}
        }
    }
    if(upload.isNotEmpty()) SendFiles(upload,state.limit,allow,{allow=it},{upload=emptyList()},::chooseFiles){caption,info->
        val album=java.util.UUID.randomUUID().toString()
        val first=info.indexOfFirst {it.mime.substringBefore('/') in listOf("image","video")}
        val files=upload.mapIndexed {index,uri->OutgoingFile(uri,info[index],allow,album,if(index==first)caption else "",quote)}
        quote=""
        upload=emptyList()
        sending=sending+files
        sendBatch(files)
    }
    var profile by remember {mutableStateOf(false)}
    val myself=state.members.find {it.optString("id")==client.id}
    if(profile && myself!=null)ProfileEditor(myself,client){profile=false}
    if(panel.isNotEmpty())RoomPanel(panel,state,client,{panel=""},execute)
    if(selected.isNotEmpty() && selected.all {it in byId}){
        val targets=selected.map {byId.getValue(it)}
        val row=targets.first()
        val ids=selected.toSet()
        val body=targets.map {it.optString("text").ifBlank {it.optString("caption")}}.filter {it.isNotBlank()}.joinToString("\n")
        val mine=row.getString("sender")==client.id
        val id=selected.first()
        @Composable
        fun actionItem(icon:Int,label:String,danger:Boolean=false,enabled:Boolean=true,click:()->Unit){
            val tint=if(danger)colors.error else colors.onSurface
            if(icon==R.drawable.chat_trash){
                Row(Modifier.fillMaxWidth().clickable(interactionSource=remember {MutableInteractionSource()},indication=null,
                    enabled=enabled,role=Role.Button){selected=emptyList();click()}.heightIn(min=48.dp).padding(horizontal=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    Glyph(icon,20,tint)
                    Text(label,color=tint,style=MaterialTheme.typography.labelLarge)
                }
            }else DropdownMenuItem(text={Text(label)},leadingIcon={Glyph(icon,20)},
                colors=MenuDefaults.itemColors(textColor=tint,leadingIconColor=tint),
                contentPadding=PaddingValues(horizontal=8.dp),enabled=enabled,
                onClick={selected=emptyList();click()})
        }
        ModalBottomSheet(onDismissRequest={selected=emptyList()},containerColor=colors.surface,
            sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
            Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=16.dp)
                .verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){
                Text(row.getString("name"),style=MaterialTheme.typography.titleMedium,color=memberColor(row),maxLines=1)
                Text(if(ids.size>1)t.tr("Album · ${ids.size} items","Album · ${ids.size} media") else body.ifBlank {row.optString("file")},style=MaterialTheme.typography.bodySmall,
                    color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                HorizontalDivider()
                if(admin){
                    val pinned=targets.firstOrNull {it.optBoolean("pinned")}
                    val full=pinned==null && pins.size>=CHAT_PIN_LIMIT
                    val label=when {
                        pinned!=null -> t.tr("Unpin","Lepas sematan")
                        full -> t.tr("Pin limit reached ($CHAT_PIN_LIMIT)","Batas sematan tercapai ($CHAT_PIN_LIMIT)")
                        else -> t.tr("Pin message","Sematkan pesan")
                    }
                    actionItem(R.drawable.chat_pin,label,enabled=!full && !busy){
                        execute {client.action("pin",pinned?.getString("id") ?: id,pinned==null)}
                    }
                }
                if(writable){
                    actionItem(R.drawable.chat_reply,t.tr("Reply","Balas"),enabled=editing.isEmpty()){quote=id}
                    if(mine && row.has("text"))actionItem(R.drawable.chat_pencil,t.tr("Edit","Edit")){
                        if(editing.isEmpty())draft=textState.value
                        quote="";editing=id;textState.value=row.getString("text")
                    }
                    HorizontalDivider()
                }
                if(body.isNotBlank())actionItem(R.drawable.line_copy,t.tr("Copy","Salin")){
                    copyText(c,"Notify",body,t.tr("Message copied","Pesan disalin"))
                }
                actionItem(R.drawable.chat_hide,t.tr("Delete for me","Hapus untuk saya")){execute {client.removeMessages(ids,false)}}
                if(mine || admin)actionItem(R.drawable.chat_trash,t.tr("Delete for everyone","Hapus untuk semua"),true){
                    execute {client.removeMessages(ids,true)}
                }
                actionItem(R.drawable.chat_clear,t.tr("Clear chat","Bersihkan chat"),true){everyone=false;clear=true}
                Button({selected=emptyList()},Modifier.fillMaxWidth()){Text(t.cancelColor)}
            }
        }
    }
    LifecycleResumeEffect(client) {
        resumed=true
        session.visible=true
        session.read(c)
        onPauseOrDispose {resumed=false;session.visible=false;RoomAudio.stopInline(client)}
    }
    var lastSeq by remember {mutableLongStateOf(-1L)}
    var highlight by remember {mutableStateOf<String?>(null)}
    var jumpJob by remember {mutableStateOf<Job?>(null)}
    // Capture before LazyColumn lays out the new tail (also covers a growing album).
    var following by remember {mutableStateOf(false)}
    val tail=messages.lastOrNull()?.optLong("seq")
    // Decide before layout. Appending a row makes canScrollForward true for
    // the duration of the scroll, even if the reader never left the bottom.
    var pending by remember(client){mutableStateOf(emptySet<String>())}
    LaunchedEffect(away){if(!away)pending=emptySet()}
    val followTail=remember(tail){
        shouldFollowTail(tail,lastSeq,list.canScrollForward,following,
            messages.lastOrNull()?.optString("sender")==client.id,selecting || albumPlaying)
    }
    val enteringId=remember(tail){messages.lastOrNull()?.takeIf {lastSeq>=0 && it.optLong("seq")>lastSeq && followTail}?.optString("id")}
    val startingFollow=followTail && tail!=null && tail>lastSeq
    val currentGroups by rememberUpdatedState(groups)
    suspend fun latest(animate:Boolean){
        val index=currentGroups.lastIndex
        if(index<0)return
        if(!animate){
            list.scrollToItem(index)
            if(list.canScrollForward)list.scrollToItem(index,list.layoutInfo.visibleItemsInfo.lastOrNull()?.size ?: 0)
            return
        }
        // Long jumps may start far from the tail. For normal arrivals scroll
        // once, using measured pixels instead of snapping the last row to top.
        if(index>(list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1)+1)
            list.animateScrollToItem(index)
        if(!list.canScrollForward)return
        list.scroll {
            var progress=0f
            animate(0f,1f,animationSpec=tween(240,easing=FastOutSlowInEasing)){value,_->
                val info=list.layoutInfo
                val last=info.visibleItemsInfo.lastOrNull()
                if(last!=null && progress<1f && list.canScrollForward){
                    // Estimate only until the newly appended row is measured.
                    val distance=if(last.index==index)
                        (last.offset+last.size+info.afterContentPadding-info.viewportEndOffset).coerceAtLeast(0)
                    else info.viewportSize.height/2
                    scrollBy(distance*(value-progress)/(1f-progress))
                }
                progress=value
            }
        }
        if(list.canScrollForward)list.scrollToItem(index,list.layoutInfo.visibleItemsInfo.lastOrNull()?.size ?: 0)
    }
    LaunchedEffect(tail){
        val seq=tail ?: return@LaunchedEffect
        val previous=lastSeq
        lastSeq=maxOf(seq,lastSeq)
        if(seq<=previous)return@LaunchedEffect
        if(!followTail && away && previous>=0){
            pending=pending+messages.filter {it.optLong("seq")>previous && !it.has("kind") &&
                it.optString("sender")!=client.id}.map {it.getString("id")}
        }
        if(followTail){
            following=true
            try{
                withFrameNanos {}
                if(previous<0 || list.canScrollForward)latest(previous>=0)
            }finally{following=false}
        }
    }
    val jumpTo=remember(list){ {id:String->
        val index=currentGroups.indexOfFirst {items->items.any {it.optString("id")==id}}
        if(index<0)android.widget.Toast.makeText(c,t.tr("Message deleted","Pesan telah dihapus"),android.widget.Toast.LENGTH_SHORT).show()
        else{
            jumpJob?.cancel()
            jumpJob=scope.launch {
                try{
                    val group=currentGroups[index]
                    val line=albumLines(group.take(4)).indexOfFirst {pair->pair.any {it.optString("id")==id}}.let {if(it<0)1 else it}
                    list.animateScrollToItem(index)
                    if(line>0){
                        val height=list.layoutInfo.visibleItemsInfo.find {it.index==index}?.size ?: 0
                        list.animateScrollToItem(index,height*line/albumLines(group.take(4)).size)
                    }
                    highlight=if(group.indexOfFirst {it.optString("id")==id}>=4)group[3].getString("id") else id
                    delay(1450)
                }finally{highlight=null}
            }
        }
        Unit
    } }
    if(confirmBatch){
        val canDelete=admin || picked.all {byId[it]?.optString("sender")==client.id}
        AlertDialog(onDismissRequest={confirmBatch=false},
            title={Text(t.tr("Delete selected messages?","Hapus pesan terpilih?"))},
            text={Column{
                Text(picked.size.toString()+" · "+if(everyone && canDelete)t.tr("Delete for everyone","Hapus untuk semua") else t.tr("Delete for me","Hapus untuk saya"))
                if(canDelete)Row(Modifier.fillMaxWidth().toggleable(everyone,interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Checkbox,onValueChange={everyone=it}).heightIn(min=48.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Checkbox(everyone,null)
                    Text(t.tr("Delete for everyone","Hapus untuk semua"))
                }
            }},
            confirmButton={Button({
                val ids=picked
                val all=everyone && canDelete
                execute {client.removeMessages(ids,all);scope.launch {stopSelecting()}}
                confirmBatch=false
            },enabled=connected && !busy && picked.isNotEmpty()){Text(t.tr("Delete","Hapus"))}},
            dismissButton={TextButton({confirmBatch=false}){Text(t.cancelColor)}})
    }
    if(selecting)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        IconButton({stopSelecting()}){Icon(painterResource(R.drawable.chat_cancel),t.cancelColor)}
        Text(picked.size.toString(),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        TextButton({picked=selectable}){Text(t.tr("Select all","Pilih semua"))}
        IconButton({everyone=false;confirmBatch=true},enabled=picked.isNotEmpty() && !busy && connected){
            Icon(painterResource(R.drawable.chat_trash),t.tr("Delete","Hapus"),tint=colors.error)
        }
    } else Row(verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)){
            Text(Channel.Chat.title(t),style=MaterialTheme.typography.titleLarge)
            val status=if(connected)(if(admin)"Admin · " else "")+(if(session.slot==2)t.tr("${state.members.size} in room · $people online","${state.members.size} peserta · $people daring")
                else t.tr("$people in room","$people peserta"))+
                (if(latency>=0)" · $latency ms" else "") else if(offline)"Host offline" else t.tr("Connecting…","Menyambungkan…")
            AnimatedContent(targetState=if(connected)state.typing else "",modifier=Modifier.fillMaxWidth(),transitionSpec={
                (fadeIn(tween(160))+slideInVertically(tween(160)){it/3}) togetherWith
                    (fadeOut(tween(120))+slideOutVertically(tween(120)){-it/3})
            },label="Room status"){name->
                if(name.isEmpty()){
                    Text(status,maxLines=if(session.slot==2)2 else 1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                }else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(t.tr("$name is typing","$name sedang mengetik"),Modifier.weight(1f,false),
                        maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall,color=colors.onSurface)
                    TypingDots(resumed && !albumPlaying && !appLock.locked)
                }
            }
        }
        if(!host && offline)TextButton({rescan=true}){Text(t.tr("Scan QR","Pindai QR"))}
        if(host) TextButton({session.invite();show=true}) {Text(t.tr("Invite","Undang"))}
        IconButton({end=true},enabled=!busy){
            Icon(painterResource(R.drawable.chat_exit),if(host)t.tr("End room","Bubarkan ruang") else t.tr("Leave","Keluar"))
        }
        Box {
            IconButton({menu=true}){Icon(painterResource(R.drawable.chat_options),t.tr("Room options","Opsi ruang"))}
            RoomOptions(menu,{menu=false},header={
                if(myself!=null)ProfileHeader(myself){menu=false;profile=true}
            }) {
                DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.chat_hide,19)},text={Text(t.tr("Select","Pilih"))},enabled=selectable.isNotEmpty(),onClick={menu=false;selecting=true})
                DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.line_phones,19)},text={Text(if(admin)t.tr("Trusted devices","Perangkat tepercaya") else t.tr("Participants","Peserta"))},onClick={menu=false;panel="members"})
                DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.line_logs,19)},text={Text(t.tr("Room statistics","Statistik ruang"))},onClick={menu=false;panel="stats"})
                if(session.slot!=2)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                    leadingIcon={Glyph(R.drawable.line_backup,19)},
                    text={Text(t.tr("Backup chat","Cadangkan chat"))},
                    enabled=!busy && messages.isNotEmpty(),
                    onClick={menu=false;backupLauncher.launch(chatBackupFilename(session.slot==1))})
                if(host)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.line_settings,19)},text={Text(t.tr("File size limit","Batas ukuran file")+" · ${state.limit} MiB")},onClick={menu=false;panel="limit"})
                if(admin)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.chat_line,19)},text={Text(if(state.locked)t.tr("Unlock chat","Buka chat") else t.tr("Lock chat","Kunci chat"))},onClick={menu=false;execute {client.action("lock",value=!state.locked)}})
                if(host)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                    leadingIcon={Glyph(R.drawable.chat_stop_server,19)},
                    text={Text(t.tr("Stop server","Matikan server"))},onClick={menu=false;execute {session.pause(c)}})
                if(admin && session.slot==2)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                    leadingIcon={Glyph(R.drawable.line_cloud,19)},text={Text(linkTitle)},enabled=!busy && connected,
                    onClick={menu=false;execute {permanent=client.permanent("create")}})
                if(admin && !host)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                    text={Text(t.tr("End room","Bubarkan ruang"),color=colors.error)},onClick={menu=false;dissolve=true;end=true})
                HorizontalDivider()
                DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.chat_clear,19,colors.error)},text={Text(t.tr("Clear chat","Bersihkan chat"),color=colors.error)},enabled=!busy && connected,onClick={menu=false;everyone=false;clear=true})
                DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),leadingIcon={Glyph(R.drawable.chat_exit,19,colors.error)},text={Text(if(host)t.tr("End room","Bubarkan ruang") else t.tr("Leave","Keluar"),color=colors.error)},onClick={menu=false;end=true})
            }
        }
    }
    if(clear) AlertDialog(onDismissRequest={clear=false},
        title={Text(t.tr("Clear chat?","Bersihkan chat?"))},
        text={Column {
            Text(if(everyone)t.tr("Permanently delete messages and shared files for everyone?","Hapus permanen pesan dan file bersama untuk semua peserta?")
                else t.tr("Hide previous messages for this session only. Others keep their history.","Sembunyikan riwayat untuk sesi ini saja. Riwayat peserta lain tetap ada."))
            if(host) Row(Modifier.fillMaxWidth().padding(top=8.dp)
                .toggleable(everyone,interactionSource=remember {MutableInteractionSource()},indication=null,role=Role.Checkbox,onValueChange={everyone=it}).heightIn(min=48.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Checkbox(everyone,null)
                Text(t.tr("Delete for everyone","Hapus untuk semua"))
            }
        }},
        confirmButton={TextButton({val all=everyone;clear=false;execute {client.clear(all)}},enabled=!busy){
            Text(t.tr("Clear chat","Bersihkan chat"),color=colors.error)
        }},dismissButton={TextButton({clear=false}){Text(t.cancelColor)}})
    if(end) AlertDialog(onDismissRequest={end=false;dissolve=false},
        title={Text(if(host || dissolve)t.tr("End room?","Bubarkan ruang?") else t.tr("Leave room?","Keluar dari ruang?"))},
        text={Text(if(host || dissolve)t.tr("Revoke all devices and permanently delete chat and shared files on this host. To keep the room, choose Stop server instead.",
            "Semua akses dicabut. Riwayat dan file bersama di host dihapus permanen. Pilih Matikan server untuk mempertahankan ruang.")
            else t.tr("Only this device will lose access.","Hanya perangkat ini yang kehilangan akses."))},
        confirmButton={Button({val remote=dissolve;end=false;dissolve=false;execute {
            if(host)session.stopHost() else if(remote)client.action("end") else session.leave(c,client)
        }},enabled=!busy){Text(t.tr("Confirm","Konfirmasi"))}},
        dismissButton={TextButton({end=false;dissolve=false}){Text(t.cancelColor)}})
    if(host && show && invite.isNotEmpty()) AlertDialog(onDismissRequest={show=false},title={Text(t.tr("Invite to room","Undang ke ruang"))},
        properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        text={Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            EndpointRow(shareUrl)
            if(configured.isNotEmpty()){
                var attempt by remember {mutableIntStateOf(0)}
                var reachable by remember {mutableStateOf<Boolean?>(null)}
                LaunchedEffect(shareUrl,attempt){
                    reachable=null
                    reachable=withContext(Dispatchers.IO){runCatching {session.checkTunnel()}.getOrDefault(false)}
                }
                Text("Tunnel · ${client.origin}",style=MaterialTheme.typography.labelSmall)
                when(reachable){
                    null->CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                    true->Text(t.tr("Tunnel connected","Tunnel tersambung"))
                    false->{
                        Text(t.tr("Cannot reach this room. Check cloudflared and the URL.","Ruang tidak terjangkau. Periksa cloudflared dan URL."))
                        TextButton({attempt++}){Text(t.tr("Retry","Coba lagi"))}
                    }
                }
                if(reachable!=true)return@Column
            }
            val labels=listOf("QR",t.tr("Pairing code","Kode pairing"))
            Chips(labels,labels[if(qr)0 else 1]){qr=it==labels[0]}
            if(qr) InviteQr("$shareUrl/#$invite") else CodeCells(invite,false)
            Text(t.tr("Open the address in a browser or use Notify. One guest per invite, valid for 5 minutes.",
                "Buka alamat di browser atau pakai Notify. Satu tamu per undangan, berlaku 5 menit."),style=MaterialTheme.typography.bodySmall)
        }},confirmButton={Button({show=false}){Text(t.tr("Done","Selesai"))}},
        dismissButton={TextButton({session.invite()}){Text(t.tr("New code","Kode baru"))}})
    if(pins.isNotEmpty() && !selecting){
        var index by remember(pins.map {it.getString("id")}){mutableIntStateOf(0)}
        val pin=pins[index]
        val id=pin.getString("id")
        val author=state.members.find {it.optString("id")==pin.optString("sender")}?.optString("name") ?: pin.optString("name")
        Surface(shape=MaterialTheme.shapes.large,color=colors.secondaryContainer){
            Row(Modifier.fillMaxWidth().clickable {
                jumpTo(id)
                index=(index+1)%pins.size
            }.padding(start=12.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Glyph(R.drawable.chat_pin,18)
                Column(Modifier.weight(1f).padding(vertical=7.dp)){
                    Text(t.tr("Pinned","Disematkan")+" · ${index+1}/${pins.size} · "+author,
                        style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(pin.optString("text").ifBlank {pin.optString("caption").ifBlank {pin.optString("file")}},
                        style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if(admin)IconButton({execute {client.action("pin",id,false)}},enabled=!busy){
                    Icon(painterResource(R.drawable.chat_cancel),t.tr("Unpin","Lepas sematan"),Modifier.size(17.dp))
                }
            }
        }
    }
    val onAlbum=remember(list){ {show:Boolean->albumPlayer(show)} }
    val selectMessage=remember { {ids:List<String>->selected=ids} }
    val replyTo=remember { {id:String->quote=id} }
    Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()){
        RoomDots(Modifier.matchParentSize(),resumed && !albumPlaying)
        Box(Modifier.matchParentSize().smokeEdges(18)){
            val timeline=Modifier.fillMaxSize()
            if(messages.isEmpty()) Box(timeline,contentAlignment=Alignment.Center) {
                Text(t.tr("Send a message or attach a file","Kirim pesan atau lampirkan file"),color=MaterialTheme.colorScheme.onSurfaceVariant)
            } else LazyColumn(timeline,contentPadding=PaddingValues(top=18.dp,bottom=if(selecting)18.dp else 58.dp),state=list,verticalArrangement=Arrangement.spacedBy(15.dp)) {
                items(groups,key={it.first().getString("id")}) {group->
                    val row=group.first()
                    val mine=row.optString("sender")==client.id
                    val sender=state.members.find {it.optString("id")==row.optString("sender")}
                    val seen=mine && state.members.any {it.optString("id")!=client.id && it.optLong("read")>=group.last().optLong("seq")}
                    val bubble=Bubble(group,byId[row.optString("quote")],sender?.optBoolean("admin") ?: row.optBoolean("admin"),seen)
                    if(selecting && !row.has("kind")){
                        val key=row.getString("id")
                        val checked=key in picked
                        Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Checkbox,onValueChange={
                            picked=if(it)picked+key else picked-key
                        }).padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Checkbox(checked,null)
                            Column(Modifier.weight(1f)){
                                Text(row.optString("name"),color=memberColor(row),style=MaterialTheme.typography.labelMedium)
                                Text(row.optString("text",row.optString("file")),maxLines=3,overflow=TextOverflow.Ellipsis)
                            }
                        }
                    }else MessageBubble(sender,bubble,row.optString("id")==enteringId,client,mine,writable && editing.isEmpty(),onAlbum,selectMessage,replyTo,jumpTo,highlight?.takeIf {id->group.any {it.optString("id")==id}})
                }
            }
        }
        if(!selecting)ModeSwitch(session.slot,busy,Modifier.align(Alignment.BottomEnd).padding(10.dp)){
            ScrollControl(true,list.canScrollBackward && !startingFollow && !following){
                jumpJob?.cancel()
                jumpJob=scope.launch {list.animateScrollToItem(0)}
            }
            ScrollControl(false,away && !startingFollow && !following,pending.count {it in selectable}){
                jumpJob?.cancel()
                jumpJob=scope.launch {latest(true)}
            }
        }
    }
    if(quote.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically){
        val original=byId[quote]
        Box(Modifier.weight(1f)){ReplyQuote(original,quote,client,jumpTo)}
        TextButton({quote=""}){Text(t.cancelColor)}
    }
    if(editing.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically){
        Text(t.tr("Editing message","Mengedit pesan"),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
        TextButton({editing="";textState.value=draft}){Text(t.cancelColor)}
    }
    if(sending.isNotEmpty())Column(Modifier.heightIn(max=186.dp).smokeEdges(12).verticalScroll(rememberScrollState()).padding(vertical=12.dp)){
        sending.forEach {item->
            key(item){
                LaunchedEffect(item,item.completed){if(item.completed){delay(3500);item.visible=false}}
                LaunchedEffect(item.visible){if(!item.visible){delay(240);sending=sending-item}}
                AnimatedVisibility(item.visible,enter=fadeIn()+expandVertically(tween(180)),exit=fadeOut(tween(150))+shrinkVertically(tween(210))){
                    val tone=when {item.completed->androidx.compose.ui.graphics.Color(0xff15aa74);item.failed->colors.error;else->androidx.compose.ui.graphics.Color(0xffef6437)}
                    Row(Modifier.fillMaxWidth().padding(vertical=3.dp).background(colors.surfaceContainerHigh,MaterialTheme.shapes.medium).padding(start=12.dp),
                        verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.size(38.dp,44.dp),contentAlignment=Alignment.Center){
                            Text(item.info.name.substringAfterLast('.',"FILE").take(4).uppercase(),Modifier.padding(2.dp),
                                style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f).padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                Text(item.info.name,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                                Text(when{item.completed->"✓ "+t.tr("Completed","Selesai");item.failed->t.tr("Failed","Gagal");else->item.percent.toString()+"%"},style=MaterialTheme.typography.labelSmall)
                            }
                            LinearProgressIndicator(progress={if(item.completed)1f else item.percent/100f},modifier=Modifier.fillMaxWidth().clip(CircleShape),color=tone)
                            fun size(n:Long)=android.text.format.Formatter.formatShortFileSize(c,n)
                            Text(if(item.total>0)size(item.sent)+" / "+size(item.total) else t.tr("Preparing…","Menyiapkan…"),
                                color=colors.onSurfaceVariant,style=MaterialTheme.typography.labelSmall)
                        }
                        if(item.failed)TextButton({item.retry();sendBatch(listOf(item))},enabled=!busy && writable){
                            Text(t.tr("Retry","Coba lagi"))
                        }
                        IconButton({
                            if(!item.completed && !item.failed)item.control.cancel()
                            if(item.completed || item.failed || item.control.isCancelled){
                                if(item.failed || item.control.isCancelled)deleteEditedMedia(c,item.uri)
                                item.visible=false
                            }
                        },enabled=item.completed || item.failed || item.percent<100){
                            Icon(painterResource(R.drawable.chat_cancel),t.cancelColor+" "+item.info.name,Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
    if(showMedia && writable && editing.isEmpty())RecentMediaSheet(
        dismiss={showMedia=false},
        browse={
            showMedia=false
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        },
        send={caption,uris,allowDownload->
            showMedia=false
            val replyId=quote
            quote=""
            scope.launch {
                val info=withContext(Dispatchers.IO){uris.map {attachmentInfo(c,it)}}
                if(info.any {(it.bytes ?: 0)>state.limit*1048576L}){
                    allow=allowDownload
                    quote=replyId
                    upload=uris
                    return@launch
                }
                val album=java.util.UUID.randomUUID().toString()
                val first=info.indexOfFirst {it.mime.substringBefore('/') in listOf("image","video")}.coerceAtLeast(0)
                val files=uris.mapIndexed {index,uri->OutgoingFile(uri,info[index],allowDownload,album,if(index==first)caption else "",replyId)}
                sending=sending+files
                sendBatch(files)
            }
        }
    )
    ChatComposer(
        textState=textState,
        connected=connected,
        writable=writable,
        busy=busy,
        editing=editing,
        original=byId[editing]?.optString("text"),
        onAttach=::chooseFiles,
        onMedia={showMedia=true},
        onTyping={active->
            val now=android.os.SystemClock.elapsedRealtime()
            if(writable && (!active || now-lastTyped>=1800)){
                lastTyped=if(active) now else 0
                scope.launch(Dispatchers.IO){runCatching {client.typing(active)}}
            }
        },
        onSend={body->
            val key=editing
            execute {
                if(key.isEmpty()){client.send(body,quote);quote=""} else client.edit(key,body)
                if(textState.value==body)textState.value=if(key.isEmpty())"" else draft
                editing=""
                lastTyped=0
            }
        }
    )
}

@Composable
private fun ChatComposer(
    textState:MutableState<String>,
    connected:Boolean,
    writable:Boolean,
    busy:Boolean,
    editing:String,
    original:String?,
    onAttach:()->Unit,
    onMedia:()->Unit,
    onTyping:(Boolean)->Unit,
    onSend:(String)->Unit
){
    val t=LocalStrings.current
    val colors=MaterialTheme.colorScheme
    var text by textState
    var focused by remember {mutableStateOf(false)}
    val fill by androidx.compose.animation.animateColorAsState(
        if(focused)androidx.compose.ui.graphics.lerp(colors.surface,colors.onSurface,.055f) else colors.surface,
        animationSpec=androidx.compose.animation.core.tween(200),label="composer")
    if(connected && !writable)Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh,RoundedCornerShape(28.dp)).heightIn(min=56.dp),
        horizontalArrangement=Arrangement.spacedBy(9.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
        Icon(painterResource(R.drawable.chat_locked),null,Modifier.size(19.dp),tint=colors.onSurfaceVariant)
        Text(t.tr("Read only","Hanya baca"),color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
    }else Row(Modifier.fillMaxWidth().background(fill,RoundedCornerShape(28.dp)).padding(5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        IconButton(onAttach,enabled=writable && !busy && editing.isEmpty()){
            Icon(painterResource(R.drawable.chat_clip),t.tr("Choose files","Pilih file"),Modifier.size(22.dp))
        }
        BasicTextField(text,{
            val next=it.take(25000)
            text=next
            onTyping(next.isNotBlank())
        },Modifier.weight(1f).onFocusChanged {focused=it.isFocused}.padding(vertical=9.dp),
            enabled=writable,textStyle=MaterialTheme.typography.bodyLarge.copy(color=colors.onSurface),cursorBrush=SolidColor(colors.onSurface),
            maxLines=4,decorationBox={inner->Box {
                if(text.isEmpty()) Text(t.tr("Write a message","Tulis pesan"),color=colors.onSurfaceVariant)
                inner()
            }})
        IconButton(onMedia,enabled=writable && !busy && editing.isEmpty()){
            Icon(painterResource(R.drawable.chat_camera),t.tr("Recent media","Media terbaru"),Modifier.size(22.dp))
        }
        FilledIconButton({onSend(text)},enabled=writable && !busy && text.isNotBlank() && (editing.isEmpty() || text.trim()!=original?.trim()),shape=CircleShape,
            colors=IconButtonDefaults.filledIconButtonColors(containerColor=colors.tertiary,contentColor=colors.onTertiary)) {
            Icon(painterResource(if(editing.isEmpty()) R.drawable.chat_plane else R.drawable.chat_save),
                if(editing.isEmpty()) t.tr("Send","Kirim") else t.tr("Save","Simpan"),Modifier.size(20.dp))
        }
    }
}

internal fun loadPhoto(c:Context,client:RoomClient,key:String):android.graphics.Bitmap {
    val file=File.createTempFile("chat-",".preview",c.cacheDir)
    try {
        file.outputStream().use {client.download(key,it,true)}
        val options=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
        android.graphics.BitmapFactory.decodeFile(file.path,options)
        require(options.outWidth>0 && options.outHeight>0)
        while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1)>768)
            options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
        options.inJustDecodeBounds=false
        return requireNotNull(android.graphics.BitmapFactory.decodeFile(file.path,options))
    } finally {file.delete()}
}

@Composable
private fun RoomMode(tunnel:Boolean,change:(Boolean)->Unit){
    val names=listOf(LocalStrings.current.tr("Local","Lokal"),"Tunnel")
    Chips(names,names[if(tunnel)1 else 0]){change(it=="Tunnel")}
}

@Composable
private fun TunnelCommand(port:Int){
    val t=LocalStrings.current
    Text(t.tr("Run in Termux on this phone, then paste the HTTPS URL above. Keep cloudflared running.",
        "Jalankan di Termux pada HP ini, lalu tempel URL HTTPS di atas. Biarkan cloudflared berjalan."),style=MaterialTheme.typography.bodySmall)
    EndpointRow("cloudflared tunnel --url http://127.0.0.1:$port")
}

@Composable
private fun CloudAddress(value:String,change:(String)->Unit){
    val t=LocalStrings.current
    val browser=androidx.compose.ui.platform.LocalUriHandler.current
    val origin=cloudOrigin(value)
    OutlinedTextField(value,{change(it.trim().take(280))},Modifier.fillMaxWidth(),singleLine=true,
        label={Text(t.tr("Worker URL or invite link","URL Worker atau tautan undangan"))},
        placeholder={Text("https://chat.example.com")},isError=value.isNotEmpty() && origin==null,
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri),
        shape=MaterialTheme.shapes.small,colors=notifyFieldColors())
    Text(t.tr("Only join a trusted Worker. The owner connects Google Drive on the web. Guests do not need a Google account.",
        "Gunakan Worker tepercaya. Pemilik menghubungkan Google Drive di web. Tamu tidak perlu akun Google."),style=MaterialTheme.typography.bodySmall)
    var failed by remember(value){mutableStateOf(false)}
    if(failed)Text(t.tr("Could not open browser","Gagal membuka browser"),color=MaterialTheme.colorScheme.error)
    TextButton({origin?.let {failed=runCatching {browser.openUri(it)}.isFailure}},enabled=origin!=null){
        Text(t.tr("Open LTC Chat Cloud in browser","Buka LTC Chat Cloud di browser"))
    }
}

@Composable
private fun TunnelAddress(value:String,change:(String)->Unit){
    val t=LocalStrings.current
    OutlinedTextField(value,{change(it.trim().take(270))},Modifier.fillMaxWidth(),singleLine=true,
        label={Text("Cloudflare Tunnel · HTTPS")},placeholder={Text("https://chat.example.com")},
        isError=value.isNotEmpty() && tunnelOrigin(value)==null,
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri),
        shape=MaterialTheme.shapes.small,colors=notifyFieldColors())
    Text(t.tr("Use a trusted domain. Cloudflare handles HTTPS and can read chat traffic.",
        "Gunakan domain tepercaya. Cloudflare menangani HTTPS dan dapat membaca trafik chat."),style=MaterialTheme.typography.bodySmall)
}

@Composable
private fun PortField(value:String,host:Boolean,taken:Boolean,fixed:Boolean=false,change:(String)->Unit){
    val t=LocalStrings.current
    val invalid=value.isNotEmpty() && parseRoomPort(value)==null
    OutlinedTextField(value,{change(it.take(6))},
        Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        label={Text(if(fixed)t.tr("Tunnel port","Port tunnel") else if(host)t.tr("Room port (optional)","Port ruang (opsional)") else "Port")},
        isError=invalid || taken,colors=notifyFieldColors(),shape=MaterialTheme.shapes.medium,
        supportingText={Text(when {
            taken -> t.tr("Network already uses this port.","Port ini sudah dipakai Jaringan.")
            host && !fixed && value.isEmpty() -> t.tr("Automatic · 4–5 digits for a custom port","Otomatis · 4–5 digit untuk port khusus")
            else -> t.tr("4–5 digits · 1024–65535","4–5 digit · 1024–65535")
        })})
}

internal fun <T> albumLines(items:List<T>):List<List<T>> =
    if(items.size%2==0)items.chunked(2) else listOf(items.take(1))+items.drop(1).chunked(2)

// LAN snapshots are never mutated after publication. Equality includes the quoted
// message and receipt so only bubbles with changed content need recomposition.
@Immutable
private data class Bubble(val group:List<JSONObject>,val source:JSONObject?,val admin:Boolean,val seen:Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    sender:JSONObject?,bubble:Bubble,entering:Boolean,client:RoomClient,mine:Boolean,canReply:Boolean,
    albumPlayer:(Boolean)->Unit,select:(List<String>)->Unit,reply:(String)->Unit,jumpTo:(String)->Unit,highlight:String?
){
    val t=LocalStrings.current
    val colors=MaterialTheme.colorScheme
    val group=bubble.group
    val row=group.first()
    if(row.has("kind")){
        val name=row.optString("name")
        val actor=row.optString("actor")
        Text(when(row.optString("kind")){
            "join" -> t.tr("$name joined","$name bergabung")
            "kick" -> t.tr("$actor kicked $name","$actor mengeluarkan $name")
            "revoke" -> t.tr("$actor revoked access for $name","$actor mencabut akses $name")
            else -> t.tr("$name left","$name keluar")
        },
            Modifier.fillMaxWidth().wrapContentWidth().background(colors.secondaryContainer,CircleShape).padding(12.dp,5.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center,
            style=MaterialTheme.typography.labelSmall,color=colors.onSecondaryContainer)
        return
    }
    val mid=row.getString("id")
    fun hold()=select(group.map {it.getString("id")})
    var viewing by remember {mutableStateOf<String?>(null)}
    viewing?.let {id->
        MediaViewer(group,id,client,albumPlayer){viewing=null}
    }
    // A keyed row owns its reveal. Scrolling or receipt updates never fade the list.
    val opacity=remember(mid){Animatable(if(entering).65f else 1f)}
    LaunchedEffect(mid){if(opacity.value<1f)opacity.animateTo(1f,tween(150))}
    val stamp=remember(row.optLong("at")){
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(row.optLong("at")))
    }
    val seen=bubble.seen
    var slide by remember {mutableFloatStateOf(0f)}
    val translation by androidx.compose.animation.core.animateFloatAsState(slide,label="reply")
    val attachment=row.has("file")
    val flash by androidx.compose.animation.animateColorAsState(
        if(highlight!=null)colors.primary.copy(alpha=.22f) else androidx.compose.ui.graphics.Color.Transparent,label="Original message")
    Row(Modifier.fillMaxWidth().combinedClickable(interactionSource=remember {MutableInteractionSource()},
        indication=null,onClick={},onLongClick={hold()}).background(flash,MaterialTheme.shapes.medium).graphicsLayer {translationX=translation;alpha=opacity.value},verticalAlignment=Alignment.Bottom){
        if(!mine){
            ChatAvatar(sender ?: row,32)
            Spacer(Modifier.width(7.dp))
        }
        Column(Modifier.weight(1f),horizontalAlignment=if(mine) Alignment.End else Alignment.Start,
            verticalArrangement=Arrangement.spacedBy(5.dp)){
            Row(Modifier.padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically){
                Text(if(mine)t.tr("You","Kamu") else sender?.optString("name") ?: row.getString("name"),
                    Modifier.weight(1f,false),maxLines=1,overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.labelSmall,color=if(mine)colors.onSurfaceVariant else memberColor(row))
                if(bubble.admin){
                    val sparkle=rememberInfiniteTransition(label="Admin")
                    val brightness=sparkle.animateFloat(.25f,1f,infiniteRepeatable(
                        keyframes {durationMillis=3600;.25f at 0;1f at 470;.25f at 950;.25f at 3600}
                    ),label="Sparkle")
                    val ink=if(mine)colors.onSurfaceVariant else memberColor(row)
                    Text(" · Admin",style=MaterialTheme.typography.labelSmall,color=ink)
                    Text(" ✦",Modifier.graphicsLayer {alpha=brightness.value},style=MaterialTheme.typography.labelSmall,color=ink)
                }
                if(!attachment) Text("  ·  "+(if(row.optBoolean("edited")) t.tr("Edited · ","Diedit · ") else "")+stamp+
                    (if(!mine)"" else if(seen)"  ●" else "  ○"),style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            }
            val ink=if(mine) colors.onTertiary else colors.onSurface
            val density=androidx.compose.ui.platform.LocalDensity.current
            val shape=if(mine)RoundedCornerShape(10.dp) else remember(density) {
                androidx.compose.foundation.shape.GenericShape {size,_->
                    with(density){
                        val r=10.dp.toPx().coerceAtMost(minOf(size.width,size.height)/2f)
                        val w=size.width
                        val h=size.height
                        val joinY=(h-14.dp.toPx()).coerceAtLeast(r)
                        moveTo(0f,r)
                        arcTo(androidx.compose.ui.geometry.Rect(0f,0f,2*r,2*r),180f,90f,false)
                        arcTo(androidx.compose.ui.geometry.Rect(w-2*r,0f,w,2*r),270f,90f,false)
                        arcTo(androidx.compose.ui.geometry.Rect(w-2*r,h-2*r,w,h),0f,90f,false)
                        lineTo(0f,h)
                        lineTo(-6.dp.toPx(),h-2.dp.toPx())
                        lineTo(0f,joinY)
                        close()
                    }
                }
            }
            val bubbleColor=if(mine)colors.tertiary else if(LocalGlass.current)colors.surface.copy(.84f) else colors.surface
            Surface(Modifier.widthIn(max=290.dp)
                .pointerInput(mid,canReply){
                    detectHorizontalDragGestures(onDragCancel={slide=0f},onDragEnd={
                        if(canReply && kotlin.math.abs(slide)>42.dp.toPx())reply(mid)
                        slide=0f
                    }){change,dx->change.consume();slide=(slide+dx).coerceIn(-72.dp.toPx(),72.dp.toPx())}
                }.combinedClickable(interactionSource=remember {androidx.compose.foundation.interaction.MutableInteractionSource()},
                    indication=null,onClick={},onLongClick={hold()}),
                shape=shape,contentColor=ink,color=bubbleColor,
                border=if(LocalGlass.current)glassEdge() else null){
                val quoted=row.has("quote")
                val padding=if(attachment)Modifier.padding(4.dp) else Modifier.padding(10.dp)
                // Measure the widest child first so a short reply stays compact, while albums/attachments keep their fixed width.
                val contentModifier=when {
                    group.size>1 -> padding.width(264.dp)
                    attachment -> padding.width(254.dp)
                    quoted -> padding.width(IntrinsicSize.Max)
                    else -> padding
                }.then(if(attachment)Modifier else Modifier.animateContentSize())
                Column(contentModifier,verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(quoted)ReplyQuote(bubble.source,row.getString("quote"),client,jumpTo,inBubble=true)
                    if(group.size>1){
                        albumLines(group.take(4)).forEach {pair->
                            Row(Modifier.width(264.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                pair.forEach {part->
                                    val keyId=part.getString("id")
                                    key(keyId){
                                        Box(Modifier.weight(1f).combinedClickable(
                                            interactionSource=remember {androidx.compose.foundation.interaction.MutableInteractionSource()},
                                            indication=null,onClick={},onLongClick={hold()})){
                                            ChatMedia(part,client,"",tile=true,wide=pair.size==1,openVisual={viewing=keyId}){hold()}
                                            if(group.size>4 && part===group[3]){
                                                Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha=.48f),RoundedCornerShape(7.dp)),contentAlignment=Alignment.Center){
                                                    Text("+${group.size-4}",color=androidx.compose.ui.graphics.Color.White,style=MaterialTheme.typography.headlineSmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        group.mapNotNull {it.optString("caption").takeIf(String::isNotBlank)}.forEach {
                            ChatText(it,Modifier.widthIn(max=256.dp).padding(horizontal=8.dp))
                        }
                        val tail=group.last()
                        val read=bubble.seen
                        Text(java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(tail.optLong("at")))+
                            (if(!mine)"" else if(read)"  ●" else "  ○"),Modifier.align(Alignment.End).padding(end=8.dp,bottom=4.dp),style=MaterialTheme.typography.labelSmall)
                    }else if(attachment)ChatMedia(row,client,stamp+(if(!mine)"" else if(seen)"  ●" else "  ○"),openVisual={viewing=mid}){hold()} else ChatText(row.getString("text"))
                }
            }
        }
    }
}

@Composable private fun TypingDots(active:Boolean){
    val ink=MaterialTheme.colorScheme.onSurface
    val phase=if(active && android.animation.ValueAnimator.areAnimatorsEnabled()){
        rememberInfiniteTransition(label="Typing").animateFloat(0f,1f,
            animationSpec=infiniteRepeatable(tween(1050,easing=LinearEasing)),label="Typing wave")
    }else null
    // Read progress during drawing, keeping the header and message list out of the animation.
    Canvas(Modifier.size(18.dp,12.dp)){
        val step=size.width/3
        repeat(3){index->
            val progress=((phase?.value ?: 0f)-index*.15f).coerceIn(0f,.4f)
            val lift=kotlin.math.sin(progress*2.5*Math.PI).toFloat().coerceIn(0f,1f)
            drawCircle(ink.copy(alpha=.5f+.5f*lift),step*.32f,
                androidx.compose.ui.geometry.Offset(step*(index+.5f),center.y+(1f-3f*lift)*1.dp.toPx()))
        }
    }
}

@Composable private fun RoomDots(modifier:Modifier,active:Boolean){
    val baseInk=MaterialTheme.colorScheme.onSurface
    val keyboard=androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
    val pitch=24.dp
    val phase=if(active && !keyboard && android.animation.ValueAnimator.areAnimatorsEnabled()){
        rememberInfiniteTransition(label="Room dots").animateFloat(
            initialValue=0f,targetValue=1f,
            animationSpec=infiniteRepeatable(tween(12000,easing=LinearEasing)),label="Drift")
    }else null
    Spacer(modifier.drawWithCache {
        val step=pitch.toPx()
        val h=size.height.coerceAtLeast(1f)
        val fade=24.dp.toPx().coerceAtMost(h*.45f)
        val bottomStart=h-fade
        val xs=FloatArray((size.width/step).toInt()+1){(it+.5f)*step}
        val diameter=2.dp.toPx()
        val minRow=-1
        val maxRow=(h/step).toInt()
        val fullPoints=ArrayList<androidx.compose.ui.geometry.Offset>((maxRow+2)*xs.size)
        val rowPoints=ArrayList<androidx.compose.ui.geometry.Offset>(xs.size)
        onDrawBehind {
            val offset=(phase?.value ?: 0f)*step
            fullPoints.clear()
            for(yIdx in minRow..maxRow){
                val y=(yIdx+.5f)*step+offset
                if(y<-diameter || y>h+diameter)continue
                val edgeAlpha=when{
                    y<fade->{
                        val t=(y/fade).coerceIn(0f,1f)
                        if(t<=.45f)(t/.45f)*.38f else .38f+((t-.45f)/.55f)*.62f
                    }
                    y>bottomStart->{
                        val t=((y-bottomStart)/fade).coerceIn(0f,1f)
                        if(t<=.55f)1f-(t/.55f)*.62f else .38f*(1f-(t-.55f)/.45f)
                    }
                    else->1f
                }
                if(edgeAlpha<=0f)continue
                if(edgeAlpha>=1f){
                    for(x in xs)fullPoints.add(androidx.compose.ui.geometry.Offset(x,y))
                }else{
                    rowPoints.clear()
                    for(x in xs)rowPoints.add(androidx.compose.ui.geometry.Offset(x,y))
                    drawPoints(rowPoints,androidx.compose.ui.graphics.PointMode.Points,baseInk.copy(alpha=.095f*edgeAlpha),diameter,androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
            if(fullPoints.isNotEmpty()){
                drawPoints(fullPoints,androidx.compose.ui.graphics.PointMode.Points,baseInk.copy(alpha=.095f),diameter,androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    })
}

internal fun quotePreview(source:JSONObject):String {
    val file=source.optString("file")
    if(file.isNotBlank() && source.optString("type").substringBefore('/') !in listOf("image","video"))return file
    return source.optString("text").ifBlank {source.optString("caption").ifBlank {file}}
}

@Composable private fun ReplyQuote(source:JSONObject?,id:String,client:RoomClient,jump:(String)->Unit,inBubble:Boolean=false){
    val t=LocalStrings.current
    val ink=LocalContentColor.current
    val mime=source?.optString("type").orEmpty()
    val visual=mime.startsWith("image/") || mime.startsWith("video/")
    val width=if(inBubble)Modifier.fillMaxWidth() else Modifier.widthIn(max=254.dp)
    Row(width.clip(RoundedCornerShape(6.dp)).background(ink.copy(alpha=.09f))
        .clickable {jump(id)}.height(IntrinsicSize.Min),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.width(4.dp).fillMaxHeight().background(ink.copy(alpha=.68f),CircleShape))
        Column(Modifier.weight(1f,fill=inBubble).padding(horizontal=8.dp,vertical=7.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
            if(source!=null){
                Text(if(source.optString("sender")==client.id)t.tr("You","Kamu") else source.optString("name"),
                    style=MaterialTheme.typography.labelMedium,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    if(source.has("file"))Icon(painterResource(when{
                        mime.startsWith("audio/")->R.drawable.chat_note
                        mime.startsWith("video/")->R.drawable.chat_play
                        mime.startsWith("image/")->R.drawable.chat_image
                        else->R.drawable.chat_document
                    }),null,Modifier.size(16.dp))
                    Text(quotePreview(source),
                        style=MaterialTheme.typography.bodySmall,color=ink.copy(.84f),maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }else Text(t.tr("Message deleted","Pesan telah dihapus"),style=MaterialTheme.typography.bodySmall)
        }
        if(visual){
            var image by remember(id){mutableStateOf<android.graphics.Bitmap?>(null)}
            LaunchedEffect(id,client){
                image=withContext(Dispatchers.IO){
                    runCatching {client.thumbnail(id).let {android.graphics.BitmapFactory.decodeByteArray(it,0,it.size)}}.getOrNull()
                }
            }
            val size=Modifier.padding(end=4.dp).size(46.dp).clip(RoundedCornerShape(5.dp))
            image?.let {Image(it.asImageBitmap(),null,size,contentScale=ContentScale.Crop)} ?: Spacer(size)
        }
    }
}

// Fade only the viewport edges. Padding keeps resting cards fully opaque.
private fun Modifier.smokeEdges(depth:Int)=graphicsLayer(
    compositingStrategy=androidx.compose.ui.graphics.CompositingStrategy.Offscreen
).drawWithCache {
    val f=(depth.dp.toPx()/size.height.coerceAtLeast(1f)).coerceAtMost(.45f)
    val ink=androidx.compose.ui.graphics.Color.Black
    val mask=androidx.compose.ui.graphics.Brush.verticalGradient(
        0f to ink.copy(0f),f*.25f to ink.copy(.14f),f*.65f to ink.copy(.78f),f to ink,
        1f-f to ink,1f-f*.65f to ink.copy(.78f),1f-f*.25f to ink.copy(.14f),1f to ink.copy(0f))
    onDrawWithContent {
        drawContent()
        drawRect(mask,blendMode=androidx.compose.ui.graphics.BlendMode.DstIn)
    }
}

@Composable private fun BoxScope.ChatCount(count:Int){
    if(count<=0)return
    val colors=MaterialTheme.colorScheme
    Box(Modifier.align(Alignment.TopEnd).sizeIn(minWidth=19.dp,minHeight=19.dp)
        .background(colors.tertiary,CircleShape).padding(horizontal=4.dp),contentAlignment=Alignment.Center){
        Text(if(count>99)"99+" else count.toString(),color=colors.onTertiary,maxLines=1,
            style=MaterialTheme.typography.labelSmall.copy(fontSize=10.sp,lineHeight=12.sp,
                platformStyle=androidx.compose.ui.text.PlatformTextStyle(includeFontPadding=false)))
    }
}

@Composable private fun ScrollControl(up:Boolean,enabled:Boolean,count:Int=0,click:()->Unit){
    val t=LocalStrings.current
    val interaction=remember {MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val opacity by animateFloatAsState(if(pressed)1f else .68f,tween(120),label="Scroll opacity")
    val colors=MaterialTheme.colorScheme
    Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
        FilledTonalIconButton(click,Modifier.size(42.dp).graphicsLayer {alpha=opacity},
            enabled=enabled,interactionSource=interaction,colors=IconButtonDefaults.filledTonalIconButtonColors(
                disabledContainerColor=colors.secondaryContainer,disabledContentColor=colors.onSecondaryContainer.copy(alpha=.55f))){
        Icon(painterResource(R.drawable.chat_latest),
            if(up)t.tr("First message","Pesan pertama") else t.tr("Latest messages","Pesan terbaru"),
            Modifier.graphicsLayer {rotationZ=if(up)180f else 0f})
        }
        ChatCount(count)
    }
}

@Composable private fun ModeSwitch(slot:Int,busy:Boolean,modifier:Modifier,navigation:@Composable ()->Unit){
    var open by remember {mutableStateOf(false)}
    val t=LocalStrings.current
    val labels=listOf(t.tr("Local","Lokal"),"Tunnel","Cloud")
    val icons=listOf(R.drawable.line_wifi,R.drawable.line_code,R.drawable.line_cloud)
    androidx.activity.compose.BackHandler(open){open=false}
    val colors=MaterialTheme.colorScheme
    Column(modifier,horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(4.dp)){
        AnimatedVisibility(open,enter=fadeIn(tween(150))+expandVertically(tween(190),expandFrom=Alignment.Bottom),
            exit=fadeOut(tween(110))+shrinkVertically(tween(150),shrinkTowards=Alignment.Bottom)){
            Column(Modifier.width(48.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
                navigation()
            }
        }
        Row(Modifier.height(48.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Box(contentAlignment=Alignment.CenterEnd){
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    labels.forEachIndexed {idx,label->
                        val delay=(labels.lastIndex-idx)*55
                        AnimatedVisibility(open,
                            enter=slideInHorizontally(tween(190,delay)){it/2}+fadeIn(tween(150,delay))+scaleIn(tween(190,delay),.76f),
                            exit=fadeOut(tween(95))+scaleOut(tween(120),.8f)){
                            val count by LanSession.rooms[idx].unread.collectAsStateWithLifecycle()
                            val active=idx==slot
                            Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
                                FilledTonalIconToggleButton(checked=active,onCheckedChange={
                                    open=false
                                    LanSession.selected.value=idx
                                },enabled=!busy,modifier=Modifier.size(42.dp),
                                    colors=IconButtonDefaults.filledTonalIconToggleButtonColors(
                                        containerColor=colors.secondaryContainer,contentColor=colors.onSecondaryContainer,
                                        checkedContainerColor=colors.tertiary,checkedContentColor=colors.onTertiary)){
                                    Icon(painterResource(icons[idx]),label,Modifier.size(20.dp))
                                }
                                ChatCount(count)
                            }
                        }
                    }
                }
            }
            Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
                val interaction=remember {MutableInteractionSource()}
                val pressed by interaction.collectIsPressedAsState()
                val opacity by animateFloatAsState(if(open||pressed)1f else .65f,tween(150),label="Switch opacity")
                FilledTonalIconButton({open=!open},Modifier.size(42.dp).graphicsLayer {alpha=opacity},enabled=!busy,interactionSource=interaction){
                    Icon(painterResource(if(open)R.drawable.chat_cancel else R.drawable.chat_switch),
                        t.tr("Switch mode","Ganti mode")+" · "+labels[slot],Modifier.size(20.dp))
                }
            }
        }
    }
}
