package com.neoxr.notify.ui

import android.Manifest.permission.*
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.neoxr.notify.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Recent(val uri:Uri,val video:Boolean,val id:Long)

private fun recentMedia(c:Context):List<Recent> {
    val result=mutableListOf<Recent>()
    val media=MediaStore.Files.FileColumns.MEDIA_TYPE
    val image=MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    val video=MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
    val order=MediaStore.MediaColumns.DATE_ADDED+" DESC, _id DESC"
    c.contentResolver.query(MediaStore.Files.getContentUri("external"),arrayOf("_id",media),
        "$media IN ($image,$video) AND _size>0",null,order)?.use {cursor->
        while(cursor.moveToNext()){
            val movie=cursor.getInt(1)==video
            val id=cursor.getLong(0)
            val base=if(movie)MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            result+=Recent(ContentUris.withAppendedId(base,id),movie,id)
        }
    }
    return result
}

@Suppress("DEPRECATION")
private fun thumbnail(c:Context,item:Recent):Bitmap? {
    val resolver=c.contentResolver
    return when {
        Build.VERSION.SDK_INT>=29->resolver.loadThumbnail(item.uri,android.util.Size(240,240),null)
        item.video->MediaStore.Video.Thumbnails.getThumbnail(resolver,item.id,MediaStore.Video.Thumbnails.MICRO_KIND,null)
        else->MediaStore.Images.Thumbnails.getThumbnail(resolver,item.id,MediaStore.Images.Thumbnails.MICRO_KIND,null)
    }
}

