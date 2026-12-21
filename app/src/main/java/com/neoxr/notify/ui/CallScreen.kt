package com.neoxr.notify.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import com.neoxr.notify.server.*
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable private fun CallPermission(video:Boolean,onGranted:()->Unit,content:@Composable (()->Unit)->Unit){
    val c=LocalContext.current
    val t=LocalStrings.current
    val permissions=if(video)arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)
    fun allowed()=permissions.all {c.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        if(allowed())onGranted()
        else Toast.makeText(c,t.tr("Call permissions required","Izinkan akses untuk panggilan"),Toast.LENGTH_SHORT).show()
    }
    content {if(allowed())onGranted() else launcher.launch(permissions)}
}

@Composable internal fun CallButtons(client:RoomClient,id:String,name:String,enabled:Boolean,close:()->Unit){
    val c=LocalContext.current
    val t=LocalStrings.current
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        listOf(false,true).forEach {video->
            CallPermission(video,{LanCall.dial(c,client,id,name,video);close()}){start->
                FilledTonalButton(start,Modifier.weight(1f),enabled=enabled,contentPadding=PaddingValues(4.dp)){
                    Glyph(if(video)R.drawable.call_video else R.drawable.call_phone,17)
                    Spacer(Modifier.width(6.dp))
                    Text(if(video)t.tr("Video","Video") else t.tr("Call","Telepon"),maxLines=1)
                }
            }
        }
    }
}

@Composable private fun CameraView(sink:DisplaySink,mirror:Boolean,modifier:Modifier){
    AndroidView(factory={c->SurfaceViewRenderer(c).apply {
        init(LanCall.egl.eglBaseContext,null)
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        setEnableHardwareScaler(true)
        if(sink===LanCall.local)setZOrderMediaOverlay(true)
        sink.target=this
    }},modifier=modifier,onRelease={view->
        if(sink.target===view)sink.target=null
        view.release()
    },update={it.setMirror(mirror)})
}

@Composable internal fun CallScreen(){
    val active by LanCall.state.collectAsStateWithLifecycle()
    val call=active ?: return
    val t=LocalStrings.current
    val incoming=!call.accepted && !call.caller
    val video=call.accepted && call.video
    var elapsed by remember(call.id){mutableIntStateOf(0)}
    LaunchedEffect(call.connectedAt){
        if(call.connectedAt>0)while(true){
            elapsed=(android.os.SystemClock.elapsedRealtime()-call.connectedAt).toInt()
            delay(1000)
        }
    }
    Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,
        usePlatformDefaultWidth=false,securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn)){
        Column(Modifier.fillMaxSize().background(Color(0xff151619)).safeDrawingPadding().padding(vertical=22.dp),
            horizontalAlignment=Alignment.CenterHorizontally){
            Text(call.name,color=Color.White,style=MaterialTheme.typography.headlineMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text((if(call.video)t.tr("Video call","Panggilan video") else t.tr("Voice call","Panggilan suara"))+" · "+when{
                call.connectedAt>0->audioTime(elapsed)
                call.accepted->t.tr("Connecting…","Menghubungkan…")
                incoming->t.tr("Incoming","Masuk")
                else->t.tr("Calling…","Memanggil…")
            },color=Color.LightGray)
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical=18.dp),contentAlignment=Alignment.Center){
                if(video){
                    CameraView(LanCall.remote,false,Modifier.fillMaxSize())
                    CameraView(LanCall.local,call.front,Modifier.align(Alignment.TopEnd).padding(12.dp).width(105.dp).height(148.dp))
                }else Box(Modifier.size(120.dp).background(Color.White.copy(.1f),CircleShape),contentAlignment=Alignment.Center){
                    Text(call.name.take(1).uppercase(),style=MaterialTheme.typography.displayLarge,color=Color.White)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                @Composable fun control(icon:Int,title:String,action:()->Unit,fill:Color=Color(0xff393a3d)){
                    Column(horizontalAlignment=Alignment.CenterHorizontally){
                        FilledIconButton(action,Modifier.size(54.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=fill,contentColor=Color.White)){
                            Glyph(icon,24)
                        }
                        Text(title,Modifier.padding(top=6.dp),style=MaterialTheme.typography.labelSmall,color=Color.White)
                    }
                }
                if(incoming)CallPermission(call.video,{LanCall.accept(call.id)}){accept->
                    control(R.drawable.call_phone,t.tr("Accept","Terima"),accept,Color(0xff138754))
                }
                if(call.accepted){
                    control(R.drawable.call_mic,if(call.muted)t.tr("Unmute","Buka bisu") else t.tr("Mute","Bisukan"),LanCall::mute,
                        if(call.muted)Color(0xffac3838) else Color(0xff393a3d))
                    control(R.drawable.call_speaker,t.tr("Speaker","Speaker"),LanCall::speaker,
                        if(call.speaker)Color(0xff196999) else Color(0xff393a3d))
                    if(video)control(R.drawable.call_flip,t.tr("Flip","Balik"),LanCall::flip)
                }
                control(R.drawable.call_end,if(incoming)t.tr("Decline","Tolak") else t.tr("End","Akhiri"),LanCall::end,Color(0xffca3544))
            }
        }
    }
}
