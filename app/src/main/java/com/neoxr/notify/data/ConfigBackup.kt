package com.neoxr.notify.data

import com.neoxr.notify.push.FirebaseClient
import com.neoxr.notify.push.workerOrigin
import org.json.JSONObject
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class ConfigBackup(val settings: AppSettings, val client: FirebaseClient?) {
    fun encrypt(password: CharArray): ByteArray {
        require(password.size >= 8)
        val portable = settings.copy(serverEnabled = false, soundUri = "", soundName = "")
        val payload = JSONObject().put("settings", JSONObject(portable.toJson()))
        client?.let { payload.put("firebase", JSONObject(it.encode().decodeToString())) }
        val plain = payload.toString().toByteArray()
        try {
            require(plain.size <= LIMIT - HEADER - 16)
            val header = ByteArray(HEADER).also { SecureRandom().nextBytes(it) }
            magic.copyInto(header)
            return header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    companion object {
        private val magic = "Notify01".toByteArray()
        private const val HEADER = 8 + 16 + 12
        private const val LIMIT = 1024 * 1024

        private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
            val spec = PBEKeySpec(password, header.copyOfRange(8, 24), 600_000, 256)
            val key = try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
            try {
                return Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header, 24, 12))
                    updateAAD(header)
                }
            } finally {
                key.fill(0)
            }
        }

        fun decrypt(input: InputStream, password: CharArray): ConfigBackup {
            val data = ByteArray(LIMIT + 1)
            var size = 0
            while (size < data.size) {
                val n = input.read(data, size, data.size - size)
                if (n < 0) break
                require(n > 0)
                size += n
            }
            require(size in (HEADER + 17)..LIMIT && data.copyOf(8).contentEquals(magic))
            val plain = cipher(Cipher.DECRYPT_MODE, password, data.copyOf(HEADER))
                .doFinal(data, HEADER, size - HEADER)
            val root = try { JSONObject(plain.decodeToString()) } finally { plain.fill(0) }
            val json = root.getJSONObject("settings")
            // Backups through 1.2.2 used the bundled font.
            if (!json.has("systemFont")) json.put("systemFont", false)
            val settings = AppSettings.fromJson(json.toString())
            val normalized = JSONObject(settings.toJson())
            require(normalized.keys().asSequence().all { normalized.get(it) == json.get(it) })
            require(settings.port in 1024..65535 && settings.importance in 2..5)
            require(settings.workerUrl.isEmpty() || workerOrigin(settings.workerUrl) == settings.workerUrl)
            val client = if (root.has("firebase")) {
                FirebaseClient.decode(root.getJSONObject("firebase").toString().toByteArray())
            } else null
            return ConfigBackup(settings.copy(serverEnabled = false,
                soundUri = "", soundName = ""), client)
        }
    }
}
