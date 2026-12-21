package com.neoxr.notify.ui

import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.server.LanSession
import com.neoxr.notify.R
import com.neoxr.notify.server.RoomClient
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

@Composable
internal fun ChatMedia(row:JSONObject,client:RoomClient,stamp:String,tile:Boolean=false) {
    val t=LocalStrings.current
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val id=row.getString("id")
    val name=row.getString("file")
    val mime=row.getString("type")
    val ink=LocalContentColor.current
    val saved by LanSession.savedFiles.collectAsStateWithLifecycle()
    val local=saved[id]
    if(local!=null)LifecycleResumeEffect(local){
        val resolver=c.contentResolver
        fun verify(){
            scope.launch {
                val exists=withContext(Dispatchers.IO){
                    runCatching {
                        resolver.query(local,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {it.moveToFirst()}==true
                    }.getOrDefault(false)
                }
                if(!exists)LanSession.missing(id,local)
            }
        }
        val observer=object:android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())){
            override fun onChange(selfChange:Boolean){verify()}
        }
        runCatching {resolver.registerContentObserver(local,false,observer)}
        verify()
        onPauseOrDispose {runCatching {resolver.unregisterContentObserver(observer)}}
    }
    var saving by remember {mutableStateOf(false)}
    var expanded by remember {mutableStateOf(false)}
    var videoPosition by remember {mutableIntStateOf(0)}
    var videoPlaying by remember {mutableStateOf(true)}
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
                        LanSession.saved(client,id,dest)
                    }catch(e:Exception){
                        runCatching {android.provider.DocumentsContract.deleteDocument(c.contentResolver,dest)}
                        throw e
                    }
                }
                message=""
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
    val saveAllowed=row.optBoolean("download",true)
    val video=mime.startsWith("video/")
    val audio=mime.startsWith("audio/")
    val visual=photoType || video
    val size=android.text.format.Formatter.formatFileSize(c,row.getLong("size"))
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(17.dp)
    var thumb by remember {mutableStateOf<android.graphics.Bitmap?>(null)}
    if(visual)LaunchedEffect(id){
        thumb=withContext(Dispatchers.IO){
            runCatching {client.thumbnail(id).let {android.graphics.BitmapFactory.decodeByteArray(it,0,it.size)}}.getOrNull()
        }
    }
    val image=photo ?: thumb
    @Composable
    fun SaveIcon(modifier:Modifier=Modifier,tint:androidx.compose.ui.graphics.Color=ink){
        IconButton({if(tree(c)!=null)save(null) else picker.launch(name)},modifier,enabled=!saving){
            if(saving)CircularProgressIndicator(Modifier.size(20.dp),color=tint,strokeWidth=2.dp)
            else Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_notify_download),t.tr("Save","Simpan"),tint=tint)
        }
    }
    @Composable
    fun Video(){
        var player by remember {mutableStateOf<VideoView?>(null)}
        AndroidView(factory={ctx->VideoView(ctx).apply {
            player=this
            val controls=MediaController(ctx)
            setMediaController(controls)
            setOnErrorListener {_,_,_->
                message=t.tr("Preview unavailable","Pratinjau tidak tersedia")
                media=null;expanded=false;true
            }
            setOnPreparedListener {
                if(videoPosition>0)seekTo(videoPosition)
                if(videoPlaying)start()
                if(expanded)controls.show(3000)
            }
            setVideoPath(file.path)
        }},modifier=Modifier.fillMaxSize())
        LifecycleResumeEffect(Unit){onPauseOrDispose {
            player?.let {videoPosition=it.currentPosition;videoPlaying=it.isPlaying;it.pause()}
        }}
        DisposableEffect(Unit){onDispose {player?.stopPlayback()}}
    }
    Column(if(tile)Modifier.fillMaxWidth() else Modifier.width(254.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(visual){
            Box(Modifier.fillMaxWidth().aspectRatio(if(tile)1f else if(image==null)1.55f else (image.width.toFloat()/image.height).coerceIn(.9f,1.85f))
                .clip(shape).background(androidx.compose.ui.graphics.Color(0xff30333a))){
                if(image!=null)Image(image.asImageBitmap(),name,Modifier.fillMaxSize(),
                    contentScale=if(photo!=null)androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)
                if(video && media!=null && !expanded)Video()
                if(media==null && photo==null)IconButton({preview()},Modifier.align(Alignment.Center).size(46.dp)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha=.52f),androidx.compose.foundation.shape.CircleShape),enabled=!opening){
                    if(opening) CircularProgressIndicator(Modifier.size(21.dp),strokeWidth=2.dp,color=androidx.compose.ui.graphics.Color.White)
                    else Icon(androidx.compose.ui.res.painterResource(if(video)R.drawable.chat_play else R.drawable.line_picture),
                        t.tr("Preview","Pratinjau"),modifier=Modifier.size(24.dp),tint=androidx.compose.ui.graphics.Color.White)
                }
                if(image!=null || media!=null)IconButton({
                    if(photoType && photo==null)preview()
                    if(video && media==null)preview()
                    expanded=true
                },Modifier.align(Alignment.TopStart).padding(7.dp).size(36.dp)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha=.50f),androidx.compose.foundation.shape.CircleShape)){
                    Glyph(R.drawable.chat_expand,18,androidx.compose.ui.graphics.Color.White)
                }
                if(saveAllowed && local==null)SaveIcon(Modifier.align(Alignment.TopEnd).padding(7.dp).size(40.dp)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha=.5f),androidx.compose.foundation.shape.CircleShape),
                    androidx.compose.ui.graphics.Color.White)
                Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent,androidx.compose.ui.graphics.Color.Black.copy(alpha=.65f))))
                    .padding(start=10.dp,end=8.dp,top=17.dp,bottom=7.dp),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(if(saveAllowed)size else size+" · "+t.tr("View only","Lihat saja"),color=androidx.compose.ui.graphics.Color.White,style=MaterialTheme.typography.labelSmall)
                    Text(stamp,color=androidx.compose.ui.graphics.Color.White,style=MaterialTheme.typography.labelSmall)
                }
            }
        }
        if(audio)ChatAudio(name,size,media,opening,::preview,
            {media=null;message=t.tr("Preview unavailable","Pratinjau tidak tersedia")}){
            if(saveAllowed && local==null)SaveIcon()
        }
        if(!visual && !audio)Row(Modifier.fillMaxWidth().background(ink.copy(alpha=.065f),shape)
            .padding(start=10.dp,end=4.dp,top=4.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            val ext=name.substringAfterLast('.',"FILE").uppercase().take(4)
            Box(Modifier.size(42.dp).background(ink.copy(alpha=.12f),MaterialTheme.shapes.small),contentAlignment=Alignment.Center){
                if(!saveAllowed) IconButton({preview()},enabled=!opening){
                    if(opening)CircularProgressIndicator(Modifier.size(17.dp),strokeWidth=2.dp,color=ink)
                    else Icon(androidx.compose.ui.res.painterResource(R.drawable.line_logs),t.tr("Preview","Pratinjau"))
                } else Text(ext,style=MaterialTheme.typography.labelSmall)
            }
            Column(Modifier.weight(1f)){
                Text(name,style=MaterialTheme.typography.labelLarge,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(size+" · "+name.substringAfterLast('.',"FILE").uppercase().take(8),style=MaterialTheme.typography.labelSmall)
                if(!saveAllowed)Text(t.tr("View only","Lihat saja"),style=MaterialTheme.typography.labelSmall)
            }
            if(saveAllowed && local==null) SaveIcon()
        }
        if(!tile && row.optString("caption").isNotBlank())ChatText(row.optString("caption"),Modifier.padding(8.dp))
        if(!visual)Text(stamp,Modifier.align(Alignment.End).padding(end=10.dp,bottom=3.dp),style=MaterialTheme.typography.labelSmall,color=ink.copy(alpha=.72f))
        if(snippet.isNotEmpty()) Text(snippet,style=MaterialTheme.typography.bodySmall,maxLines=10)
        if(message.isNotEmpty())Text(message,Modifier.padding(6.dp),style=MaterialTheme.typography.bodySmall)
    }
    if(expanded)androidx.compose.ui.window.Dialog(onDismissRequest={expanded=false},
        properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        Surface(color=androidx.compose.ui.graphics.Color.Black,contentColor=androidx.compose.ui.graphics.Color.White) {
            Column(Modifier.fillMaxSize().systemBarsPadding(),horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(name,Modifier.weight(1f),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    TextButton({expanded=false},colors=ButtonDefaults.textButtonColors(contentColor=androidx.compose.ui.graphics.Color.White)){Text(t.tr("Done","Selesai"))}
                }
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                    if(video && media!=null)Video()
                    else if(photoType && image!=null){
                        var zoom by remember {mutableFloatStateOf(1f)}
                        var pan by remember {mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)}
                        val transform=rememberTransformableState {scale,delta,_->
                            zoom=(zoom*scale).coerceIn(1f,5f)
                            pan=if(zoom==1f)androidx.compose.ui.geometry.Offset.Zero else pan+delta
                        }
                        Image(image.asImageBitmap(),name,Modifier.fillMaxSize().transformable(transform).graphicsLayer {
                            scaleX=zoom;scaleY=zoom
                            val dx=this.size.width*(zoom-1)/2
                            val dy=this.size.height*(zoom-1)/2
                            translationX=pan.x.coerceIn(-dx,dx);translationY=pan.y.coerceIn(-dy,dy)
                        })
                    }else if(opening)CircularProgressIndicator()
                    else Text(message)
                }
            }
        }
    }
}
