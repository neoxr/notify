package com.neoxr.notify.music

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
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
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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

data class SoundEffectPreset(
    val name: String,
    val labelEn: String,
    val labelId: String,
    val speed: Float,
    val pitch: Float,
    val eqPreset: String,
    val bassStrength: Int,
    val virtualizerStrength: Int,
    val reverbPreset: Short,
    val loudnessGainMb: Int = 0
)

val soundEffectPresets = listOf(
    SoundEffectPreset("Normal", "Normal", "Normal", 1.0f, 1.0f, "Normal", 0, 0, PresetReverb.PRESET_NONE, 0),
    SoundEffectPreset("Clean Bass", "Clean Bass", "Clean Bass", 1.0f, 1.0f, "Bass Boost", 450, 100, PresetReverb.PRESET_NONE, 0),
    SoundEffectPreset("Nightcore", "Nightcore", "Nightcore", 1.22f, 1.25f, "Electronic", 200, 150, PresetReverb.PRESET_NONE, 0),
    SoundEffectPreset("Slowed", "Slowed", "Slowed", 0.82f, 0.88f, "Normal", 350, 450, PresetReverb.PRESET_LARGEHALL, 0),
    SoundEffectPreset("Cave", "Cave", "Gua", 1.0f, 0.96f, "Bass Boost", 400, 600, PresetReverb.PRESET_LARGEHALL, 0),
    SoundEffectPreset("Concert Hall", "Concert Hall", "Aula Konser", 1.0f, 1.0f, "Classical", 250, 750, PresetReverb.PRESET_MEDIUMHALL, 0),
    SoundEffectPreset("8D Audio", "8D Audio", "Audio 8D", 1.0f, 1.0f, "Electronic", 200, 1000, PresetReverb.PRESET_MEDIUMROOM, 0)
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
    val loudnessGainMb: Int = 0, // 0..1500 mB
    val reverbPreset: Short = PresetReverb.PRESET_NONE,
    val eqPreset: String = "Normal",
    val bands: List<EqBand> = defaultEqBands(),
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val soundEffect: String = "Normal"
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
    val hasPermission: Boolean = false,
    val artVersion: Int = 0
)

internal fun defaultEqBands(): List<EqBand> {
    val freqs = listOf(60, 230, 910, 3600, 14000)
    return freqs.mapIndexed { idx, hz ->
        EqBand(idx.toShort(), hz, (-1500).toShort(), 1500.toShort(), 0.toShort())
    }
}

