package com.neoxr.notify.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.server.LanSession
import com.neoxr.notify.R
import com.neoxr.notify.server.RoomClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject
import java.io.File

@Composable private fun DownloadButton(row:JSONObject,client:RoomClient,modifier:Modifier=Modifier,
    tint:androidx.compose.ui.graphics.Color=LocalContentColor.current){
    if(!row.optBoolean("download",true))return
    val t=LocalStrings.current
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val id=row.getString("id")
    val name=row.getString("file")
    val mime=row.getString("type")
    val session=remember(client){LanSession.rooms.firstOrNull {it.client.value===client} ?: LanSession.rooms[LanSession.selected.value]}
    val saved by session.savedFiles.collectAsStateWithLifecycle()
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
                if(!exists)session.missing(id,local)
            }
        }
        val observer=object:android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())){
            override fun onChange(selfChange:Boolean){verify()}
        }
        runCatching {resolver.registerContentObserver(local,false,observer)}
        verify()
        onPauseOrDispose {runCatching {resolver.unregisterContentObserver(observer)}}
    }
    if(local!=null)return
    val saving=downloadPercent(client,id)!=null
    fun save(target:android.net.Uri?) {
        if (saving) { return }
        val app=c.applicationContext
        session.launchSave {
            try {
                withContext(Dispatchers.IO){
                    val dest=requireNotNull(target ?: folderFile(app,name,mime))
                    try{
                        session.saveDownload(app,client,row,dest,target==null)
                    }catch(e:Exception){
                        runCatching {android.provider.DocumentsContract.deleteDocument(app.contentResolver,dest)}
                        throw e
                    }
                }
            }catch(_:Exception){
                withContext(Dispatchers.Main){
                    android.widget.Toast.makeText(app,t.tr("Save failed","Gagal menyimpan"),android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)){if(it!=null)save(it)}
    IconButton({if(tree(c)!=null)save(null) else picker.launch(name)},modifier,enabled=!saving){
        if(saving)CircularProgressIndicator(Modifier.size(20.dp),color=tint,strokeWidth=2.dp)
        else Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_notify_download),t.tr("Save","Simpan"),tint=tint)
    }
}

