package com.neoxr.notify.ui

import android.media.MediaPlayer
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.neoxr.notify.R
import kotlinx.coroutines.delay
import java.io.File

internal fun audioTime(ms:Int):String {
    val seconds=ms.coerceAtLeast(0)/1000
    val minutes=seconds/60
    val prefix=if(minutes<60)minutes.toString() else "${minutes/60}:"+(minutes%60).toString().padStart(2,'0')
    return prefix+":"+(seconds%60).toString().padStart(2,'0')
}

@Composable internal fun ChatAudio(name:String,bytes:String,file:File?,loading:Boolean,
    open:()->Unit,error:()->Unit,save:@Composable ()->Unit){
    val t=LocalStrings.current
    var player by remember {mutableStateOf<MediaPlayer?>(null)}
    var playing by remember {mutableStateOf(false)}
    var resumed by remember {mutableStateOf(false)}
    var position by remember {mutableIntStateOf(0)}
    var duration by remember {mutableIntStateOf(0)}
    LifecycleResumeEffect(Unit){
        resumed=true
        onPauseOrDispose {resumed=false;player?.pause();playing=false}
    }
    DisposableEffect(file){
        duration=0
        position=0
        val audio=file?.let {MediaPlayer()}
        if(audio!=null){
            audio.setOnPreparedListener {
                duration=it.duration.coerceAtLeast(0)
                player=it
                if(resumed){it.start();playing=true}
            }
            audio.setOnCompletionListener {playing=false;position=0;it.seekTo(0)}
            audio.setOnErrorListener {_,_,_->player=null;playing=false;error();true}
            runCatching {audio.setDataSource(file.path);audio.prepareAsync()}.onFailure {error()}
        }
        onDispose {player=null;playing=false;audio?.release()}
    }
    LaunchedEffect(playing){
        while(playing){
            position=player?.currentPosition ?: 0
            delay(200)
        }
    }
    val ink=LocalContentColor.current
    val pending=loading || file!=null && player==null
    var scrub by remember(file){mutableStateOf<Float?>(null)}
    fun seek(ratio:Float){
        val audio=player ?: return
        position=(ratio.coerceIn(0f,1f)*duration).toInt()
        audio.seekTo(position)
    }
    val progress=position.toFloat()/duration.coerceAtLeast(1)
    val animated by animateFloatAsState(progress,tween(if(playing)190 else 0,easing=LinearEasing),label="Audio progress")
    val ext=name.substringAfterLast('.',"").uppercase().takeIf {it.length in 1..6}
    Column(Modifier.fillMaxWidth().background(ink.copy(alpha=.065f),RoundedCornerShape(17.dp))
        .padding(start=12.dp,end=8.dp,top=6.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                Text(name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                Text(listOfNotNull(ext,bytes).joinToString("  ·  "),color=ink.copy(alpha=.78f),
                    style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            save()
        }
        Row(Modifier.fillMaxWidth().padding(end=5.dp),verticalAlignment=Alignment.Top,
            horizontalArrangement=Arrangement.spacedBy(12.dp)){
            IconButton({
                val audio=player
                if(audio==null)open()
                else {if(playing)audio.pause() else audio.start();playing=!playing}
            },Modifier.size(48.dp).background(ink,CircleShape),enabled=!pending){
                val contrast=ink.foreground()
                if(pending)CircularProgressIndicator(Modifier.size(21.dp),color=contrast,strokeWidth=2.dp)
                else Icon(painterResource(if(playing)R.drawable.chat_pause else R.drawable.chat_play),
                    if(playing)t.tr("Pause","Jeda") else t.tr("Play","Putar"),Modifier.size(26.dp),tint=contrast)
            }
            Column(Modifier.weight(1f)){
                val seekable=if(duration>0)Modifier
                    .progressSemantics(scrub ?: progress)
                    .semantics {setProgress {seek(it);true}}
                    .pointerInput(duration){detectTapGestures {seek(it.x/size.width)}}
                    .pointerInput(duration){
                        detectHorizontalDragGestures(
                            onDragStart={scrub=(it.x/size.width).coerceIn(0f,1f)},
                            onDragCancel={scrub=null},
                            onDragEnd={scrub?.let(::seek);scrub=null}
                        ){change,_->change.consume();scrub=(change.position.x/size.width).coerceIn(0f,1f)}
                    } else Modifier
                Canvas(Modifier.fillMaxWidth().height(44.dp).then(seekable)){
                    val inset=4.dp.toPx()
                    val span=(size.width-2*inset).coerceAtLeast(1f)
                    val head=inset+span*(scrub ?: animated).coerceIn(0f,1f)
                    val bars=(span/4.5.dp.toPx()).toInt().coerceAtLeast(2)
                    repeat(bars){i->
                        val x=inset+i*span/(bars-1)
                        val h=size.height*(.06f+.30f*kotlin.math.abs(kotlin.math.sin(i*1.43f)*kotlin.math.cos(i*.32f)))
                        drawLine(ink.copy(alpha=if(x<=head && duration>0)1f else .36f),
                            Offset(x,center.y-h),Offset(x,center.y+h),2.6.dp.toPx(),StrokeCap.Round)
                    }
                    if(duration>0)drawCircle(ink,inset,Offset(head,center.y))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(audioTime(scrub?.let {(it*duration).toInt()} ?: position),style=MaterialTheme.typography.labelSmall)
                    Text(if(duration>0)audioTime(duration) else "–:––",color=ink.copy(alpha=.78f),style=MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
