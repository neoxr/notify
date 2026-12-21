package com.neoxr.notify.server

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.ui.stringsFor
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*
import java.util.UUID

internal data class CallState(val id:String,val peer:String,val name:String,val caller:Boolean,val video:Boolean,
    val accepted:Boolean=false,val connectedAt:Long=0,val muted:Boolean=false,val speaker:Boolean=false,val front:Boolean=true)

internal class DisplaySink:VideoSink {
    @Volatile var target:VideoSink?=null
    override fun onFrame(frame:VideoFrame){target?.onFrame(frame)}
}

// All signalling and control state is serialized on Main. Never activate capture
// solely on a server event. It must match a local, permission-approved gesture.
internal object LanCall {
    val state=MutableStateFlow<CallState?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var client:RoomClient?=null
    private var app:Context?=null
    private var approved:CallState?=null
    private var timeout:Job?=null
    private var engine:CallMedia?=null
    private var ended=""
    val local=DisplaySink()
    val remote=DisplaySink()
    val egl by lazy {EglBase.create()}
    private var initialized=false
    private fun strings(c:Context)=stringsFor(SettingsRepository.get(c).settings.value.language)

    fun dial(c:Context,room:RoomClient,peer:String,name:String,video:Boolean){
        if(room!==LanSession.client.value || state.value!=null)return
        val call=CallState(UUID.randomUUID().toString(),peer,name,true,video)
        approved=call
        val context=c.applicationContext
        scope.launch {
            try{withContext(Dispatchers.IO){room.call("dial",call.id,peer,video)}}
            catch(_:Exception){
                if(approved==call)approved=null
                Toast.makeText(context,strings(context).tr("Participant unavailable","Peserta tidak tersedia"),Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun accept(id:String){
        val call=state.value?.takeIf {it.id==id && !it.caller && !it.accepted} ?: return
        approved=call
        signal(call,"accept")
    }
    private fun signal(call:CallState,op:String,sdp:String=""){
        val room=client ?: return
        scope.launch {
            try{withContext(Dispatchers.IO){room.call(op,call.id,sdp=sdp)}}
            catch(_:Exception){if(state.value?.id==call.id)fail()}
        }
    }
    fun sync(c:Context,room:RoomClient,json:JSONObject?,members:JSONArray){
        scope.launch {
            if(LanSession.client.value!==room)return@launch
            val old=state.value
            if(old!=null && old.id!=json?.optString("id"))release()
            if(json==null || json.optString("id")==ended)return@launch
            val peer=json.optString("peer")
            val person=(0 until members.length()).map {members.getJSONObject(it)}.find {it.optString("id")==peer} ?: return@launch
            val call=CallState(json.optString("id"),peer,person.optString("name"),json.optBoolean("caller"),json.optBoolean("video"))
            if(call.caller && call!=approved)return@launch
            if(state.value==null){
                client=room
                app=c
                state.value=call
                timeout=scope.launch {delay(40000);end()}
                if(!call.caller)runCatching {c.getSystemService(NotificationManager::class.java).notify(8713,chatNotification(c,"ring"))}
            }
            if(!json.optBoolean("accepted"))return@launch
            if(approved!=call || state.value?.id!=call.id){end();return@launch}
            if(engine==null){
                c.getSystemService(NotificationManager::class.java).cancel(8713)
                timeout?.cancel()
                timeout=scope.launch {delay(45000);fail()}
                RoomAudio.close()
                state.value=call.copy(accepted=true,speaker=call.video)
                try{
                    if(!initialized){
                        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(c).createInitializationOptions())
                        initialized=true
                    }
                    val media=CallMedia(c,call,egl.eglBaseContext,local,remote,
                        {sdp->signal(call,if(call.caller)"offer" else "answer",sdp)},
                        {
                            timeout?.cancel()
                            if(state.value?.connectedAt==0L)state.value=state.value?.copy(connectedAt=SystemClock.elapsedRealtime())
                        },::fail)
                    engine=media
                    media.start()
                }catch(_:Exception){fail();return@launch}
            }
            json.optString("sdp").takeIf {it.isNotBlank()}?.let {engine?.receive(it)}
        }
    }
    fun mute(){
        val item=state.value ?: return
        engine?.mic?.setEnabled(item.muted)
        state.value=item.copy(muted=!item.muted)
    }
    fun speaker(){
        val item=state.value ?: return
        engine?.speaker(!item.speaker)
        state.value=item.copy(speaker=!item.speaker)
    }
    fun flip(){
        val item=state.value ?: return
        engine?.flip {front->if(state.value?.id==item.id)state.value=state.value?.copy(front=front)}
    }
    fun detach(room:RoomClient){scope.launch {if(room===client)release()}}
    private fun fail(){
        app?.let {Toast.makeText(it,strings(it).tr("Call failed","Panggilan gagal"),Toast.LENGTH_SHORT).show()}
        end()
    }
    fun end(){
        val call=state.value ?: return
        signal(call,"hangup")
        release()
    }
    private fun release(){
        ended=state.value?.id.orEmpty()
        approved=null
        timeout?.cancel()
        app?.getSystemService(NotificationManager::class.java)?.cancel(8713)
        app=null
        client=null
        local.target=null
        remote.target=null
        engine?.close()
        engine=null
        state.value=null
    }
}

internal class CallMedia(val app:Context,val call:CallState,val egl:EglBase.Context,
    val local:VideoSink,val remote:VideoSink,val send:(String)->Unit,val connected:()->Unit,val fail:()->Unit):
    PeerConnection.Observer {
    private val handler=Handler(Looper.getMainLooper())
    private val audio=app.getSystemService(AudioManager::class.java)
    private val previousMode=audio.mode
    @Suppress("DEPRECATION") private val previousSpeaker=audio.isSpeakerphoneOn
    private var closed=false
    private var received=false
    private var sent=false
    private var factory:PeerConnectionFactory?=null
    private var peer:PeerConnection?=null
    private var camera:CameraVideoCapturer?=null
    private var texture:SurfaceTextureHelper?=null
    private var source:VideoSource?=null
    private var sound:AudioSource?=null
    private var video:VideoTrack?=null
    var mic:AudioTrack?=null
        private set
    private fun post(block:()->Unit){
        handler.post {if(!closed)runCatching(block).onFailure {fail()}}
    }
    @Suppress("DEPRECATION")
    fun speaker(enabled:Boolean){audio.isSpeakerphoneOn=enabled}
    fun start(){
        audio.mode=AudioManager.MODE_IN_COMMUNICATION
        speaker(call.video)
        val builder=PeerConnectionFactory.builder()
        if(call.video)builder.setVideoEncoderFactory(DefaultVideoEncoderFactory(egl,true,true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl))
        val f=builder.createPeerConnectionFactory()
        factory=f
        val config=PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val pc=requireNotNull(f.createPeerConnection(config,this))
        peer=pc
        val input=f.createAudioSource(MediaConstraints())
        sound=input
        mic=f.createAudioTrack("mic",input).also {pc.addTrack(it,listOf("notify"))}
        if(call.video){
            val cameras:CameraEnumerator=if(Camera2Enumerator.isSupported(app))Camera2Enumerator(app) else Camera1Enumerator(true)
            val name=cameras.deviceNames.firstOrNull {cameras.isFrontFacing(it)} ?: cameras.deviceNames.first()
            val cam=requireNotNull(cameras.createCapturer(name,null))
            camera=cam
            val src=f.createVideoSource(false)
            source=src
            texture=SurfaceTextureHelper.create("NotifyCamera",egl)
            cam.initialize(texture,app,src.capturerObserver)
            cam.startCapture(640,480,24)
            video=f.createVideoTrack("camera",src).also {it.addSink(local);pc.addTrack(it,listOf("notify"))}
        }
        if(call.caller)describe()
    }
    private open inner class Observer:SdpObserver {
        override fun onCreateSuccess(desc:SessionDescription){}
        override fun onSetSuccess(){}
        override fun onCreateFailure(error:String)=post(fail)
        override fun onSetFailure(error:String)=post(fail)
    }
    private fun describe(){
        val observer=object:Observer(){
            override fun onCreateSuccess(desc:SessionDescription)=post {peer?.setLocalDescription(Observer(),desc)}
        }
        if(call.caller)peer?.createOffer(observer,MediaConstraints())
        else peer?.createAnswer(observer,MediaConstraints())
    }
    fun receive(sdp:String){
        if(received)return
        received=true
        val type=if(call.caller)SessionDescription.Type.ANSWER else SessionDescription.Type.OFFER
        peer?.setRemoteDescription(object:Observer(){
            override fun onSetSuccess()=post {if(!call.caller)describe()}
        },SessionDescription(type,sdp))
    }
    override fun onIceGatheringChange(state:PeerConnection.IceGatheringState)=post {
        if(!sent && state==PeerConnection.IceGatheringState.COMPLETE){
            sent=true
            send(requireNotNull(peer?.localDescription).description)
        }
    }
    override fun onIceConnectionChange(state:PeerConnection.IceConnectionState)=post {
        when(state){
            PeerConnection.IceConnectionState.CONNECTED,PeerConnection.IceConnectionState.COMPLETED->connected()
            PeerConnection.IceConnectionState.FAILED->fail()
            else->Unit
        }
    }
    override fun onAddTrack(receiver:RtpReceiver,streams:Array<MediaStream>){
        (receiver.track() as? VideoTrack)?.addSink(remote)
    }
    fun flip(done:(Boolean)->Unit){
        camera?.switchCamera(object:CameraVideoCapturer.CameraSwitchHandler{
            override fun onCameraSwitchDone(front:Boolean)=post {done(front)}
            override fun onCameraSwitchError(error:String){}
        })
    }
    override fun onSignalingChange(state:PeerConnection.SignalingState){}
    override fun onIceCandidate(candidate:IceCandidate){}
    override fun onIceCandidatesRemoved(candidates:Array<IceCandidate>){}
    override fun onIceConnectionReceivingChange(receiving:Boolean){}
    override fun onAddStream(stream:MediaStream){}
    override fun onRemoveStream(stream:MediaStream){}
    override fun onDataChannel(channel:DataChannel){}
    override fun onRenegotiationNeeded(){}
    fun close(){
        closed=true
        runCatching {camera?.stopCapture()}
        camera?.dispose()
        peer?.dispose()
        mic?.dispose()
        video?.dispose()
        texture?.dispose()
        source?.dispose()
        sound?.dispose()
        factory?.dispose()
        speaker(previousSpeaker)
        audio.mode=previousMode
    }
}
