package com.neoxr.notify.music

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class Mp3TagData(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val year: String = "",
    val trackNumber: String = "",
    val coverArtBytes: ByteArray? = null,
    val coverArtMime: String = "image/jpeg"
)

sealed class Mp3TagSaveResult {
    data class Success(val updatedTrack: MusicTrack) : Mp3TagSaveResult()
    data class NeedsWritePermission(
        val intentSender: IntentSender? = null,
        val needsLegacyWritePermission: Boolean = false
    ) : Mp3TagSaveResult()
    data class Error(val message: String) : Mp3TagSaveResult()
}

object Mp3TagEditor {

    suspend fun readTags(context: Context, track: MusicTrack): Result<Mp3TagData> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = track.mediaUri()
            if (!isMp3Uri(context, uri)) {
                throw IllegalArgumentException("Only MP3 files are supported")
            }

            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: track.title
                val rawArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                val artist = rawArtist?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: if (track.artist == "Neoxr Music") "" else track.artist
                val rawAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                val album = rawAlbum?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: if (track.album == "Local Music" || track.album == "Imported") "" else track.album
                val genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                    ?.takeIf { it.isNotBlank() } ?: ""
                val year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?.takeIf { it.isNotBlank() } ?: ""
                val trackNum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.takeIf { it.isNotBlank() } ?: ""
                val art = mmr.embeddedPicture
                val mime = detectImageMime(art)

