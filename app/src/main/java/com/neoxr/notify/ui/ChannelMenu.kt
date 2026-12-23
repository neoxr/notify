package com.neoxr.notify.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.neoxr.notify.R

internal enum class Channel(val icon: Int) {
    Network(R.drawable.line_wifi), Fcm(R.drawable.line_cloud), Chat(R.drawable.chat_line);

    fun title(t: AppStrings) = when (this) {
        Network -> t.network
        Fcm -> "FCM"
        Chat -> "LTC Chat"
    }

    fun hint(t: AppStrings) = when (this) {
        Network -> t.networkHint
        Fcm -> t.fcmHint
        Chat -> t.tr("LTC stands for Local, Tunnel, and Cloud, the three chat modes.","LTC adalah singkatan dari Local, Tunnel, dan Cloud, tiga mode chat yang tersedia.")
    }
}

@Composable
internal fun ChannelCard(channel: Channel, status: String, active: Boolean, open: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(46.dp).background(if (active) colors.tertiary else colors.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center) {
                Glyph(channel.icon, 24, if (active) colors.onTertiary else colors.onSurface)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(channel.title(t), style = MaterialTheme.typography.titleMedium)
                Text(channel.hint(t), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(status, style = MaterialTheme.typography.labelMedium)
            }
            Glyph(R.drawable.line_next, 18, colors.onSurfaceVariant)
        }
    }
}
