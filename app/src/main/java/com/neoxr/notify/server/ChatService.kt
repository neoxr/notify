package com.neoxr.notify.server

import android.app.*
import android.content.Context
import android.content.Intent
import com.neoxr.notify.R
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.ui.MainActivity
import com.neoxr.notify.ui.stringsFor

// Hosting already runs under WebhookService. Guests need a foreground connection only while joined.
class ChatService:Service() {
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        startForeground(8711,chatNotification(this,"connected"))
        if(LanSession.client.value==null) stopSelf()
        return START_NOT_STICKY
    }
}

internal fun chatNotification(c:Context,kind:String):Notification {
    val t=stringsFor(SettingsRepository.get(c).settings.value.language)
    val low=kind=="connected"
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
        "ended" -> t.tr("Room disconnected","Ruang terputus")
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
