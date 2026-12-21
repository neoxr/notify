package com.neoxr.notify.ui

import android.media.MediaPlayer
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

private fun audioTime(ms:Int)=(ms/60000).toString()+":"+(ms/1000%60).toString().padStart(2,'0')

@Composable internal fun ChatAudio(name:String,bytes:String,file:File?,loading:Boolean,
    open:()->Unit,error:()->Unit,save:@Composable ()->Unit){
    val t=LocalStrings.current
    var expanded by remember {mutableStateOf(false)}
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
    fun seek(ratio:Float){
        position=(ratio.coerceIn(0f,1f)*duration).toInt()
        player?.seekTo(position)
    }
    @Composable
    fun Controls(large:Boolean){
        val ink=LocalContentColor.current
        Row(Modifier.fillMaxWidth().padding(6.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)){
            val pending=loading || file!=null && player==null
            IconButton({
                val audio=player
                if(audio==null)open()
                else {if(playing)audio.pause() else audio.start();playing=!playing}
            },Modifier.size(42.dp).background(ink.copy(alpha=.13f),CircleShape),enabled=!pending){
                if(pending)CircularProgressIndicator(Modifier.size(20.dp),color=ink,strokeWidth=2.dp)
                else Icon(painterResource(if(playing)R.drawable.chat_pause else R.drawable.chat_play),
                    if(playing)t.tr("Pause","Jeda") else t.tr("Play","Putar"),tint=ink)
            }
            Column(Modifier.weight(1f)){
                if(!large)Text(name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                Canvas(Modifier.fillMaxWidth().height(if(large)86.dp else 36.dp)
                    .pointerInput(duration){detectTapGestures {seek(it.x/size.width)}}
                    .pointerInput(duration){detectHorizontalDragGestures {change,_->change.consume();seek(change.position.x/size.width)}}){
                    val fraction=position.toFloat()/duration.coerceAtLeast(1)
                    val bars=(size.width/4.dp.toPx()).toInt().coerceAtLeast(1)
                    repeat(bars){i->
                        val x=(i+.5f)*size.width/bars
                        val h=size.height*(.08f+.29f*kotlin.math.abs(kotlin.math.sin(i*1.43f)*kotlin.math.cos(i*.32f)))
                        drawLine(ink.copy(alpha=if(x<size.width*fraction)1f else .37f),
                            Offset(x,center.y-h),Offset(x,center.y+h),2.4.dp.toPx(),StrokeCap.Round)
                    }
                    drawCircle(ink,4.dp.toPx(),Offset(size.width*fraction,center.y))
                }
                Text(if(duration>0)audioTime(position)+" / "+audioTime(duration) else "0:00",style=MaterialTheme.typography.labelSmall)
            }
            if(!large)save()
        }
    }
    Column {
        Controls(false)
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
            Text(bytes,Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)
            IconButton({expanded=true},Modifier.size(36.dp)){
                Icon(painterResource(R.drawable.chat_expand),t.tr("Expand","Perbesar"),Modifier.size(18.dp))
            }
        }
    }
    if(expanded)androidx.compose.ui.window.Dialog(onDismissRequest={expanded=false}){
        Surface(shape=MaterialTheme.shapes.extraLarge){
            Column(Modifier.fillMaxWidth().padding(16.dp)){
                Text(name,style=MaterialTheme.typography.titleMedium,maxLines=3,overflow=TextOverflow.Ellipsis)
                Controls(true)
                TextButton({expanded=false},Modifier.align(Alignment.End)){Text(t.tr("Done","Selesai"))}
            }
        }
    }
}
