package com.neoxr.notify.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neoxr.notify.R

data class AccentOption(
    val id: String,
    val label: String,
    val color: Color,
    val hex: String
)

private val allColors = listOf(
    AccentOption("lime", "Lime", Color(0xFFB8F45B), "#B8F45B"),
    AccentOption("mint", "Mint", Color(0xFF6BE9BD), "#6BE9BD"),
    AccentOption("sky", "Sky blue", Color(0xFF84D6FF), "#84D6FF"),
    AccentOption("lavender", "Lavender", Color(0xFFC4ABFF), "#C4ABFF"),
    AccentOption("rose", "Rose", Color(0xFFFFA6CC), "#FFA6CC"),
    AccentOption("coral", "Coral", Color(0xFFFF9682), "#FF9682"),
    AccentOption("peach", "Peach", Color(0xFFFFBF78), "#FFBF78"),
    AccentOption("gold", "Gold", Color(0xFFFFDA60), "#FFDA60"),
    AccentOption("mono", "Mono", Color(0xFFFFFFFF), "#FFFFFF"),
    AccentOption("blue", "Blue", Color(0xFF3B82F6), "#3B82F6"),
    AccentOption("indigo", "Indigo", Color(0xFF6366F1), "#6366F1"),
    AccentOption("violet", "Violet", Color(0xFF8B5CF6), "#8B5CF6"),
    AccentOption("pink", "Pink", Color(0xFFEC4899), "#EC4899"),
    AccentOption("red", "Red", Color(0xFFEF4444), "#EF4444"),
    AccentOption("orange", "Orange", Color(0xFFF97316), "#F97316"),
    AccentOption("green", "Green", Color(0xFF22C55E), "#22C55E"),
    AccentOption("teal", "Teal", Color(0xFF14B8A6), "#14B8A6"),
    AccentOption("slate", "Slate", Color(0xFF64748B), "#64748B")
)

internal val hexPattern = Regex("#[0-9a-fA-F]{6}")

val accentOptions = allColors.take(8)
val ledOptions = allColors.filter { it.id in setOf("mono", "blue", "red", "green") }

internal fun resolveAccent(value: String): Color {
    if (hexPattern.matches(value)) return Color(0xFF000000L or value.drop(1).toLong(16))
    return allColors.firstOrNull { it.id == value }?.color ?: accentOptions.first().color
}

internal fun Color.foreground() = if (luminance() > .18f) Color.Black else Color.White

private val jakarta = FontFamily(
    Font(R.font.jakarta_regular), Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold), Font(R.font.jakarta_bold, FontWeight.Bold))

private fun typography(family: FontFamily) = Typography().let {
    it.copy(
        displayLarge = it.displayLarge.copy(fontFamily = family),
        displayMedium = it.displayMedium.copy(fontFamily = family),
        displaySmall = it.displaySmall.copy(fontFamily = family),
        headlineLarge = it.headlineLarge.copy(fontFamily = family),
        titleSmall = it.titleSmall.copy(fontFamily = family),
        headlineMedium = it.headlineMedium.copy(fontFamily = family, fontSize = 31.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.Bold),
        headlineSmall = it.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleMedium = it.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        bodyLarge = it.bodyLarge.copy(fontFamily = family), bodyMedium = it.bodyMedium.copy(fontFamily = family),
        bodySmall = it.bodySmall.copy(fontFamily = family), labelLarge = it.labelLarge.copy(fontFamily = family),
        labelMedium = it.labelMedium.copy(fontFamily = family), labelSmall = it.labelSmall.copy(fontFamily = family))
}

private val appType = typography(jakarta)
private val systemType = typography(FontFamily.Default)

internal data class ResolvedTheme(val id:String,val dark:Boolean,val blur:Boolean)

