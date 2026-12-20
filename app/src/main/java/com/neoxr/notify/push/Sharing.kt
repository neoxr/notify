package com.neoxr.notify.push

import java.net.URI
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal fun pairingCode(raw:String):String = raw.filterNot { it.isWhitespace() || it=='-' }.uppercase(Locale.ROOT)
internal fun validCode(code:String)=code.matches(Regex("[A-HJ-NP-Z2-9]{16}"))

internal fun shareRequest(origin:String, secret:String, body:JSONObject):JSONObject {
    val http=URI(workerOrigin(origin)+"/api/share").toURL().openConnection() as HttpsURLConnection
    try {
        http.instanceFollowRedirects=false
        http.requestMethod="POST"
        http.connectTimeout=10000
        http.readTimeout=15000
        http.doOutput=true
        http.setRequestProperty("Authorization","Bearer $secret")
        http.setRequestProperty("Content-Type","application/json")
        http.outputStream.use { it.write(body.toString().toByteArray()) }
        if(http.responseCode!=200) throw PushHttpError(http.responseCode)
        val text=http.inputStream.bufferedReader().use {
            val buf=CharArray(16384)
            var n=0
            while(n<buf.size) {
                val size=it.read(buf,n,buf.size-n)
                if(size<0) break
                n+=size
            }
            require(n<buf.size)
            String(buf,0,n)
        }
        return JSONObject(text)
    } finally {http.disconnect()}
}
