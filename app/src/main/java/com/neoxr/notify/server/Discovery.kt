package com.neoxr.notify.server

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.URI

private const val TYPE="_notifylan._tcp."

internal fun advertise(c:Context,url:String):()->Unit {
    val nsd=c.getSystemService(NsdManager::class.java)
    val registration=object:NsdManager.RegistrationListener {
        override fun onRegistrationFailed(s:NsdServiceInfo,error:Int)=Unit
        override fun onUnregistrationFailed(s:NsdServiceInfo,error:Int)=Unit
        override fun onServiceRegistered(s:NsdServiceInfo)=Unit
        override fun onServiceUnregistered(s:NsdServiceInfo)=Unit
    }
    val info=NsdServiceInfo().apply {
        port=URI(url).port
        serviceType=TYPE
        serviceName="Notify-$port"
    }
    runCatching {nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,registration)}
    return {runCatching {nsd.unregisterService(registration)}}
}

@Suppress("DEPRECATION")
internal fun discover(c:Context,onChange:(List<String>)->Unit):()->Unit {
    val nsd=c.getSystemService(NsdManager::class.java)
    val rooms=mutableMapOf<String,String>()
    val queue=ArrayDeque<NsdServiceInfo>()
    var resolving=false
    var closed=false
    fun resolve(){
        if(resolving || closed || queue.isEmpty())return
        resolving=true
        val next=queue.removeFirst()
        val listener=object:NsdManager.ResolveListener {
            override fun onResolveFailed(s:NsdServiceInfo,error:Int){resolving=false;resolve()}
            override fun onServiceResolved(s:NsdServiceInfo){
                val ip=s.host?.hostAddress.orEmpty()
                if(!closed && localAddress(ip) && s.port in 1024..65535){
                    rooms[next.serviceName]="http://$ip:${s.port}"
                    onChange(rooms.values.toList())
                }
                resolving=false
                resolve()
            }
        }
        runCatching {nsd.resolveService(next,listener)}.onFailure {resolving=false}
    }
    val listener=object:NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(t:String)=Unit
        override fun onDiscoveryStopped(t:String)=Unit
        override fun onStartDiscoveryFailed(t:String,error:Int)=Unit
        override fun onStopDiscoveryFailed(t:String,error:Int)=Unit
        override fun onServiceFound(s:NsdServiceInfo){
            if(s.serviceName.startsWith("Notify-") && queue.size<32){queue.add(s);resolve()}
        }
        override fun onServiceLost(s:NsdServiceInfo){
            rooms.remove(s.serviceName)
            if(!closed)onChange(rooms.values.toList())
        }
    }
    runCatching {nsd.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,listener)}
    return {closed=true;runCatching {nsd.stopServiceDiscovery(listener)}}
}
