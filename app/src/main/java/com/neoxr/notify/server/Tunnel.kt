package com.neoxr.notify.server

import java.net.URI

internal fun tunnelOrigin(raw:String):String?=runCatching {
    val uri=URI(raw.trim().removeSuffix("/"))
    require(uri.scheme.equals("https",true) && uri.port in listOf(-1,443))
    require(uri.rawUserInfo==null && uri.rawQuery==null && uri.rawFragment==null && uri.rawPath.isEmpty())
    val name=requireNotNull(uri.host).lowercase()
    require(name.length<=253 && name.contains('.') && name.substringAfterLast('.').any {it in 'a'..'z'})
    require(name.split('.').all {it.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))})
    require(name.substringAfterLast('.') !in setOf("local","localhost","internal","lan"))
    "https://$name"
}.getOrNull()

// The invite code stays in the fragment. Only send it in the join request.
internal fun cloudOrigin(raw:String)=tunnelOrigin(if("://" in raw)raw else "https://"+raw.trim())
internal fun cloudInvitation(raw:String):Pair<String,String>? {
    val link=raw.trim()
    val code=link.substringAfter('#',"").uppercase()
    if(!com.neoxr.notify.push.validCode(code))return null
    val origin=cloudOrigin(link.substringBefore('#')) ?: return null
    return origin to code
}

// Trust Cloudflare's client address only on the loopback-only, explicitly configured origin.
internal fun roomPeer(peer:String,local:String,tunnel:String,headers:Map<String,String>):String? {
    val forwarded=headers["cf-connecting-ip"]
    val host=headers["host"] ?: return null
    val origin=headers["origin"]
    if(forwarded==null && "x-forwarded-proto" !in headers){
        if(peer!="127.0.0.1" && (!localAddress(peer) || tunnel.isNotEmpty()))return null
        return peer.takeIf {host==local.removePrefix("http://") && (origin==null || origin==local)}
    }
    if(peer!="127.0.0.1" || tunnel.isEmpty() || headers["x-forwarded-proto"]!="https")return null
    if(!host.equals(tunnel.removePrefix("https://"),true) || (origin!=null && origin!=tunnel))return null
    return forwarded?.takeIf {it.matches(Regex("[0-9a-fA-F:.]{3,45}"))}
}

// cloudflared may reframe a fixed-size request as HTTP/1.1 chunks. No trailers or
// pipelining: this server closes every connection after one response.
internal fun tunnelBody(input:java.io.InputStream,limit:Int):ByteArray {
    val source=java.io.DataInputStream(input)
    val body=java.io.ByteArrayOutputStream()
    repeat(4096){
        val line=StringBuilder()
        while(true){
            val c=source.readUnsignedByte()
            if(c==13)break
            require(line.length<128)
            line.append(c.toChar())
        }
        require(source.readUnsignedByte()==10)
        val raw=line.toString().substringBefore(';')
        require(raw.isNotEmpty() && raw.all {it.digitToIntOrNull(16)!=null})
        val size=raw.toInt(16)
        require(size<=limit-body.size())
        if(size>0)body.write(ByteArray(size).also {source.readFully(it)})
        require(source.readUnsignedShort()==0x0d0a)
        if(size==0)return body.toByteArray()
    }
    throw java.io.IOException("Too many HTTP chunks")
}

internal fun permanentInvite(raw:String):Pair<String,String>? {
    val input=raw.trim()
    val key=input.substringAfter("/r/","")
    if(!key.matches(Regex("[a-f0-9]{32}")))return null
    val origin=tunnelOrigin(input.substringBefore("/r/")) ?: return null
    return origin to key
}