internal fun presetBandWeights(preset: String): List<Float> = when (preset) {
    "Bass Boost" -> listOf(0.85f, 0.25f, -0.1f, 0.2f, 0.35f)
    "Pop" -> listOf(-0.1f, 0.3f, 0.5f, 0.35f, -0.1f)
    "Rock" -> listOf(0.55f, 0.2f, -0.15f, 0.35f, 0.6f)
    "Jazz" -> listOf(0.35f, 0.15f, -0.2f, 0.25f, 0.45f)
    "Classical" -> listOf(0.45f, 0.2f, -0.1f, 0.3f, 0.5f)
    "Vocal" -> listOf(-0.35f, -0.05f, 0.8f, 0.75f, 0.25f)
    "Electronic" -> listOf(0.7f, 0.25f, -0.1f, 0.3f, 0.65f)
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
    private const val KEY_LOUDNESS = "loudness_gain_mb"
    private const val KEY_REVERB = "reverb_preset"
    private const val KEY_EQ_PRESET = "eq_preset"
    private const val KEY_EQ_BANDS = "eq_bands"
    private const val KEY_SPEED = "playback_speed"
    private const val KEY_PITCH = "playback_pitch"
    private const val KEY_SOUND_EFFECT = "sound_effect"
    private const val DEFAULT_ARTIST = "Neoxr Music"
    private const val FFT_BARS = 52

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(MusicPlaybackState())
    val state = _state.asStateFlow()

    private val _fx = MutableStateFlow(MusicFxState())
    val fx = _fx.asStateFlow()

    private val _fftLevels = MutableStateFlow<List<Float>>(emptyList())
    val fftLevels = _fftLevels.asStateFlow()

    private var player: MediaPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var visualizer: Visualizer? = null
    private var progressJob: Job? = null
    private var scanJob: Job? = null
    private var audioManager: AudioManager? = null
    private var appContext: Context? = null
    private var initialized = false

    // Cache album art & waveforms keyed uniquely per file URI
    private val artCache = LruCache<String, Bitmap>(24)
    private val noArtUris = Collections.synchronizedSet(mutableSetOf<String>())
    private val waveformCache = LruCache<String, List<Float>>(32)
    private var smoothedFft = FloatArray(FFT_BARS)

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

    fun hasRecordAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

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
        val loudness = prefs.getInt(KEY_LOUDNESS, 0).coerceIn(0, 1500)
        val reverb = prefs.getInt(KEY_REVERB, PresetReverb.PRESET_NONE.toInt()).toShort()
        val eqPreset = prefs.getString(KEY_EQ_PRESET, "Normal") ?: "Normal"
        val rawSoundEffect = prefs.getString(KEY_SOUND_EFFECT, "Normal") ?: "Normal"
        val isLegacyChipmunk = rawSoundEffect == "Chipmunk"
        val speed = if (isLegacyChipmunk) 1.0f else prefs.getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
        val pitch = if (isLegacyChipmunk) 1.0f else prefs.getFloat(KEY_PITCH, 1.0f).coerceIn(0.5f, 2.0f)
        val soundEffect = if (isLegacyChipmunk) "Normal" else rawSoundEffect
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
            loudnessGainMb = loudness,
            reverbPreset = reverb,
            eqPreset = eqPreset,
            bands = bands,
            speed = speed,
            pitch = pitch,
            soundEffect = soundEffect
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
            .putInt(KEY_LOUDNESS, f.loudnessGainMb)
            .putInt(KEY_REVERB, f.reverbPreset.toInt())
            .putString(KEY_EQ_PRESET, f.eqPreset)
            .putString(KEY_EQ_BANDS, f.bands.joinToString(",") { it.level.toString() })
            .putFloat(KEY_SPEED, f.speed)
            .putFloat(KEY_PITCH, f.pitch)
            .putString(KEY_SOUND_EFFECT, f.soundEffect)
            .apply()
    }

    fun refreshLibrary(context: Context) {
        val app = context.applicationContext
        val granted = hasAudioPermission(app)
        if (scanJob?.isActive == true) return
        _state.update { it.copy(scanning = true, hasPermission = granted) }
        scanJob = scope.launch {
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
            MediaStore.Audio.Media.DATE_ADDED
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

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val duration = cursor.getInt(durCol).coerceAtLeast(0)
                    if (duration < 3000) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown Track"
                    val rawArtist = cursor.getString(artistCol)
                    val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") DEFAULT_ARTIST else rawArtist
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
                        artUriString = null,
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
                ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                ?: DEFAULT_ARTIST
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() && it != "<unknown>" }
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

    suspend fun loadAlbumArtBitmap(context: Context, track: MusicTrack): Bitmap? {
        val cacheKey = track.uriString
        artCache.get(cacheKey)?.let { return it }
        if (cacheKey in noArtUris) return null

        return withContext(Dispatchers.IO) {
            val uri = track.mediaUri()
            val bmp = runCatching {
                if (!track.isCustom && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        context.contentResolver.loadThumbnail(uri, Size(512, 512), null)
                    }.getOrNull()?.let { return@runCatching it }
                }
                val hasArt = context.contentResolver.openInputStream(uri)?.use { stream ->
                    hasEmbeddedArtHeader(stream)
                } ?: false
                if (!hasArt) return@runCatching null

                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, uri)
                    val bytes = mmr.embeddedPicture ?: return@runCatching null
                    decodeSampledBitmap(bytes, 512)
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrNull()
            if (bmp != null) {
                artCache.put(cacheKey, bmp)
            } else {
                noArtUris.add(cacheKey)
            }
            bmp
        }
    }

    suspend fun loadAlbumArt(context: Context, track: MusicTrack): ImageBitmap? =
        loadAlbumArtBitmap(context, track)?.asImageBitmap()

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    suspend fun loadTrackWaveform(context: Context, track: MusicTrack, bars: Int = FFT_BARS): List<Float> {
        val cacheKey = "${track.uriString}:$bars"
        waveformCache.get(cacheKey)?.let { return it }

        val extracted = withContext(Dispatchers.IO) {
            extractAudioEnvelope(context, track.mediaUri(), bars)
        }
        val result = extracted ?: trackWaveform(track.id, bars)
        waveformCache.put(cacheKey, result)
        return result
    }

    private fun extractAudioEnvelope(context: Context, uri: Uri, bars: Int): List<Float>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null
            extractor.selectTrack(audioTrackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                1L
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val peaks = FloatArray(bars)
            val counts = IntArray(bars)
            val stepUs = (durationUs / bars.coerceAtLeast(1)).coerceAtLeast(1L)

            // Sample across evenly spaced windows so decoding completes quickly on any track length
            for (barIdx in 0 until bars) {
                val targetUs = (barIdx * stepUs).coerceAtMost(durationUs - 1)
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()

                var framesDecoded = 0
                var barEnergy = 0.0
                var barSamples = 0

                while (framesDecoded < 3) {
                    val inIdx = codec.dequeueInputBuffer(4000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 4000)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val count = shortBuf.remaining()
                            var i = 0
                            while (i < count) {
                                val s = shortBuf.get(i) / 32768f
                                barEnergy += s * s
                                barSamples++
                                i += 4
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        framesDecoded++
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        break
                    }
                }
                if (barSamples > 0) {
                    val rms = sqrt(barEnergy / barSamples).toFloat()
                    peaks[barIdx] = rms
                    counts[barIdx] = 1
                }
            }

            val maxPeak = peaks.maxOrNull()?.coerceAtLeast(0.02f) ?: return null
            if (counts.sum() == 0) return null
            List(bars) { idx ->
                (0.14f + 0.86f * (peaks[idx] / maxPeak).pow(0.72f)).coerceIn(0.12f, 1.0f)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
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
        MusicService.sync(app)

        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(audioAttributes)
        mp.setOnPreparedListener { ready ->
            if (ready !== player) return@setOnPreparedListener
            val dur = ready.duration.coerceAtLeast(track.duration)
            _state.update { it.copy(duration = dur) }
            attachAudioEffects(ready.audioSessionId)
            applyPlaybackParams(ready)
            startPlayback()
        }
        mp.setOnCompletionListener { finished ->
            if (finished !== player) return@setOnCompletionListener
            onTrackCompleted()
        }
        mp.setOnErrorListener { failed, _, _ ->
            if (failed === player) {
                disableVisualizer()
                _state.update { it.copy(playing = false) }
                appContext?.let { MusicService.sync(it) }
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
        attachVisualizer(mp.audioSessionId)
        startProgressTicker()
        appContext?.let { MusicService.sync(it) }
    }

    fun pause() {
        val mp = player ?: return
        if (_state.value.playing) {
            runCatching { mp.pause() }
            progressJob?.cancel()
            disableVisualizer()
            audioManager?.abandonAudioFocusRequest(focusRequest)
            _state.update { it.copy(playing = false, position = mp.currentPosition) }
            appContext?.let { MusicService.sync(it) }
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
        appContext?.let { MusicService.sync(it) }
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
                    disableVisualizer()
                    _state.update { it.copy(playing = false, position = 0) }
                    progressJob?.cancel()
                    MusicService.sync(ctx)
                }
            }
        }
    }

    fun removeTrackFromLibrary(context: Context, track: MusicTrack) {
        val app = context.applicationContext
        val oldVisible = visibleTracks()
        val oldIdx = oldVisible.indexOfFirst { it.id == track.id }
        val wasCurrent = _state.value.current?.id == track.id
        val wasPlaying = _state.value.playing

        if (track.isCustom) {
            runCatching {
                DocumentsContract.deleteDocument(app.contentResolver, track.mediaUri())
            }
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = prefs.getStringSet(KEY_CUSTOM_URIS, emptySet()).orEmpty().toMutableSet()
            if (existing.remove(track.uriString)) {
                prefs.edit().putStringSet(KEY_CUSTOM_URIS, existing).apply()
            }
            runCatching {
                app.contentResolver.releasePersistableUriPermission(
                    track.mediaUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }

        artCache.remove(track.uriString)
        noArtUris.remove(track.uriString)
        waveformCache.remove("${track.uriString}:$FFT_BARS")

        _state.update { st ->
            st.copy(
                tracks = st.tracks.filterNot { it.id == track.id },
                favorites = st.favorites - track.id
            )
        }
        savePrefs(app)

        if (wasCurrent) {
            val newVisible = visibleTracks()
            if (newVisible.isEmpty()) {
                releasePlayerOnly()
                _state.update { it.copy(current = null, playing = false, position = 0, duration = 0) }
                MusicService.sync(app)
            } else {
                val nextIdx = if (oldIdx in newVisible.indices) oldIdx else 0
                val nextTrack = newVisible[nextIdx]
                if (wasPlaying) {
                    playTrack(app, nextTrack)
                } else {
                    releasePlayerOnly()
                    _state.update {
                        it.copy(
                            current = nextTrack,
                            playing = false,
                            position = 0,
                            duration = nextTrack.duration
                        )
                    }
                    MusicService.sync(app)
                }
            }
        }
    }

    fun onTrackTagsUpdated(context: Context, updatedTrack: MusicTrack) {
        val app = context.applicationContext
        artCache.remove(updatedTrack.uriString)
        noArtUris.remove(updatedTrack.uriString)
        _state.update { st ->
            st.copy(
                tracks = st.tracks.map { if (it.id == updatedTrack.id) updatedTrack else it },
                current = if (st.current?.id == updatedTrack.id) updatedTrack else st.current,
                artVersion = st.artVersion + 1
            )
        }
        MusicService.sync(app)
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
            loudnessEnhancer?.enabled = enabled && _fx.value.loudnessGainMb > 0
            presetReverb?.enabled = enabled && _fx.value.reverbPreset != PresetReverb.PRESET_NONE
        }
        updateDynamicsHeadroom()
        savePrefs()
    }

    fun setBassStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _fx.update { it.copy(bassStrength = clamped, soundEffect = "Custom") }
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = _fx.value.eqEnabled && clamped > 0
                if (bb.strengthSupported) bb.setStrength(clamped.toShort())
            }
        }
        updateDynamicsHeadroom()
        savePrefs()
    }

    fun setVirtualizerStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        _fx.update { it.copy(virtualizerStrength = clamped, soundEffect = "Custom") }
        runCatching {
            virtualizer?.let { virt ->
                virt.enabled = _fx.value.eqEnabled && clamped > 0
                if (virt.strengthSupported) virt.setStrength(clamped.toShort())
            }
        }
        savePrefs()
    }

    fun setLoudnessGain(gainMb: Int) {
        val clamped = gainMb.coerceIn(0, 1500)
        _fx.update { it.copy(loudnessGainMb = clamped, soundEffect = "Custom") }
        runCatching {
            loudnessEnhancer?.let { le ->
                le.setTargetGain(clamped)
                le.enabled = _fx.value.eqEnabled && clamped > 0
            }
        }
        updateDynamicsHeadroom()
        savePrefs()
    }

    fun setReverbPreset(preset: Short) {
        _fx.update { it.copy(reverbPreset = preset, soundEffect = "Custom") }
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
            st.copy(bands = updated, eqPreset = "Custom", soundEffect = "Custom")
        }
        updateDynamicsHeadroom()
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
        updateDynamicsHeadroom()
        savePrefs()
    }

    fun applySoundEffect(name: String) {
        val preset = soundEffectPresets.firstOrNull { it.name == name } ?: return
        val weights = presetBandWeights(preset.eqPreset)
        _fx.update { st ->
            val updatedBands = st.bands.mapIndexed { idx, band ->
                val w = weights.getOrElse(idx) { 0f }
                val target = (w * band.maxLevel).toInt().coerceIn(band.minLevel.toInt(), band.maxLevel.toInt()).toShort()
                runCatching { equalizer?.setBandLevel(band.index, target) }
                band.copy(level = target)
            }
            st.copy(
                eqEnabled = true,
                soundEffect = preset.name,
                speed = preset.speed,
                pitch = preset.pitch,
                eqPreset = preset.eqPreset,
                bands = updatedBands,
                bassStrength = preset.bassStrength,
                virtualizerStrength = preset.virtualizerStrength,
                loudnessGainMb = preset.loudnessGainMb,
                reverbPreset = preset.reverbPreset
            )
        }
        runCatching {
            equalizer?.enabled = true
            bassBoost?.let { bb ->
                bb.enabled = preset.bassStrength > 0
                if (bb.strengthSupported) bb.setStrength(preset.bassStrength.toShort())
            }
            virtualizer?.let { virt ->
                virt.enabled = preset.virtualizerStrength > 0
                if (virt.strengthSupported) virt.setStrength(preset.virtualizerStrength.toShort())
            }
            loudnessEnhancer?.let { le ->
                le.setTargetGain(preset.loudnessGainMb)
                le.enabled = preset.loudnessGainMb > 0
            }
            presetReverb?.let { rev ->
                rev.preset = preset.reverbPreset
                rev.enabled = preset.reverbPreset != PresetReverb.PRESET_NONE
            }
        }
        updateDynamicsHeadroom()
        player?.let { applyPlaybackParams(it) }
        appContext?.let { MusicService.sync(it) }
        savePrefs()
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _fx.update { it.copy(speed = clamped, soundEffect = "Custom") }
        player?.let { applyPlaybackParams(it) }
        appContext?.let { MusicService.sync(it) }
        savePrefs()
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        _fx.update { it.copy(pitch = clamped, soundEffect = "Custom") }
        player?.let { applyPlaybackParams(it) }
        savePrefs()
    }

    fun resetSpeedAndPitch() {
        _fx.update { it.copy(speed = 1.0f, pitch = 1.0f, soundEffect = if (it.soundEffect == "Custom") "Normal" else it.soundEffect) }
        player?.let { applyPlaybackParams(it) }
        appContext?.let { MusicService.sync(it) }
        savePrefs()
    }

    fun resetFx() {
        _fx.value = MusicFxState(bands = _fx.value.bands.map { it.copy(level = 0) })
        applySoundEffect("Normal")
    }

    private fun applyPlaybackParams(mp: MediaPlayer) {
        runCatching {
            val params = mp.playbackParams ?: PlaybackParams()
            params.speed = _fx.value.speed
            params.pitch = _fx.value.pitch
            mp.playbackParams = params
        }
    }

    fun refreshVisualizer() {
        val mp = player ?: return
        if (_state.value.playing) {
            attachVisualizer(mp.audioSessionId)
        }
    }

    private fun attachVisualizer(sessionId: Int) {
        val ctx = appContext ?: return
        if (!hasRecordAudioPermission(ctx)) return
        if (visualizer != null) {
            runCatching { visualizer?.enabled = true }
            return
        }
        runCatching {
            val vis = Visualizer(sessionId)
            val range = Visualizer.getCaptureSizeRange()
            vis.captureSize = range[1].coerceAtMost(1024)
            vis.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft == null || fft.size < 4 || !_state.value.playing) return
                        val n = fft.size / 2
                        val maxBin = (n * 0.65f).toInt().coerceIn(2, n - 1)
                        val out = FloatArray(FFT_BARS)
                        for (bar in 0 until FFT_BARS) {
                            val t0 = bar.toFloat() / FFT_BARS
                            val t1 = (bar + 1).toFloat() / FFT_BARS
                            val startBin = (1 + (maxBin - 1) * t0.pow(1.25f)).toInt().coerceIn(1, maxBin)
                            val endBin = (1 + (maxBin - 1) * t1.pow(1.25f)).toInt().coerceIn(startBin, maxBin)
                            var maxMag = 0f
                            for (k in startBin..endBin) {
                                val re = fft[2 * k].toFloat()
                                val im = fft[2 * k + 1].toFloat()
                                val mag = hypot(re, im)
                                if (mag > maxMag) maxMag = mag
                            }
                            val boosted = (ln(1f + maxMag * 1.8f) / ln(95f)).coerceIn(0f, 1f)
                            val shaped = boosted.pow(1.35f)
                            val prev = smoothedFft[bar]
                            val next = if (shaped > prev) prev * 0.15f + shaped * 0.85f else prev * 0.60f + shaped * 0.40f
                            smoothedFft[bar] = next
                            out[bar] = next
                        }
                        _fftLevels.value = out.toList()
                    }
                },
                Visualizer.getMaxCaptureRate(),
                false,
                true
            )
            vis.enabled = true
            visualizer = vis
        }
    }

    private fun disableVisualizer() {
        runCatching { visualizer?.enabled = false }
        smoothedFft.fill(0f)
        _fftLevels.value = emptyList()
    }

    private fun releaseVisualizerOnly() {
        disableVisualizer()
        runCatching { visualizer?.release() }
        visualizer = null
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
            val le = LoudnessEnhancer(sessionId)
            loudnessEnhancer = le
            le.setTargetGain(f.loudnessGainMb)
            le.enabled = f.eqEnabled && f.loudnessGainMb > 0
        }
        runCatching {
            val rev = PresetReverb(0, sessionId)
            presetReverb = rev
            rev.preset = f.reverbPreset
            rev.enabled = f.eqEnabled && f.reverbPreset != PresetReverb.PRESET_NONE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    0,
                    false,
                    0,
                    false,
                    0,
                    true
                ).build()
                dynamicsProcessing = DynamicsProcessing(0, sessionId, cfg)
                updateDynamicsHeadroom()
            }
        }
    }

    private fun updateDynamicsHeadroom() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val dp = dynamicsProcessing ?: return
        val f = _fx.value
        val bassRatio = if (f.eqEnabled) f.bassStrength / 1000f else 0f
        val maxEqBoostDb = if (f.eqEnabled) {
            (f.bands.maxOfOrNull { it.level.toInt() } ?: 0).coerceAtLeast(0) / 100f
        } else 0f
        val loudnessDb = if (f.eqEnabled) f.loudnessGainMb / 100f else 0f
        val needsHeadroom = f.eqEnabled && (bassRatio > 0f || maxEqBoostDb > 1.5f || loudnessDb > 0f)
        runCatching {
            if (needsHeadroom) {
                val preGainDb = -(bassRatio * 3.8f + maxEqBoostDb * 0.25f + loudnessDb * 0.20f).coerceIn(0f, 7.5f)
                dp.setInputGainAllChannelsTo(preGainDb)
                dp.setLimiterAllChannelsTo(
                    DynamicsProcessing.Limiter(
                        true,
                        true,
                        0,
                        1.5f,
                        60.0f,
                        10.0f,
                        -1.2f,
                        0.0f
                    )
                )
                dp.enabled = true
            } else {
                dp.setInputGainAllChannelsTo(0f)
                dp.enabled = false
            }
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
        releaseVisualizerOnly()
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        runCatching { presetReverb?.release() }
        runCatching { dynamicsProcessing?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
        presetReverb = null
        dynamicsProcessing = null
    }

    private fun releasePlayerOnly() {
        progressJob?.cancel()
        progressJob = null
        releaseEffectsOnly()
        runCatching { player?.release() }
        player = null
    }
}

