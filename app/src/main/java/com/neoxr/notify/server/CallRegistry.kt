package com.neoxr.notify.server

import org.json.JSONObject

// Used under the room monitor. No SDP is stored in chat history or sent to spectators.
internal class CallRegistry(private val now:()->Long){
    private data class Pairing(val id:String,val from:String,val to:String,val video:Boolean,
        var deadline:Long,var accepted:Boolean=false,var offer:String="",var answer:String="")
    private val devices=mutableSetOf<String>()
    private val calls=mutableMapOf<String,Pairing>()
    fun available(id:String)=id in devices
    fun register(id:String)=devices.add(id)
    fun leave(id:String){
        devices.remove(id)
        calls[id]?.let(::clear)
    }
    private fun clear(call:Pairing){
        calls.remove(call.from)
        calls.remove(call.to)
    }
    fun expire():Boolean=calls.values.filter {it.deadline<=now()}.distinct().also {it.forEach(::clear)}.isNotEmpty()

    fun update(actor:String,data:JSONObject,allowed:(String)->Boolean):Int{
        val op=data.optString("op")
        val id=data.optString("id")
        if(actor !in devices || !id.matches(Regex("[a-f0-9-]{36}")))return 400
        if(op=="dial"){
            val peer=data.optString("peer")
            if(peer==actor || peer !in devices)return 404
            if(!allowed(actor) || !allowed(peer))return 403
            if(actor in calls || peer in calls)return 409
            val call=Pairing(id,actor,peer,data.optBoolean("video"),now()+40000)
            calls[actor]=call
            calls[peer]=call
            return 200
        }
        val call=calls[actor]?.takeIf {it.id==id} ?: return 404
        when(op){
            "hangup"->clear(call)
            "accept"->{
                if(actor!=call.to || call.accepted)return 403
                call.accepted=true
                call.deadline=now()+45000
            }
            "offer","answer"->{
                if(!call.accepted || (op=="offer")!=(actor==call.from))return 403
                val sdp=data.optString("sdp")
                if(!sdp.startsWith("v=0") || sdp.length>22000)return 400
                if(op=="offer" && call.offer.isEmpty())call.offer=sdp
                else if(op=="answer" && call.offer.isNotBlank() && call.answer.isEmpty()){
                    call.answer=sdp
                    call.deadline=Long.MAX_VALUE
                }else return 409
            }
            else->return 400
        }
        return 200
    }
    fun snapshot(id:String):JSONObject?{
        val call=calls[id] ?: return null
        val caller=id==call.from
        return JSONObject().put("id",call.id).put("caller",caller).put("peer",if(caller)call.to else call.from)
            .put("accepted",call.accepted).put("video",call.video).put("sdp",if(caller)call.answer else call.offer)
    }
}
