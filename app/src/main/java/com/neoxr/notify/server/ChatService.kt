package com.neoxr.notify.server

import android.app.*
import android.content.pm.ServiceInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import android.content.Context
import android.content.Intent
import com.neoxr.notify.R
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.ui.MainActivity
import com.neoxr.notify.ui.stringsFor

// Hosts and guests keep their room connection independently of the webhook listener.
class ChatService:Service() {
    private val scope=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
    private val wake=kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val network=object:android.net.ConnectivityManager.NetworkCallback(){
        override fun onLinkPropertiesChanged(n:android.net.Network,p:android.net.LinkProperties){wake.trySend(Unit)}
        override fun onLost(n:android.net.Network){wake.trySend(Unit)}
    }
    override fun onCreate(){
        super.onCreate()
        // Enter foreground immediately, including when started by BOOT_COMPLETED.
        foreground("connecting",false)
        runCatching { getSystemService(android.net.ConnectivityManager::class.java).registerNetworkCallback(
            android.net.NetworkRequest.Builder().clearCapabilities().build(),network) }
        scope.launch(Dispatchers.IO){
            for(event in wake){
                val alive=runCatching {LanSession.restore(applicationContext)}.getOrElse {
                    delay(5000)
                    wake.trySend(Unit)
                    true
                }
                if(!alive){stopSelf();break}
                if(LanSession.mode.value=="host" && LanSession.client.value==null){
                    delay(5000)
                    wake.trySend(Unit)
                }
            }
        }
        scope.launch {
            combine(LanSession.mode,LanSession.state,LanSession.offline,RoomAudio.track){mode,state,offline,track->
                val kind=when {
                    mode=="ended" -> "retired"
                    offline -> "offline"
                    state.connected -> "connected"
                    else -> "connecting"
                }
                kind to (track!=null)
            }.distinctUntilChanged().collect {(kind,playing)->foreground(kind,playing)}
        }
    }
    private fun foreground(kind:String,playing:Boolean){
        val notification=chatNotification(this,kind)
        if(android.os.Build.VERSION.SDK_INT>=29){
            val media=if(playing)ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            startForeground(8711,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or media)
        }else startForeground(8711,notification)
    }
    override fun onDestroy(){
        runCatching {getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(network)}
        scope.cancel()
        RoomAudio.close()
        super.onDestroy()
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        wake.trySend(Unit)
        return START_STICKY
    }
}

internal fun chatNotification(c:Context,kind:String):Notification {
    val t=stringsFor(SettingsRepository.get(c).settings.value.language)
    val low=kind in setOf("connected","connecting","offline","retired")
    val channel=if(low) "chat_connection" else "chat_events"
    val manager=c.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(channel,if(low) t.tr("Chat connection","Koneksi chat") else "LAN chat",
        if(low) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH))
    val open=Intent(c,MainActivity::class.java).setAction("com.neoxr.notify.OPEN_CHAT")
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val text=when(kind){
        "failed" -> t.tr("Reply failed","Balasan gagal")
        "connected" -> t.tr("Connected to a room","Terhubung ke ruang")
        "join" -> t.tr("A participant joined","Peserta bergabung")
        "leave" -> t.tr("A participant left","Peserta keluar")
        "file" -> t.tr("New attachment","Lampiran baru")
        "ended" -> t.tr("Room dissolved","Ruang sudah dibubarkan")
        "revoked" -> t.tr("Access revoked","Akses dicabut")
        "offline" -> "Host offline"
        "connecting" -> t.tr("Connecting…","Menyambungkan…")
        "retired" -> t.tr("Room dissolved · notifying returning devices","Ruang dibubarkan · memberi tahu perangkat yang kembali")
        else -> t.tr("New message","Pesan baru")
    }
    return Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notify_chat)
        .setContentTitle(t.tr("LAN chat","Chat LAN")).setContentText(text)
        .setContentIntent(PendingIntent.getActivity(c,8711,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(low).setAutoCancel(!low).apply {
            val current=LanSession.client.value
            if(current!=null && kind in listOf("","file","failed") && canReply(c)){
                val label=t.tr("Reply","Balas")
                val uri=android.net.Uri.parse("notifyreply://${current.origin.substringAfterLast(':')}/${current.id}")
                val intent=Intent(c,ChatReply::class.java).setData(uri)
                val flags=if(android.os.Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_UPDATE_CURRENT
                val action=PendingIntent.getBroadcast(c,8712,intent,flags)
                addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c,R.drawable.chat_line),label,action)
                    .addRemoteInput(RemoteInput.Builder("body").setLabel(label).build()).build())
            }
        }.build()
}

private fun canReply(c:Context)=c.getSharedPreferences("local-lock",Context.MODE_PRIVATE).getString("mode","off")=="off" &&
    !c.getSystemService(KeyguardManager::class.java).isDeviceLocked

class ChatReply:android.content.BroadcastReceiver(){
    override fun onReceive(c:Context,intent:Intent){
        val current=LanSession.client.value ?: return
        val body=RemoteInput.getResultsFromIntent(intent)?.getCharSequence("body")?.toString()?.trim().orEmpty()
        if(!canReply(c) || body.length !in 1..4000 || intent.data?.lastPathSegment!=current.id || intent.data?.host!=current.origin.substringAfterLast(':'))return
        val pending=goAsync()
        Thread {
            try{
                current.send(body)
                LanSession.read(c)
            }catch(_:Exception){
                runCatching {c.getSystemService(NotificationManager::class.java).notify(8712,chatNotification(c,"failed"))}
            }finally {pending.finish()}
        }.start()
    }
}
