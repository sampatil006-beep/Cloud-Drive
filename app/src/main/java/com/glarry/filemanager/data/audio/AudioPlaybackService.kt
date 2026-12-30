package com.glarry.filemanager.data.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.MainActivity
import com.glarry.filemanager.data.drive.GoogleDriveProvider
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.model.StorageProviderType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class AudioRepeatMode { OFF, ALL, ONE }

data class PlaybackUiState(
    val tracks: List<StorageItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeat: AudioRepeatMode = AudioRepeatMode.OFF,
    val speed: Float = 1.0f,
    val title: String = "",
    val artist: String = "",
    val art: Bitmap? = null,
    val error: String? = null,
    val active: Boolean = false
) {
    val currentTrack: StorageItem? get() = tracks.getOrNull(currentIndex)
}

object AudioPlaybackController {
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    internal var serviceRef: AudioPlaybackService? = null

    fun playQueue(context: Context, tracks: List<StorageItem>, initial: StorageItem) {
        if (tracks.isEmpty()) return
        val startIndex = tracks.indexOfFirst { it.id == initial.id }.coerceAtLeast(0)
        pendingQueue = tracks
        pendingIndex = startIndex
        val intent = Intent(context.applicationContext, AudioPlaybackService::class.java).apply {
            action = AudioPlaybackService.ACTION_LOAD_QUEUE
        }
        ContextCompat.startForegroundService(context.applicationContext, intent)
    }

    internal var pendingQueue: List<StorageItem>? = null
    internal var pendingIndex: Int = 0

    internal fun update(transform: (PlaybackUiState) -> PlaybackUiState) {
        _state.update(transform)
    }

    fun togglePlayPause() { serviceRef?.togglePlayPause() }
    fun next() { serviceRef?.skipNext() }
    fun previous() { serviceRef?.skipPrevious() }
    fun playIndex(index: Int) { serviceRef?.playTrackAt(index) }
    fun seekTo(ms: Long) { serviceRef?.seekTo(ms) }
    fun seekBy(deltaMs: Long) { serviceRef?.seekBy(deltaMs) }
    fun setSpeed(speed: Float) { serviceRef?.setSpeed(speed) }
    fun toggleShuffle() { serviceRef?.toggleShuffle() }
    fun cycleRepeat() { serviceRef?.cycleRepeat() }
    fun updateMeta(title: String, artist: String, art: Bitmap?) {
        serviceRef?.updateMetadata(title, artist, art)
    }
    fun retry() { serviceRef?.retryCurrent() }
    fun stop(context: Context) {
        val intent = Intent(context.applicationContext, AudioPlaybackService::class.java).apply {
            action = AudioPlaybackService.ACTION_STOP
        }
        context.applicationContext.startService(intent)
    }
}

