package com.neoxr.notify.ui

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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

internal val LocalGlass=staticCompositionLocalOf {false}
internal fun glassEdge()=BorderStroke(1.dp,Brush.linearGradient(listOf(Color.White.copy(.48f),Color.Gray.copy(.12f),Color.White.copy(.24f))))

@Composable internal fun isDarkTheme()=MaterialTheme.colorScheme.background.luminance()<=.5f

@Composable internal fun glassSurfaceColor(darkAlpha:Float=.68f,lightAlpha:Float=.78f):Color {
    val dark=isDarkTheme()
    return if(dark) Color(0xFF1E1E22).copy(alpha=darkAlpha) else Color(0xFFF6F6F4).copy(alpha=lightAlpha)
}

@Composable internal fun glassDialogEdge():BorderStroke {
    val dark=isDarkTheme()
    return BorderStroke(
        1.dp,
        if(dark) Brush.linearGradient(listOf(Color.White.copy(.34f),Color.White.copy(.08f),Color.White.copy(.20f)))
        else Brush.linearGradient(listOf(Color.White.copy(.90f),Color.Black.copy(.08f),Color.White.copy(.58f)))
    )
}

@Composable internal fun GlassWindowBlur(blurRadiusDp:Int=26){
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
            params.dimAmount=if(dark).28f else .16f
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
            if(glass)GlassWindowBlur(26)
            confirmButton()
        },
        modifier=if(glass)modifier.border(glassDialogEdge(),shape) else modifier,
        dismissButton=dismissButton,
        icon=icon,
        title=title,
        text=text,
        shape=shape,
        containerColor=if(glass)glassSurfaceColor(darkAlpha=.66f,lightAlpha=.76f) else containerColor,
        tonalElevation=if(glass)0.dp else tonalElevation,
        properties=properties
    )
}

@Composable internal fun GlassBackground(){
    val ink=MaterialTheme.colorScheme.onBackground
    Canvas(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).blur(36.dp)){
        val r=size.minDimension
        drawCircle(Brush.radialGradient(listOf(ink.copy(.23f),Color.Transparent),
            Offset(size.width*.18f,size.height*.16f),r*.84f),r*.84f,Offset(size.width*.18f,size.height*.16f))
        drawCircle(Brush.radialGradient(listOf(ink.copy(.18f),Color.Transparent),
            Offset(size.width*.95f,size.height*.73f),r*.8f),r*.8f,Offset(size.width*.95f,size.height*.73f))
    }
}
