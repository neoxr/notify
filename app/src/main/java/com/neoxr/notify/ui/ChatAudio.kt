package com.neoxr.notify.ui

import com.neoxr.notify.server.RoomAudio
import com.neoxr.notify.server.RoomClient
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.*
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.draw.clip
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
import com.neoxr.notify.R

internal fun audioTime(ms:Int):String {
    val seconds=ms.coerceAtLeast(0)/1000
    val minutes=seconds/60
    val prefix=if(minutes<60)minutes.toString() else "${minutes/60}:"+(minutes%60).toString().padStart(2,'0')
    return prefix+":"+(seconds%60).toString().padStart(2,'0')
}

@Composable internal fun AudioMiniPlayer(){
    val track by RoomAudio.track.collectAsStateWithLifecycle()
    val item=track?.takeIf {it.background} ?: return
    val t=LocalStrings.current
    Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh){
        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(RoomAudio::toggle,enabled=!item.loading){
                if(item.loading)CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
                else Icon(painterResource(if(item.playing)R.drawable.chat_pause else R.drawable.chat_play),
                    if(item.playing)t.tr("Pause","Jeda") else t.tr("Play","Putar"))
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                Text(item.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress={item.position.toFloat()/item.duration.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
            }
            Text(audioTime(item.position),Modifier.padding(start=8.dp),style=MaterialTheme.typography.labelSmall)
            IconButton(RoomAudio::close){Icon(painterResource(R.drawable.chat_cancel),t.tr("Close","Tutup"))}
        }
    }
}

@Composable internal fun ChatAudio(name:String,bytes:String,id:String,client:RoomClient,save:@Composable ()->Unit){
    val t=LocalStrings.current
    val context=LocalContext.current
    val track by remember(id){RoomAudio.track.map {it?.takeIf {audio->audio.id==id}}.distinctUntilChanged()}
        .collectAsStateWithLifecycle(initialValue=null)
    val background=track?.background==true
    val playing=!background && track?.playing==true
    val position=track?.position ?: 0
    val duration=track?.duration ?: 0
    val ink=LocalContentColor.current
    val pending=track?.loading==true
    var scrub by remember(id){mutableStateOf<Float?>(null)}
    fun seek(ratio:Float)=RoomAudio.seek(id,(ratio.coerceIn(0f,1f)*duration).toInt())
    val progress=position.toFloat()/duration.coerceAtLeast(1)
    val animated by animateFloatAsState(progress,tween(if(playing)190 else 0,easing=LinearEasing),label="Audio progress")
    val ext=name.substringAfterLast('.',"").uppercase().takeIf {it.length in 1..6}
    Column(Modifier.fillMaxWidth().background(ink.copy(alpha=.065f),RoundedCornerShape(7.dp))
        .clip(RoundedCornerShape(7.dp)).thumbShimmer(pending,ink.copy(alpha=.14f))
        .padding(start=12.dp,end=8.dp,top=6.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                Text(name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                Text(listOfNotNull(ext,bytes).joinToString("  ·  "),color=ink.copy(alpha=.78f),
                    style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            IconButton({RoomAudio.play(context,client,id,name,background=true)},Modifier.size(36.dp)){
                Icon(painterResource(R.drawable.chat_background_audio),t.tr("Play in background","Putar di latar belakang"),
                    Modifier.size(21.dp),tint=ink.copy(alpha=if(background)1f else .7f))
            }
            save()
        }
        Row(Modifier.fillMaxWidth().padding(end=5.dp),verticalAlignment=Alignment.Top,
            horizontalArrangement=Arrangement.spacedBy(12.dp)){
            IconButton({
                RoomAudio.play(context,client,id,name)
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
