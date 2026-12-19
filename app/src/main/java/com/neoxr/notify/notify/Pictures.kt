package com.neoxr.notify.notify

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.net.URI
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal fun imageSource(payload: String): String? {
    if (!payload.contains("image")) return null
    return runCatching { JSONObject(payload).opt("image") as? String }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
}

internal fun trustedImage(raw: String, allowed: String): URI? = runCatching {
    val uri = URI(raw)
    require(uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1,443))
    require(!uri.host.isNullOrBlank() && allowed.split(",").any { it.trim().equals(uri.host, true) })
    uri
}.getOrNull()

private val prefixes = setOf("data:image/png;base64","data:image/jpeg;base64","data:image/jpg;base64","data:image/webp;base64")

internal fun inlineImage(raw: String): ByteArray {
    require(raw.length in 4..1048576)
    val data = if (raw.startsWith("data:",true)) {
        require(raw.substringBefore(',').lowercase() in prefixes)
        raw.substringAfter(',')
    } else raw
    return Base64.getDecoder().decode(data).also { require(it.isNotEmpty()) }
}

private fun bitmap(buffer: ByteArray, size: Int): Bitmap? {
    val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(buffer, 0, size, opt)
    require(opt.outHeight in 1..8192 && opt.outWidth in 1..8192)
    opt.inJustDecodeBounds = false
    opt.inSampleSize = 1
    while (maxOf(opt.outHeight,opt.outWidth) / opt.inSampleSize > 768) opt.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(buffer,0,size,opt)
}

internal fun loadPicture(raw:String,allowed:String):Bitmap? = pictureResult(raw,allowed).getOrNull()

internal fun pictureResult(raw: String, allowed: String): Result<Bitmap> = runCatching {
    if (!raw.contains("://")) {
        val bytes = inlineImage(raw)
        return@runCatching requireNotNull(bitmap(bytes,bytes.size))
    }
    val uri = requireNotNull(trustedImage(raw,allowed)) { "host" }
    val conn = uri.toURL().openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.readTimeout = 3000
        conn.connectTimeout = 3000
        require(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
        require(conn.contentType?.startsWith("image/") == true) { "format" }
        val (buffer, size) = conn.inputStream.use { readPicture(it, conn.contentLength) }
        requireNotNull(bitmap(buffer,size))
    } finally { conn.disconnect() }
}

// Large inline pictures would otherwise be truncated by the 64 KiB history limit.
// Keep the original request in private storage and only small metadata in preferences.
internal const val LOCAL_PICTURE = "notify-attachment:"
internal fun historyPayload(payload: String, data: JSONObject): String {
    if (payload.length <= 65536) return payload
    val image = data.opt("image") as? String ?: return payload.take(65536)
    if (image.isBlank() || image.contains("://")) return payload.take(65536)
    val hash = java.security.MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
    val ref = LOCAL_PICTURE + Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
    val compact = JSONObject(payload).put("image",ref).toString()
    return if (compact.length <= 65536) compact else JSONObject().put("image",ref).toString()
}

internal fun displayPayload(payload: String): String {
    val raw = imageSource(payload)
    if (raw == null || raw.contains("://")) return payload
    return JSONObject(payload).put("image","[Base64]").toString()
}