@OptIn(ExperimentalMaterial3Api::class,ExperimentalFoundationApi::class)
@UnstableApi
@Composable internal fun RecentMediaSheet(dismiss:()->Unit,browse:()->Unit,send:(String,List<Uri>,Boolean)->Unit){
    val t=LocalStrings.current
    val context=LocalContext.current
    val colors=MaterialTheme.colorScheme
    val permissions=remember {when {
        Build.VERSION.SDK_INT>=34->arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO,READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT>=33->arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO)
        else->arrayOf(READ_EXTERNAL_STORAGE)
    }}
    fun granted()=permissions.any {context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}
    var allowed by remember {mutableStateOf(granted())}
    val access=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){allowed=granted()}
    val selected=remember {mutableStateListOf<Uri>()}
    var caption by remember {mutableStateOf("")}
    var viewOnly by remember {mutableStateOf(false)}
    var preview by remember {mutableStateOf<Recent?>(null)}
    var recent by remember(allowed){mutableStateOf<List<Recent>?>(null)}
    LaunchedEffect(allowed){
        if(allowed)recent=withContext(Dispatchers.IO){runCatching {recentMedia(context)}.getOrDefault(emptyList())}
    }
    preview?.let {item->
        androidx.compose.ui.window.Dialog(onDismissRequest={preview=null},
            properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
            var full by remember(item){mutableStateOf<Bitmap?>(null)}
            var edited by remember(item){mutableStateOf(false)}
            val undoStack=remember(item){mutableStateListOf<Bitmap>()}
            var tool by remember(item){mutableStateOf(EditTool.None)}
            var drawColor by remember(item){mutableStateOf(Color.Red)}
            var liveStroke by remember(item){mutableStateOf<List<Offset>>(emptyList())}
            var cropLeft by remember(item){mutableFloatStateOf(0.1f)}
            var cropTop by remember(item){mutableFloatStateOf(0.1f)}
            var cropRight by remember(item){mutableFloatStateOf(0.9f)}
            var cropBottom by remember(item){mutableFloatStateOf(0.9f)}
            var canvasSize by remember(item){mutableStateOf(IntSize.Zero)}
            var videoFailed by remember(item){mutableStateOf(false)}
            var trimStart by remember(item){mutableFloatStateOf(0f)}
            var trimEnd by remember(item){mutableFloatStateOf(0f)}
            var trimBusy by remember(item){mutableStateOf(false)}
            var trimFailed by remember(item){mutableStateOf(false)}
            val trimScope= rememberCoroutineScope()
            val playback=if(item.video)rememberVideo(context,item.uri){videoFailed=true} else null
            LaunchedEffect(playback?.duration){
                val duration=playback?.duration?.toFloat() ?: 0f
                if(duration>0f){trimStart=0f;trimEnd=duration}
            }
            if(!item.video)LaunchedEffect(item){
                full=withContext(Dispatchers.IO){
                    runCatching {
                        context.contentResolver.openInputStream(item.uri)?.use {android.graphics.BitmapFactory.decodeStream(it)}
                    }.getOrNull()
                }
            }
            fun pushEdit(next:Bitmap) {
                full?.let {undoStack.add(it)}
                full=next
                edited=true
            }
            val editColors=listOf(Color.White,Color(0xFFFF3B30),Color(0xFFFFCC00),Color(0xFF34C759),Color(0xFF007AFF),Color.Black)
            Surface(color=Color.Black,contentColor=Color.White){
                Column(Modifier.fillMaxSize().systemBarsPadding()){
                    Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        IconButton({preview=null}){Icon(painterResource(R.drawable.chat_cancel),t.tr("Close","Tutup"),tint=Color.White)}
                        if(selected.isNotEmpty()){
                            Text(t.tr("${selected.size} selected","${selected.size} dipilih"),
                                color=Color.White.copy(alpha=.9f),style=MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.weight(1f))
                        if(!item.video && full!=null){
                            val activeBg=colors.tertiary
                            val idleTint=Color.White
                            IconButton({
                                tool=if(tool==EditTool.Crop) EditTool.None else {
                                    cropLeft=0.1f;cropTop=0.1f;cropRight=0.9f;cropBottom=0.9f
                                    EditTool.Crop
                                }
                            },Modifier.background(if(tool==EditTool.Crop) activeBg else Color.Transparent,CircleShape)){
                                Icon(painterResource(R.drawable.chat_crop),t.tr("Crop","Potong"),Modifier.size(20.dp),
                                    tint=if(tool==EditTool.Crop) colors.onTertiary else idleTint)
                            }
                            IconButton({
                                tool=if(tool==EditTool.Draw) EditTool.None else EditTool.Draw
                            },Modifier.background(if(tool==EditTool.Draw) activeBg else Color.Transparent,CircleShape)){
                                Icon(painterResource(R.drawable.chat_draw),t.tr("Draw","Coretan"),Modifier.size(20.dp),
                                    tint=if(tool==EditTool.Draw) colors.onTertiary else idleTint)
                            }
                            IconButton({
                                tool=if(tool==EditTool.Censor) EditTool.None else EditTool.Censor
                            },Modifier.background(if(tool==EditTool.Censor) activeBg else Color.Transparent,CircleShape)){
                                Icon(painterResource(R.drawable.chat_censor),t.tr("Censor","Sensor"),Modifier.size(20.dp),
                                    tint=if(tool==EditTool.Censor) colors.onTertiary else idleTint)
                            }
                            IconButton({
                                full?.let {pushEdit(rotateBitmap(it,90f))}
                                tool=EditTool.None
                            }){
                                Icon(painterResource(R.drawable.chat_rotate),t.tr("Rotate","Putar"),Modifier.size(20.dp),tint=idleTint)
                            }
                        }
                    }
                    AnimatedVisibility(visible=!item.video && full!=null && (tool!=EditTool.None || undoStack.isNotEmpty()),
                        enter=expandVertically(tween(200,easing=FastOutSlowInEasing))+fadeIn(tween(180)),
                        exit=shrinkVertically(tween(160))+fadeOut(tween(140))){
                        Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha=.72f)).padding(horizontal=14.dp,vertical=8.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            if(tool==EditTool.Draw){
                                editColors.forEach {swatch->
                                    val chosen=drawColor==swatch
                                    Box(Modifier.size(if(chosen)26.dp else 22.dp).clip(CircleShape).background(swatch)
                                        .border(if(chosen)2.dp else 1.dp,Color.White,CircleShape)
                                        .clickable {drawColor=swatch})
                                }
                            } else if(tool==EditTool.Crop){
                                Text(t.tr("Drag to crop","Seret untuk memotong"),style=MaterialTheme.typography.labelMedium,color=Color.White.copy(alpha=.85f))
                                Spacer(Modifier.weight(1f))
                                TextButton({tool=EditTool.None}){Text(t.tr("Cancel","Batal"),color=Color.White)}
                                TextButton({
                                    full?.let {pushEdit(cropBitmap(it,cropLeft,cropTop,cropRight,cropBottom))}
                                    tool=EditTool.None
                                }){Text(t.tr("Apply","Terapkan"),color=colors.tertiary)}
                            } else if(tool==EditTool.Censor){
                                Text(t.tr("Brush to censor","Usap untuk sensor"),style=MaterialTheme.typography.labelMedium,color=Color.White.copy(alpha=.85f))
                            }
                            if(tool!=EditTool.Crop && undoStack.isNotEmpty()){
                                Spacer(Modifier.weight(1f))
                                TextButton({
                                    full=undoStack.removeAt(undoStack.lastIndex)
                                    if(undoStack.isEmpty()) edited=false
                                }){Text(t.tr("Undo","Urungkan"),color=Color.White)}
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged {canvasSize=it},contentAlignment=Alignment.Center){
                        when {
                            item.video && playback!=null && !videoFailed -> ChatVideo(playback)
                            item.video && videoFailed -> Text(t.tr("Preview unavailable","Pratinjau tidak tersedia"),color=Color.White)
                            full!=null -> {
                                val bmp=full!!
                                val aspect=bmp.width.toFloat()/bmp.height.coerceAtLeast(1)
                                Box(Modifier.aspectRatio(aspect).fillMaxSize().pointerInput(tool,drawColor,bmp){
                                    if(tool==EditTool.None) return@pointerInput
                                    var cropStart=Offset.Zero
                                    var cropStartPosition=Offset.Zero
                                    var cropDragMode=0 // 0=new, 1=move, 2=left, 3=top, 4=right, 5=bottom
                                    var initialCropLeft=0f
                                    var initialCropTop=0f
                                    var initialCropRight=0f
                                    var initialCropBottom=0f
                                    detectDragGestures(
                                        onDragStart={pos->
                                            if(size.width<=0 || size.height<=0) return@detectDragGestures
                                            val norm=Offset((pos.x/size.width).coerceIn(0f,1f),(pos.y/size.height).coerceIn(0f,1f))
                                            if(tool==EditTool.Crop){
                                                cropStart=norm
                                                cropStartPosition=pos
                                                initialCropLeft=cropLeft
                                                initialCropTop=cropTop
                                                initialCropRight=cropRight
                                                initialCropBottom=cropBottom
                                                val edgeX=18.dp.toPx()/size.width
                                                val edgeY=18.dp.toPx()/size.height
                                                cropDragMode=when {
                                                    kotlin.math.abs(norm.x-cropLeft)<=edgeX && norm.y in (cropTop-edgeY)..(cropBottom+edgeY)->2
                                                    kotlin.math.abs(norm.y-cropTop)<=edgeY && norm.x in (cropLeft-edgeX)..(cropRight+edgeX)->3
                                                    kotlin.math.abs(norm.x-cropRight)<=edgeX && norm.y in (cropTop-edgeY)..(cropBottom+edgeY)->4
                                                    kotlin.math.abs(norm.y-cropBottom)<=edgeY && norm.x in (cropLeft-edgeX)..(cropRight+edgeX)->5
                                                    norm.x in cropLeft..cropRight && norm.y in cropTop..cropBottom->1
                                                    else->0
                                                }
                                                if(cropDragMode==0){
                                                    cropLeft=norm.x;cropTop=norm.y;cropRight=norm.x;cropBottom=norm.y
                                                }
                                            } else {
                                                liveStroke=listOf(norm)
                                            }
                                        },
                                        onDrag={change,_->
                                            change.consume()
                                            if(size.width<=0 || size.height<=0) return@detectDragGestures
                                            val norm=Offset((change.position.x/size.width).coerceIn(0f,1f),(change.position.y/size.height).coerceIn(0f,1f))
                                            if(tool==EditTool.Crop){
                                                val dx=(change.position.x-cropStartPosition.x)/size.width
                                                val dy=(change.position.y-cropStartPosition.y)/size.height
                                                when(cropDragMode){
                                                    1->{
                                                        val width=initialCropRight-initialCropLeft
                                                        val height=initialCropBottom-initialCropTop
                                                        val left=(initialCropLeft+dx).coerceIn(0f,1f-width)
                                                        val top=(initialCropTop+dy).coerceIn(0f,1f-height)
                                                        cropLeft=left;cropTop=top;cropRight=left+width;cropBottom=top+height
                                                    }
                                                    2->cropLeft=(initialCropLeft+dx).coerceIn(0f,initialCropRight-0.03f)
                                                    3->cropTop=(initialCropTop+dy).coerceIn(0f,initialCropBottom-0.03f)
                                                    4->cropRight=(initialCropRight+dx).coerceIn(initialCropLeft+0.03f,1f)
                                                    5->cropBottom=(initialCropBottom+dy).coerceIn(initialCropTop+0.03f,1f)
                                                    else->{
                                                        cropLeft=minOf(cropStart.x,norm.x);cropTop=minOf(cropStart.y,norm.y)
                                                        cropRight=maxOf(cropStart.x,norm.x);cropBottom=maxOf(cropStart.y,norm.y)
                                                    }
                                                }
                                            } else {
                                                liveStroke=liveStroke+norm
                                            }
                                        },
                                        onDragEnd={
                                            if(tool==EditTool.Draw && liveStroke.isNotEmpty()){
                                                pushEdit(applyDrawStroke(bmp,liveStroke,drawColor.toArgb()))
                                                liveStroke=emptyList()
                                            } else if(tool==EditTool.Censor && liveStroke.isNotEmpty()){
                                                pushEdit(applyCensorStrokes(bmp,liveStroke))
                                                liveStroke=emptyList()
                                            }
                                        },
                                        onDragCancel={liveStroke=emptyList()}
                                    )
                                }){
                                    Image(bmp.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                                    if(tool==EditTool.Crop){
                                        Canvas(Modifier.fillMaxSize()){
                                            val l=cropLeft*size.width
                                            val top=cropTop*size.height
                                            val r=cropRight*size.width
                                            val b=cropBottom*size.height
                                            val shade=Color.Black.copy(alpha=.55f)
                                            drawRect(shade,Offset.Zero,Size(size.width,top))
                                            drawRect(shade,Offset(0f,b),Size(size.width,size.height-b))
                                            drawRect(shade,Offset(0f,top),Size(l,b-top))
                                            drawRect(shade,Offset(r,top),Size(size.width-r,b-top))
                                            drawRect(Color.White,Offset(l,top),Size((r-l).coerceAtLeast(1f),(b-top).coerceAtLeast(1f)),style=Stroke(width=2.dp.toPx()))
                                            val handle=7.dp.toPx()
                                            val midX=(l+r)/2f;val midY=(top+b)/2f
                                            listOf(Offset(l,midY),Offset(midX,top),Offset(r,midY),Offset(midX,b)).forEach {p->
                                                drawCircle(Color.White,handle,p)
                                                drawCircle(Color.Black,handle*.45f,p)
                                            }
                                        }
                                    } else if(liveStroke.isNotEmpty()){
                                        Canvas(Modifier.fillMaxSize()){
                                            val path=Path().apply {
                                                moveTo(liveStroke.first().x*size.width,liveStroke.first().y*size.height)
                                                for(i in 1 until liveStroke.size) lineTo(liveStroke[i].x*size.width,liveStroke[i].y*size.height)
                                            }
                                            drawPath(path,
                                                color=if(tool==EditTool.Censor) Color.White.copy(alpha=.65f) else drawColor,
                                                style=Stroke(width=if(tool==EditTool.Censor) 22.dp.toPx() else 5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
                                        }
                                    }
                                }
                            }
                            else -> CircularProgressIndicator(color=Color.White)
                        }
                    }
                    if(item.video && playback?.ready==true){
                        Column(Modifier.fillMaxWidth().background(Color.Black).padding(horizontal=16.dp,vertical=6.dp),
                            verticalArrangement=Arrangement.spacedBy(2.dp)){
                            val duration=playback.duration.toFloat()
                            val canTrim=duration>=5000f
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Text(t.tr("Trim video","Potong video"),style=MaterialTheme.typography.labelMedium,color=Color.White)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "${(trimStart/1000f).toInt()}s – ${(trimEnd/1000f).toInt()}s  ·  min. 5s",
                                    style=MaterialTheme.typography.labelSmall,color=Color.White.copy(alpha=.8f)
                                )
                            }
                            if(canTrim){
                                RangeSlider(
                                    value=trimStart.coerceIn(0f,duration)..trimEnd.coerceIn(0f,duration),
                                    onValueChange={range->
                                        // Keep the opposite handle fixed while enforcing a 5-second selection.
                                        // Comparing both deltas avoids misidentifying the active handle due to float rounding.
                                        val minLength=5000f
                                        val startDelta=kotlin.math.abs(range.start-trimStart)
                                        val endDelta=kotlin.math.abs(range.endInclusive-trimEnd)
                                        if(startDelta>=endDelta){
                                            trimStart=range.start.coerceIn(0f,(trimEnd-minLength).coerceAtLeast(0f))
                                        } else {
                                            trimEnd=range.endInclusive.coerceIn((trimStart+minLength).coerceAtMost(duration),duration)
                                        }
                                    },
                                    valueRange=0f..duration,
                                    enabled=canTrim && !trimBusy,
                                    colors=SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=colors.tertiary,inactiveTrackColor=Color.DarkGray)
                                )
                            } else {
                                Text(t.tr("This video is already 5 seconds or shorter; trimming is disabled.",
                                    "Video ini sudah 5 detik atau kurang; pemotongan dinonaktifkan."),
                                    style=MaterialTheme.typography.labelSmall,color=Color.White.copy(alpha=.75f))
                            }
                            if(trimFailed) Text(t.tr("Could not trim this video","Video gagal dipotong"),
                                color=Color(0xFFFF6B6B),style=MaterialTheme.typography.labelSmall)
                            if(trimBusy) LinearProgressIndicator(Modifier.fillMaxWidth(),color=colors.tertiary)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        val idx=selected.indexOf(item.uri)
                        TextButton({if(idx<0)selected.add(item.uri) else selected.remove(item.uri)}){
                            Text(if(idx>=0)t.tr("Selected (${idx+1})","Dipilih (${idx+1})") else t.tr("Select","Pilih"),color=colors.tertiary)
                        }
                        Spacer(Modifier.weight(1f))
                        FilledIconButton({viewOnly=!viewOnly},shape=CircleShape,
                            colors=IconButtonDefaults.filledIconButtonColors(
                                containerColor=if(viewOnly)colors.tertiary else colors.secondaryContainer,
                                contentColor=if(viewOnly)colors.onTertiary else colors.onSecondaryContainer)){
                            Icon(painterResource(R.drawable.chat_eye),t.tr("View only","Lihat saja"),Modifier.size(20.dp))
                        }
                        FilledIconButton({
                            if(item.video && (playback?.duration ?: 0) > 5000 && playback != null && (trimStart>0f || trimEnd<playback.duration.toFloat())){
                                trimBusy=true
                                trimFailed=false
                                trimScope.launch {
                                    try {
                                        val trimmed=trimVideo(context,item.uri,trimStart.toLong(),trimEnd.toLong())
                                        preview=null
                                        send(caption.trim(),listOf(trimmed),!viewOnly)
                                    } catch(e:Exception) {
                                        if(e is kotlinx.coroutines.CancellationException) throw e
                                        android.util.Log.e("VideoTrim","trim failed",e)
                                        trimFailed=true
                                    } finally {trimBusy=false}
                                }
                            } else {
                                val editedUri=if(edited && full!=null) runCatching {saveEditedBitmap(context,full!!)}.getOrNull() else null
                                val targets=when {
                                    selected.isEmpty() -> listOf(editedUri ?: item.uri)
                                    editedUri!=null -> selected.map {if(it==item.uri) editedUri else it}.let {if(item.uri in selected) it else it+editedUri}
                                    else -> selected.toList()
                                }
                                preview=null
                                send(caption.trim(),targets,!viewOnly)
                            }
                        },enabled=!trimBusy,shape=CircleShape,
                            colors=IconButtonDefaults.filledIconButtonColors(containerColor=colors.tertiary,contentColor=colors.onTertiary)){
                            Icon(painterResource(R.drawable.chat_plane),t.tr("Send","Kirim"),Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
    ModalBottomSheet(onDismissRequest=dismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(t.tr("Recent media","Media terbaru"),style=MaterialTheme.typography.titleMedium)
                    AnimatedVisibility(visible=selected.isNotEmpty(),
                        enter=expandVertically(tween(200,easing=FastOutSlowInEasing))+fadeIn(tween(180)),
                        exit=shrinkVertically(tween(160))+fadeOut(tween(140))){
                        Text(t.tr("${selected.size} selected","${selected.size} dipilih"),
                            color=colors.tertiary,style=MaterialTheme.typography.labelMedium)
                    }
                }
                TextButton(onClick=browse){Text(t.tr("Gallery","Galeri"))}
            }
            when{
                !allowed->{
                    Text(t.tr("Allow access to show recent photos and videos here, or choose from Gallery.",
                        "Izinkan akses agar foto dan video terbaru tampil di sini, atau pilih dari Galeri."))
                    OutlinedButton({access.launch(permissions)}){Text(t.tr("Allow access","Izinkan akses"))}
                }
                recent==null->CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                recent.isNullOrEmpty()->Text(t.tr("No recent media","Belum ada media terbaru"))
                else->LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f,fill=false).heightIn(max=480.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    items(recent.orEmpty(),key={it.uri.toString()}){item->
                        var bitmap by remember(item){mutableStateOf<Bitmap?>(null)}
                        LaunchedEffect(item){
                            bitmap=withContext(Dispatchers.IO){runCatching {thumbnail(context,item)}.getOrNull()}
                        }
                        val index=selected.indexOf(item.uri)
                        Box(Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.small)
                            .background(colors.secondaryContainer)
                            .combinedClickable(
                                onClick={if(index<0)selected.add(item.uri) else selected.remove(item.uri)},
                                onLongClick={preview=item})){
                            bitmap?.let {Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
                            if(item.video || bitmap==null)Icon(painterResource(if(item.video)R.drawable.chat_play else R.drawable.chat_image),
                                if(item.video)"Video" else t.tr("Photo","Foto"),Modifier.align(Alignment.Center).background(Color.Black.copy(.4f),CircleShape).padding(5.dp),tint=Color.White)
                            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(.48f)))))
                            Box(Modifier.align(Alignment.BottomEnd).clickable {preview=item}.padding(6.dp)){
                                Icon(painterResource(R.drawable.chat_expand),t.tr("Preview","Pratinjau"),Modifier.size(16.dp),tint=Color.White)
                            }
                            if(index>=0)Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(26.dp)
                                .background(colors.tertiary,CircleShape),contentAlignment=Alignment.Center){
                                Text((index+1).toString(),color=colors.onTertiary,style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(visible=selected.isNotEmpty(),
                enter=expandVertically(tween(240,easing=FastOutSlowInEasing))+fadeIn(tween(220)),
                exit=shrinkVertically(tween(180,easing=FastOutSlowInEasing))+fadeOut(tween(160))){
                var focused by remember {mutableStateOf(false)}
                val fill by animateColorAsState(
                    if(focused)lerp(colors.surface,colors.onSurface,.055f) else colors.surface,
                    animationSpec=tween(200),label="caption")
                Row(Modifier.fillMaxWidth().background(fill,RoundedCornerShape(28.dp)).padding(5.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    BasicTextField(caption,{caption=it.take(512)},
                        Modifier.weight(1f).onFocusChanged {focused=it.isFocused}.padding(start=12.dp,top=9.dp,bottom=9.dp),
                        textStyle=MaterialTheme.typography.bodyLarge.copy(color=colors.onSurface),
                        cursorBrush=SolidColor(colors.onSurface),maxLines=4,
                        decorationBox={inner->Box {
                            if(caption.isEmpty())Text(t.tr("Caption (optional)","Keterangan (opsional)"),color=colors.onSurfaceVariant)
                            inner()
                        }})
                    FilledIconButton({viewOnly=!viewOnly},shape=CircleShape,
                        colors=IconButtonDefaults.filledIconButtonColors(
                            containerColor=if(viewOnly)colors.tertiary else colors.secondaryContainer,
                            contentColor=if(viewOnly)colors.onTertiary else colors.onSecondaryContainer)){
                        Icon(painterResource(R.drawable.chat_eye),t.tr("View only","Lihat saja"),Modifier.size(20.dp))
                    }
                    FilledIconButton({send(caption.trim(),selected.toList(),!viewOnly)},shape=CircleShape,
                        colors=IconButtonDefaults.filledIconButtonColors(containerColor=colors.tertiary,contentColor=colors.onTertiary)){
                        Icon(painterResource(R.drawable.chat_plane),t.tr("Send","Kirim")+" · "+selected.size,Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
