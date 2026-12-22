package com.neoxr.notify.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.neoxr.notify.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedbackSheet(title: String, dismiss: () -> Unit = {}, delete: (() -> Unit)? = null,
    description: String? = null,
    options: (@Composable () -> Unit)? = null) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val busy = delete == null
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { !busy || it != SheetValue.Hidden })
    val glass = LocalGlass.current
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = sheet,
        containerColor = if (glass) glassSurfaceColor(darkAlpha = .72f, lightAlpha = .82f) else colors.background,
        scrimColor = if (glass) Color.Black.copy(alpha = if (isDarkTheme()) .34f else .18f) else BottomSheetDefaults.ScrimColor,
        dragHandle = if (busy) null else { { BottomSheetDefaults.DragHandle() } }) {
        if (glass) GlassWindowBlur(24)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val badge = if (busy) Color(0xFF99D9FF) else Color(0xFFFFD671)
            Box(Modifier.size(76.dp).background(badge, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(if (busy) R.drawable.line_cloud else R.drawable.ic_notify_alert, 38, badge.foreground())
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            if (delete == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Text(description ?: t.irreversible, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                options?.invoke()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val button = Modifier.weight(1f).heightIn(min = 50.dp)
                    FilledTonalButton(dismiss, button) { Text(t.cancelColor) }
                    Button(delete, button, colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error, contentColor = colors.onError)) { Text(t.delete) }
                }
            }
        }
    }
}