                Mp3TagData(
                    title = title,
                    artist = artist,
                    album = album,
                    genre = genre,
                    year = year,
                    trackNumber = trackNum,
                    coverArtBytes = art,
                    coverArtMime = mime
                )
            } finally {
                runCatching { mmr.release() }
            }
        }
    }

    suspend fun loadAndCompressCoverFromUri(context: Context, imageUri: Uri): Pair<ByteArray, String>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawBytes = context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
                    ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxSide / sample > 1000) {
                    sample *= 2
                }
                val decoded = BitmapFactory.decodeByteArray(
                    rawBytes,
                    0,
                    rawBytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                ) ?: return@runCatching null

                val targetMax = 800
                val scaled = if (decoded.width > targetMax || decoded.height > targetMax) {
                    val scale = targetMax.toFloat() / maxOf(decoded.width, decoded.height)
                    val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                    val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(decoded, w, h, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }

                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                scaled.recycle()
                out.toByteArray() to "image/jpeg"
            }.getOrNull()
        }

    suspend fun saveTags(
        context: Context,
        track: MusicTrack,
        tags: Mp3TagData
    ): Mp3TagSaveResult = withContext(Dispatchers.IO) {
        val uri = track.mediaUri()
        if (!isMp3Uri(context, uri)) {
            return@withContext Mp3TagSaveResult.Error("Only MP3 files are supported")
        }

        if (!track.isCustom && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val hasWrite = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasWrite) {
                return@withContext Mp3TagSaveResult.NeedsWritePermission(needsLegacyWritePermission = true)
            }
        }

        val origTemp = File(context.cacheDir, "mp3_orig_${System.nanoTime()}.tmp")
        val outTemp = File(context.cacheDir, "mp3_out_${System.nanoTime()}.tmp")

        try {
            // 1. Copy original file to temp storage first (never modify original until new file is verified)
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(origTemp).use { output ->
                        input.copyTo(output, 65536)
                        output.flush()
                    }
                } ?: throw IllegalStateException("Cannot open source audio file")
            }
            if (copied.isFailure || !origTemp.exists() || origTemp.length() == 0L) {
                return@withContext Mp3TagSaveResult.Error(
                    copied.exceptionOrNull()?.localizedMessage ?: "Failed to read original file"
                )
            }

            // 2. Locate audio payload boundaries and assemble new ID3v2.3 + original audio
            val (audioStart, audioEnd) = findAudioRange(origTemp)
            val audioLength = (audioEnd - audioStart).coerceAtLeast(0L)
            if (audioLength <= 0L) {
                return@withContext Mp3TagSaveResult.Error("Invalid MP3 audio stream")
            }

            val id3Bytes = buildId3v23Tag(tags)
            FileOutputStream(outTemp).use { out ->
                out.write(id3Bytes)
                FileInputStream(origTemp).use { input ->
                    skipFully(input, audioStart)
                    val buf = ByteArray(65536)
                    var remaining = audioLength
                    while (remaining > 0L) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = input.read(buf, 0, toRead)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        remaining -= read
                    }
                }
                out.flush()
            }

            val expectedSize = id3Bytes.size.toLong() + audioLength
            if (!outTemp.exists() || outTemp.length() != expectedSize) {
                return@withContext Mp3TagSaveResult.Error("Failed to prepare updated MP3 file")
            }

            // 3. Write verified output back to original URI
            val writeOutcome = writeTempToUri(context, uri, outTemp)
            if (writeOutcome != null) {
                return@withContext writeOutcome
            }

            // 4. Refresh MediaStore & Notify MusicPlayer/MusicService
            if (!track.isCustom) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.TITLE, tags.title.ifBlank { track.title })
                        put(MediaStore.Audio.Media.ARTIST, tags.artist.ifBlank { "<unknown>" })
                        put(MediaStore.Audio.Media.ALBUM, tags.album.ifBlank { "<unknown>" })
                    }
                    context.contentResolver.update(uri, values, null, null)
                }
                queryMediaFilePath(context, uri)?.let { path ->
                    MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf("audio/mpeg"), null)
                }
            }
            runCatching { context.contentResolver.notifyChange(uri, null) }

            val updatedTrack = track.copy(
                title = tags.title.ifBlank { track.title },
                artist = tags.artist.ifBlank { "Neoxr Music" },
                album = tags.album.ifBlank { if (track.isCustom) "Imported" else "Local Music" }
            )
            Mp3TagSaveResult.Success(updatedTrack)
        } catch (e: Exception) {
            Mp3TagSaveResult.Error(e.localizedMessage ?: "Failed to save MP3 tags")
        } finally {
            origTemp.delete()
            outTemp.delete()
        }
    }

    private fun writeTempToUri(context: Context, uri: Uri, outTemp: File): Mp3TagSaveResult? {
        try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "rw")
            if (pfd != null) {
                pfd.use { descriptor ->
                    FileOutputStream(descriptor.fileDescriptor).use { fos ->
                        fos.channel.truncate(0)
                        fos.channel.position(0)
                        FileInputStream(outTemp).use { fis ->
                            fis.copyTo(fos, 65536)
                        }
                        fos.flush()
                        runCatching { descriptor.fileDescriptor.sync() }
                    }
                }
                return null
            }
        } catch (sec: SecurityException) {
            return handleWriteSecurityException(context, uri, sec)
        } catch (_: Exception) {
            // Fall through to openOutputStream("wt") if "rw" PFD is unsupported by a SAF provider
        }

        return try {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: return Mp3TagSaveResult.Error("Cannot open file for writing")
            stream.use { os ->
                FileInputStream(outTemp).use { fis ->
                    fis.copyTo(os, 65536)
                }
                os.flush()
            }
            null
        } catch (sec: SecurityException) {
            handleWriteSecurityException(context, uri, sec)
        } catch (e: Exception) {
            Mp3TagSaveResult.Error(e.localizedMessage ?: "Failed to write MP3 file")
        }
    }

    private fun handleWriteSecurityException(
        context: Context,
        uri: Uri,
        sec: SecurityException
    ): Mp3TagSaveResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pi = runCatching {
                MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
            }.getOrNull()
            if (pi != null) {
                return Mp3TagSaveResult.NeedsWritePermission(intentSender = pi.intentSender)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
            return Mp3TagSaveResult.NeedsWritePermission(
                intentSender = sec.userAction.actionIntent.intentSender
            )
        }
        return Mp3TagSaveResult.Error(sec.localizedMessage ?: "Write permission denied")
    }

    internal fun isMp3Uri(context: Context, uri: Uri): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()?.lowercase()
        if (mime == "audio/mpeg" || mime == "audio/mp3") return true

        val name = queryDisplayName(context, uri)?.lowercase()
        if (name != null && name.endsWith(".mp3")) return true

        val head = ByteArray(10)
        val read = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: 0
        }.getOrDefault(0)
        if (read >= 3 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            return true
        }
        if (read >= 2 && (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0) {
            return true
        }
        return false
    }

    internal fun findAudioRange(file: File): Pair<Long, Long> {
        val length = file.length()
        if (length <= 10L) return 0L to length

        var audioStart = 0L
        FileInputStream(file).use { fis ->
            val head = ByteArray(10)
            if (fis.read(head) == 10 &&
                head[0] == 'I'.code.toByte() &&
                head[1] == 'D'.code.toByte() &&
                head[2] == '3'.code.toByte()
            ) {
                val version = head[3].toInt() and 0xFF
                val flags = head[5].toInt() and 0xFF
                val tagSize = ((head[6].toInt() and 0x7F) shl 21) or
                    ((head[7].toInt() and 0x7F) shl 14) or
                    ((head[8].toInt() and 0x7F) shl 7) or
                    (head[9].toInt() and 0x7F)
                val footer = if (version == 4 && (flags and 0x10) != 0) 10L else 0L
                audioStart = (10L + tagSize + footer).coerceAtMost(length)
            }
        }

        var audioEnd = length
        if (length - audioStart >= 128L) {
            FileInputStream(file).use { fis ->
                skipFully(fis, length - 128L)
                val tail = ByteArray(3)
                if (fis.read(tail) == 3 &&
                    tail[0] == 'T'.code.toByte() &&
                    tail[1] == 'A'.code.toByte() &&
                    tail[2] == 'G'.code.toByte()
                ) {
                    audioEnd = length - 128L
                }
            }
        }
        return audioStart to audioEnd
    }

    internal fun buildId3v23Tag(tags: Mp3TagData): ByteArray {
        val frames = ByteArrayOutputStream()

        fun writeFrame(id: String, payload: ByteArray) {
            frames.write(id.toByteArray(Charsets.US_ASCII))
            frames.write((payload.size ushr 24) and 0xFF)
            frames.write((payload.size ushr 16) and 0xFF)
            frames.write((payload.size ushr 8) and 0xFF)
            frames.write(payload.size and 0xFF)
            frames.write(0)
            frames.write(0)
            frames.write(payload)
        }

        fun writeTextFrame(id: String, value: String) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return
            val encoded = trimmed.toByteArray(Charsets.UTF_16LE)
            val payload = ByteArray(3 + encoded.size)
            payload[0] = 0x01 // UTF-16 with BOM
            payload[1] = 0xFF.toByte()
            payload[2] = 0xFE.toByte()
            System.arraycopy(encoded, 0, payload, 3, encoded.size)
            writeFrame(id, payload)
        }

        writeTextFrame("TIT2", tags.title)
        writeTextFrame("TPE1", tags.artist)
        writeTextFrame("TALB", tags.album)
        writeTextFrame("TCON", tags.genre)
        writeTextFrame("TYER", tags.year)
        writeTextFrame("TRCK", tags.trackNumber)

        val art = tags.coverArtBytes
        if (art != null && art.isNotEmpty()) {
            val mime = tags.coverArtMime.ifBlank { detectImageMime(art) }.toByteArray(Charsets.ISO_8859_1)
            val apic = ByteArrayOutputStream(1 + mime.size + 3 + art.size)
            apic.write(0x00) // ISO-8859-1
            apic.write(mime)
            apic.write(0x00) // null-terminated mime
            apic.write(0x03) // Cover (front)
            apic.write(0x00) // empty description
            apic.write(art)
            writeFrame("APIC", apic.toByteArray())
        }

        val frameBytes = frames.toByteArray()
        val tagSize = frameBytes.size
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            0x03, 0x00, 0x00,
            ((tagSize ushr 21) and 0x7F).toByte(),
            ((tagSize ushr 14) and 0x7F).toByte(),
            ((tagSize ushr 7) and 0x7F).toByte(),
            (tagSize and 0x7F).toByte()
        )
        return header + frameBytes
    }

    private fun detectImageMime(bytes: ByteArray?): String {
        if (bytes != null && bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() &&
            bytes[3] == 'G'.code.toByte()
        ) {
            return "image/png"
        }
        return "image/jpeg"
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun queryMediaFilePath(context: Context, uri: Uri): String? = runCatching {
        @Suppress("DEPRECATION")
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Audio.Media.DATA),
            null,
            null,
            null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun skipFully(input: FileInputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) break
                remaining--
            }
        }
    }
}
