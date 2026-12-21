package com.neoxr.notify.server

private val audioTypes = mapOf(
    "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "ogg" to "audio/ogg",
    "opus" to "audio/opus", "wav" to "audio/wav", "aac" to "audio/aac",
    "flac" to "audio/flac", "amr" to "audio/amr", "weba" to "audio/webm",
    "oga" to "audio/ogg", "mid" to "audio/midi", "aiff" to "audio/aiff"
)
private val audioAliases = mapOf(
    "audio/mp3" to "mp3", "audio/x-mpeg" to "mp3", "audio/x-mp3" to "mp3",
    "audio/m4a" to "m4a", "audio/x-m4a" to "m4a", "audio/x-wav" to "wav",
    "audio/wave" to "wav", "audio/vnd.wave" to "wav", "audio/x-flac" to "flac",
    "audio/x-aac" to "aac", "audio/x-opus+ogg" to "opus", "application/ogg" to "ogg"
)
private val visualTypes = setOf("image/jpeg","image/png","image/webp","image/gif","video/mp4",
    "video/webm","video/quicktime","video/3gpp","image/avif")

internal fun shortFileName(name:String):String {
    if(name.length<=150)return name
    val suffix=name.substringAfterLast('.', "").takeIf {it.length in 1..16} ?: return name.take(150)
    return name.take(149-suffix.length)+"."+suffix
}

internal fun fileExtension(name:String,raw:String):String {
    val suffix=name.substringAfterLast('.', "").lowercase()
    if(suffix.isNotBlank() && suffix !in setOf("bin","tmp","dat"))return suffix
    val mime=raw.substringBefore(';').trim().lowercase()
    return audioAliases[mime] ?: audioTypes.entries.firstOrNull {it.value==mime}?.key ?: suffix
}

internal fun attachmentType(name:String,raw:String):String {
    val mime=raw.substringBefore(';').trim().lowercase()
    if(mime in visualTypes || mime in audioTypes.values)return mime
    val ext=audioAliases[mime] ?: name.substringAfterLast('.', "").lowercase()
    return audioTypes[ext] ?: "application/octet-stream"
}
