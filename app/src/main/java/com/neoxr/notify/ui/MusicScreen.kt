package com.neoxr.notify.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neoxr.notify.R
import com.neoxr.notify.music.MusicFxState
import com.neoxr.notify.music.MusicPlaybackState
import com.neoxr.notify.music.MusicPlayer
import com.neoxr.notify.music.MusicTrack
import com.neoxr.notify.music.RepeatMode
import com.neoxr.notify.music.SortBy
import com.neoxr.notify.music.eqPresetNames
import com.neoxr.notify.music.filterAndSortTracks
import com.neoxr.notify.music.reverbOptions
import com.neoxr.notify.music.soundEffectPresets
import com.neoxr.notify.music.trackWaveform
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun MusicScreen() {
    val context = LocalContext.current
    val t = LocalStrings.current
    val state by MusicPlayer.state.collectAsStateWithLifecycle()
    val fx by MusicPlayer.fx.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        MusicPlayer.init(context)
    }

    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showFxSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var tagEditTarget by remember { mutableStateOf<MusicTrack?>(null) }
    var deleteTarget by remember { mutableStateOf<MusicTrack?>(null) }
    var pendingDeleteTrack by remember { mutableStateOf<MusicTrack?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        MusicPlayer.refreshLibrary(context)
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) MusicPlayer.addPickedFiles(context, uris)
    }

    val deleteIntentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val target = pendingDeleteTrack
        pendingDeleteTrack = null
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                runCatching { context.contentResolver.delete(target.mediaUri(), null, null) }
            }
            MusicPlayer.removeTrackFromLibrary(context, target)
        }
    }

    val legacyWritePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val target = pendingDeleteTrack
        pendingDeleteTrack = null
        if (granted && target != null) {
            val deleted = runCatching {
                context.contentResolver.delete(target.mediaUri(), null, null) > 0
            }.getOrDefault(false)
            if (deleted) {
                MusicPlayer.removeTrackFromLibrary(context, target)
            }
        }
    }

    fun executeDelete(track: MusicTrack) {
        if (track.isCustom) {
            MusicPlayer.removeTrackFromLibrary(context, track)
            return
        }
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                pendingDeleteTrack = track
                runCatching {
                    val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(track.mediaUri()))
                    deleteIntentLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                }.onFailure { pendingDeleteTrack = null }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                try {
                    val rows = context.contentResolver.delete(track.mediaUri(), null, null)
                    if (rows > 0) MusicPlayer.removeTrackFromLibrary(context, track)
                } catch (sec: RecoverableSecurityException) {
                    pendingDeleteTrack = track
                    deleteIntentLauncher.launch(
                        IntentSenderRequest.Builder(sec.userAction.actionIntent.intentSender).build()
                    )
                } catch (_: Exception) {
                }
            }
            else -> {
                val hasWrite = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
                if (hasWrite) {
                    val deleted = runCatching {
                        context.contentResolver.delete(track.mediaUri(), null, null) > 0
                    }.getOrDefault(false)
                    if (deleted) MusicPlayer.removeTrackFromLibrary(context, track)
                } else {
                    pendingDeleteTrack = track
                    legacyWritePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }
    }

    BackHandler(showNowPlaying) {
        showNowPlaying = false
    }

    val visibleTracks = remember(
        state.tracks,
        state.sortBy,
        state.sortAsc,
        state.favoritesOnly,
        state.favorites,
        state.searchQuery
    ) {
        filterAndSortTracks(
            tracks = state.tracks,
            sortBy = state.sortBy,
            sortAsc = state.sortAsc,
            favoritesOnly = state.favoritesOnly,
            favorites = state.favorites,
            query = state.searchQuery
        )
    }

    AnimatedContent(
        targetState = showNowPlaying && state.current != null,
        transitionSpec = {
            if (targetState) {
                (slideInVertically(tween(340, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(260))) togetherWith
                    fadeOut(tween(200))
            } else {
                fadeIn(tween(240)) togetherWith
                    (slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(200)))
            }
        },
        label = "music_view"
    ) { nowPlaying ->
        if (nowPlaying && state.current != null) {
            NowPlayingView(
                state = state,
                fx = fx,
                onCollapse = { showNowPlaying = false },
                onOpenFx = { showFxSheet = true },
                onOpenMore = { menuTrack = state.current }
            )
        } else {
            LibraryView(
                state = state,
                fx = fx,
                visibleTracks = visibleTracks,
                searchOpen = searchOpen,
                onToggleSearch = {
                    searchOpen = !searchOpen
                    if (!searchOpen) MusicPlayer.setSearchQuery("")
                },
                onRequestPermission = {
                    permissionLauncher.launch(MusicPlayer.requiredAudioPermission())
                },
                onPickFiles = {
                    runCatching { filePicker.launch(arrayOf("audio/*")) }
                },
                onOpenFx = { showFxSheet = true },
                onOpenSort = { showSortSheet = true },
                onOpenNowPlaying = { showNowPlaying = true },
                onTrackMore = { menuTrack = it }
            )
        }
    }

    if (showFxSheet) {
        AudioFxBottomSheet(
            fx = fx,
            onDismiss = { showFxSheet = false }
        )
    }

    if (showSortSheet) {
        SortAndFilterSheet(
            state = state,
            onDismiss = { showSortSheet = false }
        )
    }

    menuTrack?.let { track ->
        TrackOptionsSheet(
            track = track,
            isFavorite = track.id in state.favorites,
            isCurrent = state.current?.id == track.id,
            isPlaying = state.playing && state.current?.id == track.id,
            onDismiss = { menuTrack = null },
            onPlayToggle = {
                if (state.current?.id == track.id) MusicPlayer.togglePlayPause(context)
                else MusicPlayer.playTrack(context, track)
                menuTrack = null
            },
            onToggleFavorite = {
                MusicPlayer.toggleFavorite(track.id)
                menuTrack = null
            },
            onOpenFx = {
                menuTrack = null
                showFxSheet = true
            },
            onEditTags = {
                menuTrack = null
                tagEditTarget = track
            },
            onDelete = {
                menuTrack = null
                deleteTarget = track
            }
        )
    }

    tagEditTarget?.let { track ->
        Mp3TagEditorSheet(
            track = track,
            onDismiss = { tagEditTarget = null }
        )
    }

    deleteTarget?.let { track ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(t.tr("Delete audio?", "Hapus file audio?")) },
            text = {
                Text(
                    t.tr(
                        "\"${track.title}\" will be deleted from your device and removed from the library.",
                        "\"${track.title}\" akan dihapus dari perangkat dan daftar lagu."
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        executeDelete(track)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(t.tr("Delete", "Hapus"))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(t.tr("Cancel", "Batal"))
                }
            }
        )
    }
}

