package dev.openlist.android.player.music

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import dev.openlist.android.MainActivity
import dev.openlist.android.OpenListApplication
import dev.openlist.android.player.video.NextPlayerMediaSourceFactory
import dev.openlist.android.player.video.PlayerMediaMetadataKeys
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String = "OpenList Audio",
    val album: String = "",
    val streamUrl: String,
    val artworkUrl: String = "",
    val remotePath: String = "",
    val sizeBytes: Long = 0L,
)

data class MusicPlayerUiState(
    val queue: List<MusicTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingSec: Int = 0,
    val isExpanded: Boolean = false,
) {
    val currentTrack: MusicTrack? get() = queue.getOrNull(currentIndex)
    val hasActiveTrack: Boolean get() = currentTrack != null
}

class MusicPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var decoderManager: DecoderManager

    private val app: OpenListApplication get() = application as OpenListApplication

    override fun onCreate() {
        super.onCreate()
        val cachePrefs = runBlocking { app.prefsRepository.preferencesFlow.first().cache }

        decoderManager = DecoderManager()
        val renderersFactory = NextRenderersFactory(applicationContext).setDecoderManager(decoderManager)
        val mediaSourceFactory = NextPlayerMediaSourceFactory(
            context = applicationContext,
            httpClient = app.apiClient.httpClient,
            cacheManager = app.cacheManager,
            cacheEnabled = { cachePrefs.enabled },
            cacheMaxMb = { cachePrefs.mediaStreamCacheMaxMb },
        )

        exoPlayer = ExoPlayer.Builder(applicationContext)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        decoderManager.attach(exoPlayer)

        val openAppIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setId("openlist_music_service")
            .setSessionActivity(openAppIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        runCatching { decoderManager.detach() }
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}

/**
 * App-wide singleton music player controller bound to MusicPlaybackService via MediaController.
 */
class MusicPlayerController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(MusicPlayerUiState())
    val state: StateFlow<MusicPlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var tickerJob: Job? = null
    private var sleepJob: Job? = null

    private suspend fun ensureController(): MediaController {
        controller?.let { if (it.isConnected) return it }
        val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
        val ctrl = MediaController.Builder(context, token).buildAsync().await()
        controller = ctrl
        ctrl.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = ctrl.duration.coerceAtLeast(0L),
                    )
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                _state.update {
                    it.copy(
                        currentIndex = ctrl.currentMediaItemIndex,
                        durationMs = ctrl.duration.coerceAtLeast(0L),
                        positionMs = 0L,
                    )
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _state.update { it.copy(repeatMode = repeatMode) }
            }
        })
        startTicker()
        return ctrl
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                controller?.let { c ->
                    if (c.isConnected) {
                        _state.update {
                            it.copy(
                                positionMs = c.currentPosition.coerceAtLeast(0L),
                                durationMs = c.duration.coerceAtLeast(0L),
                                isPlaying = c.isPlaying,
                            )
                        }
                    }
                }
                delay(350L)
            }
        }
    }

    fun playTracks(tracks: List<MusicTrack>, startIndex: Int, authToken: String, expand: Boolean = true) {
        if (tracks.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIdx,
                isExpanded = expand,
                isBuffering = true,
            )
        }
        scope.launch {
            runCatching {
                val ctrl = ensureController()
                val mediaItems = tracks.map { track ->
                    val extras = Bundle().apply {
                        putString(PlayerMediaMetadataKeys.AUTH_TOKEN, authToken)
                        putString(PlayerMediaMetadataKeys.REMOTE_PATH, track.remotePath)
                    }
                    MediaItem.Builder()
                        .setMediaId(track.id)
                        .setUri(Uri.parse(track.streamUrl))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(track.title)
                                .setArtist(track.artist)
                                .setAlbumTitle(track.album)
                                .setArtworkUri(track.artworkUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
                                .setExtras(extras)
                                .build(),
                        )
                        .build()
                }
                ctrl.setMediaItems(mediaItems, safeIdx, 0L)
                ctrl.prepare()
                ctrl.play()
            }
        }
    }

    fun togglePlayPause() {
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        controller?.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun skipToIndex(index: Int) {
        controller?.let {
            it.seekTo(index, 0L)
            it.play()
        }
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeatMode() {
        controller?.let { c ->
            c.repeatMode = when (c.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        controller?.setPlaybackSpeed(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = 0) }
            return
        }
        sleepJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0) {
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
                delay(1000L)
                remaining--
            }
            controller?.pause()
            _state.update { it.copy(sleepTimerRemainingSec = 0) }
        }
    }

    fun setExpanded(expanded: Boolean) {
        _state.update { it.copy(isExpanded = expanded) }
    }

    fun stopAndDismiss() {
        sleepJob?.cancel()
        controller?.stop()
        controller?.clearMediaItems()
        _state.value = MusicPlayerUiState()
    }
}
