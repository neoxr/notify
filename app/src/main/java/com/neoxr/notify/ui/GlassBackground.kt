package com.neoxr.notify.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.util.function.Consumer
import kotlin.random.Random

internal val LocalGlass=staticCompositionLocalOf {false}

private val frostGrainBrush:ShaderBrush by lazy {
    val size=64
    val pixels=IntArray(size*size)
    val rng=Random(42)
    for(i in pixels.indices){
        val v=128+rng.nextInt(-96,97)
        val a=rng.nextInt(14,44)
        pixels[i]=(a shl 24) or (v shl 16) or (v shl 8) or v
    }
    val bitmap=Bitmap.createBitmap(pixels,size,size,Bitmap.Config.ARGB_8888)
    ShaderBrush(BitmapShader(bitmap,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT))
}

@Composable internal fun isDarkTheme()=MaterialTheme.colorScheme.background.luminance()<=.5f

/**
 * Tracks whether Android cross-window blur is currently active (API 31+ and not disabled
 * by battery saver or OEM settings). When false, frosted surfaces automatically use a
 * denser milky/smoky opacity so they still read as frosted glass instead of thin plastic.
 */
@Composable internal fun rememberCrossWindowBlurEnabled():Boolean {
    if(Build.VERSION.SDK_INT<Build.VERSION_CODES.S)return false
    val context=LocalContext.current
    val wm=remember(context){context.getSystemService(WindowManager::class.java)} ?: return false
    var enabled by remember(wm){mutableStateOf(runCatching{wm.isCrossWindowBlurEnabled}.getOrDefault(false))}
    DisposableEffect(wm){
        val listener=Consumer<Boolean>{enabled=it}
        runCatching{wm.addCrossWindowBlurEnabledListener(listener)}
        onDispose{runCatching{wm.removeCrossWindowBlurEnabledListener(listener)}}
    }
    return enabled
}

@Composable internal fun glassEdge():BorderStroke {
    val dark=isDarkTheme()
    return BorderStroke(
        1.dp,
        if(dark) Brush.linearGradient(listOf(Color.White.copy(.42f),Color.White.copy(.10f),Color.White.copy(.24f)))
        else Brush.linearGradient(listOf(Color.White.copy(.95f),Color.Black.copy(.08f),Color.White.copy(.68f)))
    )
}

@Composable internal fun glassDialogEdge():BorderStroke {
    val dark=isDarkTheme()
    return BorderStroke(
        1.dp,
        if(dark) Brush.linearGradient(listOf(Color.White.copy(.48f),Color.White.copy(.12f),Color.White.copy(.26f)))
        else Brush.linearGradient(listOf(Color.White.copy(.96f),Color.Black.copy(.10f),Color.White.copy(.72f)))
    )
}

@Composable internal fun glassSurfaceColor(
    darkAlpha:Float=.82f,
    lightAlpha:Float=.88f,
    blurEnabled:Boolean=rememberCrossWindowBlurEnabled()
):Color {
    val dark=isDarkTheme()
    val alpha=if(dark){
        if(blurEnabled) darkAlpha else (darkAlpha+.11f).coerceAtMost(.95f)
    } else {
        if(blurEnabled) lightAlpha else (lightAlpha+.08f).coerceAtMost(.97f)
    }
    return if(dark) Color(0xFF212127).copy(alpha=alpha) else Color(0xFFF5F5F7).copy(alpha=alpha)
}

@Composable internal fun glassScrimColor():Color =
    Color.Black.copy(alpha=if(isDarkTheme()).36f else .20f)

@Composable internal fun Modifier.glassSheenOverlay():Modifier {
    val dark=isDarkTheme()
    return this.drawBehind {
        drawRect(
            brush=Brush.verticalGradient(
                0f to Color.White.copy(alpha=if(dark).10f else .52f),
                .38f to Color.White.copy(alpha=if(dark).025f else .14f),
                1f to Color.Transparent
            )
        )
        drawRect(brush=frostGrainBrush,alpha=if(dark).09f else .06f)
    }
}

/**
 * Multi-layer frosted glass background: satin vertical gradient body, soft top specular sheen,
 * and subtle cached micro-grain texture so surfaces feel etched rather than thinly transparent.
 */