internal fun hasEmbeddedArtHeader(raw: InputStream): Boolean {
    val input = BufferedInputStream(raw, 8192)
    val head = ByteArray(4)
    if (!readExactBytes(input, head, 4)) return false
    val magic4 = String(head, Charsets.US_ASCII)

    if (magic4.startsWith("ID3")) {
        val rest = ByteArray(6)
        if (!readExactBytes(input, rest, 6)) return false
        val version = head[3].toInt() and 0xFF
        val flags = rest[1].toInt() and 0xFF
        val tagSize = synchsafeInt(rest, 2)
        if (version !in 2..4 || tagSize <= 0) return false
        var rem = tagSize
        if (version >= 3 && (flags and 0x40) != 0) {
            val ext = ByteArray(4)
            if (rem < 4 || !readExactBytes(input, ext, 4)) return false
            val extBody = if (version == 4) synchsafeInt(ext, 0) - 4 else int32BE(ext, 0)
            if (extBody < 0 || extBody > rem - 4) return false
            if (!skipExactBytes(input, extBody.toLong())) return false
            rem -= 4 + extBody
        }
        val frameHdrLen = if (version == 2) 6 else 10
        val frameHdr = ByteArray(frameHdrLen)
        var frames = 0
        while (rem >= frameHdrLen && frames++ < 512) {
            if (!readExactBytes(input, frameHdr, frameHdrLen)) return false
            if (frameHdr[0] == 0.toByte()) return false
            val frameSize = when (version) {
                2 -> ((frameHdr[3].toInt() and 0xFF) shl 16) or
                    ((frameHdr[4].toInt() and 0xFF) shl 8) or
                    (frameHdr[5].toInt() and 0xFF)
                3 -> int32BE(frameHdr, 4)
                else -> synchsafeInt(frameHdr, 4)
            }
            val frameId = String(frameHdr, 0, if (version == 2) 3 else 4, Charsets.US_ASCII)
            if ((version == 2 && frameId == "PIC") || (version >= 3 && frameId == "APIC")) {
                return frameSize > 0
            }
            if (frameSize <= 0 || frameSize > rem - frameHdrLen) return false
            if (!skipExactBytes(input, frameSize.toLong())) return false
            rem -= frameHdrLen + frameSize
        }
        return false
    }

    if (magic4 == "fLaC") {
        val blockHdr = ByteArray(4)
        repeat(128) {
            if (!readExactBytes(input, blockHdr, 4)) return false
            val isLast = (blockHdr[0].toInt() and 0x80) != 0
            val type = blockHdr[0].toInt() and 0x7F
            val len = ((blockHdr[1].toInt() and 0xFF) shl 16) or
                ((blockHdr[2].toInt() and 0xFF) shl 8) or
                (blockHdr[3].toInt() and 0xFF)
            if (type == 6 && len > 0) return true
            if (isLast) return false
            if (!skipExactBytes(input, len.toLong())) return false
        }
        return false
    }

    if (magic4 == "OggS") {
        val buf = ByteArray(65536)
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        if (total <= 0) return false
        val text = String(buf, 0, total, Charsets.ISO_8859_1)
        return text.contains("METADATA_BLOCK_PICTURE=", ignoreCase = true) ||
            text.contains("COVERART=", ignoreCase = true)
    }

    val typeBytes = ByteArray(4)
    if (!readExactBytes(input, typeBytes, 4)) return false
    if (String(typeBytes, Charsets.US_ASCII) == "ftyp") {
        val firstSize = uint32BE(head, 0)
        val skipFirst = when {
            firstSize == 1L -> {
                val ext = ByteArray(8)
                if (!readExactBytes(input, ext, 8)) return false
                int64BE(ext, 0) - 16L
            }
            firstSize >= 8L -> firstSize - 8L
            else -> return false
        }
        if (skipFirst < 0L || !skipExactBytes(input, skipFirst)) return false
        return scanMp4ForCover(input, Long.MAX_VALUE, 0)
    }

    return false
}

