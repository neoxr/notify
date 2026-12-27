package com.neoxr.notify.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.neoxr.notify.R
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.ui.MainActivity
import com.neoxr.notify.ui.stringsFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

class MusicService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var observeJob: Job? = null
    private var artJob: Job? = null
    private var lastArtTrackUri: String? = null
    private var lastArtVersion: Int = -1
    private var lastArtBitmap: Bitmap? = null
    private var isForeground = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val session = MediaSession(this, "NeoxrMusicSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!MusicPlayer.state.value.playing) {
                        MusicPlayer.togglePlayPause(applicationContext)
                    }
                }

                override fun onPause() {
                    MusicPlayer.pause()
                }

                override fun onSkipToNext() {
                    MusicPlayer.next(applicationContext)
                }

                override fun onSkipToPrevious() {
                    MusicPlayer.previous(applicationContext)
                }

                override fun onSeekTo(pos: Long) {
                    MusicPlayer.seekTo(pos.toInt())
                }

                override fun onStop() {
                    MusicPlayer.pause()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    isForeground = false
                    stopSelf()
                }
            })
            isActive = true
        }
        mediaSession = session

        observeJob = scope.launch {
            MusicPlayer.state
                .distinctUntilChangedBy { st ->
                    listOf(
                        st.current?.id,
                        st.current?.uriString,
                        st.current?.title,
                        st.current?.artist,
                        st.current?.album,
                        st.artVersion,
                        st.playing,
                        st.duration
                    )
                }
                .collectLatest { st ->
                    val track = st.current
                    if (track == null) {
                        if (isForeground) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            isForeground = false
                        }
                        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
                        stopSelf()
                        return@collectLatest
                    }

                    if (lastArtTrackUri != track.uriString || lastArtVersion != st.artVersion) {
                        lastArtTrackUri = track.uriString
                        lastArtVersion = st.artVersion
                        lastArtBitmap = null
                        updateSessionAndNotification(track, st.playing, st.position, st.duration, null)
                        artJob?.cancel()
                        artJob = scope.launch {
                            val bmp = MusicPlayer.loadAlbumArtBitmap(applicationContext, track)
                            if (lastArtTrackUri == track.uriString) {
                                lastArtBitmap = bmp
                                val latest = MusicPlayer.state.value
                                if (latest.current?.uriString == track.uriString) {
                                    updateSessionAndNotification(
                                        track = track,
                                        playing = latest.playing,
                                        position = latest.position,
                                        duration = latest.duration,
                                        art = bmp
                                    )
                                }
                            }
                        }
                    } else {
                        updateSessionAndNotification(track, st.playing, st.position, st.duration, lastArtBitmap)
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PREV -> MusicPlayer.previous(applicationContext)
            ACTION_TOGGLE -> MusicPlayer.togglePlayPause(applicationContext)
            ACTION_NEXT -> MusicPlayer.next(applicationContext)
            ACTION_STOP -> {
                MusicPlayer.pause()
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForeground = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SYNC_STATE -> {
                val st = MusicPlayer.state.value
                val track = st.current
                if (track != null) {
                    val bmp = if (lastArtTrackUri == track.uriString) lastArtBitmap else null
                    updateSessionAndNotification(track, st.playing, st.position, st.duration, bmp)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun updateSessionAndNotification(
        track: MusicTrack,
        playing: Boolean,
        position: Int,
        duration: Int,
        art: Bitmap?
    ) {
        val session = mediaSession ?: return
        val dur = duration.coerceAtLeast(track.duration).toLong()
        val pos = position.toLong().coerceIn(0L, dur.coerceAtLeast(0L))
        val speed = if (playing) MusicPlayer.fx.value.speed else 0f

        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
            .apply {
                if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
            }
            .build()
        session.setMetadata(metadata)

        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP

        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                pos,
                speed
            )
            .build()
        session.setPlaybackState(playbackState)

        val notification = buildNotification(session, track, playing, art)
        if (playing) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForeground = true
        } else {
            if (isForeground) {
                stopForeground(STOP_FOREGROUND_DETACH)
                isForeground = false
            }
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        session: MediaSession,
        track: MusicTrack,
        playing: Boolean,
        art: Bitmap?
    ): Notification {
        val t = stringsFor(SettingsRepository.get(this).settings.value.language)
        val openIntent = Intent(this, MainActivity::class.java)
            .setAction("com.neoxr.notify.OPEN_MUSIC")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentIntent = PendingIntent.getActivity(
            this,
            8720,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val prevAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.music_prev),
            t.tr("Previous", "Sebelumnya"),
            servicePendingIntent(ACTION_PREV, 1)
        ).build()

        val playPauseAction = Notification.Action.Builder(
            Icon.createWithResource(this, if (playing) R.drawable.music_pause else R.drawable.music_play),
            if (playing) t.tr("Pause", "Jeda") else t.tr("Play", "Putar"),
            servicePendingIntent(ACTION_TOGGLE, 2)
        ).build()

        val nextAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.music_next),
            t.tr("Next", "Berikutnya"),
            servicePendingIntent(ACTION_NEXT, 3)
        ).build()

        val style = Notification.MediaStyle()
            .setMediaSession(session.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.line_music)
            .setContentTitle(track.title)
            .setContentText(track.artist)
            .setSubText(track.album)
            .setLargeIcon(art)
            .setContentIntent(contentIntent)
            .setDeleteIntent(servicePendingIntent(ACTION_STOP, 4))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .setStyle(style)
            .build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MusicService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Neoxr Music",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        observeJob?.cancel()
        artJob?.cancel()
        scope.cancel()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        private const val CHANNEL_ID = "music_playback"
        private const val NOTIFICATION_ID = 8721
        private const val ACTION_PREV = "com.neoxr.notify.music.PREV"
        private const val ACTION_TOGGLE = "com.neoxr.notify.music.TOGGLE"
        private const val ACTION_NEXT = "com.neoxr.notify.music.NEXT"
        private const val ACTION_STOP = "com.neoxr.notify.music.STOP"
        private const val ACTION_SYNC_STATE = "com.neoxr.notify.music.SYNC"

        fun sync(context: Context) {
            val app = context.applicationContext
            val st = MusicPlayer.state.value
            val intent = Intent(app, MusicService::class.java).setAction(ACTION_SYNC_STATE)
            if (st.current == null) {
                app.stopService(intent)
                return
            }
            runCatching {
                if (st.playing) {
                    ContextCompat.startForegroundService(app, intent)
                } else {
                    app.startService(intent)
                }
            }
        }
    }
}
