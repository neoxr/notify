package com.neoxr.notify.server

import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

// Keep only local document URIs. A host can recall message IDs, never supply deletion paths.
internal object MediaReceipts {
    fun checksum(input:InputStream):String {
        val digest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(65536)
        while(true){
            val n=input.read(buffer)
            if(n<0)break
            digest.update(buffer,0,n)
        }
        return Base64.getEncoder().encodeToString(digest.digest())
    }

    private fun records(store:RoomStorage)=store.read("receipts")?.getJSONArray("files") ?: JSONArray()

    @Synchronized fun remember(store:RoomStorage,session:String,id:String,uri:String,digest:String){
        val files=records(store)
        for(i in files.length()-1 downTo 0)if(files.getJSONObject(i).getString("uri")==uri)files.remove(i)
        while(files.length()>=512)files.remove(0)
        files.put(JSONObject().put("session",session).put("id",id).put("uri",uri).put("digest",digest))
        store.write("receipts",JSONObject().put("files",files))
    }

    fun recall(store:RoomStorage,session:String,ids:Set<String>,open:(String)->InputStream?,delete:(String)->Boolean){
        val files=synchronized(this){records(store)}
        for(i in 0 until files.length()){
            val file=files.getJSONObject(i)
            if(file.getString("session")!=session || file.getString("id") !in ids)continue
            val uri=file.getString("uri")
            runCatching {
                // A document may have been edited or replaced since the download.
                val matches=open(uri)?.use {checksum(it)}==file.getString("digest")
                synchronized(this){
                    val latest=records(store)
                    val index=(0 until latest.length()).firstOrNull {latest.getJSONObject(it).toString()==file.toString()}
                    if(index!=null && (!matches || delete(uri))){
                        latest.remove(index)
                        store.write("receipts",JSONObject().put("files",latest))
                    }
                }
            }
        }
    }
}
