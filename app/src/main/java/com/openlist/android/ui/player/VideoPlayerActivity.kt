package com.openlist.android.ui.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.openlist.android.OpenListApp
import com.openlist.android.ui.theme.OpenListTheme

@OptIn(UnstableApi::class)
class VideoPlayerActivity : ComponentActivity() {

    private var exoPlayer by mutableStateOf<ExoPlayer?>(null)
    private var mediaSession: MediaSession? = null

    private var isInPipState by mutableStateOf(false)
    private var backgroundAudioActive by mutableStateOf(false)
    private var preferSoftwareDecoder by mutableStateOf(false)
    private var resumePositionOnRecreateMs by mutableLongStateOf(C.TIME_UNSET)
    private var playWhenReadyOnRecreate by mutableStateOf(true)
    private var isLandscapeLocked by mutableStateOf(false)

    private val viewModel: VideoPlayerViewModel by viewModels {
        val app = application as OpenListApp
        val path = intent.getStringExtra(EXTRA_FILE_PATH).orEmpty()
        VideoPlayerViewModel.factory(
            filePath = path,
            authRepository = app.container.authRepository,
            fileRepository = app.container.fileRepository,
            playbackRepository = app.container.playbackRepository,
            settingsRepository = app.container.settingsRepository
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureImmersiveSystemBars()
        isLandscapeLocked = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val app = application as OpenListApp
        backgroundAudioActive = app.container.settingsRepository.settingsFlow.value.backgroundAudioEnabled
        ensurePlayerInitialized()

        setContent {
            val settings by app.container.settingsRepository.settingsFlow.collectAsStateWithLifecycle()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val activePlayer = exoPlayer

            OpenListTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor
            ) {
                val payload = state.payload
                when {
                    state.isLoading && payload == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = Color(0xFF38BDF8))
                        }
                    }
                    payload == null || activePlayer == null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = state.errorMessage ?: "Unable to open media",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(onClick = { viewModel.loadMedia() }) {
                                Text("Retry")
                            }
                        }
                    }
                    else -> {
                        VideoPlayerScreen(
                            exoPlayer = activePlayer,
                            payload = payload,
                            playlist = state.playlist,
                            currentPlaylistIndex = state.currentPlaylistIndex,
                            isSwitchingTrack = state.isLoading,
                            hasPrevious = state.hasPrevious,
                            hasNext = state.hasNext,
                            shuffleEnabled = state.shuffleEnabled,
                            repeatMode = state.repeatMode,
                            preferSoftwareDecoder = preferSoftwareDecoder,
                            onToggleDecoderMode = ::toggleHardwareSoftwareDecoder,
                            onSelectPlaylistItem = { item ->
                                resumePositionOnRecreateMs = C.TIME_UNSET
                                playWhenReadyOnRecreate = true
                                viewModel.selectPlaylistItem(
                                    item = item,
                                    currentPosMs = activePlayer.currentPosition.coerceAtLeast(0L),
                                    currentDurationMs = activePlayer.duration.coerceAtLeast(0L)
                                )
                            },
                            onPlayPrevious = {
                                resumePositionOnRecreateMs = C.TIME_UNSET
                                playWhenReadyOnRecreate = true
                                viewModel.playPrevious(
                                    activePlayer.currentPosition.coerceAtLeast(0L),
                                    activePlayer.duration.coerceAtLeast(0L)
                                )
                            },
                            onPlayNext = { autoEnded ->
                                resumePositionOnRecreateMs = C.TIME_UNSET
                                playWhenReadyOnRecreate = true
                                viewModel.playNext(
                                    currentPosMs = activePlayer.currentPosition.coerceAtLeast(0L),
                                    currentDurationMs = activePlayer.duration.coerceAtLeast(0L),
                                    autoTriggeredOnEnd = autoEnded
                                )
                            },
                            onToggleShuffle = viewModel::toggleShuffle,
                            onCycleRepeatMode = viewModel::cycleRepeatMode,
                            initialOverridePositionMs = resumePositionOnRecreateMs,
                            initialPlayWhenReady = playWhenReadyOnRecreate,
                            isInPipMode = isInPipState,
                            isLandscape = isLandscapeLocked,
                            onToggleOrientation = ::toggleOrientation,
                            backgroundAudioEnabled = backgroundAudioActive || payload.isAudioOnly,
                            onToggleBackgroundAudio = { enabled ->
                                backgroundAudioActive = enabled
                            },
                            onEnterPip = { enterPipSafely() },
                            onSavePosition = viewModel::savePlaybackPosition,
                            onClearSavedPosition = {
                                resumePositionOnRecreateMs = 0L
                                viewModel.clearPlaybackPosition()
                            },
                            onReleasePlayerIfInactive = ::releasePlayerIfNotBackgroundPlaying,
                            onReapplyImmersiveBars = ::configureImmersiveSystemBars,
                            onBack = { finish() }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        configureImmersiveSystemBars()
        ensurePlayerInitialized()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isLandscapeLocked = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        configureImmersiveSystemBars()
    }

    private fun toggleOrientation() {
        val nextLandscape = !isLandscapeLocked
        isLandscapeLocked = nextLandscape
        requestedOrientation = if (nextLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        configureImmersiveSystemBars()
    }

    private fun toggleHardwareSoftwareDecoder() {
        val currentPlayer = exoPlayer
        if (currentPlayer != null) {
            resumePositionOnRecreateMs = currentPlayer.currentPosition.coerceAtLeast(0L)
            playWhenReadyOnRecreate = currentPlayer.playWhenReady
        }
        releasePlayerStrictly()
        preferSoftwareDecoder = !preferSoftwareDecoder
        ensurePlayerInitialized()
    }

    private fun ensurePlayerInitialized() {
        if (exoPlayer != null) return
        val app = application as OpenListApp
        val player = createExoPlayer(app, preferSoftware = preferSoftwareDecoder)
        exoPlayer = player
        mediaSession = MediaSession.Builder(this, player)
            .setId("openlist_player_session_${System.currentTimeMillis()}")
            .build()
    }

    private fun createExoPlayer(app: OpenListApp, preferSoftware: Boolean): ExoPlayer {
        val okHttpFactory = OkHttpDataSource.Factory(app.container.streamingOkHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .apply {
                if (preferSoftware) {
                    setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                        val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(
                            mimeType,
                            requiresSecureDecoder,
                            requiresTunnelingDecoder
                        )
                        val swFirst = codecs.sortedByDescending { info: MediaCodecInfo ->
                            info.softwareOnly ||
                                info.name.startsWith("c2.android.", ignoreCase = true) ||
                                info.name.startsWith("OMX.google.", ignoreCase = true)
                        }
                        swFirst
                    }
                }
            }

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttrs, true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    private fun enterPipSafely() {
        val player = exoPlayer ?: return
        val videoSize = player.videoSize
        val ratio = if (videoSize.width > 0 && videoSize.height > 0) {
            val clamped = (videoSize.width.toFloat() / videoSize.height.toFloat()).coerceIn(0.45f, 2.35f)
            Rational((clamped * 1000).toInt(), 1000)
        } else {
            Rational(16, 9)
        }
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
        runCatching { enterPictureInPictureMode(params) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val payload = viewModel.uiState.value.payload
        if (exoPlayer?.isPlaying == true && payload?.isAudioOnly == false && !backgroundAudioActive) {
            enterPipSafely()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipState = isInPictureInPictureMode
    }

    private fun releasePlayerIfNotBackgroundPlaying() {
        val player = exoPlayer ?: return
        val isAudioOnly = viewModel.uiState.value.payload?.isAudioOnly == true
        val keepForPip = isInPictureInPictureMode
        val keepForBackgroundAudio = (backgroundAudioActive || isAudioOnly) && player.isPlaying
        if (!keepForPip && !keepForBackgroundAudio) {
            releasePlayerStrictly()
        }
    }

    private fun releasePlayerStrictly() {
        val player = exoPlayer ?: return
        val currentPos = player.currentPosition.coerceAtLeast(0L)
        val duration = player.duration.coerceAtLeast(0L)
        resumePositionOnRecreateMs = currentPos
        playWhenReadyOnRecreate = player.playWhenReady
        viewModel.savePlaybackPosition(currentPos, duration)

        mediaSession?.release()
        mediaSession = null
        player.release()
        exoPlayer = null
    }

    override fun onStop() {
        super.onStop()
        val player = exoPlayer ?: return
        viewModel.savePlaybackPosition(
            player.currentPosition.coerceAtLeast(0L),
            player.duration.coerceAtLeast(0L)
        )
        releasePlayerIfNotBackgroundPlaying()
    }

    override fun onDestroy() {
        releasePlayerStrictly()
        super.onDestroy()
    }

    private fun configureImmersiveSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        private const val EXTRA_FILE_PATH = "extra_file_path"

        fun createIntent(context: Context, filePath: String): Intent {
            return Intent(context, VideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_FILE_PATH, filePath)
            }
        }
    }
}
