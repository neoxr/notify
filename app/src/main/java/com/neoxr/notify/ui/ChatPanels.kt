package com.neoxr.notify.ui

import androidx.compose.foundation.*
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.neoxr.notify.R
import com.neoxr.notify.server.*
import org.json.JSONObject

@Composable private fun chatSwitchColors():SwitchColors {
    val colors=MaterialTheme.colorScheme
    return SwitchDefaults.colors(
        uncheckedThumbColor=colors.onSurface,
        uncheckedTrackColor=colors.onSurface.copy(alpha=.16f),
        uncheckedBorderColor=colors.onSurface.copy(alpha=.36f),
        checkedThumbColor=colors.onTertiary,
        checkedTrackColor=colors.tertiary,
        checkedBorderColor=colors.onSurface.copy(alpha=.24f)
    )
}

@Composable internal fun memberColor(person:JSONObject):Color {
    val dark=MaterialTheme.colorScheme.surface.luminance()<.4f
    val colors=if(dark) listOf(0xff94cfff,0xffffb39a,0xffe5aaff,0xff81e9bc,0xffff96bc,0xffffda75,0xffb7b3ff)
        else listOf(0xff1767ac,0xffac461b,0xff8635a4,0xff097351,0xffaf2664,0xff815800,0xff554abc)
    return Color(colors[person.optInt("color").coerceIn(0,6)])
}

