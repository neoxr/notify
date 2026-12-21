package com.neoxr.notify.ui

import androidx.compose.foundation.*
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
        "members"->t.tr("Participants","Peserta")
        "limit"->t.tr("File size limit","Batas ukuran file")
        else->t.tr("Room statistics","Statistik ruang")
    }
    AlertDialog(onDismissRequest=close,title={Text(title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            when(panel){
                "members" -> state.members.forEach {person->
                    val id=person.getString("id")
                    val elevated=person.optBoolean("admin")
                    val silenced=person.optBoolean("muted")
                    var menu by remember(id){mutableStateOf(false)}
                    val color=memberColor(person)
                    val name=person.getString("name")
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background,MaterialTheme.shapes.large).padding(horizontal=12.dp,vertical=10.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            Box(Modifier.size(36.dp).background(color.copy(alpha=.13f),androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center){
                                Text(name.take(1).uppercase(),color=color,style=MaterialTheme.typography.titleMedium)
                            }
                            Column(Modifier.weight(1f)){
                                Text(name,style=MaterialTheme.typography.titleSmall,maxLines=2)
                                if(elevated || silenced)Text(if(elevated)"Admin" else t.tr("Mute","Bisukan"),style=MaterialTheme.typography.labelSmall,color=color)
                            }
                            if(id!=client.id && id!="host" && (host || admin && !elevated))Box{
                                IconButton({menu=true}){Icon(androidx.compose.ui.res.painterResource(com.neoxr.notify.R.drawable.chat_options),name)}
                                DropdownMenu(menu,{menu=false}){
                                    if(!elevated)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),text={Text(if(silenced)t.tr("Unmute","Buka bisu") else t.tr("Mute","Bisukan"))},
                                        onClick={menu=false;run {client.action("mute",id,!silenced)}})
                                    if(host)DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),text={Text(if(elevated)t.tr("Demote","Turunkan admin") else t.tr("Promote","Jadikan admin"))},
                                        onClick={menu=false;run {client.action("promote",id,!elevated)}})
                                    DropdownMenuItem(contentPadding=PaddingValues(horizontal=20.dp),text={Text(t.tr("Kick","Keluarkan"),color=MaterialTheme.colorScheme.error)},onClick={menu=false;kick=person})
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
                    Text(t.tr("Current history","Riwayat saat ini"),style=MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        listOf(t.tr("Messages","Pesan") to msgs.size,"File" to files.size).forEach {(label,n)->
                            Column(Modifier.weight(1f).background(colors.background,MaterialTheme.shapes.medium).padding(12.dp)){
                                Text(n.toString(),style=MaterialTheme.typography.titleLarge)
                                Text(label,style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                            }
                        }
                    }
                    Text(android.text.format.Formatter.formatFileSize(c,files.sumOf {it.optLong("size")})+" · "+t.tr("File size limit","Batas ukuran file")+" ${state.limit} MiB",style=MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text(t.tr("Participants","Peserta"),style=MaterialTheme.typography.titleSmall)
                    state.members.forEach {person->
                        val n=msgs.count {it.getString("sender")==person.getString("id")}
                        Row{
                            Text(person.getString("name"),Modifier.weight(1f),color=memberColor(person))
                            Text(n.toString(),style=MaterialTheme.typography.labelLarge)
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp).background(colors.outlineVariant,MaterialTheme.shapes.small)){
                            Box(Modifier.fillMaxWidth(n.toFloat()/msgs.size.coerceAtLeast(1)).fillMaxHeight().background(memberColor(person),MaterialTheme.shapes.small))
                        }
                    }
                    if(files.isNotEmpty()){
                        HorizontalDivider()
                        Text(t.tr("File types","Jenis file"),style=MaterialTheme.typography.titleSmall)
                    }
                    val bytes=files.sumOf {it.optLong("size")}.coerceAtLeast(1L)
                    files.groupBy {it.getString("file").substringAfterLast('.',"—").uppercase().take(10)}
                        .entries.sortedByDescending {e->e.value.sumOf {it.optLong("size")}}.forEach {(ext,items)->
                        val total=items.sumOf {it.optLong("size")}
                        Row(Modifier.fillMaxWidth().background(colors.background,MaterialTheme.shapes.medium).padding(12.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Text(ext,Modifier.widthIn(max=74.dp).background(colors.tertiary.copy(alpha=.2f),MaterialTheme.shapes.small)
                                .padding(8.dp),style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Row{
                                    Text("× ${items.size}",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                                    Text(android.text.format.Formatter.formatShortFileSize(c,total),style=MaterialTheme.typography.labelMedium)
                                }
                                Box(Modifier.fillMaxWidth().height(5.dp).background(colors.outlineVariant,CircleShape)){
                                    Box(Modifier.fillMaxWidth(total.toFloat()/bytes).fillMaxHeight().background(colors.onSurfaceVariant,CircleShape))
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
        AlertDialog(onDismissRequest={kick=null},title={Text(t.tr("Kick","Keluarkan")+" "+who.getString("name")+"?")},
            text={Text(t.tr("This address will be blocked until the room ends.","Alamat ini akan diblokir sampai ruang ditutup."))},
            confirmButton={TextButton({run {client.action("kick",who.getString("id"))};kick=null}){Text(t.tr("Kick","Keluarkan"))}},
            dismissButton={TextButton({kick=null}){Text(t.cancelColor)}})
    }
}

@Composable internal fun SendFiles(uris:List<android.net.Uri>,limit:Int,allow:Boolean,
    update:(Boolean)->Unit,close:()->Unit,send:(String)->Unit){
    var caption by remember(uris){mutableStateOf("")}
    val c=LocalContext.current
    val t=LocalStrings.current
    val colors=MaterialTheme.colorScheme
    var files by remember(uris){mutableStateOf(emptyList<AttachmentInfo>())}
    LaunchedEffect(uris){
        files=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){uris.map {attachmentInfo(c,it)}}
    }
    val tooBig=files.any {(it.bytes ?: 0)>limit*1048576L}
    AlertDialog(onDismissRequest=close,containerColor=colors.surface,
        title={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Glyph(com.neoxr.notify.R.drawable.chat_clip,22)
            Text(t.tr("Send files","Kirim file")+" · "+uris.size,style=MaterialTheme.typography.titleLarge)
        }},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.heightIn(max=218.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                files.forEach {file->
                    Row(Modifier.fillMaxWidth().background(colors.background,MaterialTheme.shapes.medium).padding(12.dp),
                        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                        Glyph(if(file.mime.startsWith("image/"))com.neoxr.notify.R.drawable.line_picture else if(file.mime.startsWith("video/"))com.neoxr.notify.R.drawable.chat_play else com.neoxr.notify.R.drawable.line_logs)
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
        }},confirmButton={Button({send(caption.trim())},enabled=!tooBig && files.size==uris.size){Text(t.tr("Send","Kirim"))}},
        dismissButton={TextButton(close){Text(t.cancelColor)}})
}