@Composable
private fun LibraryView(
    state: MusicPlaybackState,
    fx: MusicFxState,
    visibleTracks: List<MusicTrack>,
    searchOpen: Boolean,
    onToggleSearch: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickFiles: () -> Unit,
    onOpenFx: () -> Unit,
    onOpenSort: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTrackMore: (MusicTrack) -> Unit
) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    val totalMs = remember(visibleTracks) { visibleTracks.sumOf { it.duration.toLong() } }
    val totalLabel = remember(totalMs) {
        val mins = (totalMs / 60000L).toInt()
        if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "$mins min"
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 12.dp,
                bottom = if (state.current != null) 96.dp else 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(t.tabMusic, style = MaterialTheme.typography.headlineMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(onClick = {
                            if (state.hasPermission) MusicPlayer.refreshLibrary(context)
                            else onRequestPermission()
                        }) {
                            val spin = rememberInfiniteTransition(label = "rescan")
                            val deg by spin.animateFloat(
                                initialValue = 0f,
                                targetValue = 360f,
                                animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
                                label = "rescan_deg"
                            )
                            Icon(
                                painterResource(R.drawable.music_refresh),
                                contentDescription = t.tr("Rescan", "Scan ulang"),
                                modifier = Modifier
                                    .size(21.dp)
                                    .rotate(if (state.scanning) deg else 0f),
                                tint = palette.onBackground
                            )
                        }
                        IconButton(onClick = onToggleSearch) {
                            Icon(
                                painterResource(R.drawable.music_search),
                                contentDescription = t.tr("Search", "Cari"),
                                modifier = Modifier.size(21.dp),
                                tint = if (searchOpen) palette.primary else palette.onBackground.copy(alpha = 0.78f)
                            )
                        }
                        IconButton(onClick = onOpenSort) {
                            Icon(
                                painterResource(R.drawable.music_sort),
                                contentDescription = t.tr("Sort", "Urutkan"),
                                modifier = Modifier.size(21.dp),
                                tint = palette.onBackground
                            )
                        }
                    }
                }
            }

            item {
                AnimatedVisibility(
                    visible = searchOpen,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = MusicPlayer::setSearchQuery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        placeholder = { Text(t.tr("Search songs, artists, albums…", "Cari lagu, artis, album…")) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        colors = notifyFieldColors(),
                        leadingIcon = {
                            Icon(painterResource(R.drawable.music_search), null, Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { MusicPlayer.setSearchQuery("") }) {
                                    Icon(painterResource(R.drawable.chat_cancel), null, Modifier.size(18.dp))
                                }
                            }
                        }
                    )
                }
            }

            // Hero Header Card matching the reference layout
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtwork(
                        track = state.current ?: visibleTracks.firstOrNull(),
                        size = 104.dp,
                        cornerRadius = 18.dp,
                        spinning = state.playing
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${visibleTracks.size} ${t.tr("songs", "lagu")} · $totalLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.onSurfaceVariant
                        )
                        Text(
                            text = if (state.favoritesOnly) t.tr("Favorites", "Favorit")
                            else t.tr("My Music", "Musik Saya"),
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.current?.artist ?: t.tr("Local Library", "Pustaka Lokal"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HeroIconAction(
                                icon = R.drawable.music_folder,
                                description = t.tr("Add audio", "Tambah audio"),
                                active = false,
                                onClick = onPickFiles
                            )
                            HeroIconAction(
                                icon = R.drawable.music_eq,
                                description = "Equalizer & FX",
                                active = fx.eqEnabled && (fx.bassStrength > 0 || fx.reverbPreset != 0.toShort() || fx.eqPreset != "Normal"),
                                onClick = onOpenFx
                            )
                            HeroIconAction(
                                icon = R.drawable.music_sort,
                                description = t.tr("Sort", "Urutkan"),
                                active = false,
                                onClick = onOpenSort
                            )
                        }
                    }
                }
            }

            // Primary Play & Shuffle pill buttons matching reference layout
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { MusicPlayer.playAll(context, shuffleMode = false) },
                        enabled = visibleTracks.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onPrimary
                        )
                    ) {
                        Icon(painterResource(R.drawable.music_play), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t.tr("Play", "Putar"), fontWeight = FontWeight.SemiBold)
                    }

                    Surface(
                        onClick = { MusicPlayer.playAll(context, shuffleMode = true) },
                        enabled = visibleTracks.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = if (LocalGlass.current) palette.surface.copy(alpha = 0.72f) else palette.surfaceVariant,
                        contentColor = palette.onSurface,
                        border = if (LocalGlass.current) glassEdge() else null
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(painterResource(R.drawable.music_shuffle), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(t.tr("Shuffle", "Acak"), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Filter & Sort summary chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !state.favoritesOnly,
                        onClick = { MusicPlayer.setFavoritesOnly(false) },
                        label = { Text(t.tr("All", "Semua")) }
                    )
                    FilterChip(
                        selected = state.favoritesOnly,
                        onClick = { MusicPlayer.setFavoritesOnly(true) },
                        label = { Text(t.tr("Favorites", "Favorit") + " (${state.favorites.size})") }
                    )
                    FilterChip(
                        selected = false,
                        onClick = onOpenSort,
                        label = {
                            val dir = if (state.sortAsc) "↑" else "↓"
                            val sortName = when (state.sortBy) {
                                SortBy.TITLE -> t.tr("Title", "Judul")
                                SortBy.ARTIST -> t.tr("Artist", "Artis")
                                SortBy.DURATION -> t.tr("Duration", "Durasi")
                                SortBy.DATE_ADDED -> t.tr("Added", "Terbaru")
                            }
                            Text("$sortName $dir")
                        }
                    )
                }
            }

            if (!state.hasPermission && state.tracks.isEmpty()) {
                item {
                    Panel(t.tr("Access local music", "Akses musik lokal")) {
                        Text(
                            t.tr(
                                "Allow audio permission to scan songs on your device, or pick audio files manually.",
                                "Izinkan akses audio untuk memindai lagu di perangkat, atau pilih file audio secara manual."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onRequestPermission, modifier = Modifier.weight(1f)) {
                                Text(t.tr("Scan music", "Pindai musik"))
                            }
                            OutlinedButton(onClick = onPickFiles, modifier = Modifier.weight(1f)) {
                                Text(t.tr("Pick files", "Pilih file"))
                            }
                        }
                    }
                }
            } else if (visibleTracks.isEmpty()) {
                item {
                    Panel(t.tr("No tracks found", "Tidak ada lagu")) {
                        Text(
                            t.tr(
                                "Add audio files from your device or adjust your search/filter.",
                                "Tambahkan file audio dari perangkat atau ubah pencarian/filter."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onPickFiles) {
                                Text(t.tr("Add audio files", "Tambah file audio"))
                            }
                            if (!state.hasPermission) {
                                OutlinedButton(onClick = onRequestPermission) {
                                    Text(t.tr("Scan device", "Pindai perangkat"))
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(visibleTracks, key = { _, item -> item.id }) { index, track ->
                    val isCurrent = state.current?.id == track.id
                    val isPlaying = isCurrent && state.playing
                    TrackListItem(
                        index = index + 1,
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isPlaying,
                        isFavorite = track.id in state.favorites,
                        onClick = {
                            if (isCurrent) onOpenNowPlaying()
                            else MusicPlayer.playTrack(context, track)
                        },
                        onMoreClick = { onTrackMore(track) }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = state.scanning,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            )
        }

        // Floating Mini Player docked at bottom (matching right screenshot)
        AnimatedVisibility(
            visible = state.current != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            state.current?.let { currentTrack ->
                FloatingMiniPlayer(
                    track = currentTrack,
                    playing = state.playing,
                    position = state.position,
                    duration = state.duration,
                    isFavorite = currentTrack.id in state.favorites,
                    onClick = onOpenNowPlaying,
                    onTogglePlay = { MusicPlayer.togglePlayPause(context) },
                    onToggleFavorite = { MusicPlayer.toggleFavorite(currentTrack.id) }
                )
            }
        }
    }
}

@Composable
private fun HeroIconAction(
    icon: Int,
    description: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val palette = MaterialTheme.colorScheme
    val bg = if (active) palette.primary else palette.surfaceVariant.copy(alpha = 0.7f)
    val tint = if (active) palette.onPrimary else palette.onSurface
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(17.dp), tint = tint)
    }
}

@Composable
private fun TrackListItem(
    index: Int,
    track: MusicTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val palette = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (isCurrent) palette.surface else Color.Transparent,
        tween(240),
        label = "track_bg"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = bg,
        shadowElevation = if (isCurrent) 2.dp else 0.dp,
        border = if (isCurrent && LocalGlass.current) androidx.compose.foundation.BorderStroke(1.dp, palette.outlineVariant) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.width(28.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isCurrent) {
                    PlayingBarsAnimation(playing = isPlaying, color = palette.primary)
                } else {
                    Text(
                        text = index.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = palette.onBackground
                )
                Text(
                    text = "${track.artist} · ${audioTime(track.duration)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isFavorite) {
                Icon(
                    painterResource(R.drawable.music_heart_filled),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = palette.primary
                )
            }

            IconButton(onClick = onMoreClick, modifier = Modifier.size(32.dp)) {
                Icon(
                    painterResource(R.drawable.music_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = palette.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PlayingBarsAnimation(playing: Boolean, color: Color) {
    val transition = rememberInfiniteTransition(label = "eq_bars")
    val b1 by transition.animateFloat(
        initialValue = 0.25f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), AnimRepeatMode.Reverse),
        label = "b1"
    )
    val b2 by transition.animateFloat(
        initialValue = 0.85f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), AnimRepeatMode.Reverse),
        label = "b2"
    )
    val b3 by transition.animateFloat(
        initialValue = 0.35f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(370, easing = LinearEasing), AnimRepeatMode.Reverse),
        label = "b3"
    )
    Canvas(Modifier.size(18.dp)) {
        val heights = if (playing) listOf(b1, b2, b3) else listOf(0.45f, 0.7f, 0.35f)
        val stroke = 2.6.dp.toPx()
        val gap = (size.width - stroke * 3) / 2f
        heights.forEachIndexed { idx, ratio ->
            val x = stroke / 2f + idx * (stroke + gap)
            val h = size.height * ratio
            drawLine(
                color = color,
                start = Offset(x, size.height),
                end = Offset(x, size.height - h),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun FloatingMiniPlayer(
    track: MusicTrack,
    playing: Boolean,
    position: Int,
    duration: Int,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val palette = MaterialTheme.colorScheme
    val progress = (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val animProgress by animateFloatAsState(progress, tween(180, easing = LinearEasing), label = "mini_prog")

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = palette.primary,
        contentColor = palette.onPrimary,
        shadowElevation = 8.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TrackArtwork(
                    track = track,
                    size = 44.dp,
                    cornerRadius = 11.dp,
                    spinning = playing,
                    solidPlaceholder = true
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = palette.onPrimary
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = palette.onPrimary.copy(alpha = 0.72f)
                    )
                }
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painterResource(if (isFavorite) R.drawable.music_heart_filled else R.drawable.music_heart),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (isFavorite) palette.onPrimary else palette.onPrimary.copy(alpha = 0.65f)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(palette.onPrimary)
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(if (playing) R.drawable.music_pause else R.drawable.music_play),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = palette.primary
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(palette.onPrimary.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animProgress)
                        .height(2.5.dp)
                        .background(palette.onPrimary)
                )
            }
        }
    }
}

@Composable
private fun NowPlayingView(
    state: MusicPlaybackState,
    fx: MusicFxState,
    onCollapse: () -> Unit,
    onOpenFx: () -> Unit,
    onOpenMore: () -> Unit
) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    val track = state.current ?: return
    val isFavorite = track.id in state.favorites
    val fftLevels by MusicPlayer.fftLevels.collectAsStateWithLifecycle()

    var askedVisualizerPerm by rememberSaveable { mutableStateOf(false) }
    val visualizerPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) MusicPlayer.refreshVisualizer()
    }
    LaunchedEffect(state.playing) {
        if (state.playing && !MusicPlayer.hasRecordAudioPermission(context) && !askedVisualizerPerm) {
            askedVisualizerPerm = true
            visualizerPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val artScale by animateFloatAsState(
        targetValue = if (state.playing) 1.0f else 0.92f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "art_scale"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        NowPlayingLavaBackground(
            track = track,
            playing = state.playing
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        painterResource(R.drawable.music_chevron_down),
                        contentDescription = t.tr("Back", "Kembali"),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = t.tr("Now Playing", "Sedang Diputar"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onOpenFx) {
                    val fxActive = fx.eqEnabled && (
                        fx.bassStrength > 0 ||
                            fx.reverbPreset != 0.toShort() ||
                            fx.eqPreset != "Normal" ||
                            fx.soundEffect != "Normal" ||
                            fx.speed != 1.0f ||
                            fx.pitch != 1.0f
                        )
                    Icon(
                        painterResource(R.drawable.music_eq),
                        contentDescription = "Equalizer & FX",
                        modifier = Modifier.size(22.dp),
                        tint = if (fxActive) palette.primary else palette.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Large Album Artwork
            Box(
                modifier = Modifier
                    .scale(artScale)
                    .shadow(elevation = if (state.playing) 18.dp else 6.dp, shape = RoundedCornerShape(26.dp))
            ) {
                TrackArtwork(
                    track = track,
                    size = 272.dp,
                    cornerRadius = 26.dp,
                    spinning = state.playing,
                    solidPlaceholder = true
                )
            }

            Spacer(Modifier.height(22.dp))

            // Heart + Title/Artist + More
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FavoriteHeartButton(
                    isFavorite = isFavorite,
                    activeColor = palette.primary,
                    inactiveColor = palette.onSurfaceVariant,
                    contentDescription = t.tr("Favorite", "Favorit"),
                    onClick = { MusicPlayer.toggleFavorite(track.id) }
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MarqueeFadingTitle(title = track.title)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

            IconButton(onClick = onOpenMore, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(R.drawable.music_more),
                    contentDescription = t.tr("More", "Lainnya"),
                    modifier = Modifier.size(24.dp),
                    tint = palette.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // Interactive Waveform Seekbar (real audio waveform + live FFT when playing, still when paused)
        WaveformSeekbar(
            track = track,
            position = state.position,
            duration = state.duration,
            playing = state.playing,
            fftLevels = fftLevels,
            onSeek = MusicPlayer::seekTo
        )

        Spacer(Modifier.height(18.dp))

        // Main Playback Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(onClick = MusicPlayer::toggleShuffle) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Icon(
                        painterResource(R.drawable.music_shuffle),
                        contentDescription = t.tr("Shuffle", "Acak"),
                        modifier = Modifier.size(22.dp),
                        tint = if (state.shuffle) palette.primary else palette.onSurfaceVariant.copy(alpha = 0.55f)
                    )
                    if (state.shuffle) {
                        Box(Modifier.size(4.dp).background(palette.primary, CircleShape))
                    }
                }
            }

            IconButton(onClick = { MusicPlayer.previous(context) }, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(R.drawable.music_prev),
                    contentDescription = t.tr("Previous", "Sebelumnya"),
                    modifier = Modifier.size(26.dp),
                    tint = palette.onBackground
                )
            }

            Box(
                modifier = Modifier
                    .size(70.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(palette.primary)
                    .clickable { MusicPlayer.togglePlayPause(context) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(if (state.playing) R.drawable.music_pause else R.drawable.music_play),
                    contentDescription = if (state.playing) t.tr("Pause", "Jeda") else t.tr("Play", "Putar"),
                    modifier = Modifier.size(30.dp),
                    tint = palette.onPrimary
                )
            }

            IconButton(onClick = { MusicPlayer.next(context) }, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(R.drawable.music_next),
                    contentDescription = t.tr("Next", "Berikutnya"),
                    modifier = Modifier.size(26.dp),
                    tint = palette.onBackground
                )
            }

            IconButton(onClick = MusicPlayer::cycleRepeat) {
                val repIcon = if (state.repeat == RepeatMode.ONE) R.drawable.music_repeat_one else R.drawable.music_repeat
                val repActive = state.repeat != RepeatMode.OFF
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Icon(
                        painterResource(repIcon),
                        contentDescription = t.tr("Repeat", "Ulangi"),
                        modifier = Modifier.size(22.dp),
                        tint = if (repActive) palette.primary else palette.onSurfaceVariant.copy(alpha = 0.55f)
                    )
                    if (repActive) {
                        Box(Modifier.size(4.dp).background(palette.primary, CircleShape))
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Quick Audio FX Status Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            FxQuickChip(
                label = "FX · ${fx.soundEffect}",
                active = fx.soundEffect != "Normal",
                onClick = onOpenFx
            )
            FxQuickChip("EQ · ${fx.eqPreset}", fx.eqEnabled && fx.eqPreset != "Normal", onOpenFx)
            FxQuickChip("Bass · ${fx.bassStrength / 10}%", fx.eqEnabled && fx.bassStrength > 0, onOpenFx)
            val revLabel = reverbOptions.firstOrNull { it.preset == fx.reverbPreset }?.let {
                t.tr(it.labelEn, it.labelId)
            } ?: "None"
            FxQuickChip("Reverb · $revLabel", fx.eqEnabled && fx.reverbPreset != 0.toShort(), onOpenFx)
            FxQuickChip("%.2fx".format(fx.speed), fx.speed != 1.0f, onOpenFx)
            FxQuickChip("Pitch · %.2fx".format(fx.pitch), fx.pitch != 1.0f, onOpenFx)
        }

        Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MarqueeFadingTitle(title: String) {
    var containerWidth by remember { mutableIntStateOf(0) }
    var textWidth by remember { mutableIntStateOf(0) }
    val isScrolling = containerWidth > 0 && textWidth > containerWidth
    val fadeAlpha by animateFloatAsState(
        targetValue = if (isScrolling) 1f else 0f,
        animationSpec = tween(220),
        label = "marquee_fade"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { containerWidth = it.width }
            .then(
                if (fadeAlpha > 0.01f) {
                    Modifier
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val fadePx = 22.dp.toPx().coerceAtMost(size.width * 0.18f)
                            if (fadePx > 0f) {
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0.0f to Color.Black.copy(alpha = 1f - fadeAlpha),
                                        0.38f to Color.Black.copy(alpha = 1f - fadeAlpha * 0.72f),
                                        0.75f to Color.Black.copy(alpha = 1f - fadeAlpha * 0.25f),
                                        1.0f to Color.Black,
                                        startX = 0f,
                                        endX = fadePx
                                    ),
                                    topLeft = Offset.Zero,
                                    size = Size(fadePx, size.height),
                                    blendMode = BlendMode.DstIn
                                )
                                val rightStart = size.width - fadePx
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0.0f to Color.Black,
                                        0.25f to Color.Black.copy(alpha = 1f - fadeAlpha * 0.25f),
                                        0.62f to Color.Black.copy(alpha = 1f - fadeAlpha * 0.72f),
                                        1.0f to Color.Black.copy(alpha = 1f - fadeAlpha),
                                        startX = rightStart,
                                        endX = size.width
                                    ),
                                    topLeft = Offset(rightStart, 0f),
                                    size = Size(fadePx, size.height),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                        }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            onTextLayout = { result -> textWidth = result.size.width },
            modifier = Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 1000,
                repeatDelayMillis = 1500,
                velocity = 36.dp
            )
        )
    }
}

@Composable
private fun FavoriteHeartButton(
    isFavorite: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    contentDescription: String,
    onClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val burstProgress = remember { Animatable(0f) }
    val scaleAnim = remember { Animatable(1f) }
    var showBurst by remember { mutableStateOf(false) }

    LaunchedEffect(isFavorite) {
        if (!isFavorite) {
            showBurst = false
            burstProgress.snapTo(0f)
            scaleAnim.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium))
        }
    }

    Box(
        modifier = Modifier.size(56.dp),
        contentAlignment = Alignment.Center
    ) {
        if (showBurst) {
            val p = burstProgress.value
            val sparkAngles = remember { listOf(-120f, -72f, -35f, 15f, 55f, 115f, 158f, -162f) }
            val sparkDistFactors = remember { listOf(1.0f, 0.85f, 1.1f, 0.92f, 1.05f, 0.88f, 0.96f, 0.82f) }
            val sparkSizes = remember { listOf(1.0f, 0.78f, 0.92f, 0.72f, 0.88f, 0.75f, 0.95f, 0.7f) }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxRadius = size.minDimension * 0.56f
                val alpha = when {
                    p < 0.2f -> (p / 0.2f).coerceIn(0f, 1f)
                    else -> (1f - (p - 0.2f) / 0.8f).coerceIn(0f, 1f)
                }
                val easedDist = 1f - (1f - p) * (1f - p)
                sparkAngles.forEachIndexed { idx, deg ->
                    val rad = (deg * PI / 180.0).toFloat()
                    val dist = maxRadius * sparkDistFactors[idx] * (0.28f + 0.72f * easedDist)
                    val cx = center.x + cos(rad) * dist
                    val cy = center.y + sin(rad) * dist - (p * 5.dp.toPx())
                    val heartSize = 6.5.dp.toPx() * sparkSizes[idx] * (0.65f + 0.55f * sin(p * PI.toFloat()).coerceAtLeast(0f))
                    val tint = if (idx % 2 == 0) activeColor else activeColor.copy(
                        red = (activeColor.red * 0.85f + 0.15f).coerceIn(0f, 1f),
                        green = (activeColor.green * 0.7f).coerceIn(0f, 1f),
                        blue = (activeColor.blue * 0.85f + 0.15f).coerceIn(0f, 1f)
                    )
                    val path = Path().apply {
                        moveTo(cx, cy + heartSize * 0.35f)
                        cubicTo(
                            cx - heartSize * 0.55f, cy - heartSize * 0.1f,
                            cx - heartSize * 0.55f, cy - heartSize * 0.65f,
                            cx, cy - heartSize * 0.28f
                        )
                        cubicTo(
                            cx + heartSize * 0.55f, cy - heartSize * 0.65f,
                            cx + heartSize * 0.55f, cy - heartSize * 0.1f,
                            cx, cy + heartSize * 0.35f
                        )
                        close()
                    }
                    drawPath(path = path, color = tint.copy(alpha = alpha * 0.92f))
                }
            }
        }

        IconButton(
            onClick = {
                val activating = !isFavorite
                onClick()
                if (activating) {
                    scope.launch {
                        showBurst = true
                        burstProgress.snapTo(0f)
                        launch {
                            scaleAnim.snapTo(1f)
                            scaleAnim.animateTo(
                                targetValue = 1.08f,
                                animationSpec = keyframes {
                                    durationMillis = 560
                                    1.42f at 120
                                    0.90f at 270
                                    1.16f at 410
                                    1.08f at 560
                                }
                            )
                        }
                        burstProgress.animateTo(1f, tween(600, easing = LinearEasing))
                        showBurst = false
                    }
                }
            },
            modifier = Modifier
                .size(48.dp)
                .scale(scaleAnim.value)
        ) {
            Icon(
                painterResource(if (isFavorite) R.drawable.music_heart_filled else R.drawable.music_heart),
                contentDescription = contentDescription,
                modifier = Modifier.size(26.dp),
                tint = if (isFavorite) activeColor else inactiveColor
            )
        }
    }
}