@Composable internal fun RoomPanel(panel:String,state:RoomState,client:RoomClient,close:()->Unit,run:(()->Unit)->Unit){
    val t=LocalStrings.current
    val host=client.id=="host"
    val admin=state.members.any {it.optString("id")==client.id && it.optBoolean("admin")}
    val c=LocalContext.current
    val automatic by LanSession.automatic.collectAsStateWithLifecycle()
    var pending by remember {mutableStateOf("")}
    var denied by remember {mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null){
            denied=runCatching {setTree(c,uri);LanSession.autoSave(pending,true)}.isFailure
        }
    }
    var mb by remember {mutableStateOf(state.limit.toString())}
    var kick by remember {mutableStateOf<JSONObject?>(null)}
    val title=when(panel){
        "members"->if(admin)t.tr("Trusted devices","Perangkat tepercaya") else t.tr("Participants","Peserta")
        "limit"->t.tr("File size limit","Batas ukuran file")
        else->t.tr("Room statistics","Statistik ruang")
    }
    GlassAlertDialog(onDismissRequest=close,title={Text(title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            when(panel){
                "members" -> state.members.forEach {person->
                    val id=person.getString("id")
                    val elevated=person.optBoolean("admin")
                    val silenced=person.optBoolean("muted")
                    var menu by remember(id){mutableStateOf(false)}
                    val color=memberColor(person)
                    val name=person.getString("name")
                    val glass=LocalGlass.current
                    Column(Modifier.fillMaxWidth().background(if(glass)MaterialTheme.colorScheme.onSurface.copy(alpha=.06f) else MaterialTheme.colorScheme.background,MaterialTheme.shapes.large).padding(horizontal=12.dp,vertical=10.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            Box(Modifier.size(36.dp).background(color.copy(alpha=.13f),androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center){
                                Text(name.take(1).uppercase(),color=color,style=MaterialTheme.typography.titleMedium)
                            }
                            Column(Modifier.weight(1f)){
                                Text(name,style=MaterialTheme.typography.titleSmall,maxLines=2)
                                if(admin && id!="host")Text(person.optString("device")+" · "+(if(!state.connected)"—" else if(person.optBoolean("online"))"Online" else "Offline")+" · "+id.take(6),style=MaterialTheme.typography.labelSmall)
                                if(elevated || silenced)Text(if(elevated)"Admin" else t.tr("Mute","Bisukan"),style=MaterialTheme.typography.labelSmall,color=color)
                            }
                            if(id!=client.id && id!="host" && (host || admin && !elevated))Box{
                                IconButton({menu=true}){Icon(androidx.compose.ui.res.painterResource(R.drawable.chat_options),name)}
                                DropdownMenu(menu,{menu=false},
                                    modifier=if(glass)Modifier.glassSheenOverlay() else Modifier,
                                    shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                                    containerColor=if(glass)glassSurfaceColor(darkAlpha=.84f,lightAlpha=.89f) else MaterialTheme.colorScheme.surfaceContainer,
                                    tonalElevation=if(glass)0.dp else 3.dp,
                                    shadowElevation=if(glass)16.dp else 3.dp,
                                    border=if(glass)glassDialogEdge() else null){
                                    if(!elevated)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                                        leadingIcon={Glyph(if(silenced)R.drawable.chat_unmute else R.drawable.chat_mute,19)},
                                        text={Text(if(silenced)t.tr("Unmute","Buka bisu") else t.tr("Mute","Bisukan"))},
                                        onClick={menu=false;run {client.action("mute",id,!silenced)}})
                                    if(host)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                                        leadingIcon={Glyph(if(elevated)R.drawable.chat_demote else R.drawable.chat_promote,19)},
                                        text={Text(if(elevated)t.tr("Demote","Turunkan admin") else t.tr("Promote","Jadikan admin"))},
                                        onClick={menu=false;run {client.action("promote",id,!elevated)}})
                                    DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                                        leadingIcon={Glyph(R.drawable.chat_revoke,19)},
                                        text={Text(t.tr("Revoke access","Cabut akses"))},onClick={menu=false;run {client.action("revoke",id)}})
                                    DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),
                                        leadingIcon={Glyph(R.drawable.chat_kick,19,MaterialTheme.colorScheme.error)},
                                        text={Text(t.tr("Kick","Keluarkan"),color=MaterialTheme.colorScheme.error)},onClick={menu=false;kick=person})
                                }
                            }
                        }
                        if(id!=client.id)Row(verticalAlignment=Alignment.CenterVertically){
                            Text(t.tr("Auto-download new files","Unduh otomatis file baru"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                            Switch(id in automatic,{enable->
                                if(enable && tree(c)==null){pending=id;picker.launch(null)}
                                else LanSession.autoSave(id,enable)
                            },colors=chatSwitchColors())
                        }
                        if(denied && pending==id)Text(t.tr("Folder access denied","Akses folder ditolak"),color=MaterialTheme.colorScheme.error)
                    }
                }
                "limit" -> Field("1–5120 MiB · 5 GiB",mb){mb=it.filter(Char::isDigit).take(4)}
                else -> {
                    val msgs=state.rows.filterNot {it.has("kind")}
                    val files=msgs.filter {it.has("file")}
                    val colors=MaterialTheme.colorScheme
                    val card=androidx.compose.ui.graphics.lerp(colors.surface,colors.onSurface,.055f)
                    val totalBytes=files.sumOf {it.optLong("size")}
                    Column(Modifier.fillMaxWidth().background(card,MaterialTheme.shapes.large).padding(16.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(t.tr("Current history","Riwayat saat ini"),style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                        Text(android.text.format.Formatter.formatShortFileSize(c,totalBytes),style=MaterialTheme.typography.headlineMedium)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            listOf(t.tr("Messages","Pesan") to msgs.size,"File" to files.size).forEach {(label,n)->
                                Text("$n  $label",Modifier.background(colors.surface,CircleShape).padding(horizontal=12.dp,vertical=6.dp),
                                    style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    Text(t.tr("Participants","Peserta"),Modifier.padding(top=12.dp,bottom=4.dp),style=MaterialTheme.typography.titleMedium)
                    state.members.sortedByDescending {person->msgs.count {it.optString("sender")==person.optString("id")}}.forEach {person->
                        val n=msgs.count {it.getString("sender")==person.getString("id")}
                        val tint=memberColor(person)
                        Row(Modifier.fillMaxWidth().background(card,MaterialTheme.shapes.medium).padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            Box(Modifier.size(34.dp).background(tint.copy(alpha=.14f),CircleShape),contentAlignment=Alignment.Center){
                                Text(person.getString("name").take(1).uppercase(),color=tint,style=MaterialTheme.typography.labelLarge)
                            }
                            Text(person.getString("name"),Modifier.weight(1f),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(n.toString(),style=MaterialTheme.typography.titleSmall)
                            Text("${100*n/msgs.size.coerceAtLeast(1)}%",Modifier.width(45.dp),style=MaterialTheme.typography.labelMedium,
                                color=colors.onSurfaceVariant,textAlign=androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                    if(files.isNotEmpty())Text(t.tr("File types","Jenis file"),Modifier.padding(top=12.dp,bottom=4.dp),style=MaterialTheme.typography.titleMedium)
                    val bytes=totalBytes.coerceAtLeast(1L)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        files.groupBy {com.neoxr.notify.server.fileExtension(it.getString("file"),it.optString("type")).ifBlank {"—"}.uppercase().take(10)}
                            .entries.sortedByDescending {e->e.value.sumOf {it.optLong("size")}}.forEach {(ext,items)->
                            val total=items.sumOf {it.optLong("size")}
                            Row(Modifier.width(202.dp).background(card,MaterialTheme.shapes.medium).padding(12.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Text(ext,Modifier.widthIn(max=74.dp).background(colors.tertiary.copy(alpha=.2f),MaterialTheme.shapes.small)
                                    .padding(8.dp),style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                    Row{
                                        Text("× ${items.size}",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                                        Text(android.text.format.Formatter.formatShortFileSize(c,total),style=MaterialTheme.typography.labelMedium)
                                    }
                                    Text("${total*100/bytes}%",color=colors.onSurfaceVariant,style=MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    },confirmButton={
        if(panel=="limit")Button({run {client.action("limit",mb)};close()},enabled=(mb.toIntOrNull() ?: 0) in 1..5120){Text(t.tr("Save","Simpan"))}
        else TextButton(close){Text(t.tr("Done","Selesai"))}
    },dismissButton={if(panel=="limit")TextButton(close){Text(t.cancelColor)}})
    kick?.let {who->
        GlassAlertDialog(onDismissRequest={kick=null},title={Text(t.tr("Kick","Keluarkan")+" "+who.getString("name")+"?")},
            text={Text(t.tr("This address will be blocked until the room ends.","Alamat ini akan diblokir sampai ruang ditutup."))},
            confirmButton={TextButton({run {client.action("kick",who.getString("id"))};kick=null}){Text(t.tr("Kick","Keluarkan"))}},
            dismissButton={TextButton({kick=null}){Text(t.cancelColor)}})
    }
}

@Composable internal fun SendFiles(uris:List<android.net.Uri>,limit:Int,allow:Boolean,
    update:(Boolean)->Unit,close:()->Unit,addFiles:()->Unit,send:(String,List<AttachmentInfo>)->Unit){
    var caption by remember{mutableStateOf("")}
    val c=LocalContext.current
    val t=LocalStrings.current
    val colors=MaterialTheme.colorScheme
    val glass=LocalGlass.current
    var files by remember(uris){mutableStateOf(emptyList<AttachmentInfo>())}
    LaunchedEffect(uris){
        files=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){uris.map {attachmentInfo(c,it)}}
    }
    val tooBig=files.any {(it.bytes ?: 0)>limit*1048576L}
    GlassAlertDialog(onDismissRequest=close,containerColor=colors.surface,
        title={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Glyph(R.drawable.chat_clip,22)
            Text(t.tr("Send files","Kirim file")+" · "+uris.size,style=MaterialTheme.typography.titleLarge)
        }},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.heightIn(max=218.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                files.forEach {file->
                    Row(Modifier.fillMaxWidth().background(if(glass)colors.onSurface.copy(alpha=.06f) else colors.background,MaterialTheme.shapes.medium).padding(12.dp),
                        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                        Glyph(if(file.mime.startsWith("image/"))R.drawable.line_picture else if(file.mime.startsWith("video/"))R.drawable.chat_play else R.drawable.line_logs)
                        Column(Modifier.weight(1f)){
                            Text(file.name,style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            file.bytes?.let {Text(android.text.format.Formatter.formatFileSize(c,it),style=MaterialTheme.typography.bodySmall,
                                color=if(it>limit*1048576L)colors.error else colors.onSurfaceVariant)}
                        }
                    }
                }
            }
            if(files.any {it.mime.substringBefore('/') in listOf("image","video")})
                Field(t.tr("Caption (optional)","Keterangan (opsional)"),caption){caption=it.take(512)}
            Text(t.tr("File size limit","Batas ukuran file")+" · $limit MiB",color=if(tooBig)colors.error else colors.onSurfaceVariant)
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(t.tr("Allow downloads","Izinkan unduhan"),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                Switch(allow,update,colors=chatSwitchColors())
            }
            if(!allow)Text(t.tr("Preview only. Recipients may still capture media.","Hanya pratinjau. Penerima masih bisa merekam media."),style=MaterialTheme.typography.bodySmall)
        }},confirmButton={Button({send(caption.trim(),files)},enabled=!tooBig && files.size==uris.size){Text(t.tr("Send","Kirim"))}},
        dismissButton={Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(addFiles){Text(t.tr("Add files","Tambah file"))}
            TextButton(close){Text(t.cancelColor)}
        }})
}

@Composable internal fun RoomOptions(open:Boolean,dismiss:()->Unit,items:@Composable ColumnScope.()->Unit){
    val state=remember {MutableTransitionState(false)}
    state.targetState=open
    if(!open && state.isIdle && !state.currentState)return
    val y=with(LocalDensity.current){46.dp.roundToPx()}
    val glass=LocalGlass.current
    Popup(alignment=Alignment.TopEnd,offset=IntOffset(0,y),onDismissRequest=dismiss,
        properties=PopupProperties(focusable=true)){
        val pivot=TransformOrigin(1f,0f)
        AnimatedVisibility(visibleState=state,
            enter=fadeIn(tween(150))+scaleIn(tween(150),initialScale=.94f,transformOrigin=pivot),
            exit=fadeOut(tween(150))+scaleOut(tween(150),targetScale=.96f,transformOrigin=pivot)){
            val popupShape=if(glass)androidx.compose.foundation.shape.RoundedCornerShape(20.dp) else MaterialTheme.shapes.large
            Surface(Modifier.padding(6.dp).widthIn(min=230.dp,max=314.dp).width(IntrinsicSize.Max)
                .let{if(glass)it.frostedGlass(popupShape) else it},
                shape=popupShape,
                color=if(glass)androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.surface,
                border=if(glass)glassDialogEdge() else null,
                tonalElevation=if(glass)0.dp else 4.dp,
                shadowElevation=if(glass)16.dp else 4.dp){
                Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()).padding(vertical=6.dp),content=items)
            }
        }
    }
}
