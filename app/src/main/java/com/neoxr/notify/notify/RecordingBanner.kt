package com.neoxr.notify.notify

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow

internal object RecordingBanner {
    class Preview(val title: String, val body: String)
    val preview = MutableStateFlow<Preview?>(null)
    private val main = Handler(Looper.getMainLooper())
    private var removeOverlay: (() -> Unit)? = null
    var foreground = false
        set(value) {
            field = value
            if (value) removeOverlay?.invoke() else preview.value = null
        }

    fun clear() {
        removeOverlay?.invoke()
        preview.value = null
    }

    fun show(context: Context, title: String, body: String, enabled: Boolean, manual: Boolean) {
        if (!enabled && !manual) return
        val app = context.applicationContext
        main.post {
            if (app.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return@post
            clear()
            val item = Preview(title.take(160), body.take(600))
            if (foreground) {
                preview.value = item
                main.postDelayed({ preview.compareAndSet(item, null) }, 8000)
            } else if (enabled && Settings.canDrawOverlays(app)) {
                runCatching { overlay(app, item) }
            }
        }
    }

    private fun overlay(context: Context, item: Preview) {
        val manager = context.getSystemService(WindowManager::class.java)
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.rgb(29, 32, 35))
            }
        }
        fun line(value: String, bold: Boolean) {
            card.addView(TextView(context).apply {
                text = value
                setTextColor(Color.WHITE)
                textSize = if (bold) 15f else 14f
                if (bold) setTypeface(typeface, Typeface.BOLD)
                maxLines = if (bold) 1 else 4
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        line("Notify · ${item.title}", true)
        line(item.body, false)
        val params = WindowManager.LayoutParams(
            minOf(dp(420), context.resources.displayMetrics.widthPixels - dp(32)),
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(64)
            alpha = 0.8f
        }
        manager.addView(card, params)
        val dismiss = {
            runCatching { manager.removeViewImmediate(card) }
            removeOverlay = null
        }
        removeOverlay = dismiss
        main.postDelayed({ if (removeOverlay === dismiss) dismiss() }, 8000)
    }
}