private fun scanMp4ForCover(input: InputStream, limit: Long, depth: Int): Boolean {
    if (depth > 5) return false
    var remaining = limit
    val hdr = ByteArray(8)
    var boxes = 0
    while (remaining >= 8L && boxes++ < 256) {
        if (!readExactBytes(input, hdr, 8)) return false
        val size32 = uint32BE(hdr, 0)
        val boxType = String(hdr, 4, 4, Charsets.US_ASCII)
        var hdrSize = 8L
        val boxSize = when {
            size32 == 0L -> remaining
            size32 == 1L -> {
                if (remaining < 16L) return false
                val ext = ByteArray(8)
                if (!readExactBytes(input, ext, 8)) return false
                hdrSize = 16L
                int64BE(ext, 0)
            }
            size32 >= 8L -> size32
            else -> return false
        }
        if (boxSize < hdrSize || boxSize > remaining) return false
        val payload = boxSize - hdrSize
        if (boxType == "covr") return payload > 0L
        if (boxType == "moov" || boxType == "udta" || boxType == "meta" || boxType == "ilst") {
            val childPayload = if (boxType == "meta") {
                if (payload < 4L || !skipExactBytes(input, 4L)) return false
                payload - 4L
            } else {
                payload
            }
            if (scanMp4ForCover(input, childPayload, depth + 1)) return true
        } else {
            if (!skipExactBytes(input, payload)) return false
        }
        remaining -= boxSize
    }
    return false
}

