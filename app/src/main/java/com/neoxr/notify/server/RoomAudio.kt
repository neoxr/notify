package com.neoxr.notify.server

import android.content.Context
import android.media.*
import java.io.File
import java.io.FilterOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class Track(val id:String,val name:String,val loading:Boolean=true,
    val playing:Boolean=false,val position:Int=0,val duration:Int=0,val background:Boolean=false)

// All player calls are serialized on Main. Only the transfer runs on IO.
internal object RoomAudio {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val current=MutableStateFlow<Track?>(null)
    val track=current.asStateFlow()
    private var player:MediaPlayer?=null
    private var load:Job?=null
    private var clock:Job?=null
    private var owner:RoomClient?=null
    private var file:File?=null
    private var manager:AudioManager?=null
    private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener {change->
            if(change<0 && current.value?.playing==true)toggle()
        }.build()

    fun removed(client:RoomClient,id:String){
        scope.launch {if(owner===client && current.value?.id==id)close()}
    }
    fun detach(client:RoomClient){
        scope.launch {if(owner===client)close()}
    }
    fun close(){
        owner=null
        load?.cancel()
        clock?.cancel()
        manager?.abandonAudioFocusRequest(focus)
        manager=null
        player?.release()
        player=null
        file?.delete()
        file=null
        current.value=null
    }
    fun toggle(){
        val audio=player ?: return
        val item=current.value ?: return
        if(item.loading)return
        clock?.cancel()
        if(item.playing){
            audio.pause()
            manager?.abandonAudioFocusRequest(focus)
            current.value=item.copy(playing=false,position=audio.currentPosition)
        }else if(manager?.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED){
            audio.start()
            current.value=item.copy(playing=true)
            clock=scope.launch {
                while(isActive && audio===player){
                    delay(250)
                    current.value=current.value?.copy(position=audio.currentPosition)
                }
            }
        }
    }
    fun seek(id:String,ms:Int){
        if(current.value?.id==id && current.value?.loading==false)player?.seekTo(ms)
    }
    fun stopInline(client:RoomClient){
        if(owner===client && current.value?.background==false)close()
    }
    fun play(context:Context,client:RoomClient,id:String,name:String,background:Boolean=false){
        if(LanSession.rooms.none {it.client.value===client})return
        val item=current.value
        if(owner===client && item?.id==id){
            current.value=item.copy(background=background)
            if(item.background==background || !item.playing)toggle()
            return
        }
        close()
        val app=context.applicationContext
        owner=client
        manager=app.getSystemService(AudioManager::class.java)
        current.value=Track(id,name,background=background)
        fun failed(){
            close()
            val t=com.neoxr.notify.ui.stringsFor(com.neoxr.notify.data.SettingsRepository.get(app).settings.value.language)
            android.widget.Toast.makeText(app,t.tr("Preview unavailable","Pratinjau tidak tersedia"),android.widget.Toast.LENGTH_SHORT).show()
        }
        load=scope.launch {
            try {
                val temp=File.createTempFile("chat-audio-",".preview",app.cacheDir)
                file=temp
                withContext(Dispatchers.IO){
                    val job=coroutineContext.job
                    temp.outputStream().use {out->
                        client.download(id,object:FilterOutputStream(out){
                            override fun write(b:ByteArray,off:Int,len:Int){
                                job.ensureActive()
                                out.write(b,off,len)
                            }
                        },true)
                    }
                }
                val audio=MediaPlayer()
                player=audio
                audio.setAudioAttributes(attributes)
                audio.setOnPreparedListener {
                    if(it===player){
                        current.value=current.value?.copy(loading=false,duration=it.duration.coerceAtLeast(0))
                        toggle()
                    }
                }
                audio.setOnCompletionListener {if(it===player)close()}
                audio.setOnErrorListener {p,_,_->if(p===player)failed();true}
                audio.setDataSource(temp.path)
                audio.prepareAsync()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(isActive)failed()}
        }
    }
}
