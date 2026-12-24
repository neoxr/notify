package com.neoxr.notify.ui

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@UnstableApi
internal suspend fun trimVideo(
    context: Context,
    source: Uri,
    startMs: Long,
    endMs: Long
): Uri = suspendCancellableCoroutine { continuation ->
    val directory = File(context.cacheDir, "media-edits").apply { mkdirs() }
    val output = File(directory, "trimmed_${System.currentTimeMillis()}.mp4")
    val clipping = MediaItem.ClippingConfiguration.Builder()
        .setStartPositionMs(startMs)
        .setEndPositionMs(endMs)
        .build()
    val item = EditedMediaItem.Builder(
        MediaItem.Builder().setUri(source).setClippingConfiguration(clipping).build()
    ).build()
    val transformer = Transformer.Builder(context)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                if (continuation.isActive) {
                    runCatching {
                        FileProvider.getUriForFile(context, context.packageName + ".updates", output)
                    }.onSuccess(continuation::resume).onFailure(continuation::resumeWithException)
                }
            }

            override fun onError(
                composition: androidx.media3.transformer.Composition,
                exportResult: ExportResult,
                exportException: ExportException
            ) {
                if (continuation.isActive) continuation.resumeWithException(exportException)
            }
        })
        .build()
    continuation.invokeOnCancellation {
        runCatching { transformer.cancel() }
        runCatching { output.delete() }
    }
    runCatching { transformer.start(item, output.absolutePath) }
        .onFailure { if (continuation.isActive) continuation.resumeWithException(it) }
}