@Composable internal fun Modifier.frostedGlass(
    shape:Shape,
    strong:Boolean=false,
    subtle:Boolean=false,
    blurEnabled:Boolean=if(subtle) true else rememberCrossWindowBlurEnabled()
):Modifier {
    val dark=isDarkTheme()
    val topAlpha=when{
        subtle -> if(dark).78f else .84f
        strong && blurEnabled -> if(dark).80f else .86f
        strong -> if(dark).91f else .95f
        blurEnabled -> if(dark).82f else .87f
        else -> if(dark).92f else .96f
    }
    val bottomAlpha=when{
        subtle -> if(dark).70f else .78f
        strong && blurEnabled -> if(dark).86f else .91f
        strong -> if(dark).94f else .97f
        blurEnabled -> if(dark).86f else .92f
        else -> if(dark).95f else .97f
    }
    val bodyBrush=if(dark){
        Brush.verticalGradient(
            listOf(Color(0xFF2D2D34).copy(alpha=topAlpha),Color(0xFF1A1A20).copy(alpha=bottomAlpha))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0xFFFFFFFF).copy(alpha=topAlpha),Color(0xFFECECF0).copy(alpha=bottomAlpha))
        )
    }
    return this
        .clip(shape)
        .background(bodyBrush)
        .glassSheenOverlay()
}

@Composable internal fun GlassWindowBlur(blurRadiusDp:Int=34){
    if(!LocalGlass.current)return
    val view=LocalView.current
    val dark=isDarkTheme()
    DisposableEffect(view,dark,blurRadiusDp){
        val window=generateSequence(view.parent){it.parent}
            .filterIsInstance<DialogWindowProvider>()
            .firstOrNull()?.window
        if(window!=null){
            val previousDim=window.attributes.dimAmount
            val hadBlur=Build.VERSION.SDK_INT>=Build.VERSION_CODES.S &&
                (window.attributes.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND)!=0
            val previousBlur=if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S)window.attributes.blurBehindRadius else 0
            val density=view.resources.displayMetrics.density
            val params=window.attributes
            params.dimAmount=if(dark).32f else .18f
            if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S){
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                params.blurBehindRadius=(blurRadiusDp*density).toInt().coerceAtLeast(1)
            }
            window.attributes=params
            onDispose {
                val restore=window.attributes
                restore.dimAmount=previousDim
                if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S){
                    if(!hadBlur)window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    restore.blurBehindRadius=previousBlur
                }
                window.attributes=restore
            }
        } else onDispose {}
    }
}

@Composable internal fun GlassAlertDialog(
    onDismissRequest:()->Unit,
    confirmButton:@Composable ()->Unit,
    modifier:Modifier=Modifier,
    dismissButton:(@Composable ()->Unit)?=null,
    icon:(@Composable ()->Unit)?=null,
    title:(@Composable ()->Unit)?=null,
    text:(@Composable ()->Unit)?=null,
    shape:Shape=RoundedCornerShape(24.dp),
    containerColor:Color=MaterialTheme.colorScheme.surfaceContainerHigh,
    tonalElevation:Dp=0.dp,
    properties:DialogProperties=DialogProperties()
){
    val glass=LocalGlass.current
    AlertDialog(
        onDismissRequest=onDismissRequest,
        confirmButton={
            if(glass)GlassWindowBlur(36)
            confirmButton()
        },
        modifier=if(glass)modifier.frostedGlass(shape,strong=true).border(glassDialogEdge(),shape) else modifier,
        dismissButton=dismissButton,
        icon=icon,
        title=title,
        text=text,
        shape=shape,
        containerColor=if(glass)Color.Transparent else containerColor,
        tonalElevation=if(glass)0.dp else tonalElevation,
        properties=properties
    )
}

@Composable internal fun GlassBackground(){
    val ink=MaterialTheme.colorScheme.onBackground
    val accent=MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).blur(44.dp)){
        val r=size.minDimension
        drawCircle(Brush.radialGradient(listOf(ink.copy(.28f),Color.Transparent),
            Offset(size.width*.18f,size.height*.16f),r*.90f),r*.90f,Offset(size.width*.18f,size.height*.16f))
        drawCircle(Brush.radialGradient(listOf(accent.copy(.14f),Color.Transparent),
            Offset(size.width*.82f,size.height*.34f),r*.62f),r*.62f,Offset(size.width*.82f,size.height*.34f))
        drawCircle(Brush.radialGradient(listOf(ink.copy(.22f),Color.Transparent),
            Offset(size.width*.92f,size.height*.74f),r*.86f),r*.86f,Offset(size.width*.92f,size.height*.74f))
    }
}

