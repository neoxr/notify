package com.neoxr.notify.server

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal object RoomVault {
    private const val alias="notify.lan.v1"
    private val storage=mutableMapOf<Int,RoomStorage>()
    fun root(c:Context,slot:Int)=File(c.noBackupFilesDir,if(slot==0)"lan" else "lan-$slot")
    fun exists(c:Context,slot:Int)=File(root(c,slot),"profile").exists()
    @Synchronized fun get(c:Context,slot:Int):RoomStorage {
        storage[slot]?.let {return it}
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key=ks.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
        return RoomStorage(root(c,slot),key).also {storage[slot]=it}
    }
}
