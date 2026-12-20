package com.neoxr.notify.server

import android.content.Context
import android.app.NotificationManager
import android.content.Intent
import kotlinx.coroutines.*
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

internal data class RoomState(val rows:List<JSONObject> = emptyList(),val people:Int=1,val typing:String="",val connected:Boolean=false)

internal object LanSession {
    val state=MutableStateFlow(RoomState())
    val unread=MutableStateFlow(false)
    @Volatile var visible=false
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var events:Job?=null
    private var context:Context?=null

    fun read(c:Context) {
        unread.value=false
        c.getSystemService(NotificationManager::class.java).cancel(8712)
    }
    private fun alert(c:Context,kind:String) {
        if(visible && kind!="ended") return
        unread.value=true
        runCatching { c.getSystemService(NotificationManager::class.java).notify(8712,chatNotification(c,kind)) }
    }
    private fun observe(c:Context,next:RoomClient){
        context=c.applicationContext
        client.value=next
        events=scope.launch {
            var seen:Set<String>?=null
            var failures=0
            while(isActive && client.value===next){
                try {
                    next.events {data->
                        synchronized(this@LanSession){
                            if(client.value!==next) return@events
                            failures=0
                            val items=data.optJSONArray("messages")
                            val rows=if(items==null) state.value.rows else List(items.length()){items.getJSONObject(it)}
                            if(items!=null){
                                val previous=seen
                                if(previous!=null) rows.lastOrNull {it.getString("id") !in previous && it.getString("sender")!=next.id}?.let {
                                    alert(c,if(it.has("file")) "file" else it.optString("kind"))
                                }
                                seen=rows.mapTo(mutableSetOf()){it.getString("id")}
                            }
                            if(!data.optBoolean("invited") && room?.code=="") invitation.value=""
                            state.value=RoomState(rows,data.getInt("people"),data.optString("typing"),true)
                        }
                    }
                } catch(e:Exception) {
                    if(e is RoomError && e.status==401) failures=20
                }
                synchronized(this@LanSession){
                    if(client.value!==next) return@launch
                    state.value=state.value.copy(connected=false,typing="")
                    if(++failures>=20 && next.id!="host"){
                        drop(next)
                        alert(c,"ended")
                        return@launch
                    }
                }
                delay(3000)
            }
        }
    }
    private fun disconnect(){
        events?.cancel()
        events=null
        client.value?.stopEvents()
        client.value=null
        state.value=RoomState()
        context?.let {read(it);it.stopService(Intent(it,ChatService::class.java))}
        context=null
    }
    val client=MutableStateFlow<RoomClient?>(null)
    val invitation=MutableStateFlow("")
    @Volatile private var room:LanRoom?=null

    @Synchronized fun host(c:Context,ip:String,name:String) {
        check(ServerState.running.value && room==null && client.value==null && localAddress(ip))
        val folder=File(c.cacheDir,"chat-${UUID.randomUUID()}")
        val next=LanRoom(ip,folder,c.assets.open("chat.html").use {it.readBytes()})
        try { next.start(name) } catch(e:Exception) {next.close();throw e}
        room=next
        invitation.value=next.code
        observe(c,RoomClient(next.url,next.host,"host"))
    }
    @Synchronized fun invite(){invitation.value=room?.invite().orEmpty()}
    @Synchronized fun stopHost() {
        val current=room ?: return
        room=null
        disconnect()
        invitation.value=""
        current.close()
    }
    @Synchronized fun join(c:Context,next:RoomClient) {
        check(room==null && client.value==null)
        observe(c,next)
        runCatching {c.startForegroundService(Intent(c,ChatService::class.java))}
    }
    @Synchronized fun drop(current:RoomClient) {
        if(client.value===current && room==null) {
            disconnect()
        }
    }
}
