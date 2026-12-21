package com.neoxr.notify.server

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** Separate authenticated domains prevent a web ticket from being used as a snapshot. */
internal class RoomStorage(val root:File,private val key:SecretKey){
    private fun encrypt(domain:String,bytes:ByteArray):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        cipher.updateAAD(domain.toByteArray())
        return cipher.iv+cipher.doFinal(bytes)
    }
    private fun decrypt(domain:String,bytes:ByteArray):JSONObject {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(domain.toByteArray())
        return JSONObject(cipher.doFinal(bytes,12,bytes.size-12).decodeToString())
    }
    fun seal(data:JSONObject):String=Base64.getUrlEncoder().withoutPadding().encodeToString(encrypt("ticket",data.toString().toByteArray()))
    fun open(ticket:String):JSONObject=decrypt("ticket",Base64.getUrlDecoder().decode(ticket))
    @Synchronized fun read(name:String):JSONObject?=File(root,name).takeIf {it.exists()}?.let {decrypt(name,it.readBytes())}
    @Synchronized fun write(name:String,data:JSONObject){
        check(root.isDirectory || root.mkdirs())
        val tmp=File(root,".$name.tmp")
        try {
            FileOutputStream(tmp).use {out->
                out.write(encrypt(name,data.toString().toByteArray()))
                out.fd.sync()
            }
            Files.move(tmp.toPath(),File(root,name).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }finally{tmp.delete()}
    }
    @Synchronized fun remove(name:String){
        Files.deleteIfExists(File(root,name).toPath())
        File(root,".$name.tmp").delete()
    }
}
