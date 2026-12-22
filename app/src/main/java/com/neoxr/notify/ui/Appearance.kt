package com.neoxr.notify.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.neoxr.notify.BuildConfig
import com.neoxr.notify.R
import kotlin.math.roundToInt

@Composable
internal fun notifyFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
)

private fun Color.hex() = "#%06X".format(toArgb() and 0xFFFFFF)

@Composable
internal fun AccentPicker(selected: String, select: (String) -> Unit) {
    ColorPicker(LocalStrings.current.accentColor, selected, accentOptions) { hex ->
        select(accentOptions.firstOrNull { it.hex == hex }?.id ?: hex)
    }
}

@Composable
internal fun ColorPicker(label: String, selected: String, options: List<AccentOption>, select: (String) -> Unit) {
    val t = LocalStrings.current
    var editing by rememberSaveable { mutableStateOf(false) }
    val current = resolveAccent(selected)
    val palette = MaterialTheme.colorScheme
    val preset = options.firstOrNull { it.color == current }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(preset?.label ?: current.hex(), style = MaterialTheme.typography.bodyMedium,
            color = palette.onSurfaceVariant)
    }
    Column(Modifier.selectableGroup()) {
        options.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { option ->
                    val active = option == preset
                    Box(
                        Modifier.weight(1f).height(50.dp)
                            .semantics { contentDescription = option.label }
                            .selectable(active, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null, role = androidx.compose.ui.semantics.Role.RadioButton) {
                                select(option.hex)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val ring = if (active) Modifier.border(1.5.dp, palette.onSurface.copy(alpha = .24f), CircleShape) else Modifier
                        Box(Modifier.size(44.dp).then(ring).padding(4.dp)
                            .background(option.color, CircleShape).border(1.dp, palette.onSurface.copy(alpha = .10f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (active) Glyph(R.drawable.line_match, 21, option.color.foreground())
                        }
                    }
                }
                if (row.size < 4) Spacer(Modifier.weight((4 - row.size).toFloat()))
            }
        }
    }
    OutlinedButton({ editing = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
        border = BorderStroke(1.dp, palette.onSurface.copy(alpha = .14f))) {
        Box(Modifier.size(20.dp).border(1.dp, palette.onSurface.copy(alpha = .10f), CircleShape).background(current, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(t.customColor)
    }
    if (editing) ColorEditor(current, { editing = false }) {
        select(it)
        editing = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorEditor(initial: Color, close: () -> Unit, apply: (String) -> Unit) {
    val t = LocalStrings.current
    var hex by rememberSaveable { mutableStateOf(initial.hex()) }
    val valid = hexPattern.matches(hex)
    val color = if (valid) resolveAccent(hex) else initial
    val glass = LocalGlass.current
    ModalBottomSheet(onDismissRequest = close,
        containerColor = if (glass) glassSurfaceColor(darkAlpha = .72f, lightAlpha = .82f) else MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = if (glass) Color.Black.copy(alpha = if (isDarkTheme()) .34f else .18f) else BottomSheetDefaults.ScrimColor,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        if (glass) GlassWindowBlur(24)
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(t.customColor, style = MaterialTheme.typography.titleMedium)
            Surface(color = color, contentColor = color.foreground(), shape = MaterialTheme.shapes.medium) {
                Text(color.hex(), Modifier.fillMaxWidth().padding(18.dp), style = MaterialTheme.typography.titleLarge)
            }
            OutlinedTextField(
                value = hex,
                onValueChange = { value ->
                    val digits = value.trim().removePrefix("#")
                    if (digits.length <= 6 && digits.all { it in "0123456789abcdefABCDEF" }) {
                        hex = "#" + digits.uppercase()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("HEX (#RRGGBB)") },
                singleLine = true,
                isError = !valid,
                shape = MaterialTheme.shapes.small,
                colors = notifyFieldColors()
            )
            if (!valid) Text(t.invalidHex, color = MaterialTheme.colorScheme.error)
            t.channels.forEachIndexed { index, label ->
                val shift = 16 - index * 8
                val rgb = color.toArgb()
                val channel = (rgb shr shift) and 255
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    Text(channel.toString())
                }
                Slider(channel.toFloat(), { next ->
                    hex = Color((rgb and (255 shl shift).inv()) or (next.roundToInt() shl shift)).hex()
                }, Modifier.semantics { contentDescription = label }, valueRange = 0f..255f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(close, Modifier.weight(1f)) { Text(t.cancelColor) }
                Button({ apply(hex) }, Modifier.weight(1f), enabled = valid) { Text(t.applyColor) }
            }
        }
    }
}

@Composable
internal fun AboutPanel() {
    val t = LocalStrings.current
    val handler = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    Panel(t.about) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NotifyLogo(46)
            Column {
                Text(t.appTitle, style = MaterialTheme.typography.titleMedium)
                Text("${t.version} ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        UpdateCheck()
        Text(t.credits, style = MaterialTheme.typography.bodyMedium)
        Button({
            failed = try {
                handler.openUri("https://neoxr.eu")
                false
            } catch (_: IllegalArgumentException) { true }
            catch (_: ActivityNotFoundException) { true }
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary)) {
            Text(t.visit, Modifier.weight(1f))
            Glyph(R.drawable.line_next)
        }
        if (failed) Text(t.visitFallback, style = MaterialTheme.typography.bodyMedium)
    }
}
