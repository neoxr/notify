package com.neoxr.notify.ui

import android.content.Intent
import com.neoxr.notify.notify.NotificationHelper
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF && lock.mode != "off" &&
                SettingsRepository.get(c).settings.value.lockOnScreenOff) lock.locked = true
        }
    }
    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        super.onDestroy()
    }
    private val lock by lazy { AppLock(applicationContext) }
    override fun onStop() {
        lock.stopped()
        super.onStop()
    }
    override fun onStart() {
        lock.started()
        super.onStart()
        com.neoxr.notify.data.HistoryStore.get(this).prune()
    }

    private val updates by viewModels<UpdateModel>()
    private var pendingEntry by mutableStateOf<Long?>(null)

    private fun route(intent: Intent) {
        if (intent.action != NotificationHelper.OPEN_HISTORY) return
        val uri = intent.data ?: return
        if (uri.scheme == "notify" && uri.host == "history" && uri.pathSegments.size == 1) {
            pendingEntry = uri.lastPathSegment?.toLongOrNull()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            route(intent)
        }
        androidx.core.content.ContextCompat.registerReceiver(this,screenReceiver,
            android.content.IntentFilter(Intent.ACTION_SCREEN_OFF),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        enableEdgeToEdge()
        val repo = SettingsRepository.get(this)
        setContent {
            val settings by repo.settings.collectAsStateWithLifecycle()
            val density = LocalDensity.current
            val protect = settings.secure || lock.mode != "off"
            androidx.compose.runtime.SideEffect {
                val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
                if (protect) window.addFlags(flag) else window.clearFlags(flag)
            }
            CompositionLocalProvider(LocalLock provides lock,
                LocalDensity provides androidx.compose.ui.unit.Density(density.density,density.fontScale*settings.scale/100f),
                LocalUpdates provides updates, LocalStrings provides stringsFor(settings.language)) {
                NotifyTheme(settings.themeMode, settings.accent, settings.systemFont, settings.shape) {
                    var launching by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                    if (launching) LaunchScreen { launching = false }
                    else {
                        var entered by remember { mutableStateOf(!lock.locked) }
                        if (!lock.locked) LaunchedEffect(Unit) { entered = true }
                        if (entered) NotifyApp(repo, if (lock.locked) null else pendingEntry) { pendingEntry = null }
                        if (lock.locked) androidx.compose.ui.window.Dialog(onDismissRequest = {},
                            properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress=false,
                                dismissOnClickOutside=false,usePlatformDefaultWidth=false,
                                securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
                            SystemBarColors(MaterialTheme.colorScheme.background)
                            Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.background) { LockedScreen() }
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
        NotifyLogo(88)
        Spacer(Modifier.height(26.dp))
        Box(Modifier.size(136.dp, 4.dp).background(palette.outlineVariant, CircleShape)) {
            Box(Modifier.fillMaxWidth(progress.value).fillMaxHeight().background(palette.primary, CircleShape))
        }
    }
}

private enum class Tab {
    Home,
    History,
    Backup,
    Settings
}

@Composable
fun NotifyApp(repo: SettingsRepository, pendingEntry: Long?, consumed: () -> Unit) {
    InstallerHost()
    val context = LocalContext.current
    val settings by repo.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.Home.name) }
    var channel by rememberSaveable { mutableStateOf<Channel?>(null) }
    var selectedEntry by rememberSaveable { mutableStateOf<Long?>(null) }
    fun openHistory(id: Long?) {
        channel = null
        selectedEntry = id
        tab = Tab.History.name
    }
    LaunchedEffect(pendingEntry) {
        if (pendingEntry != null) {
            openHistory(pendingEntry)
            consumed()
        }
    }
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
        selectedEntry = null
        tab = Tab.Home.name
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!keyboard) {
                TabBar(listOf(t.tabHome, t.tabHistory, t.tabBackup, t.tabSettings), current.ordinal) {
                    if (it == Tab.Home.ordinal) channel = null
                    if (it != Tab.History.ordinal) selectedEntry = null
                    tab = Tab.entries[it].name
                }
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = current,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            transitionSpec = { pageSlide(targetState > initialState) },
            label = "page"
        ) { page ->
            state.SaveableStateProvider(page.name) {
                when (page) {
                    Tab.Home -> HomeScreen(settings, repo, channel, ::openHistory) { channel = it }
                    Tab.History -> HistoryScreen(selectedEntry) { selectedEntry = null }
                    Tab.Backup -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(t.tabBackup, style = MaterialTheme.typography.headlineMedium)
                        BackupPanel(settings, repo)
                    }
                    Tab.Settings -> SettingsScreen(settings, repo)
                }
            }
        }
    }
}

@Composable
internal fun NotifyLogo(size: Int) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(size.dp).background(colors.onBackground, CircleShape), contentAlignment = Alignment.Center) {
        Glyph(R.drawable.ic_notify_bell, size * 56 / 100, colors.background)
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
    val icons = listOf(R.drawable.line_home, R.drawable.line_logs, R.drawable.line_backup, R.drawable.line_settings)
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
