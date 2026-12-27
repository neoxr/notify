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
            android.net.NetworkRequest.Builder().build(),network) }
        scope.launch(Dispatchers.IO){
            for(event in wake){
                val alive=runCatching {LanSession.restore(applicationContext)}.getOrElse {
                    delay(5000)
                    wake.trySend(Unit)
                    true
                }
                if(!alive){stopSelf();break}
                if(LanSession.rooms.any {it.mode.value=="host" && it.client.value==null}){
                    delay(5000)
                    wake.trySend(Unit)
                }
            }
        }
        scope.launch {
            val statuses=LanSession.rooms.map {room->
                combine(room.mode,room.state,room.offline){mode,state,offline->
                    when {
                        mode=="ended" -> "retired"
                        mode=="" || mode=="paused" -> ""
                        offline -> "offline"
                        state.connected -> "connected"
                        else -> "connecting"
                    }
                }.distinctUntilChanged()
            }
            combine(combine(statuses){it.toList()},LanSession.selected,RoomAudio.track){all,selected,track->
                val slot=if(all[selected].isNotEmpty())selected else
                    all.indexOfFirst {it.isNotEmpty() && it!="retired"}.takeIf {it>=0}
                        ?: all.indexOfFirst {it.isNotEmpty()}.coerceAtLeast(0)
                Triple(all[slot].ifEmpty {"connecting"},track!=null,slot)
            }.distinctUntilChanged().collect {(kind,playing,slot)->foreground(kind,playing,slot)}
        }
    }
    private fun foreground(kind:String,playing:Boolean,slot:Int=LanSession.selected.value){
        val notification=chatNotification(this,kind,slot)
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

internal fun chatNotification(c:Context,kind:String,slot:Int=LanSession.selected.value):Notification {
    val t=stringsFor(SettingsRepository.get(c).settings.value.language)
    val low=kind in setOf("connected","connecting","offline","retired")
    val channel=if(low) "chat_connection" else "chat_events"
    val manager=c.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(channel,if(low) t.tr("LTC Chat connection","Koneksi LTC Chat") else "LTC Chat",
        if(low) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH))
    val open=Intent(c,MainActivity::class.java).setAction("com.neoxr.notify.OPEN_CHAT").putExtra("slot",slot)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val text=when(kind){
        "failed" -> t.tr("Reply failed","Balasan gagal")
        "connected" -> t.tr("Connected to a room","Terhubung ke ruang")
        "join" -> t.tr("A participant joined","Peserta bergabung")
        "leave" -> t.tr("A participant left","Peserta keluar")
        "kick" -> t.tr("A participant was removed","Peserta dikeluarkan")
        "revoke" -> t.tr("A participant’s access was revoked","Akses peserta dicabut")
        "file" -> t.tr("New attachment","Lampiran baru")
        "ended" -> t.tr("Room dissolved","Ruang sudah dibubarkan")
        "revoked" -> t.tr("Access revoked","Akses dicabut")
        "offline" -> "Host offline"
        "connecting" -> t.tr("Connecting…","Menyambungkan…")
        "retired" -> t.tr("Room dissolved · notifying returning devices","Ruang dibubarkan · memberi tahu perangkat yang kembali")
        else -> t.tr("New message","Pesan baru")
    }
    return Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notify_chat)
        .setContentTitle("LTC Chat").setContentText(text)
        .setContentIntent(PendingIntent.getActivity(c,8800+slot,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(low).setAutoCancel(!low).apply {
            val current=LanSession.rooms[slot].client.value
            if(current!=null && kind in listOf("","file","failed") && canReply(c)){
                val label=t.tr("Reply","Balas")
                val uri=android.net.Uri.parse("notifyreply://${current.origin.substringAfterLast(':')}/${current.id}")
                val intent=Intent(c,ChatReply::class.java).setData(uri).putExtra("slot",slot)
                val flags=if(android.os.Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_UPDATE_CURRENT
                val action=PendingIntent.getBroadcast(c,8712+slot,intent,flags)
                addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c,R.drawable.chat_line),label,action)
                    .addRemoteInput(RemoteInput.Builder("body").setLabel(label).build()).build())
            }
        }.build()
}

private fun canReply(c:Context)=c.getSharedPreferences("local-lock",Context.MODE_PRIVATE).getString("mode","off")=="off" &&
    !c.getSystemService(KeyguardManager::class.java).isDeviceLocked

class ChatReply:android.content.BroadcastReceiver(){
    override fun onReceive(c:Context,intent:Intent){
        val slot=intent.getIntExtra("slot",0)
        val current=LanSession.rooms.getOrNull(slot)?.client?.value ?: return
        val body=RemoteInput.getResultsFromIntent(intent)?.getCharSequence("body")?.toString()?.trim().orEmpty()
        if(!canReply(c) || body.length !in 1..25000 || intent.data?.lastPathSegment!=current.id || intent.data?.host!=current.origin.substringAfterLast(':'))return
        val pending=goAsync()
        Thread {
            try{
                current.send(body)
                LanSession.rooms[slot].read(c)
            }catch(_:Exception){
                runCatching {c.getSystemService(NotificationManager::class.java).notify(8712+slot,chatNotification(c,"failed",slot))}
            }finally {pending.finish()}
        }.start()
    }
}
