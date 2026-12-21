package com.neoxr.notify.server

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import org.webrtc.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Debug-only instrumentation. Connect two native WebRTC peers on a CI emulator.
class CallProbe:Instrumentation(){
    override fun onCreate(arguments:Bundle?){
        super.onCreate(arguments)
        start()
    }
    override fun onStart(){
        val result=Bundle()
        val test=runCatching {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(targetContext).createInitializationOptions())
            val peers=mutableListOf<CallMedia>()
            val connected=CountDownLatch(2)
            val failed=CountDownLatch(1)
            val ready=mutableSetOf<Int>()
            try{
                runOnMainSync {
                    repeat(2){i->
                        val info=CallState("loop","peer","Test",i==0,false,true)
                        peers.add(CallMedia(targetContext,info,LanCall.egl.eglBaseContext,DisplaySink(),DisplaySink(),
                            {sdp->peers[1-i].receive(sdp)},
                            {if(ready.add(i))connected.countDown()},
                            {failed.countDown()}))
                    }
                    peers[1].start()
                    peers[0].start()
                }
                check(connected.await(35,TimeUnit.SECONDS)){"ICE timeout"}
                check(failed.count==1L)
                runOnMainSync {
                    val mic=requireNotNull(peers.first().mic)
                    check(mic.setEnabled(false) && !mic.enabled())
                    check(mic.setEnabled(true) && mic.enabled())
                    peers.first().speaker(true)
                    peers.first().speaker(false)
                }
            }finally{runOnMainSync {peers.forEach {it.close()}}}
        }
        result.putString("RTC_CHECK",test.exceptionOrNull()?.stackTraceToString() ?: "passed")
        finish(if(test.isSuccess)Activity.RESULT_OK else Activity.RESULT_CANCELED,result)
    }
}