@OptIn(UnstableApi::class)
class AudioPlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private lateinit var httpFactory: DefaultHttpDataSource.Factory
    private var progressJob: Job? = null
    private var shuffledOrder: List<Int> = emptyList()

    override fun onCreate() {
        super.onCreate()
        AudioPlaybackController.serviceRef = this
        createNotificationChannel()

        httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(DefaultDataSource.Factory(this, httpFactory))
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        mediaSession = MediaSession(this, "CLOUDAudio").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = togglePlayPause(forcePlay = true)
                override fun onPause() = togglePlayPause(forcePause = true)
                override fun onSkipToNext() = skipNext()
                override fun onSkipToPrevious() = skipPrevious()
                override fun onSeekTo(pos: Long) = seekTo(pos)
                override fun onStop() = stopAndDismiss()
            })
            isActive = true
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                AudioPlaybackController.update { it.copy(isPlaying = isPlaying) }
                updateSessionAndNotification()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                AudioPlaybackController.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = if (playbackState == Player.STATE_READY) player.duration.coerceAtLeast(0L) else it.durationMs,
                        error = if (playbackState == Player.STATE_READY) null else it.error
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    val s = AudioPlaybackController.state.value
                    if (s.repeat == AudioRepeatMode.ONE) {
                        player.seekTo(0L)
                        player.play()
                    } else {
                        val next = nextIndex()
                        if (next != null) playTrackAt(next)
                        else {
                            AudioPlaybackController.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                            updateSessionAndNotification()
                        }
                    }
                } else {
                    updateSessionAndNotification()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                AudioPlaybackController.update {
                    it.copy(isPlaying = false, isBuffering = false, error = "Playback error (${error.errorCodeName})")
                }
                updateSessionAndNotification()
            }
        })

        progressJob = scope.launch {
            while (true) {
                if (player.isPlaying) {
                    AudioPlaybackController.update {
                        it.copy(
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                            durationMs = player.duration.coerceAtLeast(it.durationMs)
                        )
                    }
                    updatePlaybackState()
                }
                delay(500)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LOAD_QUEUE -> {
                val q = AudioPlaybackController.pendingQueue
                val idx = AudioPlaybackController.pendingIndex
                AudioPlaybackController.pendingQueue = null
                if (!q.isNullOrEmpty()) {
                    shuffledOrder = q.indices.toList()
                    AudioPlaybackController.update {
                        it.copy(tracks = q, currentIndex = idx, active = true, error = null)
                    }
                    startForegroundCompat(buildNotification())
                    playTrackAt(idx)
                }
            }
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT -> skipNext()
            ACTION_PREV -> skipPrevious()
            ACTION_STOP -> stopAndDismiss()
        }
        return START_NOT_STICKY
    }

    internal fun playTrackAt(index: Int) {
        val tracks = AudioPlaybackController.state.value.tracks
        val track = tracks.getOrNull(index) ?: return
        AudioPlaybackController.update {
            it.copy(
                currentIndex = index,
                isBuffering = true,
                error = null,
                positionMs = 0L,
                durationMs = 0L,
                title = track.name.substringBeforeLast('.'),
                artist = if (track.provider == StorageProviderType.GOOGLE_DRIVE) "Google Drive" else "Local audio",
                art = null,
                active = true
            )
        }
        updateSessionAndNotification()
        scope.launch {
            val uri: Uri? = when {
                track.provider == StorageProviderType.GOOGLE_DRIVE && track.accountId != null -> {
                    val fileId = track.id.removePrefix("drive_")
                    val token = runCatching {
                        (application as GlarryApp).container.repository.driveProvider.accessToken(track.accountId)
                    }.getOrNull()
                    if (token == null) {
                        AudioPlaybackController.update { it.copy(isBuffering = false, error = "Sign in to Google Drive again") }
                        updateSessionAndNotification()
                        return@launch
                    }
                    httpFactory.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $token"))
                    Uri.parse(GoogleDriveProvider.mediaUrl(fileId))
                }
                track.uriString.isNotBlank() -> Uri.parse(track.uriString)
                track.path.isNotBlank() && File(track.path).exists() -> Uri.fromFile(File(track.path))
                else -> null
            }
            if (uri == null) {
                AudioPlaybackController.update { it.copy(isBuffering = false, error = "Could not locate audio file") }
                updateSessionAndNotification()
                return@launch
            }
            player.setMediaItem(MediaItem.fromUri(uri))
            player.playbackParameters = PlaybackParameters(AudioPlaybackController.state.value.speed)
            player.prepare()
            player.play()
        }
    }

    internal fun retryCurrent() {
        playTrackAt(AudioPlaybackController.state.value.currentIndex)
    }

    internal fun togglePlayPause(forcePlay: Boolean = false, forcePause: Boolean = false) {
        when {
            forcePause -> player.pause()
            forcePlay -> {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                player.play()
            }
            player.isPlaying -> player.pause()
            else -> {
                if (AudioPlaybackController.state.value.error != null) retryCurrent()
                else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                    player.play()
                }
            }
        }
    }

    internal fun skipNext() {
        nextIndex()?.let { playTrackAt(it) }
    }

    internal fun skipPrevious() {
        if (player.currentPosition > 4000L) {
            seekTo(0L)
        } else {
            prevIndex()?.let { playTrackAt(it) }
        }
    }

    internal fun seekTo(ms: Long) {
        val target = ms.coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        AudioPlaybackController.update { it.copy(positionMs = target) }
        updatePlaybackState()
    }

    internal fun seekBy(deltaMs: Long) {
        val max = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, max)
        player.seekTo(target)
        AudioPlaybackController.update { it.copy(positionMs = target) }
        updatePlaybackState()
    }

    internal fun setSpeed(speed: Float) {
        player.playbackParameters = PlaybackParameters(speed)
        AudioPlaybackController.update { it.copy(speed = speed) }
    }

    internal fun toggleShuffle() {
        val s = AudioPlaybackController.state.value
        val nextShuffle = !s.shuffle
        shuffledOrder = if (!nextShuffle) {
            s.tracks.indices.toList()
        } else {
            listOf(s.currentIndex) + s.tracks.indices.filter { it != s.currentIndex }.shuffled()
        }
        AudioPlaybackController.update { it.copy(shuffle = nextShuffle) }
    }

    internal fun cycleRepeat() {
        val next = when (AudioPlaybackController.state.value.repeat) {
            AudioRepeatMode.OFF -> AudioRepeatMode.ALL
            AudioRepeatMode.ALL -> AudioRepeatMode.ONE
            AudioRepeatMode.ONE -> AudioRepeatMode.OFF
        }
        AudioPlaybackController.update { it.copy(repeat = next) }
    }

    internal fun updateMetadata(title: String, artist: String, art: Bitmap?) {
        AudioPlaybackController.update { it.copy(title = title, artist = artist, art = art) }
        updateSessionAndNotification()
    }

    private fun nextIndex(): Int? {
        val s = AudioPlaybackController.state.value
        if (s.tracks.isEmpty()) return null
        if (s.shuffle) {
            val pos = shuffledOrder.indexOf(s.currentIndex)
            return when {
                pos in 0 until shuffledOrder.lastIndex -> shuffledOrder[pos + 1]
                s.repeat == AudioRepeatMode.ALL -> shuffledOrder.firstOrNull()
                else -> null
            }
        }
        return when {
            s.currentIndex < s.tracks.lastIndex -> s.currentIndex + 1
            s.repeat == AudioRepeatMode.ALL -> 0
            else -> null
        }
    }

    private fun prevIndex(): Int? {
        val s = AudioPlaybackController.state.value
        if (s.tracks.isEmpty()) return null
        if (s.shuffle) {
            val pos = shuffledOrder.indexOf(s.currentIndex)
            return when {
                pos > 0 -> shuffledOrder[pos - 1]
                s.repeat == AudioRepeatMode.ALL -> shuffledOrder.lastOrNull()
                else -> s.currentIndex
            }
        }
        return when {
            s.currentIndex > 0 -> s.currentIndex - 1
            s.repeat == AudioRepeatMode.ALL -> s.tracks.lastIndex
            else -> 0
        }
    }

    private fun stopAndDismiss() {
        player.stop()
        AudioPlaybackController.update { PlaybackUiState() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updatePlaybackState() {
        val s = AudioPlaybackController.state.value
        val stateCode = when {
            s.isBuffering -> PlaybackState.STATE_BUFFERING
            s.isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val ps = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_SEEK_TO or
                    PlaybackState.ACTION_STOP
            )
            .setState(stateCode, s.positionMs, s.speed)
            .build()
        mediaSession.setPlaybackState(ps)
    }

    private fun updateSessionAndNotification() {
        val s = AudioPlaybackController.state.value
        val md = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, s.title.ifBlank { "Audio" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist.ifBlank { "CLOUD" })
            .putLong(MediaMetadata.METADATA_KEY_DURATION, s.durationMs)
            .apply { s.art?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
            .build()
        mediaSession.setMetadata(md)
        updatePlaybackState()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val s = AudioPlaybackController.state.value
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun actionPending(action: String, req: Int): PendingIntent =
            PendingIntent.getService(
                this, req, Intent(this, AudioPlaybackService::class.java).apply { this.action = action },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(s.title.ifBlank { "CLOUD Audio" })
            .setContentText(s.artist.ifBlank { "Playing" })
            .setContentIntent(openIntent)
            .setOngoing(s.isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(android.R.drawable.ic_media_previous, "Previous", actionPending(ACTION_PREV, 1)).build()
            )
            .addAction(
                Notification.Action.Builder(
                    if (s.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (s.isPlaying) "Pause" else "Play",
                    actionPending(ACTION_PLAY_PAUSE, 2)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", actionPending(ACTION_NEXT, 3)).build()
            )
            .addAction(
                Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", actionPending(ACTION_STOP, 4)).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        s.art?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Audio Playback", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        progressJob?.cancel()
        scope.cancel()
        player.release()
        mediaSession.release()
        if (AudioPlaybackController.serviceRef === this) AudioPlaybackController.serviceRef = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_LOAD_QUEUE = "com.glarry.filemanager.audio.LOAD"
        const val ACTION_PLAY_PAUSE = "com.glarry.filemanager.audio.PLAY_PAUSE"
        const val ACTION_NEXT = "com.glarry.filemanager.audio.NEXT"
        const val ACTION_PREV = "com.glarry.filemanager.audio.PREV"
        const val ACTION_STOP = "com.glarry.filemanager.audio.STOP"
        private const val CHANNEL_ID = "cloud_audio_playback"
        private const val NOTIF_ID = 4488
    }
}
