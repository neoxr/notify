package com.neoxr.notify.data

import com.neoxr.notify.push.FirebaseClient
import com.neoxr.notify.push.workerOrigin
import org.json.JSONObject
import org.json.JSONArray
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class ConfigBackup(val settings: AppSettings, val client: FirebaseClient?,
    val history: List<HistoryItem> = emptyList(), val network: Boolean = true,
    val firebase: Boolean = true, val includeRules: Boolean = true) {

    fun restore(current: AppSettings): AppSettings {
        var next = settings
        if (!network) next = next.copy(token=current.token, port=current.port, path=current.path, publicUrl=current.publicUrl,
            autoStart=current.autoStart, keepLanAwake=current.keepLanAwake, allowList=current.allowList)
        if (!firebase) next = next.copy(workerUrl=current.workerUrl,profiles=current.profiles,clients=current.clients)
        if (!includeRules) next = next.copy(rules=current.rules)
        return next
    }

    fun encrypt(password: CharArray): ByteArray {
        require(password.size >= 8)
        val rules = JSONArray(settings.rules)
        for (i in 0 until rules.length()) rules.optJSONObject(i)?.remove("soundUri")
        val portable = settings.copy(serverEnabled = false, soundUri = "", soundName = "",rules=rules.toString())
        val selected = ConfigBackup(portable,null,network=network,firebase=firebase,includeRules=includeRules).restore(AppSettings())
        val payload = JSONObject().put("settings", JSONObject(selected.toJson()).put("backupOptions",1))
            .put("network",network).put("firebaseIncluded",firebase).put("includeRules",includeRules)
            .put("history",JSONArray(history.map { it.copy(device="",event="").toJson() }))
        if (firebase) client?.let { payload.put("firebase", JSONObject(it.encode().decodeToString())) }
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
        private const val LIMIT = 8 * 1024 * 1024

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
            for (key in listOf("lockOnScreenOff","richText","inspect","critical","keepPins","maskSensitive")) if (!json.has(key)) json.put(key,false)
            if (!json.has("alertProfile")) json.put("alertProfile","Default")
            if (!json.has("defaultTimeout")) json.put("defaultTimeout",0)
            if (!json.has("keepLanAwake")) json.put("keepLanAwake", false)
            if (!json.has("systemFont")) json.put("systemFont", false)
            if (json.optInt("backupOptions", 0) == 0) {
                val defaults = JSONObject(AppSettings().toJson())
                val legacy = setOf("port","path","serverEnabled","titleTemplate","token","language","designVersion")
                defaults.keys().asSequence().filter { it !in legacy && !json.has(it) }.forEach { json.put(it, defaults.get(it)) }
            }
            val settings = AppSettings.fromJson(json.toString())
            val normalized = JSONObject(settings.toJson())
            require(normalized.keys().asSequence().all { normalized.get(it) == json.get(it) })
            require(settings.retention in retentionDays && settings.capacity in capacities)
            require(settings.scale in 80..140 && settings.rate in 0..10000)
            require(settings.port in 1024..65535 && settings.importance in 2..5)
            require(settings.workerUrl.isEmpty() || workerOrigin(settings.workerUrl) == settings.workerUrl)
            val client = if (root.has("firebase")) {
                FirebaseClient.decode(root.getJSONObject("firebase").toString().toByteArray())
            } else null
            val rows = root.optJSONArray("history") ?: JSONArray()
            require(rows.length() <= 1000)
            val history = (0 until rows.length()).map {
                HistoryItem.fromJson(rows.getJSONObject(it)).copy(device="",event="")
            }
            val profiles = JSONArray(settings.profiles)
            require(profiles.length() <= 32)
            for (i in 0 until profiles.length()) workerOrigin(profiles.getJSONObject(i).getString("url"))
            val clients = JSONArray(settings.clients)
            require(clients.length() <= 16)
            for (i in 0 until clients.length()) FirebaseClient.decode(clients.getJSONObject(i).toString().toByteArray())
            require(JSONArray(settings.rules).length() <= 32)
            return ConfigBackup(settings.copy(serverEnabled = false,
                soundUri = "", soundName = ""), client,history,root.optBoolean("network",true),
                root.optBoolean("firebaseIncluded",true),root.optBoolean("includeRules",true))
        }
    }
}
