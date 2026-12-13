package dev.openlist.android.player.video

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.openlist.android.OpenListApplication
import dev.openlist.android.data.cache.VideoPlaybackStateEntity
import dev.openlist.android.data.prefs.AudioDecoderMode
import dev.openlist.android.data.prefs.LoopMode
import dev.openlist.android.data.prefs.ResumeMode
import dev.openlist.android.data.prefs.VideoDecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.anilbeesetti.nextlib.media3ext.renderer.subtitleDelayMilliseconds
import io.github.anilbeesetti.nextlib.media3ext.renderer.subtitleSpeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

object PlayerCommands {
    const val SET_VIDEO_DECODER = "openlist.cmd.SET_VIDEO_DECODER"
    const val SET_AUDIO_DECODER = "openlist.cmd.SET_AUDIO_DECODER"
    const val SET_LOUDNESS_GAIN = "openlist.cmd.SET_LOUDNESS_GAIN"
    const val SET_SUBTITLE_DELAY = "openlist.cmd.SET_SUBTITLE_DELAY"
    const val SET_SUBTITLE_SPEED = "openlist.cmd.SET_SUBTITLE_SPEED"
    const val SET_SKIP_SILENCE = "openlist.cmd.SET_SKIP_SILENCE"
    const val SET_HDR_ENABLED = "openlist.cmd.SET_HDR_ENABLED"
    const val SET_SCRUBBING_MODE = "openlist.cmd.SET_SCRUBBING_MODE"
    const val ADD_EXTERNAL_SUBTITLE = "openlist.cmd.ADD_EXTERNAL_SUBTITLE"
    const val GET_ENGINE_STATE = "openlist.cmd.GET_ENGINE_STATE"
    const val STOP_SESSION = "openlist.cmd.STOP_SESSION"

    const val ARG_MODE = "mode"
    const val ARG_GAIN_MB = "gain_mb"
    const val ARG_DELAY_MS = "delay_ms"
    const val ARG_SPEED = "speed"
    const val ARG_ENABLED = "enabled"
    const val ARG_URI = "uri"
    const val ARG_LABEL = "label"
    const val ARG_VIDEO_DECODER = "video_decoder"
    const val ARG_AUDIO_DECODER = "audio_decoder"
    const val ARG_ACTIVE_VIDEO_DECODER = "active_video_decoder"
    const val ARG_ACTIVE_AUDIO_DECODER = "active_audio_decoder"
    const val ARG_SKIP_SILENCE = "skip_silence"
    const val ARG_HDR_ENABLED = "hdr_enabled"

    val ALL = listOf(
        SET_VIDEO_DECODER,
        SET_AUDIO_DECODER,
        SET_LOUDNESS_GAIN,
        SET_SUBTITLE_DELAY,
        SET_SUBTITLE_SPEED,
        SET_SKIP_SILENCE,
        SET_HDR_ENABLED,
        SET_SCRUBBING_MODE,
        ADD_EXTERNAL_SUBTITLE,
        GET_ENGINE_STATE,
        STOP_SESSION,
    )
}

/**
 * Full NextPlayer Core Engine MediaSessionService:
 * - NextRenderersFactory + DecoderManager (AUTO / HARDWARE / HW+ / FFMPEG runtime switching)
 * - Automatic decoder fallback recovery (HARDWARE -> HW+ -> FFMPEG on playback error)
 * - HDR -> SDR tone mapping (API 31+)
 * - LoudnessEnhancer volume boost (up to +20 dB)
 * - NextLib subtitle delay & speed + FFmpeg subtitle extractors + UniversalDetector charset conversion
 * - Per-video resume position, track selections & OpenList server progress sync
 */