@Composable private fun downloadPercent(client:RoomClient,id:String):Int?{
    val session=remember(client){LanSession.rooms.firstOrNull {it.client.value===client}} ?: return null
    val percent by remember(session,id){session.downloadProgress.map {it[id]}.distinctUntilChanged()}
        .collectAsStateWithLifecycle(initialValue=null)
    return percent
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun ChatMedia(row:JSONObject,client:RoomClient,stamp:String,tile:Boolean=false,wide:Boolean=false,openVisual:()->Unit,hold:()->Unit) {
    val t=LocalStrings.current
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val id=row.getString("id")
    val name=row.getString("file")
    val mime=row.getString("type")
    val ink=LocalContentColor.current
    var opening by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    var snippet by remember {mutableStateOf("")}
    fun preview(){
        if (opening) { return }
        opening=true
        scope.launch{
            try {
                withContext(Dispatchers.IO) {
                    val dest=java.io.ByteArrayOutputStream()
                    client.download(id,dest,true)
                    snippet=dest.toString("UTF-8")
                }
            }catch(_:Exception){message=t.tr("Preview unavailable","Pratinjau tidak tersedia")}
            finally {opening=false}
        }
    }
    val photoType=mime.startsWith("image/")
    val saveAllowed=row.optBoolean("download",true)
    val video=mime.startsWith("video/")
    val audio=mime.startsWith("audio/")
    val visual=photoType || video
    val progress=downloadPercent(client,id)?.let {" · $it%"}.orEmpty()
    val size=android.text.format.Formatter.formatFileSize(c,row.getLong("size"))+if(visual || audio)progress else ""
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(7.dp)
    var thumb by remember {mutableStateOf<android.graphics.Bitmap?>(null)}
    var thumbLoading by remember(id) {mutableStateOf(visual)}
    if(visual)LaunchedEffect(id){
        thumbLoading=true
        try {
            thumb=withContext(Dispatchers.IO){
                runCatching {client.thumbnail(id).let {android.graphics.BitmapFactory.decodeByteArray(it,0,it.size)}}.getOrNull()
            }
        } finally {
            thumbLoading=false
        }
    }
    val image=thumb
    val thumbAlpha by animateFloatAsState(if(image!=null)1f else 0f,tween(280),label="Thumbnail fade")
    val frame=if(wide)1.6f else if(tile)1f else thumb?.let {(it.width.toFloat()/it.height).coerceIn(.9f,1.85f)} ?: 1.55f
    Column(if(tile)Modifier.fillMaxWidth() else Modifier.width(254.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(visual){
            Box(Modifier.fillMaxWidth().aspectRatio(frame)
                .clip(shape).background(androidx.compose.ui.graphics.Color(0xff30333a))
                .thumbShimmer(thumbLoading && image==null,androidx.compose.ui.graphics.Color.White.copy(alpha=.12f))
                .combinedClickable(
                    interactionSource=remember {androidx.compose.foundation.interaction.MutableInteractionSource()},
                    indication=null,onClick=openVisual,onLongClick=hold)){
                if(image!=null)Image(image.asImageBitmap(),name,Modifier.fillMaxSize().graphicsLayer {alpha=thumbAlpha},
                    contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                if(video)Box(Modifier.align(Alignment.Center).size(46.dp)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha=.52f),androidx.compose.foundation.shape.CircleShape),
                    contentAlignment=Alignment.Center){
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.chat_play),
                        t.tr("Preview","Pratinjau"),modifier=Modifier.size(24.dp),tint=androidx.compose.ui.graphics.Color.White)
                }
                DownloadButton(row,client,Modifier.align(Alignment.TopEnd).padding(7.dp).size(40.dp)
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
        if(audio)ChatAudio(name,size,id,client){
            DownloadButton(row,client)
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
                Text(size+" · "+name.substringAfterLast('.',"FILE").uppercase().take(8)+progress,style=MaterialTheme.typography.labelSmall)
                if(!saveAllowed)Text(t.tr("View only","Lihat saja"),style=MaterialTheme.typography.labelSmall)
            }
            DownloadButton(row,client)
        }
        if(!tile && row.optString("caption").isNotBlank())ChatText(row.optString("caption"),Modifier.padding(8.dp))
        if(!visual)Text(stamp,Modifier.align(Alignment.End).padding(end=10.dp,bottom=3.dp),style=MaterialTheme.typography.labelSmall,color=ink.copy(alpha=.72f))
        if(snippet.isNotEmpty()) Text(snippet,style=MaterialTheme.typography.bodySmall,maxLines=10)
        if(message.isNotEmpty())Text(message,Modifier.padding(6.dp),style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun MediaViewer(group:List<JSONObject>,startId:String,client:RoomClient,albumPlayer:(Boolean)->Unit,close:()->Unit){
    val t=LocalStrings.current
    val pager=rememberPagerState(initialPage=group.indexOfFirst {it.getString("id")==startId}.coerceAtLeast(0)){group.size}
    val current=pager.currentPage.coerceIn(group.indices)
    DisposableEffect(Unit){
        albumPlayer(true)
        onDispose {albumPlayer(false)}
    }
    androidx.compose.ui.window.Dialog(onDismissRequest=close,
        properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        SystemBarColors(androidx.compose.ui.graphics.Color.Black)
        Surface(color=androidx.compose.ui.graphics.Color.Black,contentColor=androidx.compose.ui.graphics.Color.White){
            Column(Modifier.fillMaxSize().systemBarsPadding()){
                Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(group[current].getString("file"),Modifier.weight(1f),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if(group.size>1)Text("${current+1} / ${group.size}",Modifier.padding(horizontal=8.dp),style=MaterialTheme.typography.labelMedium)
                    val item=group[current]
                    key(item.getString("id")){
                        val percent=downloadPercent(client,item.getString("id"))
                        if(percent!=null)Text(android.text.format.Formatter.formatFileSize(LocalContext.current,item.getLong("size"))+" · $percent%",
                            style=MaterialTheme.typography.labelSmall)
                        DownloadButton(item,client)
                    }
                    TextButton(close,colors=ButtonDefaults.textButtonColors(contentColor=androidx.compose.ui.graphics.Color.White)){Text(t.tr("Done","Selesai"))}
                }
                HorizontalPager(state=pager,modifier=Modifier.weight(1f).fillMaxWidth(),key={group[it].getString("id")},
                    userScrollEnabled=group.size>1){index->
                    Box(Modifier.fillMaxSize().clipToBounds(),contentAlignment=Alignment.Center){
                        MediaPage(group[index],client,pager.settledPage==index)
                    }
                }
            }
        }
    }
}

@Composable private fun MediaPage(row:JSONObject,client:RoomClient,active:Boolean){
    val c=LocalContext.current
    val t=LocalStrings.current
    val id=row.getString("id")
    val video=row.getString("type").startsWith("video/")
    var image by remember(id){mutableStateOf<android.graphics.Bitmap?>(null)}
    var videoFile by remember(id){mutableStateOf<File?>(null)}
    var failed by remember(id){mutableStateOf(false)}
    // Never start a video or fetch a large file on an adjacent page.
    LaunchedEffect(id,active){
        if(!active || image!=null || videoFile!=null)return@LaunchedEffect
        failed=false
        try{
            if(video){
                val file=File(c.cacheDir,"chat-${java.util.UUID.randomUUID()}.preview")
                try{
                    withContext(Dispatchers.IO){
                        val job=currentCoroutineContext()
                        file.outputStream().use {output->
                            client.download(id,object:java.io.FilterOutputStream(output){
                                override fun write(bytes:ByteArray,offset:Int,length:Int){
                                    job.ensureActive()
                                    out.write(bytes,offset,length)
                                }
                            },true)
                        }
                    }
                    videoFile=file
                }finally{if(videoFile!=file)file.delete()}
            }else image=withContext(Dispatchers.IO){loadPhoto(c,client,id)}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){failed=true}
    }
    DisposableEffect(id){onDispose {videoFile?.delete()}}
    val playback=rememberVideo(videoFile?.takeIf {active && !failed}){failed=true}
    val bitmap=image
    when {
        failed->Text(t.tr("Preview unavailable","Pratinjau tidak tersedia"))
        playback!=null->ChatVideo(playback)
        bitmap!=null->ZoomPhoto(bitmap,row.getString("file"))
        else->CircularProgressIndicator(color=androidx.compose.ui.graphics.Color.White)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ZoomPhoto(image:android.graphics.Bitmap,name:String){
    var zoom by remember {mutableFloatStateOf(1f)}
    var pan by remember {mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)}
    val transform=rememberTransformableState {scale,delta,_->
        zoom=(zoom*scale).coerceIn(1f,5f)
        pan=if(zoom==1f)androidx.compose.ui.geometry.Offset.Zero else pan+delta
    }
    Image(image.asImageBitmap(),name,Modifier.fillMaxSize()
        .pointerInput(Unit){
            detectTapGestures(onDoubleTap={point->
                zoom=if(zoom>1f)1f else 2.5f
                pan=if(zoom==1f)androidx.compose.ui.geometry.Offset.Zero else
                    (androidx.compose.ui.geometry.Offset(this.size.width/2f,this.size.height/2f)-point)*zoom
            })
        }
        .transformable(transform,canPan={zoom>1f}).graphicsLayer {
            scaleX=zoom;scaleY=zoom
            val fit=minOf(this.size.width/image.width,this.size.height/image.height)
            val dx=panLimit(this.size.width,image.width*fit,zoom)
            val dy=panLimit(this.size.height,image.height*fit,zoom)
            translationX=pan.x.coerceIn(-dx,dx);translationY=pan.y.coerceIn(-dy,dy)
        },contentScale=androidx.compose.ui.layout.ContentScale.Fit)
}

internal fun panLimit(view:Float,content:Float,scale:Float)=((content*scale-view)/2f).coerceAtLeast(0f)

@Composable internal fun Modifier.thumbShimmer(active:Boolean,highlight:androidx.compose.ui.graphics.Color):Modifier {
    if(!active)return this
    val transition=rememberInfiniteTransition(label="thumbShimmer")
    val shift by transition.animateFloat(
        initialValue=-1f,
        targetValue=2f,
        animationSpec=infiniteRepeatable(tween(1350,easing=LinearEasing)),
        label="thumbShimmerShift"
    )
    return this.then(Modifier.drawWithContent {
        drawContent()
        val start=size.width*shift
        val width=size.width.coerceAtLeast(1f)
        drawRect(
            brush=androidx.compose.ui.graphics.Brush.linearGradient(
                colors=listOf(
                    androidx.compose.ui.graphics.Color.Transparent,
                    highlight,
                    androidx.compose.ui.graphics.Color.Transparent
                ),
                start=androidx.compose.ui.geometry.Offset(start,0f),
                end=androidx.compose.ui.geometry.Offset(start+width,size.height*.3f)
            )
        )
    })
}