@Composable
private fun NowPlayingLavaBackground(
    track: MusicTrack,
    playing: Boolean
) {
    val context = LocalContext.current
    val palette = MaterialTheme.colorScheme
    val isDark = palette.background.luminance() < 0.5f
    val artVersion = MusicPlayer.state.collectAsStateWithLifecycle().value.artVersion

    var blobColors by remember(track.id, track.uriString, isDark, artVersion) {
        mutableStateOf(defaultLavaColors(palette.primary, palette.tertiary, isDark))
    }
    LaunchedEffect(track.id, track.uriString, isDark, artVersion) {
        val bmp = MusicPlayer.loadAlbumArtBitmap(context, track)
        blobColors = if (bmp != null) {
            extractLavaColors(bmp, isDark, palette.primary, palette.tertiary)
        } else {
            defaultLavaColors(palette.primary, palette.tertiary, isDark)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var phase by remember { mutableFloatStateOf(0f) }
    var speedFactor by remember { mutableFloatStateOf(if (playing) 1f else 0f) }

    LaunchedEffect(playing, isResumed) {
        if (!isResumed) {
            speedFactor = 0f
            return@LaunchedEffect
        }
        if (!playing && speedFactor <= 0.001f) {
            speedFactor = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            val frameNanos = withFrameNanos { it }
            if (lastNanos == 0L) {
                lastNanos = frameNanos
                continue
            }
            val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = frameNanos
            if (playing) {
                speedFactor = (speedFactor + dt * 1.8f).coerceAtMost(1f)
            } else {
                speedFactor = (speedFactor - dt * 1.1f).coerceAtLeast(0f)
            }
            phase += dt * speedFactor * 0.45f
            if (!playing && speedFactor <= 0.001f) {
                speedFactor = 0f
                break
            }
        }
    }

    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(54.dp)
    } else {
        Modifier
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .then(blurMod)
    ) {
        val w = size.width
        val h = size.height
        val minDim = size.minDimension
        val baseAlpha = if (isDark) 0.24f else 0.22f

        val c0 = blobColors.getOrElse(0) { palette.primary }
        val c1 = blobColors.getOrElse(1) { palette.tertiary }
        val c2 = blobColors.getOrElse(2) { c0 }
        val c3 = blobColors.getOrElse(3) { c1 }

        data class BlobSpec(val color: Color, val x: Float, val y: Float, val radius: Float, val alpha: Float)
        val blobs = listOf(
            BlobSpec(
                color = c0,
                x = w * (0.26f + 0.18f * cos(phase * 0.72f)),
                y = h * (0.24f + 0.14f * sin(phase * 0.58f)),
                radius = minDim * (0.58f + 0.09f * sin(phase * 0.91f)),
                alpha = baseAlpha
            ),
            BlobSpec(
                color = c1,
                x = w * (0.74f + 0.16f * sin(phase * 0.64f + 1.4f)),
                y = h * (0.34f + 0.16f * cos(phase * 0.52f + 0.8f)),
                radius = minDim * (0.54f + 0.08f * cos(phase * 0.83f + 1.1f)),
                alpha = baseAlpha * 0.92f
            ),
            BlobSpec(
                color = c2,
                x = w * (0.36f + 0.20f * sin(phase * 0.55f + 2.6f)),
                y = h * (0.70f + 0.15f * cos(phase * 0.68f + 2.1f)),
                radius = minDim * (0.60f + 0.10f * sin(phase * 0.77f + 2.4f)),
                alpha = baseAlpha * 0.88f
            ),
            BlobSpec(
                color = c3,
                x = w * (0.70f + 0.17f * cos(phase * 0.61f + 3.5f)),
                y = h * (0.76f + 0.13f * sin(phase * 0.74f + 3.0f)),
                radius = minDim * (0.52f + 0.08f * cos(phase * 0.95f + 0.5f)),
                alpha = baseAlpha * 0.84f
            )
        )

        blobs.forEach { blob ->
            val center = Offset(blob.x, blob.y)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to blob.color.copy(alpha = blob.alpha),
                    0.42f to blob.color.copy(alpha = blob.alpha * 0.56f),
                    0.75f to blob.color.copy(alpha = blob.alpha * 0.16f),
                    1.0f to Color.Transparent,
                    center = center,
                    radius = blob.radius
                ),
                radius = blob.radius,
                center = center
            )
        }
    }
}