private fun readExactBytes(input: InputStream, buf: ByteArray, len: Int): Boolean {
    var off = 0
    while (off < len) {
        val n = input.read(buf, off, len - off)
        if (n < 0) return false
        off += n
    }
    return true
}

private fun skipExactBytes(input: InputStream, count: Long): Boolean {
    var rem = count
    val scratch = ByteArray(1024)
    while (rem > 0L) {
        val skipped = input.skip(rem)
        if (skipped > 0L) {
            rem -= skipped
        } else {
            val n = input.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
            if (n < 0) return false
            rem -= n
        }
    }
    return true
}

private fun synchsafeInt(b: ByteArray, off: Int): Int =
    ((b[off].toInt() and 0x7F) shl 21) or
        ((b[off + 1].toInt() and 0x7F) shl 14) or
        ((b[off + 2].toInt() and 0x7F) shl 7) or
        (b[off + 3].toInt() and 0x7F)

private fun int32BE(b: ByteArray, off: Int): Int =
    ((b[off].toInt() and 0xFF) shl 24) or
        ((b[off + 1].toInt() and 0xFF) shl 16) or
        ((b[off + 2].toInt() and 0xFF) shl 8) or
        (b[off + 3].toInt() and 0xFF)

private fun uint32BE(b: ByteArray, off: Int): Long =
    int32BE(b, off).toLong() and 0xFFFFFFFFL

private fun int64BE(b: ByteArray, off: Int): Long =
    ((uint32BE(b, off)) shl 32) or uint32BE(b, off + 4)

