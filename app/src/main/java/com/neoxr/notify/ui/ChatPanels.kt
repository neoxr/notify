package com.neoxr.notify.ui

import androidx.compose.foundation.*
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
                    HorizontalDivider()
                    Text(person.getString("name")+(if(elevated)" · Admin" else if(silenced)t.tr(" · Muted"," · Dibisukan") else ""),color=memberColor(person))
                    if(id!=client.id)Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(id in automatic,{enable->
                            if(enable && tree(c)==null){pending=id;picker.launch(null)}
                            else LanSession.autoSave(id,enable)
                        })
                        Text(t.tr("Auto-download new files","Unduh otomatis file baru"),style=MaterialTheme.typography.bodySmall)
                    }
                    if(denied && pending==id)Text(t.tr("Folder access denied","Akses folder ditolak"),color=MaterialTheme.colorScheme.error)
                    if(id!=client.id && id!="host" && (host || admin && !elevated)){
                        if(!elevated)TextButton({run {client.action("mute",id,!silenced)}}){
                            Text(if(silenced)t.tr("Unmute","Buka bisu") else t.tr("Mute","Bisukan"))
                        }
                        if(host)TextButton({run {client.action("promote",id,!elevated)}}){
                            Text(if(elevated)t.tr("Demote","Turunkan admin") else t.tr("Promote","Jadikan admin"))
                        }
                        TextButton({kick=person}){Text(t.tr("Kick","Keluarkan"),color=MaterialTheme.colorScheme.error)}
                    }
                }
                "limit" -> Field("1–200 MiB",mb){mb=it.filter(Char::isDigit).take(3)}
                else -> {
                    val msgs=state.rows.filterNot {it.has("kind")}
                    val files=msgs.filter {it.has("file")}
                    Text(t.tr("Current history","Riwayat saat ini"))
                    Text(t.tr("Messages","Pesan")+" · "+msgs.size)
                    Text("File · "+files.size+" · "+android.text.format.Formatter.formatFileSize(c,files.sumOf {it.optLong("size")}))
                    HorizontalDivider()
                    msgs.groupBy {it.getString("sender")}.values.forEach {
                        Text(it.first().getString("name")+" · "+it.size,color=memberColor(it.first()))
                    }
                    files.groupingBy {it.getString("file").substringAfterLast('.',"—").lowercase()}.eachCount().forEach {(ext,n)->Text("$ext · $n")}
                }
            }
        }
    },confirmButton={
        if(panel=="limit")Button({run {client.action("limit",mb)};close()},enabled=(mb.toIntOrNull() ?: 0) in 1..200){Text(t.tr("Save","Simpan"))}
        else TextButton(close){Text(t.tr("Done","Selesai"))}
    },dismissButton={if(panel=="limit")TextButton(close){Text(t.cancelColor)}})
    kick?.let {who->
        AlertDialog(onDismissRequest={kick=null},title={Text(t.tr("Kick","Keluarkan")+" "+who.getString("name")+"?")},
            text={Text(t.tr("This address will be blocked until the room ends.","Alamat ini akan diblokir sampai ruang ditutup."))},
            confirmButton={TextButton({run {client.action("kick",who.getString("id"))};kick=null}){Text(t.tr("Kick","Keluarkan"))}},
            dismissButton={TextButton({kick=null}){Text(t.cancelColor)}})
    }
}
