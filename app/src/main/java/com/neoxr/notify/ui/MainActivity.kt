package com.neoxr.notify.ui

import com.neoxr.notify.notify.RecordingBanner
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import com.neoxr.notify.data.SettingsRepository

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        RecordingBanner.foreground = true
    }

    override fun onStop() {
        RecordingBanner.foreground = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = SettingsRepository.get(this)
        setContent {
            val settings by repo.settings.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalStrings provides stringsFor(settings.language)) {
                NotifyTheme(settings.themeMode, settings.accent) {
                    var launching by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                    if (launching) LaunchScreen { launching = false }
                    else Box(Modifier.fillMaxSize()) {
                        NotifyApp(repo)
                        val preview by RecordingBanner.preview.collectAsStateWithLifecycle()
                        preview?.let { item ->
                            Surface(
                                onClick = { RecordingBanner.clear() },
                                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 92.dp).widthIn(max = 420.dp),
                                color = MaterialTheme.colorScheme.inverseSurface,
                                shape = MaterialTheme.shapes.large, shadowElevation = 6.dp
                            ) {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text("Notify · ${item.title}", fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchScreen(finish: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(.9f, tween(580, easing = FastOutSlowInEasing))
        progress.animateTo(1f, tween(90))
        finish()
    }
    val palette = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(palette.background).windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(88.dp).background(Coal, MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_notify_bell, 48, Color.White)
        }
        Spacer(Modifier.height(26.dp))
        Box(Modifier.size(136.dp, 4.dp).background(palette.outlineVariant, CircleShape)) {
            Box(Modifier.fillMaxWidth(progress.value).fillMaxHeight().background(palette.primary, CircleShape))
        }
    }
}

private enum class Tab {
    Home,
    History,
    Settings
}

@Composable
fun NotifyApp(repo: SettingsRepository) {
    val context = LocalContext.current
    val settings by repo.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.Home.name) }
    var channel by rememberSaveable { mutableStateOf<Channel?>(null) }
    val current = Tab.entries.firstOrNull { it.name == tab } ?: Tab.Home
    val t = LocalStrings.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val state = rememberSaveableStateHolder()
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(current != Tab.Home || channel != null) {
        channel = null
        tab = Tab.Home.name
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!keyboard) {
                TabBar(listOf(t.tabHome, t.tabHistory, t.tabSettings), current.ordinal) {
                    if (it == Tab.Home.ordinal) channel = null
                    tab = Tab.entries[it].name
                }
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = current,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                slideInHorizontally(tween(300)) { it * direction } togetherWith
                    slideOutHorizontally(tween(300)) { -it * direction }
            },
            label = "page"
        ) { page ->
            state.SaveableStateProvider(page.name) {
                when (page) {
                    Tab.Home -> HomeScreen(settings, repo, channel) { channel = it }
                    Tab.History -> HistoryScreen()
                    Tab.Settings -> SettingsScreen(settings, repo)
                }
            }
        }
    }
}

val Coal = Color(0xFF19191B)

@Composable
internal fun Glyph(id: Int, size: Int = 20, color: Color = LocalContentColor.current) {
    Icon(painterResource(id), null, Modifier.size(size.dp), tint = color)
}

@Composable
private fun TabBar(tabs: List<String>, current: Int, select: (Int) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val icons = listOf(R.drawable.line_home, R.drawable.line_logs, R.drawable.line_settings)
    Column {
        HorizontalDivider(color = palette.outlineVariant)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val slot = maxWidth / tabs.size
            val position by animateDpAsState(slot * (current + .5f) - 15.dp, tween(300), label = "tab")
            Box(Modifier.offset { IntOffset(position.roundToPx(), 0) }.size(30.dp, 4.dp).background(if (palette.tertiary == palette.background) palette.primary else palette.tertiary, CircleShape))
            Row(Modifier.fillMaxWidth().selectableGroup().padding(top = 6.dp, bottom = 4.dp)) {
                tabs.forEachIndexed { index, label ->
                    val active = current == index
                    val tint = if (active) palette.onSurface else palette.onSurfaceVariant
                    Column(Modifier.weight(1f).selectable(active,
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        role = Role.Tab) { select(index) }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                            Glyph(icons[index], if (active) 23 else 20, tint)
                        }
                        Text(label, style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.Bold else null,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = tint)
                    }
                }
            }
        }
    }
}
