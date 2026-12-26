package com.neoxr.notify.music

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class SortBy {
    TITLE,
    ARTIST,
    DURATION,
    DATE_ADDED
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

data class MusicTrack(
    val id: String,
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Int,
    val dateAdded: Long,
    val artUriString: String? = null,
    val isCustom: Boolean = false
) {
    fun mediaUri(): Uri = Uri.parse(uriString)
    fun albumArtUri(): Uri? = artUriString?.let(Uri::parse)
}

data class EqBand(
    val index: Short,
    val centerFreqHz: Int,
    val minLevel: Short,
    val maxLevel: Short,
    val level: Short
)

data class ReverbOption(
    val preset: Short,
    val labelEn: String,
    val labelId: String
)

val reverbOptions = listOf(
    ReverbOption(PresetReverb.PRESET_NONE, "None", "Mati"),
    ReverbOption(PresetReverb.PRESET_SMALLROOM, "Small Room", "Ruang Kecil"),
    ReverbOption(PresetReverb.PRESET_MEDIUMROOM, "Medium Room", "Ruang Sedang"),
    ReverbOption(PresetReverb.PRESET_LARGEROOM, "Large Room", "Ruang Besar"),
    ReverbOption(PresetReverb.PRESET_MEDIUMHALL, "Medium Hall", "Aula Sedang"),
    ReverbOption(PresetReverb.PRESET_LARGEHALL, "Large Hall", "Aula Besar"),
    ReverbOption(PresetReverb.PRESET_PLATE, "Plate", "Plate")
)

val eqPresetNames = listOf(
    "Normal",
    "Bass Boost",
    "Pop",
    "Rock",
    "Jazz",
    "Classical",
    "Vocal",
    "Electronic",
    "Custom"
)

data class MusicFxState(
    val eqEnabled: Boolean = true,
    val bassStrength: Int = 0, // 0..1000
    val virtualizerStrength: Int = 0, // 0..1000
    val reverbPreset: Short = PresetReverb.PRESET_NONE,
    val eqPreset: String = "Normal",
    val bands: List<EqBand> = defaultEqBands(),
    val speed: Float = 1.0f
)

data class MusicPlaybackState(
    val tracks: List<MusicTrack> = emptyList(),
    val current: MusicTrack? = null,
    val playing: Boolean = false,
    val position: Int = 0,
    val duration: Int = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.ALL,
    val sortBy: SortBy = SortBy.TITLE,
    val sortAsc: Boolean = true,
    val favorites: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    val searchQuery: String = "",
    val scanning: Boolean = false,
    val hasPermission: Boolean = false
)

internal fun defaultEqBands(): List<EqBand> {
    val freqs = listOf(60, 230, 910, 3600, 14000)
    return freqs.mapIndexed { idx, hz ->
        EqBand(idx.toShort(), hz, (-1500).toShort(), 1500.toShort(), 0.toShort())
    }
}

internal fun presetBandWeights(preset: String): List<Float> = when (preset) {
    "Bass Boost" -> listOf(0.85f, 0.55f, 0.05f, 0.0f, 0.1f)
    "Pop" -> listOf(-0.1f, 0.3f, 0.5f, 0.35f, -0.1f)
    "Rock" -> listOf(0.55f, 0.25f, -0.15f, 0.35f, 0.6f)
    "Jazz" -> listOf(0.35f, 0.15f, -0.2f, 0.25f, 0.45f)
    "Classical" -> listOf(0.45f, 0.2f, -0.1f, 0.3f, 0.5f)
    "Vocal" -> listOf(-0.35f, -0.1f, 0.6f, 0.55f, 0.15f)
    "Electronic" -> listOf(0.7f, 0.35f, -0.1f, 0.3f, 0.65f)
    else -> listOf(0f, 0f, 0f, 0f, 0f)
}

internal fun filterAndSortTracks(
    tracks: List<MusicTrack>,
    sortBy: SortBy,
    sortAsc: Boolean,
    favoritesOnly: Boolean,
    favorites: Set<String>,
    query: String
): List<MusicTrack> {
    val q = query.trim().lowercase()
    val filtered = tracks.filter { track ->
        (!favoritesOnly || track.id in favorites) &&
            (q.isEmpty() ||
                track.title.lowercase().contains(q) ||
                track.artist.lowercase().contains(q) ||
                track.album.lowercase().contains(q))
    }
    val comparator = when (sortBy) {
        SortBy.TITLE -> compareBy<MusicTrack> { it.title.lowercase() }.thenBy { it.artist.lowercase() }
        SortBy.ARTIST -> compareBy<MusicTrack> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
        SortBy.DURATION -> compareBy<MusicTrack> { it.duration }.thenBy { it.title.lowercase() }
        SortBy.DATE_ADDED -> compareBy<MusicTrack> { it.dateAdded }.thenBy { it.title.lowercase() }
    }
    return if (sortAsc) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
}

internal fun trackWaveform(trackId: String, bars: Int = 52): List<Float> {
    val seed = abs(trackId.hashCode()) % 997 + 17
    return List(bars) { i ->
        val t = i.toFloat() / bars
        val wave = abs(sin(i * 0.58f + seed * 0.13f) * cos(i * 0.21f + seed * 0.07f))
        val envelope = 0.35f + 0.65f * sin(t * Math.PI.toFloat())
        (0.14f + 0.86f * wave * envelope).coerceIn(0.12f, 1.0f)
    }
}

object MusicPlayer {
    private const val PREFS_NAME = "notify_music_prefs"
    private const val KEY_FAVORITES = "favorites"
    private const val KEY_CUSTOM_URIS = "custom_uris"
    private const val KEY_SORT_BY = "sort_by"
    private const val KEY_SORT_ASC = "sort_asc"
    private const val KEY_SHUFFLE = "shuffle"
    private const val KEY_REPEAT = "repeat"
    private const val KEY_EQ_ENABLED = "eq_enabled"
    private const val KEY_BASS = "bass_strength"
    private const val KEY_VIRTUALIZER = "virtualizer_strength"
    private const val KEY_REVERB = "reverb_preset"
    private const val KEY_EQ_PRESET = "eq_preset"
    private const val KEY_EQ_BANDS = "eq_bands"
    private const val KEY_SPEED = "playback_speed"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(MusicPlaybackState())
    val state = _state.asStateFlow()

    private val _fx = MutableStateFlow(MusicFxState())
    val fx = _fx.asStateFlow()

    private var player: MediaPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null
    private var progressJob: Job? = null
    private var audioManager: AudioManager? = null
    private var appContext: Context? = null
    private var initialized = false

    private val artCache = LruCache<String, ImageBitmap>(24)

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(audioAttributes)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                if (_state.value.playing) pause()
            }
        }
        .build()

    fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, requiredAudioPermission()) == PackageManager.PERMISSION_GRANTED

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (audioManager == null) {
            audioManager = app.getSystemService(AudioManager::class.java)
        }
        val granted = hasAudioPermission(app)
        if (!initialized) {
            initialized = true
            runCatching {
                ContextCompat.registerReceiver(
                    app,
                    noisyReceiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
            restorePrefs(app)
            _state.update { it.copy(hasPermission = granted) }
            refreshLibrary(app)
        } else if (granted != _state.value.hasPermission) {
            _state.update { it.copy(hasPermission = granted) }
            if (granted) refreshLibrary(app)
        }
    }

    private fun restorePrefs(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val favs = prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()
        val sortBy = runCatching { SortBy.valueOf(prefs.getString(KEY_SORT_BY, SortBy.TITLE.name) ?: SortBy.TITLE.name) }
            .getOrDefault(SortBy.TITLE)
        val sortAsc = prefs.getBoolean(KEY_SORT_ASC, true)
        val shuffle = prefs.getBoolean(KEY_SHUFFLE, false)
        val repeat = runCatching { RepeatMode.valueOf(prefs.getString(KEY_REPEAT, RepeatMode.ALL.name) ?: RepeatMode.ALL.name) }
            .getOrDefault(RepeatMode.ALL)

        val eqEnabled = prefs.getBoolean(KEY_EQ_ENABLED, true)
        val bass = prefs.getInt(KEY_BASS, 0).coerceIn(0, 1000)
        val virt = prefs.getInt(KEY_VIRTUALIZER, 0).coerceIn(0, 1000)
        val reverb = prefs.getInt(KEY_REVERB, PresetReverb.PRESET_NONE.toInt()).toShort()
        val eqPreset = prefs.getString(KEY_EQ_PRESET, "Normal") ?: "Normal"
        val speed = prefs.getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
        val savedLevels = prefs.getString(KEY_EQ_BANDS, null)
            ?.split(",")
            ?.mapNotNull { it.toShortOrNull() }
            ?: emptyList()
        val bands = defaultEqBands().mapIndexed { idx, band ->
            band.copy(level = savedLevels.getOrElse(idx) { 0.toShort() })
        }

        _state.update {
            it.copy(
                favorites = favs,
                sortBy = sortBy,
                sortAsc = sortAsc,
                shuffle = shuffle,
                repeat = repeat
            )
        }
        _fx.value = MusicFxState(
            eqEnabled = eqEnabled,
            bassStrength = bass,
            virtualizerStrength = virt,
            reverbPreset = reverb,
            eqPreset = eqPreset,
            bands = bands,
            speed = speed
        )
    }

    private fun savePrefs(context: Context? = appContext) {
        val ctx = context ?: return
        val s = _state.value
        val f = _fx.value
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_FAVORITES, s.favorites)
            .putString(KEY_SORT_BY, s.sortBy.name)
            .putBoolean(KEY_SORT_ASC, s.sortAsc)
            .putBoolean(KEY_SHUFFLE, s.shuffle)
            .putString(KEY_REPEAT, s.repeat.name)
            .putBoolean(KEY_EQ_ENABLED, f.eqEnabled)
            .putInt(KEY_BASS, f.bassStrength)
            .putInt(KEY_VIRTUALIZER, f.virtualizerStrength)
            .putInt(KEY_REVERB, f.reverbPreset.toInt())
            .putString(KEY_EQ_PRESET, f.eqPreset)
            .putString(KEY_EQ_BANDS, f.bands.joinToString(",") { it.level.toString() })
            .putFloat(KEY_SPEED, f.speed)
            .apply()
    }

    fun refreshLibrary(context: Context) {
        val app = context.applicationContext
        val granted = hasAudioPermission(app)
        _state.update { it.copy(scanning = true, hasPermission = granted) }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val list = mutableListOf<MusicTrack>()
                if (granted) {
                    list += queryMediaStore(app)
                }
                list += loadSavedCustomTracks(app)
                list.distinctBy { it.uriString }
            }
            _state.update { st ->
                val updatedCurrent = st.current?.let { cur -> loaded.firstOrNull { it.id == cur.id } ?: cur }
                st.copy(tracks = loaded, current = updatedCurrent, scanning = false)
            }
        }
    }

    private fun queryMediaStore(context: Context): List<MusicTrack> {
        val tracks = mutableListOf<MusicTrack>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.ALBUM_ID
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 15000"
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val duration = cursor.getInt(durCol).coerceAtLeast(0)
                    if (duration < 3000) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val albumId = cursor.getLong(albumIdCol)
                    val artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    )
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown Track"
                    val rawArtist = cursor.getString(artistCol)
                    val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist
                    val album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Local Music"
                    val dateAdded = cursor.getLong(dateCol)
                    tracks += MusicTrack(
                        id = "ms:$id",
                        uriString = uri.toString(),
                        title = title,
                        artist = artist,
                        album = album,
                        duration = duration,
                        dateAdded = dateAdded,
                        artUriString = artUri.toString(),
                        isCustom = false
                    )
                }
            }
        }
        return tracks
    }

    private fun loadSavedCustomTracks(context: Context): List<MusicTrack> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uris = prefs.getStringSet(KEY_CUSTOM_URIS, emptySet()).orEmpty()
        return uris.mapNotNull { raw ->
            runCatching { extractTrackFromUri(context, Uri.parse(raw)) }.getOrNull()
        }
    }

    private fun extractTrackFromUri(context: Context, uri: Uri): MusicTrack? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(context, uri)?.substringBeforeLast('.')
                ?: "Audio Track"
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: "Unknown Artist"
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
                ?: "Imported"
            val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            MusicTrack(
                id = "uri:$uri",
                uriString = uri.toString(),
                title = title,
                artist = artist,
                album = album,
                duration = duration,
                dateAdded = System.currentTimeMillis() / 1000L,
                artUriString = null,
                isCustom = true
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    fun addPickedFiles(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        scope.launch {
            val newTracks = withContext(Dispatchers.IO) {
                val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val existing = prefs.getStringSet(KEY_CUSTOM_URIS, emptySet()).orEmpty().toMutableSet()
                val added = mutableListOf<MusicTrack>()
                uris.forEach { uri ->
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    extractTrackFromUri(app, uri)?.let { track ->
                        existing += uri.toString()
                        added += track
                    }
                }
                prefs.edit().putStringSet(KEY_CUSTOM_URIS, existing).apply()
                added
            }
            if (newTracks.isNotEmpty()) {
                _state.update { st ->
                    val merged = (st.tracks + newTracks).distinctBy { it.uriString }
                    st.copy(tracks = merged)
                }
                if (_state.value.current == null) {
                    playTrack(app, newTracks.first())
                }
            }
        }
    }

    suspend fun loadAlbumArt(context: Context, track: MusicTrack): ImageBitmap? {
        artCache.get(track.id)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bmp = runCatching {
                val artUri = track.albumArtUri()
                if (artUri != null) {
                    context.contentResolver.openInputStream(artUri)?.use {
                        BitmapFactory.decodeStream(it)
                    }
                } else {
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(context, track.mediaUri())
                        mmr.embeddedPicture?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                    } finally {
                        runCatching { mmr.release() }
                    }
                }
            }.getOrNull()
            bmp?.asImageBitmap()?.also { artCache.put(track.id, it) }
        }
    }

    fun playTrack(context: Context, track: MusicTrack) {
        val app = context.applicationContext
        appContext = app
        if (audioManager == null) audioManager = app.getSystemService(AudioManager::class.java)
        releasePlayerOnly()

        _state.update {
            it.copy(
                current = track,
                playing = false,
                position = 0,
                duration = track.duration
            )
        }

        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(audioAttributes)
        mp.setOnPreparedListener { ready ->
            if (ready !== player) return@setOnPreparedListener
            val dur = ready.duration.coerceAtLeast(track.duration)
            _state.update { it.copy(duration = dur) }
            attachAudioEffects(ready.audioSessionId)
            applyPlaybackSpeed(ready)
            startPlayback()
        }
        mp.setOnCompletionListener { finished ->
            if (finished !== player) return@setOnCompletionListener
            onTrackCompleted()
        }
        mp.setOnErrorListener { failed, _, _ ->
            if (failed === player) {
                _state.update { it.copy(playing = false) }
            }
            true
        }
        runCatching {
            mp.setDataSource(app, track.mediaUri())
            mp.prepareAsync()
        }.onFailure {
            releasePlayerOnly()
        }
    }

    private fun startPlayback() {
        val mp = player ?: return
        val granted = audioManager?.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!granted) return
        mp.start()
        _state.update { it.copy(playing = true) }
        startProgressTicker()
    }

    fun pause() {
        val mp = player ?: return
        if (_state.value.playing) {
            runCatching { mp.pause() }
            progressJob?.cancel()
            audioManager?.abandonAudioFocusRequest(focusRequest)
            _state.update { it.copy(playing = false, position = mp.currentPosition) }
        }
    }

    fun togglePlayPause(context: Context) {
        val st = _state.value
        if (st.current == null) {
            val list = visibleTracks()
            if (list.isNotEmpty()) playTrack(context, list.first())
            return
        }
        if (player == null) {
            playTrack(context, st.current)
            return
        }
        if (st.playing) pause() else startPlayback()
    }

    fun playAll(context: Context, shuffleMode: Boolean = false) {
        val list = visibleTracks()
        if (list.isEmpty()) return
        if (shuffleMode != _state.value.shuffle) {
            _state.update { it.copy(shuffle = shuffleMode) }
            savePrefs()
        }
        val target = if (shuffleMode) list.random() else list.first()
        playTrack(context, target)
    }

    fun seekTo(ms: Int) {
        val mp = player ?: return
        val dur = _state.value.duration.coerceAtLeast(1)
        val clamped = ms.coerceIn(0, dur)
        runCatching { mp.seekTo(clamped) }
        _state.update { it.copy(position = clamped) }
    }

    fun next(context: Context) {
        val list = visibleTracks()
        if (list.isEmpty()) return
        val current = _state.value.current
        if (_state.value.shuffle && list.size > 1) {
            val candidates = list.filter { it.id != current?.id }
            playTrack(context, candidates.random())
            return
        }
        val idx = list.indexOfFirst { it.id == current?.id }
        val nextIdx = if (idx < 0 || idx + 1 >= list.size) 0 else idx + 1
        playTrack(context, list[nextIdx])
    }

    fun previous(context: Context) {
        if (_state.value.position > 3500) {
            seekTo(0)
            return
        }
        val list = visibleTracks()
        if (list.isEmpty()) return
        val current = _state.value.current
        val idx = list.indexOfFirst { it.id == current?.id }
        val prevIdx = if (idx <= 0) list.lastIndex else idx - 1
        playTrack(context, list[prevIdx])
    }

    private fun onTrackCompleted() {
        val ctx = appContext ?: return
        val st = _state.value
        when (st.repeat) {
            RepeatMode.ONE -> {
                seekTo(0)
                startPlayback()
            }
            RepeatMode.ALL -> next(ctx)
            RepeatMode.OFF -> {
                val list = visibleTracks()
                val idx = list.indexOfFirst { it.id == st.current?.id }
                if (st.shuffle || (idx >= 0 && idx + 1 < list.size)) {
                    next(ctx)
                } else {
                    _state.update { it.copy(playing = false, position = 0) }
                    progressJob?.cancel()
                }
            }
        }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffle = !it.shuffle) }
        savePrefs()
    }

    fun cycleRepeat() {
        _state.update { st ->
            val next = when (st.repeat) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            st.copy(repeat = next)
        }
        savePrefs()
    }

    fun toggleFavorite(trackId: String) {
        _state.update { st ->
            val next = if (trackId in st.favorites) st.favorites - trackId else st.favorites + trackId
            st.copy(favorites = next)
        }
        savePrefs()
    }

    fun setFavoritesOnly(only: Boolean) {
        _state.update { it.copy(favoritesOnly = only) }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setSort(sortBy: SortBy, ascending: Boolean = _state.value.sortAsc) {
        _state.update { it.copy(sortBy = sortBy, sortAsc = ascending) }
        savePrefs()
    }

    fun toggleSortDirection() {
        _state.update { it.copy(sortAsc = !it.sortAsc) }
        savePrefs()
    }

    fun visibleTracks(): List<MusicTrack> {
        val st = _state.value
        return filterAndSortTracks(
            tracks = st.tracks,
            sortBy = st.sortBy,
            sortAsc = st.sortAsc,
            favoritesOnly = st.favoritesOnly,
            favorites = st.favorites,
            query = st.searchQuery
        )
    }

    // Audio FX Controls
    fun setEqEnabled(enabled: Boolean) {
        _fx.update { it.copy(eqEnabled = enabled) }
        runCatching {
            equalizer?.enabled = enabled
            bassBoost?.enabled = enabled && _fx.value.bassStrength > 0
            virtualizer?.enabled = enabled && _fx.value.virtualizerStrength > 0
            presetReverb?.enabled = enabled && _fx.value.reverbPreset != PresetReverb.PRESET_NONE
        }
        savePrefs()
    }

    fun setBassStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _fx.update { it.copy(bassStrength = clamped) }
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = _fx.value.eqEnabled && clamped > 0
                if (bb.strengthSupported) bb.setStrength(clamped.toShort())
            }
        }
        savePrefs()
    }

    fun setVirtualizerStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _fx.update { it.copy(virtualizerStrength = clamped) }
        runCatching {
            virtualizer?.let { virt ->
                virt.enabled = _fx.value.eqEnabled && clamped > 0
                if (virt.strengthSupported) virt.setStrength(clamped.toShort())
            }
        }
        savePrefs()
    }

    fun setReverbPreset(preset: Short) {
        _fx.update { it.copy(reverbPreset = preset) }
        runCatching {
            presetReverb?.let { rev ->
                rev.preset = preset
                rev.enabled = _fx.value.eqEnabled && preset != PresetReverb.PRESET_NONE
            }
        }
        savePrefs()
    }

    fun setEqBandLevel(index: Short, level: Short) {
        _fx.update { st ->
            val updated = st.bands.map { band ->
                if (band.index == index) {
                    val clamped = level.coerceIn(band.minLevel, band.maxLevel)
                    runCatching { equalizer?.setBandLevel(index, clamped) }
                    band.copy(level = clamped)
                } else band
            }
            st.copy(bands = updated, eqPreset = "Custom")
        }
        savePrefs()
    }

    fun applyEqPreset(preset: String) {
        val weights = presetBandWeights(preset)
        _fx.update { st ->
            val updated = st.bands.mapIndexed { idx, band ->
                val w = weights.getOrElse(idx) { 0f }
                val target = (w * band.maxLevel).toInt().coerceIn(band.minLevel.toInt(), band.maxLevel.toInt()).toShort()
                runCatching { equalizer?.setBandLevel(band.index, target) }
                band.copy(level = target)
            }
            st.copy(eqPreset = preset, bands = updated)
        }
        savePrefs()
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _fx.update { it.copy(speed = clamped) }
        player?.let { applyPlaybackSpeed(it) }
        savePrefs()
    }

    fun resetFx() {
        _fx.value = MusicFxState(bands = _fx.value.bands.map { it.copy(level = 0) })
        applyEqPreset("Normal")
        setBassStrength(0)
        setVirtualizerStrength(0)
        setReverbPreset(PresetReverb.PRESET_NONE)
        setSpeed(1.0f)
    }

    private fun applyPlaybackSpeed(mp: MediaPlayer) {
        runCatching {
            val params = mp.playbackParams ?: PlaybackParams()
            params.speed = _fx.value.speed
            mp.playbackParams = params
        }
    }

    private fun attachAudioEffects(sessionId: Int) {
        releaseEffectsOnly()
        val f = _fx.value
        runCatching {
            val eq = Equalizer(0, sessionId)
            equalizer = eq
            val range = eq.bandLevelRange
            val minLv = range.getOrElse(0) { (-1500).toShort() }
            val maxLv = range.getOrElse(1) { 1500.toShort() }
            val numBands = eq.numberOfBands.toInt().coerceAtMost(6)
            val deviceBands = (0 until numBands).map { i ->
                val idx = i.toShort()
                val hz = (eq.getCenterFreq(idx) / 1000).coerceAtLeast(20)
                val savedLv = f.bands.getOrNull(i)?.level?.coerceIn(minLv, maxLv) ?: 0.toShort()
                eq.setBandLevel(idx, savedLv)
                EqBand(idx, hz, minLv, maxLv, savedLv)
            }
            eq.enabled = f.eqEnabled
            _fx.update { it.copy(bands = deviceBands) }
        }
        runCatching {
            val bb = BassBoost(0, sessionId)
            bassBoost = bb
            if (bb.strengthSupported) bb.setStrength(f.bassStrength.toShort())
            bb.enabled = f.eqEnabled && f.bassStrength > 0
        }
        runCatching {
            val virt = Virtualizer(0, sessionId)
            virtualizer = virt
            if (virt.strengthSupported) virt.setStrength(f.virtualizerStrength.toShort())
            virt.enabled = f.eqEnabled && f.virtualizerStrength > 0
        }
        runCatching {
            val rev = PresetReverb(0, sessionId)
            presetReverb = rev
            rev.preset = f.reverbPreset
            rev.enabled = f.eqEnabled && f.reverbPreset != PresetReverb.PRESET_NONE
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val mp = player ?: break
                val pos = runCatching { mp.currentPosition }.getOrNull() ?: break
                _state.update { it.copy(position = pos) }
                delay(200)
            }
        }
    }

    private fun releaseEffectsOnly() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { presetReverb?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        presetReverb = null
    }

    private fun releasePlayerOnly() {
        progressJob?.cancel()
        progressJob = null
        releaseEffectsOnly()
        runCatching { player?.release() }
        player = null
    }
}