private fun defaultLavaColors(primary: Color, tertiary: Color, isDark: Boolean): List<Color> {
    val base = listOf(
        adaptColorForLava(tertiary, isDark, 0f),
        adaptColorForLava(primary, isDark, 35f),
        adaptColorForLava(tertiary, isDark, -40f),
        adaptColorForLava(primary, isDark, 75f)
    )
    return base
}

private fun extractLavaColors(
    bitmap: android.graphics.Bitmap,
    isDark: Boolean,
    fallbackPrimary: Color,
    fallbackTertiary: Color
): List<Color> {
    val scaled = runCatching {
        android.graphics.Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    }.getOrNull() ?: return defaultLavaColors(fallbackPrimary, fallbackTertiary, isDark)

    val buckets = HashMap<Int, IntArray>()
    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val px = scaled.getPixel(x, y)
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val key = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
            val acc = buckets.getOrPut(key) { IntArray(4) }
            acc[0] += r
            acc[1] += g
            acc[2] += b
            acc[3] += 1
        }
    }
    if (scaled !== bitmap) scaled.recycle()

    val sorted = buckets.values
        .sortedByDescending { acc ->
            val count = acc[3].coerceAtLeast(1)
            val r = acc[0] / count
            val g = acc[1] / count
            val b = acc[2] / count
            val spread = maxOf(r, g, b) - minOf(r, g, b)
            count * (1f + spread / 128f)
        }
        .take(4)
        .map { acc ->
            val count = acc[3].coerceAtLeast(1)
            val c = Color(acc[0] / count, acc[1] / count, acc[2] / count)
            adaptColorForLava(c, isDark, 0f)
        }

    if (sorted.isEmpty()) return defaultLavaColors(fallbackPrimary, fallbackTertiary, isDark)
    val out = sorted.toMutableList()
    while (out.size < 4) {
        out += adaptColorForLava(out[out.size % sorted.size], isDark, (out.size * 28).toFloat())
    }
    return out
}

