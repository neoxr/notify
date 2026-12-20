package com.neoxr.notify.server

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import java.io.File

/** Decode on a transfer thread, never on the UI or room event thread. */
internal fun chatThumbnail(file:File,mime:String):ByteArray? {
    val bitmap=if(mime.startsWith("video/")){
        val reader=MediaMetadataRetriever()
        try {
            reader.setDataSource(file.absolutePath)
            val width=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val height=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            if(width<=0 || height<=0)return null
            val scale=minOf(1f,512f/maxOf(width,height))
            if(android.os.Build.VERSION.SDK_INT>=27)reader.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                (width*scale).toInt().coerceAtLeast(1),(height*scale).toInt().coerceAtLeast(1))
            else if(width.toLong()*height<=4000000L) reader.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC) else null
        } finally {reader.release()}
    }else{
        val options=BitmapFactory.Options().apply {inJustDecodeBounds=true;inSampleSize=1}
        BitmapFactory.decodeFile(file.path,options)
        if(options.outWidth<=0 || options.outHeight<=0)return null
        while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize>768) options.inSampleSize*=2
        options.inJustDecodeBounds=false
        BitmapFactory.decodeFile(file.path,options)
    } ?: return null
    return try {
        ByteArrayOutputStream().use {output->
            if(bitmap.compress(Bitmap.CompressFormat.JPEG,82,output))output.toByteArray() else null
        }
    } finally {bitmap.recycle()}
}
