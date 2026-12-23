package com.neoxr.notify.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.util.function.Consumer

// Record the underlying window only while an overlay needs it. The participant
// menu also samples its parent dialog, which lives above the activity.
internal class FrostSource(val layer: GraphicsLayer) {
    var users by mutableIntStateOf(0)
    var origin by mutableStateOf(Offset.Unspecified)
    var ready by mutableStateOf(false)
}

internal val LocalFrostSource = staticCompositionLocalOf<FrostSource?> { null }

@Composable
internal fun rememberFrostSource(): FrostSource? {
    val view = LocalView.current
    if (Build.VERSION.SDK_INT < 31 || !view.isHardwareAccelerated) return null
    val manager = view.context.getSystemService(WindowManager::class.java)
    var enabled by remember(manager) { mutableStateOf(manager.isCrossWindowBlurEnabled) }
    DisposableEffect(manager) {
        val listener = Consumer<Boolean> { enabled = it }
        manager.addCrossWindowBlurEnabledListener(listener)
        onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
    }
    if (!enabled) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { FrostSource(layer) }
}

internal fun Modifier.frostSource(source: FrostSource?): Modifier {
    if (source == null) return this
    return onGloballyPositioned { source.origin = it.positionOnScreen() }.drawWithContent {
        if (source.users == 0) {
            source.ready = false
            drawContent()
        } else {
            source.layer.record { this@drawWithContent.drawContent() }
            drawLayer(source.layer)
            source.ready = true
        }
    }
}

@Composable
internal fun Modifier.frostedSurface(
    shape: Shape,
    addShadow: Boolean = true,
    parentPanel: FrostSource? = null,
    offsetY: () -> Float = { 0f }
): Modifier {
    val source = LocalFrostSource.current
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val blurred = if (source != null) rememberGraphicsLayer() else null
    var position by remember { mutableStateOf(Offset.Unspecified) }
    DisposableEffect(source, parentPanel) {
        val layers = listOfNotNull(source, parentPanel)
        layers.forEach { it.users++ }
        onDispose { layers.forEach { it.users-- } }
    }
    val base = if (addShadow) shadow(6.dp, shape, clip = false,
        ambientColor = Color.Black.copy(.22f), spotColor = Color.Black.copy(.24f)) else this
    return base.onGloballyPositioned { position = it.positionOnScreen() }.drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val edge = Brush.verticalGradient(if (dark) listOf(Color.White.copy(.20f), Color.White.copy(.07f))
            else listOf(Color.White.copy(.78f), Color.Black.copy(.09f)))
        val stroke = Stroke(1.4.dp.toPx())
        val tint = if (dark) Color(0xff191a1d) else Color.White
        val glass = Brush.verticalGradient(listOf(tint.copy(.73f), tint.copy(.65f)))
        val sheen = Brush.verticalGradient(listOf(Color.White.copy(if (dark) .045f else .12f), Color.Transparent))
        val radius = 20.dp.toPx()
        blurred?.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        onDrawBehind {
            val y = offsetY()
            translate(top = y) {
                clipPath(path) {
                    if (source != null && blurred != null && source.ready &&
                        position.isSpecified && source.origin.isSpecified && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                        val delta = source.origin - position
                        val panelOrigin = parentPanel?.origin
                        val includePanel = parentPanel?.ready == true && panelOrigin != null && panelOrigin.isSpecified
                        blurred.record {
                            translate(delta.x, delta.y - y) { drawLayer(source.layer) }
                            if (includePanel) {
                                val panel = panelOrigin - position
                                translate(panel.x, panel.y - y) { drawLayer(parentPanel.layer) }
                            }
                        }
                        drawLayer(blurred)
                        drawRect(glass)
                    } else {
                        // Increase opacity when the device cannot blur text underneath.
                        drawRect(tint.copy(.96f))
                    }
                    drawRect(sheen)
                    drawPath(path, edge, style = stroke)
                }
            }
        }
    }
}

@Composable
internal fun FrostedAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    menuSource: FrostSource? = null,
    properties: DialogProperties = DialogProperties()
) {
    AlertDialog(onDismissRequest = onDismissRequest, confirmButton = confirmButton,
        modifier = Modifier.frostSource(menuSource).frostedSurface(AlertDialogDefaults.shape),
        containerColor = Color.Transparent, dismissButton = dismissButton,
        title = title, text = text, properties = properties)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FrostedBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit
) {
    // Material 3 places its draggable anchor inside the caller's modifier.
    // Follow that offset in the background pass only, leaving gestures and layout alone.
    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState,
        modifier = Modifier.frostedSurface(BottomSheetDefaults.ExpandedShape, addShadow = false) {
            sheetState.requireOffset()
        },
        containerColor = Color.Transparent, contentColor = contentColorFor(containerColor),
        dragHandle = dragHandle, content = content)
}

// The platform calendar uses its own theme and text colors. Tint its existing
// drawable in place so the OEM's insets, corners, elevation and padding survive.
internal fun android.app.DatePickerDialog.frostWindow() {
    val target = window ?: return
    val background = target.decorView.background?.mutate() ?: return
    val panel = (background as? android.graphics.drawable.InsetDrawable)?.drawable ?: background
    val density = context.resources.displayMetrics.density
    val value = android.util.TypedValue()
    context.theme.resolveAttribute(android.R.attr.colorBackground, value, true)
    val dark = Color(value.data).luminance() < .5f
    fun tint(enabled: Boolean) {
        if (panel is android.graphics.drawable.GradientDrawable) {
            val base = if (dark) Color(0xff191a1d) else Color.White
            panel.orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
            panel.colors = intArrayOf(base.copy(if (enabled) .74f else .98f).toArgb(),
                base.copy(if (enabled) .67f else .95f).toArgb())
            panel.setStroke(density.toInt().coerceAtLeast(1), Color.White.copy(if (dark) .14f else .5f).toArgb())
        } else {
            panel.alpha = if (enabled) 180 else 245
        }
    }
    if (Build.VERSION.SDK_INT >= 31) {
        val manager = context.getSystemService(WindowManager::class.java)
        target.setBackgroundBlurRadius((20 * density).toInt())
        tint(manager.isCrossWindowBlurEnabled)
        val listener = Consumer<Boolean> { tint(it) }
        target.decorView.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                manager.addCrossWindowBlurEnabledListener(listener)
            }
            override fun onViewDetachedFromWindow(v: android.view.View) {
                manager.removeCrossWindowBlurEnabledListener(listener)
            }
        })
    } else tint(false)
}