private fun adaptColorForLava(color: Color, isDark: Boolean, hueShift: Float): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.RGBToHSL(
        (color.red * 255f).toInt().coerceIn(0, 255),
        (color.green * 255f).toInt().coerceIn(0, 255),
        (color.blue * 255f).toInt().coerceIn(0, 255),
        hsl
    )
    hsl[0] = (hsl[0] + hueShift + 360f) % 360f
    if (isDark) {
        hsl[1] = hsl[1].coerceIn(0.38f, 0.62f)
        hsl[2] = hsl[2].coerceIn(0.26f, 0.42f)
    } else {
        hsl[1] = hsl[1].coerceIn(0.42f, 0.68f)
        hsl[2] = hsl[2].coerceIn(0.72f, 0.85f)
    }
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

@Composable
private fun FxQuickChip(label: String, active: Boolean, onClick: () -> Unit) {
    val palette = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (active) palette.primary else palette.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (active) palette.onPrimary else palette.onSurface
        )
    }
}

@Composable
private fun WaveformSeekbar(
    track: MusicTrack,
    position: Int,
    duration: Int,
    playing: Boolean,
    fftLevels: List<Float>,
    onSeek: (Int) -> Unit
) {
    val context = LocalContext.current
    val palette = MaterialTheme.colorScheme
    var bars by remember(track.id, track.uriString) { mutableStateOf(trackWaveform(track.id, 52)) }
    LaunchedEffect(track.id, track.uriString) {
        bars = MusicPlayer.loadTrackWaveform(context, track, 52)
    }

    var scrub by remember(track.id) { mutableStateOf<Float?>(null) }
    val progress = (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(if (playing) 180 else 0, easing = LinearEasing),
        label = "waveform_prog"
    )
    val displayRatio = (scrub ?: animated).coerceIn(0f, 1f)

    Column(Modifier.fillMaxWidth()) {
        val seekModifier = if (duration > 0) {
            Modifier
                .pointerInput(track.id, duration) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width).coerceIn(0f, 1f)
                        onSeek((ratio * duration).toInt())
                    }
                }
                .pointerInput(track.id, duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { scrub = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragCancel = { scrub = null },
                        onDragEnd = {
                            scrub?.let { onSeek((it * duration).toInt()) }
                            scrub = null
                        }
                    ) { change, _ ->
                        change.consume()
                        scrub = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                }
        } else Modifier

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .then(seekModifier)
        ) {
            val inset = 4.dp.toPx()
            val span = (size.width - inset * 2).coerceAtLeast(1f)
            val step = span / (bars.size - 1).coerceAtLeast(1)
            val headX = inset + span * displayRatio
            val stroke = 2.6.dp.toPx()
            val bassEnergy = if (playing && fftLevels.isNotEmpty()) {
                fftLevels.take(6).average().toFloat()
            } else 0f

            bars.forEachIndexed { i, amp ->
                val x = inset + i * step
                val fftAmp = if (playing && i < fftLevels.size) fftLevels[i] else 0f
                val dynamicAmp = if (playing && fftLevels.isNotEmpty()) {
                    (0.08f + amp * 0.18f + fftAmp * 0.88f + bassEnergy * 0.12f).coerceIn(0.08f, 1.0f)
                } else {
                    amp
                }
                val h = (size.height * 0.46f * dynamicAmp).coerceIn(2.5.dp.toPx(), size.height * 0.48f)
                val active = x <= headX
                drawLine(
                    color = if (active) palette.primary else palette.onSurfaceVariant.copy(alpha = 0.28f),
                    start = Offset(x, center.y - h),
                    end = Offset(x, center.y + h),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
            if (duration > 0) {
                drawCircle(
                    color = palette.primary,
                    radius = 4.5.dp.toPx(),
                    center = Offset(headX, center.y)
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = audioTime(scrub?.let { (it * duration).toInt() } ?: position),
                style = MaterialTheme.typography.labelSmall,
                color = palette.onSurfaceVariant
            )
            Text(
                text = audioTime(duration),
                style = MaterialTheme.typography.labelSmall,
                color = palette.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TrackArtwork(
    track: MusicTrack?,
    size: Dp,
    cornerRadius: Dp,
    spinning: Boolean,
    solidPlaceholder: Boolean = false
) {
    val context = LocalContext.current
    val palette = MaterialTheme.colorScheme
    val artVersion = MusicPlayer.state.collectAsStateWithLifecycle().value.artVersion
    var art by remember(track?.id, track?.uriString, artVersion) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(track?.id, track?.uriString, artVersion) {
        art = null
        art = track?.let { MusicPlayer.loadAlbumArt(context, it) }
    }
    val infinite = rememberInfiniteTransition(label = "disc_spin")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "angle"
    )

    val shape = RoundedCornerShape(cornerRadius)
    val bgModifier = if (art == null && solidPlaceholder) {
        Modifier
            .background(palette.surfaceVariant)
            .border(0.75.dp, palette.onPrimary.copy(alpha = 0.22f), shape)
    } else {
        Modifier
            .background(
                Brush.linearGradient(
                    listOf(
                        palette.surfaceVariant,
                        palette.primary.copy(alpha = 0.14f)
                    )
                )
            )
            .border(1.dp, palette.outlineVariant, shape)
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .then(bgModifier),
        contentAlignment = Alignment.Center
    ) {
        if (art != null) {
            Image(
                bitmap = art!!,
                contentDescription = track?.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                painterResource(R.drawable.music_disc),
                contentDescription = null,
                modifier = Modifier
                    .size(size * 0.48f)
                    .rotate(if (spinning) angle else 0f),
                tint = palette.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioFxBottomSheet(
    fx: MusicFxState,
    onDismiss: () -> Unit
) {
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.onSurface
    ) {
        SystemBarColors(palette.surface)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        t.tr("Equalizer & Audio FX", "Equalizer & Efek Audio"),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        t.tr("Bass, reverb & equalizer", "Bass, reverb & equalizer"),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = MusicPlayer::resetFx) {
                        Text(t.tr("Reset", "Reset"))
                    }
                    Switch(
                        checked = fx.eqEnabled,
                        onCheckedChange = MusicPlayer::setEqEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = palette.onTertiary,
                            checkedTrackColor = palette.tertiary,
                            checkedBorderColor = palette.tertiary,
                            uncheckedThumbColor = palette.onSurfaceVariant,
                            uncheckedTrackColor = palette.background,
                            uncheckedBorderColor = palette.outline
                        )
                    )
                }
            }

            // EQ Presets
            Text(t.tr("EQ Preset", "Preset EQ"), style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                eqPresetNames.forEach { preset ->
                    FilterChip(
                        selected = fx.eqPreset == preset,
                        onClick = { MusicPlayer.applyEqPreset(preset) },
                        label = { Text(preset) }
                    )
                }
            }

            // Frequency Bands
            Text(t.tr("Equalizer Bands", "Pita Equalizer"), style = MaterialTheme.typography.titleSmall)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                fx.bands.forEach { band ->
                    val hzLabel = if (band.centerFreqHz >= 1000) "${band.centerFreqHz / 1000} kHz" else "${band.centerFreqHz} Hz"
                    val db = band.level / 100f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(hzLabel, modifier = Modifier.width(58.dp), style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = band.level.toFloat(),
                            onValueChange = { MusicPlayer.setEqBandLevel(band.index, it.roundToInt().toShort()) },
                            valueRange = band.minLevel.toFloat()..band.maxLevel.toFloat(),
                            enabled = fx.eqEnabled,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = palette.primary,
                                activeTrackColor = palette.primary
                            )
                        )
                        Text(
                            text = "%+.1f dB".format(db),
                            modifier = Modifier.width(58.dp),
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.outlineVariant)

            // Bass Boost & Virtualizer
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t.tr("Bass Boost", "Penguat Bass"), style = MaterialTheme.typography.titleSmall)
                    Text("${fx.bassStrength / 10}%", style = MaterialTheme.typography.labelLarge, color = palette.primary)
                }
                Slider(
                    value = fx.bassStrength.toFloat(),
                    onValueChange = { MusicPlayer.setBassStrength(it.roundToInt()) },
                    valueRange = 0f..1000f,
                    enabled = fx.eqEnabled,
                    colors = SliderDefaults.colors(thumbColor = palette.primary, activeTrackColor = palette.primary)
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t.tr("3D Virtualizer", "Virtualizer 3D"), style = MaterialTheme.typography.titleSmall)
                    Text("${fx.virtualizerStrength / 10}%", style = MaterialTheme.typography.labelLarge, color = palette.primary)
                }
                Slider(
                    value = fx.virtualizerStrength.toFloat(),
                    onValueChange = { MusicPlayer.setVirtualizerStrength(it.roundToInt()) },
                    valueRange = 0f..1000f,
                    enabled = fx.eqEnabled,
                    colors = SliderDefaults.colors(thumbColor = palette.primary, activeTrackColor = palette.primary)
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t.tr("Loudness Boost", "Penguat Suara (Preamp)"), style = MaterialTheme.typography.titleSmall)
                    Text("+%.1f dB".format(fx.loudnessGainMb / 100f), style = MaterialTheme.typography.labelLarge, color = palette.primary)
                }
                Slider(
                    value = fx.loudnessGainMb.toFloat(),
                    onValueChange = { MusicPlayer.setLoudnessGain(it.roundToInt()) },
                    valueRange = 0f..1500f,
                    enabled = fx.eqEnabled,
                    colors = SliderDefaults.colors(thumbColor = palette.primary, activeTrackColor = palette.primary)
                )
            }

            HorizontalDivider(color = palette.outlineVariant)

            // Reverb Presets
            Text(t.tr("Reverb", "Reverb / Gema"), style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                reverbOptions.forEach { option ->
                    FilterChip(
                        selected = fx.reverbPreset == option.preset,
                        onClick = { MusicPlayer.setReverbPreset(option.preset) },
                        enabled = fx.eqEnabled,
                        label = { Text(t.tr(option.labelEn, option.labelId)) }
                    )
                }
            }

            // Sound Effects
            Text(t.tr("Sound Effects", "Efek Suara"), style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                soundEffectPresets.forEach { effect ->
                    FilterChip(
                        selected = fx.soundEffect == effect.name,
                        onClick = { MusicPlayer.applySoundEffect(effect.name) },
                        label = { Text(t.tr(effect.labelEn, effect.labelId)) }
                    )
                }
            }

            HorizontalDivider(color = palette.outlineVariant)

            // Speed & Pitch (separate sliders with reset)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(t.tr("Speed & Pitch", "Kecepatan & Pitch"), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = MusicPlayer::resetSpeedAndPitch) {
                        Text(t.tr("Reset", "Reset"))
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t.tr("Speed", "Kecepatan"), style = MaterialTheme.typography.bodyMedium)
                    Text("%.2fx".format(fx.speed), style = MaterialTheme.typography.labelLarge, color = palette.primary)
                }
                Slider(
                    value = fx.speed,
                    onValueChange = MusicPlayer::setSpeed,
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(thumbColor = palette.primary, activeTrackColor = palette.primary)
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pitch", style = MaterialTheme.typography.bodyMedium)
                    Text("%.2fx".format(fx.pitch), style = MaterialTheme.typography.labelLarge, color = palette.primary)
                }
                Slider(
                    value = fx.pitch,
                    onValueChange = MusicPlayer::setPitch,
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(thumbColor = palette.primary, activeTrackColor = palette.primary)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortAndFilterSheet(
    state: MusicPlaybackState,
    onDismiss: () -> Unit
) {
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        contentColor = palette.onSurface
    ) {
        SystemBarColors(palette.surface)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(t.tr("Sort & Filter", "Urutkan & Filter"), style = MaterialTheme.typography.titleLarge)

            val sortOptions = listOf(
                SortBy.TITLE to t.tr("Title", "Judul"),
                SortBy.ARTIST to t.tr("Artist", "Artis"),
                SortBy.DURATION to t.tr("Duration", "Durasi"),
                SortBy.DATE_ADDED to t.tr("Recently Added", "Baru Ditambahkan")
            )
            sortOptions.forEach { (option, label) ->
                val selected = state.sortBy == option
                Surface(
                    onClick = {
                        if (selected) MusicPlayer.toggleSortDirection()
                        else MusicPlayer.setSort(option, true)
                        onDismiss()
                    },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) palette.surfaceVariant else Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        if (selected) {
                            Text(
                                if (state.sortAsc) t.tr("Ascending ↑", "Naik ↑") else t.tr("Descending ↓", "Turun ↓"),
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.primary
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.outlineVariant)

            SwitchRow(
                title = t.tr("Ascending order", "Urutan naik (A–Z / Terpendek)"),
                checked = state.sortAsc,
                onCheckedChange = { MusicPlayer.setSort(state.sortBy, it) }
            )
            SwitchRow(
                title = t.tr("Favorites only", "Hanya favorit"),
                checked = state.favoritesOnly,
                onCheckedChange = MusicPlayer::setFavoritesOnly
            )

            val context = LocalContext.current
            Surface(
                onClick = {
                    MusicPlayer.refreshLibrary(context)
                    onDismiss()
                },
                shape = MaterialTheme.shapes.medium,
                color = palette.surfaceVariant.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        painterResource(R.drawable.music_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = palette.onSurface
                    )
                    Text(t.tr("Rescan device music", "Scan ulang musik"), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackOptionsSheet(
    track: MusicTrack,
    isFavorite: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onPlayToggle: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenFx: () -> Unit,
    onEditTags: () -> Unit,
    onDelete: () -> Unit
) {
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        contentColor = palette.onSurface
    ) {
        SystemBarColors(palette.surface)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TrackArtwork(track = track, size = 48.dp, cornerRadius = 12.dp, spinning = false)
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${track.artist} · ${track.album}", style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = palette.outlineVariant)
            SheetActionRow(
                icon = if (isCurrent && isPlaying) R.drawable.music_pause else R.drawable.music_play,
                label = if (isCurrent && isPlaying) t.tr("Pause", "Jeda") else t.tr("Play", "Putar"),
                onClick = onPlayToggle
            )
            SheetActionRow(
                icon = if (isFavorite) R.drawable.music_heart_filled else R.drawable.music_heart,
                label = if (isFavorite) t.tr("Remove from Favorites", "Hapus dari Favorit") else t.tr("Add to Favorites", "Tambah ke Favorit"),
                onClick = onToggleFavorite
            )
            SheetActionRow(
                icon = R.drawable.music_eq,
                label = t.tr("Equalizer & Audio FX", "Equalizer & Efek Audio"),
                onClick = onOpenFx
            )
            SheetActionRow(
                icon = R.drawable.chat_pencil,
                label = t.tr("Edit MP3 Tags", "Edit Tag MP3"),
                onClick = onEditTags
            )
            SheetActionRow(
                icon = R.drawable.chat_trash,
                label = t.tr("Delete audio", "Hapus file audio"),
                tint = palette.error,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: Int,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = tint
            )
            Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Mp3TagEditorSheet(
    track: MusicTrack,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val palette = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(if (track.artist == "Neoxr Music") "" else track.artist) }
    var album by remember { mutableStateOf(if (track.album == "Local Music" || track.album == "Imported") "" else track.album) }
    var genre by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var trackNumber by remember { mutableStateOf("") }
    var coverArtBytes by remember { mutableStateOf<ByteArray?>(null) }
    var coverArtMime by remember { mutableStateOf("image/jpeg") }

    val previewBitmap = remember(coverArtBytes) {
        coverArtBytes?.let { bytes ->
            runCatching {
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    LaunchedEffect(track.id, track.uriString) {
        loading = true
        errorMessage = null
        com.neoxr.notify.music.Mp3TagEditor.readTags(context, track)
            .onSuccess { data ->
                title = data.title
                artist = data.artist
                album = data.album
                genre = data.genre
                year = data.year
                trackNumber = data.trackNumber
                coverArtBytes = data.coverArtBytes
                coverArtMime = data.coverArtMime
            }
            .onFailure { err ->
                errorMessage = err.localizedMessage ?: t.tr("Only MP3 files are supported", "Hanya file MP3 yang didukung")
            }
        loading = false
    }

    fun currentTagData() = com.neoxr.notify.music.Mp3TagData(
        title = title.trim(),
        artist = artist.trim(),
        album = album.trim(),
        genre = genre.trim(),
        year = year.trim(),
        trackNumber = trackNumber.trim(),
        coverArtBytes = coverArtBytes,
        coverArtMime = coverArtMime
    )

    var performSave: (() -> Unit)? = null

    val writeIntentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            performSave?.invoke()
        } else {
            saving = false
            errorMessage = t.tr("Write permission denied", "Izin menulis ditolak")
        }
    }

    val legacyWriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            performSave?.invoke()
        } else {
            saving = false
            errorMessage = t.tr("Storage write permission denied", "Izin tulis penyimpanan ditolak")
        }
    }

    val coverPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val compressed = com.neoxr.notify.music.Mp3TagEditor.loadAndCompressCoverFromUri(context, uri)
                if (compressed != null) {
                    coverArtBytes = compressed.first
                    coverArtMime = compressed.second
                    errorMessage = null
                } else {
                    errorMessage = t.tr("Failed to load selected image", "Gagal memuat gambar yang dipilih")
                }
            }
        }
    }

    performSave = {
        scope.launch {
            saving = true
            errorMessage = null
            when (val res = com.neoxr.notify.music.Mp3TagEditor.saveTags(context, track, currentTagData())) {
                is com.neoxr.notify.music.Mp3TagSaveResult.Success -> {
                    MusicPlayer.onTrackTagsUpdated(context, res.updatedTrack)
                    saving = false
                    android.widget.Toast.makeText(
                        context,
                        t.tr("MP3 tags saved", "Tag MP3 berhasil disimpan"),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    onDismiss()
                }
                is com.neoxr.notify.music.Mp3TagSaveResult.NeedsWritePermission -> {
                    when {
                        res.intentSender != null -> {
                            writeIntentLauncher.launch(IntentSenderRequest.Builder(res.intentSender).build())
                        }
                        res.needsLegacyWritePermission -> {
                            legacyWriteLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                        else -> {
                            saving = false
                            errorMessage = t.tr("Write permission required", "Izin tulis diperlukan")
                        }
                    }
                }
                is com.neoxr.notify.music.Mp3TagSaveResult.Error -> {
                    saving = false
                    errorMessage = res.message
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.onSurface
    ) {
        SystemBarColors(palette.surface)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                t.tr("Edit MP3 Tags", "Edit Tag MP3"),
                style = MaterialTheme.typography.titleLarge
            )

            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            errorMessage?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = palette.errorContainer
                ) {
                    Text(
                        text = msg,
                        color = palette.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }

            // Cover Art Preview & Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surfaceVariant)
                        .border(1.dp, palette.outlineVariant, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = t.tr("Cover preview", "Pratinjau cover"),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            painterResource(R.drawable.music_disc),
                            contentDescription = null,
                            modifier = Modifier.size(38.dp),
                            tint = palette.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { runCatching { coverPicker.launch("image/*") } },
                        enabled = !loading && !saving,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(t.tr("Change Cover", "Ganti Cover"))
                    }
                    OutlinedButton(
                        onClick = { coverArtBytes = null },
                        enabled = !loading && !saving && coverArtBytes != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(t.tr("Remove Cover", "Hapus Cover"))
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(t.tr("Title", "Judul")) },
                singleLine = true,
                enabled = !loading && !saving,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text(t.tr("Artist", "Artis")) },
                singleLine = true,
                enabled = !loading && !saving,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = album,
                onValueChange = { album = it },
                label = { Text(t.tr("Album", "Album")) },
                singleLine = true,
                enabled = !loading && !saving,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = genre,
                onValueChange = { genre = it },
                label = { Text(t.tr("Genre", "Genre")) },
                singleLine = true,
                enabled = !loading && !saving,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = year,
                    onValueChange = { year = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text(t.tr("Year", "Tahun")) },
                    singleLine = true,
                    enabled = !loading && !saving,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    ),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = trackNumber,
                    onValueChange = { trackNumber = it.filter { ch -> ch.isDigit() || ch == '/' }.take(7) },
                    label = { Text(t.tr("Track No.", "No. Track")) },
                    singleLine = true,
                    enabled = !loading && !saving,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    ),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !saving
                ) {
                    Text(t.tr("Cancel", "Batal"))
                }
                Button(
                    onClick = { performSave?.invoke() },
                    enabled = !loading && !saving
                ) {
                    Text(if (saving) t.tr("Saving...", "Menyimpan...") else t.tr("Save", "Simpan"))
                }
            }
        }
    }
}