class OpenListPlayerService : MediaSessionService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaSession: MediaSession? = null
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var decoderManager: DecoderManager
    private lateinit var trackSelector: DefaultTrackSelector
    private val hdrToneMapping = OpenListHdrToneMapping()

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentVideoDecoderMode = VideoDecoderMode.AUTO
    private var currentAudioDecoderMode = AudioDecoderMode.AUTO
    private var fallbackAttempt = 0
    private var restoredItemId: String? = null

    private val app: OpenListApplication get() = application as OpenListApplication

    override fun onCreate() {
        super.onCreate()
        val prefs = runBlocking { app.prefsRepository.preferencesFlow.first() }
        val playerPrefs = prefs.player
        val cachePrefs = prefs.cache

        currentVideoDecoderMode = playerPrefs.defaultVideoDecoder
        currentAudioDecoderMode = playerPrefs.defaultAudioDecoder
        hdrToneMapping.hdrEnabled = playerPrefs.enableHdrPlayback

        decoderManager = DecoderManager()
        val renderersFactory = object : NextRenderersFactory(applicationContext) {
            override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory =
                hdrToneMapping.wrapCodecFactory(super.getCodecAdapterFactory())
        }.setDecoderManager(decoderManager)

        trackSelector = DefaultTrackSelector(applicationContext).apply {
            setParameters(
                buildUponParameters()
                    .setTunnelingEnabled(playerPrefs.enableTunneledPlayback)
                    .setPreferredAudioLanguage(playerPrefs.preferredAudioLanguage.ifBlank { null })
                    .setPreferredTextLanguage(playerPrefs.preferredSubtitleLanguage.ifBlank { null }),
            )
        }

        val mediaSourceFactory = NextPlayerMediaSourceFactory(
            context = applicationContext,
            httpClient = app.apiClient.httpClient,
            cacheManager = app.cacheManager,
            cacheEnabled = { cachePrefs.enabled },
            cacheMaxMb = { cachePrefs.mediaStreamCacheMaxMb },
        )

        exoPlayer = ExoPlayer.Builder(applicationContext)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                playerPrefs.requireAudioFocus,
            )
            .setHandleAudioBecomingNoisy(playerPrefs.pauseOnHeadsetDisconnect)
            .build()

        decoderManager.attach(exoPlayer)
        decoderManager.selectVideoDecoder(currentVideoDecoderMode.toNextLibMode())
        decoderManager.selectAudioDecoder(currentAudioDecoderMode.toNextLibMode())

        exoPlayer.setPlaybackSpeed(playerPrefs.defaultPlaybackSpeed)
        exoPlayer.pauseAtEndOfMediaItems = !playerPrefs.autoplay
        exoPlayer.repeatMode = when (playerPrefs.loopMode) {
            LoopMode.OFF -> Player.REPEAT_MODE_OFF
            LoopMode.ONE -> Player.REPEAT_MODE_ONE
            LoopMode.ALL -> Player.REPEAT_MODE_ALL
        }

        if (playerPrefs.enableVolumeBoost) {
            attachLoudnessEnhancer(exoPlayer.audioSessionId)
        }

        exoPlayer.addListener(playerListener)

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, OpenListPlayerActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setId("openlist_nextplayer_video")
            .setSessionActivity(sessionActivityIntent)
            .setCallback(sessionCallback)
            .build()
    }

    private fun attachLoudnessEnhancer(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) return
        runCatching {
            loudnessEnhancer?.release()
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                setTargetGain(0)
                enabled = false
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            attachLoudnessEnhancer(audioSessionId)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            fallbackAttempt = 0
            restoredItemId = null
            if (mediaItem != null) {
                restoreSavedStateFor(mediaItem)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val item = exoPlayer.currentMediaItem ?: return
            if (restoredItemId == item.mediaId) return
            restoredItemId = item.mediaId
            serviceScope.launch {
                val prefs = app.prefsRepository.preferencesFlow.first().player
                if (!prefs.rememberSelections) return@launch
                val saved = app.database.videoPlaybackStateDao().get(mediaStateKey(item)) ?: return@launch
                saved.audioTrackIndex?.let { idx -> switchTrack(C.TRACK_TYPE_AUDIO, idx) }
                saved.subtitleTrackIndex?.let { idx -> switchTrack(C.TRACK_TYPE_TEXT, idx) }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                persistCurrentPlaybackState()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                persistCurrentPlaybackState(completed = true)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // NextPlayer-style automatic decoder fallback recovery: HARDWARE -> HW_PLUS -> FFMPEG
            val item = exoPlayer.currentMediaItem ?: return
            if (fallbackAttempt >= 2) return
            fallbackAttempt++
            val nextMode = when (currentVideoDecoderMode) {
                VideoDecoderMode.AUTO, VideoDecoderMode.HARDWARE -> VideoDecoderMode.HW_PLUS
                VideoDecoderMode.HW_PLUS -> VideoDecoderMode.FFMPEG
                VideoDecoderMode.FFMPEG -> return
            }
            applyVideoDecoderMode(nextMode, reload = true)
        }
    }

    private fun switchTrack(trackType: Int, index: Int) {
        val groups = exoPlayer.currentTracks.groups.filter { it.type == trackType && it.isSupported }
        if (index < 0) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(trackType, true)
                .build()
        } else if (index in groups.indices) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(trackType, false)
                .setOverrideForType(
                    androidx.media3.common.TrackSelectionOverride(groups[index].mediaTrackGroup, 0),
                )
                .build()
        }
    }

    private fun mediaStateKey(item: MediaItem): String =
        "${item.serverId}::${item.remotePath.ifBlank { item.mediaId }}"

    private fun restoreSavedStateFor(item: MediaItem) {
        serviceScope.launch {
            val prefs = app.prefsRepository.preferencesFlow.first().player
            val saved = app.database.videoPlaybackStateDao().get(mediaStateKey(item)) ?: return@launch
            if (prefs.resume == ResumeMode.YES && saved.positionMs > 3_000L) {
                if (saved.durationMs <= 0L || saved.positionMs < saved.durationMs - 10_000L) {
                    exoPlayer.seekTo(saved.positionMs)
                }
            }
            runCatching {
                exoPlayer.subtitleDelayMilliseconds = saved.subtitleDelayMs
                exoPlayer.subtitleSpeed = saved.subtitleSpeed.coerceIn(0.5f, 2f)
            }
        }
    }

    private fun persistCurrentPlaybackState(completed: Boolean = false) {
        val item = exoPlayer.currentMediaItem ?: return
        val pos = if (completed) 0L else exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val delay = runCatching { exoPlayer.subtitleDelayMilliseconds }.getOrDefault(0L)
        val subSpeed = runCatching { exoPlayer.subtitleSpeed }.getOrDefault(1f)
        val playbackSpeed = exoPlayer.playbackParameters.speed
        val mediaItemId = item.mediaItemId
        val key = mediaStateKey(item)

        serviceScope.launch(Dispatchers.IO) {
            val existing = app.database.videoPlaybackStateDao().get(key)
            app.database.videoPlaybackStateDao().upsert(
                (existing ?: VideoPlaybackStateEntity(mediaKey = key)).copy(
                    positionMs = pos,
                    durationMs = dur,
                    subtitleDelayMs = delay,
                    subtitleSpeed = subSpeed,
                    playbackSpeed = playbackSpeed,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            // Sync progress back to OpenList server if Media Library item ID is available
            if (mediaItemId > 0L && dur > 0L) {
                app.apiClient.saveMediaProgress(
                    itemId = mediaItemId,
                    positionSec = pos / 1000.0,
                    durationSec = dur / 1000.0,
                    played = completed || pos >= dur - 15_000L,
                )
            }
        }
    }

    private fun applyVideoDecoderMode(mode: VideoDecoderMode, reload: Boolean = true) {
        currentVideoDecoderMode = mode
        decoderManager.selectVideoDecoder(mode.toNextLibMode())
        val currentIdx = exoPlayer.currentMediaItemIndex
        val currentItem = exoPlayer.currentMediaItem ?: return
        val useFfmpegExtractor = mode == VideoDecoderMode.HW_PLUS || mode == VideoDecoderMode.FFMPEG
        val updated = currentItem.withFfmpegExtraction(useFfmpegExtractor, mode)
        if (reload) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            exoPlayer.replaceMediaItem(currentIdx, updated)
            exoPlayer.seekTo(currentIdx, pos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
        }
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            PlayerCommands.ALL.forEach { action ->
                sessionCommands.add(SessionCommand(action, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            return when (customCommand.customAction) {
                PlayerCommands.SET_VIDEO_DECODER -> {
                    val modeName = args.getString(PlayerCommands.ARG_MODE)
                    val mode = runCatching { VideoDecoderMode.valueOf(modeName.orEmpty()) }
                        .getOrDefault(VideoDecoderMode.AUTO)
                    fallbackAttempt = 0
                    applyVideoDecoderMode(mode, reload = true)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_AUDIO_DECODER -> {
                    val modeName = args.getString(PlayerCommands.ARG_MODE)
                    val mode = runCatching { AudioDecoderMode.valueOf(modeName.orEmpty()) }
                        .getOrDefault(AudioDecoderMode.AUTO)
                    currentAudioDecoderMode = mode
                    decoderManager.selectAudioDecoder(mode.toNextLibMode())
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    exoPlayer.seekTo(pos)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_LOUDNESS_GAIN -> {
                    val gainMb = args.getInt(PlayerCommands.ARG_GAIN_MB, 0).coerceIn(0, 2000)
                    runCatching {
                        if (loudnessEnhancer == null) attachLoudnessEnhancer(exoPlayer.audioSessionId)
                        loudnessEnhancer?.setTargetGain(gainMb)
                        loudnessEnhancer?.enabled = gainMb > 0
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_SUBTITLE_DELAY -> {
                    val delayMs = args.getLong(PlayerCommands.ARG_DELAY_MS, 0L)
                    runCatching { exoPlayer.subtitleDelayMilliseconds = delayMs }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_SUBTITLE_SPEED -> {
                    val speed = args.getFloat(PlayerCommands.ARG_SPEED, 1f).coerceIn(0.5f, 2f)
                    runCatching { exoPlayer.subtitleSpeed = speed }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_SKIP_SILENCE -> {
                    val enabled = args.getBoolean(PlayerCommands.ARG_ENABLED, false)
                    exoPlayer.skipSilenceEnabled = enabled
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_HDR_ENABLED -> {
                    val enabled = args.getBoolean(PlayerCommands.ARG_ENABLED, true)
                    hdrToneMapping.hdrEnabled = enabled
                    val idx = exoPlayer.currentMediaItemIndex
                    val item = exoPlayer.currentMediaItem
                    if (item != null) {
                        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        exoPlayer.replaceMediaItem(idx, item)
                        exoPlayer.seekTo(idx, pos)
                        exoPlayer.prepare()
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.SET_SCRUBBING_MODE -> {
                    val enabled = args.getBoolean(PlayerCommands.ARG_ENABLED, false)
                    exoPlayer.isScrubbingModeEnabled = enabled
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.ADD_EXTERNAL_SUBTITLE -> {
                    val uriStr = args.getString(PlayerCommands.ARG_URI).orEmpty()
                    val label = args.getString(PlayerCommands.ARG_LABEL).orEmpty().ifBlank { "External Subtitle" }
                    val item = exoPlayer.currentMediaItem
                    if (uriStr.isNotBlank() && item != null) {
                        val rawUri = Uri.parse(uriStr)
                        val prefs = runBlocking { app.prefsRepository.preferencesFlow.first().player }
                        val utf8Uri = if (rawUri.scheme == "content" || rawUri.scheme == "file") {
                            SubtitleCharsetHelper.convertLocalSubtitleToUtf8(
                                context = applicationContext,
                                uri = rawUri,
                                cacheDir = app.cacheManager.subtitleCacheDir,
                                preferredEncoding = prefs.subtitleTextEncoding,
                            )
                        } else {
                            rawUri
                        }
                        val subConfig = MediaItem.SubtitleConfiguration.Builder(utf8Uri)
                            .setMimeType(SubtitleCharsetHelper.inferMimeType(label.ifBlank { uriStr }))
                            .setLabel(label)
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                            .build()
                        val existing = item.localConfiguration?.subtitleConfigurations.orEmpty()
                        val updated = item.buildUpon()
                            .setSubtitleConfigurations(existing + subConfig)
                            .build()
                        val idx = exoPlayer.currentMediaItemIndex
                        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        val playing = exoPlayer.playWhenReady
                        exoPlayer.replaceMediaItem(idx, updated)
                        exoPlayer.seekTo(idx, pos)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = playing
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                PlayerCommands.GET_ENGINE_STATE -> {
                    val bundle = Bundle().apply {
                        putString(PlayerCommands.ARG_VIDEO_DECODER, currentVideoDecoderMode.name)
                        putString(PlayerCommands.ARG_AUDIO_DECODER, currentAudioDecoderMode.name)
                        putString(PlayerCommands.ARG_ACTIVE_VIDEO_DECODER, decoderManager.activeVideoMode?.name ?: "AUTO")
                        putString(PlayerCommands.ARG_ACTIVE_AUDIO_DECODER, decoderManager.activeAudioMode?.name ?: "AUTO")
                        putLong(PlayerCommands.ARG_DELAY_MS, runCatching { exoPlayer.subtitleDelayMilliseconds }.getOrDefault(0L))
                        putFloat(PlayerCommands.ARG_SPEED, runCatching { exoPlayer.subtitleSpeed }.getOrDefault(1f))
                        putBoolean(PlayerCommands.ARG_SKIP_SILENCE, exoPlayer.skipSilenceEnabled)
                        putBoolean(PlayerCommands.ARG_HDR_ENABLED, hdrToneMapping.hdrEnabled)
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, bundle))
                }

                PlayerCommands.STOP_SESSION -> {
                    persistCurrentPlaybackState()
                    exoPlayer.stop()
                    stopSelf()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                else -> super.onCustomCommand(session, controller, customCommand, args)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistCurrentPlaybackState()
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        persistCurrentPlaybackState()
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        runCatching { decoderManager.detach() }
        mediaSession?.run {
            player.removeListener(playerListener)
            player.release()
            release()
        }
        mediaSession = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
