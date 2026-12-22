package com.neoxr.notify.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val LocalGlass=staticCompositionLocalOf {false}
internal fun glassEdge()=BorderStroke(1.dp,Brush.linearGradient(listOf(Color.White.copy(.48f),Color.Gray.copy(.12f),Color.White.copy(.24f))))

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
