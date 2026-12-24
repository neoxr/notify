package com.neoxr.notify.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.compose.ui.geometry.Offset
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class EditTool { None, Crop, Draw, Censor }

internal fun rotateBitmap(src: Bitmap, degrees: Float = 90f): Bitmap {
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}

internal fun cropBitmap(src: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Bitmap {
    val l = (left.coerceIn(0f, 1f) * src.width).roundToInt().coerceIn(0, src.width - 1)
    val t = (top.coerceIn(0f, 1f) * src.height).roundToInt().coerceIn(0, src.height - 1)
    val r = (right.coerceIn(0f, 1f) * src.width).roundToInt().coerceIn(l + 1, src.width)
    val b = (bottom.coerceIn(0f, 1f) * src.height).roundToInt().coerceIn(t + 1, src.height)
    return Bitmap.createBitmap(src, l, t, r - l, b - t)
}

internal fun applyDrawStroke(
    src: Bitmap,
    points: List<Offset>,
    color: Int,
    strokeFraction: Float = 0.012f
): Bitmap {
    if (points.isEmpty()) return src
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = max(6f, min(out.width, out.height) * strokeFraction)
    }
    if (points.size == 1) {
        val p = points.first()
        canvas.drawPoint(p.x * out.width, p.y * out.height, paint)
    } else {
        val path = Path().apply {
            moveTo(points.first().x * out.width, points.first().y * out.height)
            for (i in 1 until points.size) {
                lineTo(points[i].x * out.width, points[i].y * out.height)
            }
        }
        canvas.drawPath(path, paint)
    }
    return out
}

internal fun applyCensorStrokes(
    src: Bitmap,
    points: List<Offset>,
    radiusFraction: Float = 0.055f
): Bitmap {
    if (points.isEmpty()) return src
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val w = out.width
    val h = out.height
    val radius = max(12, (min(w, h) * radiusFraction).roundToInt())
    val block = max(8, radius / 2)
    val visited = mutableSetOf<Long>()
    val canvas = Canvas(out)
    val paint = Paint()

    for (pt in points) {
        val cx = (pt.x * w).roundToInt()
        val cy = (pt.y * h).roundToInt()
        val bxStart = max(0, ((cx - radius) / block) * block)
        val byStart = max(0, ((cy - radius) / block) * block)
        val bxEnd = min(w, ((cx + radius) / block + 1) * block)
        val byEnd = min(h, ((cy + radius) / block + 1) * block)
        var by = byStart
        while (by < byEnd) {
            var bx = bxStart
            while (bx < bxEnd) {
                val key = (bx.toLong() shl 32) or (by.toLong() and 0xffffffffL)
                if (visited.add(key)) {
                    val sampleX = min(w - 1, bx + block / 2)
                    val sampleY = min(h - 1, by + block / 2)
                    paint.color = src.getPixel(sampleX, sampleY)
                    canvas.drawRect(
                        bx.toFloat(),
                        by.toFloat(),
                        min(w, bx + block).toFloat(),
                        min(h, by + block).toFloat(),
                        paint
                    )
                }
                bx += block
            }
            by += block
        }
    }
    return out
}

internal fun saveEditedBitmap(context: Context, bitmap: Bitmap): Uri {
    val directory = File(context.cacheDir, "media-edits").apply { mkdirs() }
    val file = File(directory, "edited_${System.currentTimeMillis()}.jpg")
    file.outputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
    }
    return FileProvider.getUriForFile(context, context.packageName + ".updates", file)
}
