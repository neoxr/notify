package com.neoxr.notify.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.data.HistoryItem
import com.neoxr.notify.data.HistoryStore
import com.neoxr.notify.util.Template

@Composable
fun HistoryScreen(target: Long?, clearTarget: () -> Unit) {
    val context = LocalContext.current
    val store = remember { HistoryStore.get(context) }
    val items by store.items.collectAsStateWithLifecycle()
    val t = LocalStrings.current

    Column(Modifier.fillMaxSize()) {
        Text(t.tabHistory, Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            style = MaterialTheme.typography.headlineMedium)
        HistoryList(items, store, target, clearTarget)
    }
}

@Composable
private fun HistoryList(items: List<HistoryItem>, store: HistoryStore, target: Long?, clearTarget: () -> Unit) {
    val t = LocalStrings.current
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var pendingDelete by remember { mutableStateOf<(() -> Unit)?>(null) }
    var clearAll by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val context = LocalContext.current
    val index = if (target == null) -1 else items.indexOfFirst { it.id == target }
    LaunchedEffect(target, index >= 0) {
        if (target == null) return@LaunchedEffect
        pendingDelete = null
        expandedId = null
        if (index >= 0) {
            list.scrollToItem(index)
            kotlinx.coroutines.delay(6500)
        } else {
            // The notification may have been tapped just before the history write completed.
            kotlinx.coroutines.delay(600)
            android.widget.Toast.makeText(context, t.missingAlert, android.widget.Toast.LENGTH_SHORT).show()
        }
        clearTarget()
    }
    pendingDelete?.let { action ->
        FeedbackSheet(if (clearAll) t.confirmClear else t.confirmDelete,
            dismiss = { pendingDelete = null },
            delete = {
                pendingDelete = null
                action()
            })
    }
    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = t.noWebhooksTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = t.noWebhooksSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = t.notificationCount(items.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    clearAll = true
                    pendingDelete = { expandedId = null; store.clear() }
                }) {
                    Text(t.clearAll, color = MaterialTheme.colorScheme.error)
                }
            }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    HistoryCard(
                        item = item,
                        highlighted = item.id == target,
                        expanded = expandedId == item.id,
                        onToggle = {
                            expandedId = if (expandedId == item.id) null else item.id
                        },
                        onDelete = {
                            clearAll = false
                            pendingDelete = {
                                if (expandedId == item.id) expandedId = null
                                store.remove(item.id)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    item: HistoryItem,
    highlighted: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (highlighted) lerp(colors.surface, colors.tertiary, .18f) else colors.surface,
        label = "history highlight")
    Card(
        border = if (highlighted) BorderStroke(2.dp, colors.tertiary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = background),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (highlighted) {
                Surface(color = colors.tertiary, contentColor = colors.onTertiary, shape = MaterialTheme.shapes.small) {
                    Text(t.selectedAlert, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatTimestamp(item.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = item.message,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildString {
                        append(t.fromLabel(item.source))
                        if (!item.delivered) append(t.notNotifiedSuffix)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (expanded) {
                    TextButton(onClick = { copyText(context, t.webhookPayloadLabel, item.payload) }) {
                        Text(t.copy)
                    }
                    TextButton(onClick = onDelete) {
                        Text(t.delete)
                    }
                }
            }
            if (expanded) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = Template.pretty(item.payload),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}