// Keep the appearance of backups created before the two blur variants were split.
internal fun resolveTheme(mode:String,systemDark:Boolean):ResolvedTheme {
    val id=when(mode){
        "glass" -> if(systemDark)"dark_blur" else "light_blur"
        "light","dark","amoled","dark_blur","light_blur" -> mode
        else -> "system"
    }
    val dark=when(id){
        "system" -> systemDark
        "light","light_blur" -> false
        else -> true
    }
    return ResolvedTheme(id,dark,id=="dark_blur" || id=="light_blur")
}

// Android 15 can keep the system button tint when only the app palette changes.
// Keep both the inset and the requested button tint tied to the same OS palette.
@Composable
internal fun navigationSurface(background: Color): Color = when {
    android.os.Build.VERSION.SDK_INT < 35 -> background
    isSystemInDarkTheme() -> Color(0xFF141416)
    else -> Color(0xFFF2F2F4)
}

@Composable
internal fun SystemBarColors(background: Color) {
    val view = LocalView.current
    val dialog = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    val window = dialog ?: generateSequence(view.context) {
        (it as? android.content.ContextWrapper)?.baseContext
    }.filterIsInstance<android.app.Activity>().firstOrNull()?.window ?: return
    val light = background.luminance() > .5f
    val navigation = navigationSurface(background)
    DisposableEffect(window, background, navigation) {
        val decor=window.decorView
        fun applyAppearance() {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            @Suppress("DEPRECATION")
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
            // Also set the window color for three-button navigation on Android 15.
            // Gesture navigation can ignore this and draw over the solid inset instead.
            @Suppress("DEPRECATION")
            window.navigationBarColor = navigation.toArgb()
            if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = true
            val bars = androidx.core.view.WindowCompat.getInsetsController(window, decor)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = navigation.luminance() > .5f
        }
        val focusListener=android.view.ViewTreeObserver.OnWindowFocusChangeListener {focused->
            if(focused)applyAppearance()
        }
        val update=Runnable {applyAppearance()}
        applyAppearance()
        decor.postOnAnimation(update)
        decor.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        onDispose {
            decor.removeCallbacks(update)
            if(decor.viewTreeObserver.isAlive)decor.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
}

@Composable
fun NotifyTheme(mode: String, accentId: String, systemFont: Boolean, shape: String, content: @Composable () -> Unit) {
    val theme = resolveTheme(mode,isSystemInDarkTheme())
    val dark = theme.dark
    val accent = resolveAccent(accentId)
    val ink = if (dark) Color.White else Color(0xFF19191B)
    val paper = if (dark) Color(0xFF242426) else Color(0xFFF4F4F2)
    val bg = if (dark) Color(0xFF101010) else Color(0xFFFFFFFF)
    val line = if (dark) Color(0xFF343437) else Color(0xFFE5E5E2)
    val subtle = if (dark) Color(0xFFBBBBBE) else Color(0xFF606064)
    val colors = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        tertiary = accent, onTertiary = accent.foreground(),
        primary = ink, onPrimary = bg, primaryContainer = line, onPrimaryContainer = ink,
        secondaryContainer = line, onSecondaryContainer = ink, secondary = ink, onSecondary = bg,
        background = bg, onBackground = ink, surface = paper, onSurface = ink,
        surfaceVariant = line, onSurfaceVariant = subtle, surfaceContainer = paper,
        surfaceContainerHigh = paper, surfaceContainerHighest = line, surfaceContainerLow = paper,
        outline = line, outlineVariant = line, surfaceTint = Color.Transparent)
    val radius = when (shape) { "square" -> 4; "round" -> 24; else -> 14 }
    SystemBarColors(if (mode == "amoled") Color.Black else bg)
    MaterialTheme(
        colorScheme = if (mode == "amoled") colors.copy(background=Color.Black, surface=Color(0xff111111)) else colors,
        shapes = Shapes(
            RoundedCornerShape(8.dp), RoundedCornerShape(14.dp), RoundedCornerShape(18.dp),
            RoundedCornerShape(radius.dp), RoundedCornerShape((radius+6).dp)
        ),
        typography = if (systemFont) systemType else appType,
        content = {androidx.compose.runtime.CompositionLocalProvider(LocalGlass provides theme.blur,content=content)}
    )
}
