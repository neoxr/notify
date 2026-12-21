package com.neoxr.notify.ui

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.neoxr.notify.R
import kotlinx.coroutines.delay
import java.io.File

/** Keep the decoder when switching between the inline and dialog surfaces. */
@Composable internal fun rememberVideo(file:File?,failed:()->Unit):VideoPlayback? {
    val playback=remember(file){file?.let {VideoPlayback()}}
    if(playback!=null && file!=null){
        DisposableEffect(playback){
            playback.prepare(file,failed)
            onDispose {playback.release()}
        }
        LifecycleResumeEffect(playback){
            playback.resume(true)
            onPauseOrDispose {playback.resume(false)}
        }
        LaunchedEffect(playback,playback.playing){
            while(playback.playing){playback.tick();delay(240)}
        }
    }
    return playback
}

internal class VideoPlayback {
    private val player=MediaPlayer()
    private var target:Surface?=null
    private var foreground=false
    private var requested=true
    private var released=false
    var ready by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var ratio by mutableFloatStateOf(16f/9f)
        private set
    var position by mutableIntStateOf(0)
        private set
    var duration by mutableIntStateOf(0)
        private set

    fun prepare(file:File,failed:()->Unit){
        player.setOnVideoSizeChangedListener {_,w,h->if(w>0 && h>0)ratio=w.toFloat()/h}
        player.setOnErrorListener {_,_,_->ready=false;playing=false;failed();true}
        player.setOnPreparedListener {
            if(released)return@setOnPreparedListener
            duration=it.duration.coerceAtLeast(1)
            ready=true
            sync()
        }
        player.setOnCompletionListener {requested=false;playing=false;position=0;it.seekTo(0)}
        runCatching {
            file.inputStream().use {player.setDataSource(it.fd)}
            player.prepareAsync()
        }.onFailure {failed()}
    }
    fun attach(surface:Surface){
        if(released)return
        target=surface
        player.setSurface(surface)
        if(ready && !requested)player.seekTo(position)
        sync()
    }
    fun detach(surface:Surface){
        if(target===surface && !released){
            target=null
            sync()
            player.setSurface(null)
        }
        surface.release()
    }
    fun resume(active:Boolean){foreground=active;sync()}
    fun toggle(){requested=!requested;sync()}
    fun seek(ms:Int){if(ready){position=ms;player.seekTo(ms)}}
    fun tick(){if(ready && playing)position=player.currentPosition}
    private fun sync(){
        if(!ready || released)return
        val play=foreground && requested && target!=null
        if(play==playing)return
        if(play)player.start() else player.pause()
        playing=play
    }
    fun release(){released=true;ready=false;playing=false;player.release()}
}

@Composable internal fun ChatVideo(playback:VideoPlayback,inline:Boolean=false){
    val t=LocalStrings.current
    var output by remember {mutableStateOf<Surface?>(null)}
    DisposableEffect(playback){
        onDispose {output?.let(playback::detach);output=null}
    }
    Box(Modifier.fillMaxSize().clipToBounds().background(Color.Black)){
        BoxWithConstraints(Modifier.fillMaxSize().padding(bottom=if(inline)0.dp else 48.dp),contentAlignment=Alignment.Center){
            val ratio=playback.ratio
            val frame=when {
                !inline -> Modifier.aspectRatio(ratio)
                ratio>maxWidth/maxHeight -> Modifier.requiredSize(maxHeight*ratio,maxHeight)
                else -> Modifier.requiredSize(maxWidth,maxWidth/ratio)
            }
            AndroidView(factory={context->TextureView(context).apply {
                surfaceTextureListener=object:TextureView.SurfaceTextureListener{
                    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int){
                        output=Surface(texture).also(playback::attach)
                    }
                    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int)=Unit
                    override fun onSurfaceTextureUpdated(texture:SurfaceTexture)=Unit
                    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean {
                        output?.let(playback::detach);output=null
                        return true
                    }
                }
            }},modifier=frame)
            if(!playback.ready)CircularProgressIndicator(Modifier.size(26.dp),color=Color.White)
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha=.44f)).padding(end=12.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(playback::toggle,enabled=playback.ready){
                Icon(painterResource(if(playback.playing)R.drawable.chat_pause else R.drawable.chat_play),
                    if(playback.playing)t.tr("Pause","Jeda") else t.tr("Play","Putar"),tint=Color.White)
            }
            Slider(playback.position.toFloat(),{playback.seek(it.toInt())},Modifier.weight(1f),
                valueRange=0f..playback.duration.coerceAtLeast(1).toFloat(),enabled=playback.ready,
                colors=SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color.White,inactiveTrackColor=Color.DarkGray))
        }
    }
}
