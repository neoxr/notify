package com.neoxr.notify.ui

import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.neoxr.notify.R
import com.neoxr.notify.server.RoomClient
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

@Composable
internal fun ChatMedia(row:JSONObject,client:RoomClient) {
    val t=LocalStrings.current
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val id=row.getString("id")
    val name=row.getString("file")
    val mime=row.getString("type")
    val ink=LocalContentColor.current
    var saving by remember {mutableStateOf(false)}
    var opening by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    var snippet by remember {mutableStateOf("")}
    var photo by remember {mutableStateOf<android.graphics.Bitmap?>(null)}
    var media by remember {mutableStateOf<File?>(null)}
    val file=remember {File(c.cacheDir,"chat-${java.util.UUID.randomUUID()}.preview")}
    DisposableEffect(file){onDispose {file.delete()}}
    fun save(target:android.net.Uri?) {
        if (saving) { return }
        saving=true
        scope.launch {
            try {
                withContext(Dispatchers.IO){
                    val dest=requireNotNull(target ?: folderFile(c,name,mime))
                    try{
                        requireNotNull(c.contentResolver.openOutputStream(dest,"wt")).use {client.download(id,it)}
                    }catch(e:Exception){
                        runCatching {android.provider.DocumentsContract.deleteDocument(c.contentResolver,dest)}
                        throw e
                    }
                }
                message=t.tr("Saved","Tersimpan")
            }catch(_:Exception){message=t.tr("Save failed","Gagal menyimpan")}
            finally {saving=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)){if(it!=null)save(it)}
    fun preview(){
        if (opening) { return }
        opening=true
        scope.launch{
            try {
                withContext(Dispatchers.IO) {
                    if(mime.startsWith("image/")) photo=loadPhoto(c,client,id)
                    else if(mime=="application/octet-stream"){
                        val dest=java.io.ByteArrayOutputStream()
                        client.download(id,dest,true)
                        snippet=dest.toString("UTF-8")
                    } else {
                        file.outputStream().use {client.download(id,it,true)}
                        ensureActive()
                        media=file
                    }
                }
            }catch(_:Exception){file.delete();message=t.tr("Preview unavailable","Pratinjau tidak tersedia")}
            finally {opening=false}
        }
    }
    val photoType=mime.startsWith("image/")
    val playable=mime.startsWith("video/") || mime.startsWith("audio/")
    val saveAllowed=row.optBoolean("download",true)
    Column(Modifier.widthIn(max=238.dp).background(ink.copy(alpha=.07f),MaterialTheme.shapes.medium).padding(10.dp),
        verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text(name,style=MaterialTheme.typography.labelLarge,maxLines=3)
        Text(android.text.format.Formatter.formatFileSize(c,row.getLong("size")),style=MaterialTheme.typography.labelSmall)
        photo?.let {Image(it.asImageBitmap(),name,Modifier.clip(MaterialTheme.shapes.medium).heightIn(max=220.dp))}
        media?.let {
            var player by remember {mutableStateOf<VideoView?>(null)}
            AndroidView(factory={ctx->VideoView(ctx).apply {
                player=this
                setMediaController(MediaController(ctx))
                setOnErrorListener {_,_,_-> message=t.tr("Preview unavailable","Pratinjau tidak tersedia");true}
                setVideoPath(file.path)
                setOnPreparedListener {start()}
            }},modifier=Modifier.width(212.dp).height(if(mime.startsWith("audio"))50.dp else 155.dp).clip(MaterialTheme.shapes.medium))
            LifecycleResumeEffect(Unit){onPauseOrDispose {player?.pause()}}
            DisposableEffect(Unit){onDispose{player?.stopPlayback()}}
            TextButton({player?.let {if(it.isPlaying)it.pause() else it.start()}},colors=ButtonDefaults.textButtonColors(contentColor=ink)){
                Text(t.tr("Play / pause","Putar / jeda"))
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            if((photoType || playable || !saveAllowed) && photo==null && media==null && snippet.isEmpty())
                TextButton({preview()},enabled=!opening,colors=ButtonDefaults.textButtonColors(contentColor=ink)){
                    if(opening)CircularProgressIndicator(Modifier.size(16.dp),color=ink,strokeWidth=2.dp)
                    else Text(t.tr("Preview","Pratinjau"))
                }
            if(saveAllowed) TextButton({if(tree(c)!=null)save(null) else picker.launch(name)},enabled=!saving,
                colors=ButtonDefaults.textButtonColors(contentColor=ink)){
                if(saving)CircularProgressIndicator(Modifier.size(16.dp),color=ink,strokeWidth=2.dp)
                else {Glyph(R.drawable.ic_notify_download,16);Text(" "+t.tr("Save","Simpan"))}
            } else Text(t.tr("View only","Lihat saja"),style=MaterialTheme.typography.labelSmall)
        }
        if(snippet.isNotEmpty()) Text(snippet,style=MaterialTheme.typography.bodySmall,maxLines=10)
        if(message.isNotEmpty())Text(message,style=MaterialTheme.typography.bodySmall)
    }
}
