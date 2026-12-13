package dev.openlist.android.player.video

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.util.TypedValue
import android.view.WindowManager
import android.view.accessibility.CaptioningManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import dev.openlist.android.OpenListApplication
import dev.openlist.android.data.prefs.*
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandIndigo
import dev.openlist.android.ui.theme.OpenListTheme
import dev.openlist.android.util.FormatUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlayerSheet {
    NONE,
    AUDIO_TRACKS,
    SUBTITLES,
    SPEED,
    ASPECT_RATIO,
    DECODER,
    PLAYLIST,
    STATS,
}

class OpenListPlayerActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var isInPip by mutableStateOf(false)
    private var playInBackground = false
    private var currentVideoAspectRatio: Rational = Rational(16, 9)

    private val app: OpenListApplication get() = application as OpenListApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val payload = VideoPlayerLauncher.decode(intent)
        if (payload == null || payload.items.isEmpty()) {
            finish()
            return
        }

        lifecycleScope.launch {
            val prefs = app.prefsRepository.preferencesFlow.first().player
            applyOrientationPreference(prefs.screenOrientation)
            if (prefs.rememberBrightness) {
                setWindowBrightness(prefs.savedBrightness)
            }
        }

        setContent {
            OpenListTheme(themeMode = dev.openlist.android.ui.theme.AppThemeMode.DARK) {
                NextPlayerVideoScreen(
                    payload = payload,
                    isInPip = isInPip,
                    onControllerReady = { mediaController ->
                        controller = mediaController
                    },
                    onVideoSizeChanged = { size ->
                        if (size.width > 0 && size.height > 0) {
                            val ratio = (size.width.toFloat() / size.height.toFloat()).coerceIn(0.45f, 2.35f)
                            currentVideoAspectRatio = Rational((ratio * 100).roundToInt(), 100)
                        }
                    },
                    onEnterPip = { enterPipIfSupported() },
                    onBackgroundPlay = {
                        playInBackground = true
                        finish()
                    },
                    onToggleOrientation = { toggleScreenOrientation() },
                    onSetBrightness = { level -> setWindowBrightness(level) },
                    getCurrentBrightness = { readCurrentBrightness() },
                    onClose = {
                        playInBackground = false
                        controller?.sendCustomCommand(SessionCommand(PlayerCommands.STOP_SESSION, Bundle.EMPTY), Bundle.EMPTY)
                        finish()
                    },
                )
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun applyOrientationPreference(mode: ScreenOrientationMode) {
        requestedOrientation = when (mode) {
            ScreenOrientationMode.AUTOMATIC -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ScreenOrientationMode.LANDSCAPE_REVERSE -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            ScreenOrientationMode.LANDSCAPE_AUTO -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ScreenOrientationMode.VIDEO_ORIENTATION -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun toggleScreenOrientation() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun setWindowBrightness(value: Float) {
        val clamped = value.coerceIn(0.01f, 1f)
        val lp = window.attributes
        lp.screenBrightness = clamped
        window.attributes = lp
    }

    private fun readCurrentBrightness(): Float {
        val current = window.attributes.screenBrightness
        if (current >= 0f) return current.coerceIn(0f, 1f)
        return runCatching {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f).coerceIn(0.05f, 1f)
    }

    private fun enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val builder = PictureInPictureParams.Builder()
                    .setAspectRatio(currentVideoAspectRatio)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    builder.setSeamlessResizeEnabled(true)
                }
                enterPictureInPictureMode(builder.build())
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val isPlaying = controller?.isPlaying == true
        if (isPlaying && !playInBackground) {
            lifecycleScope.launch {
                val prefs = app.prefsRepository.preferencesFlow.first().player
                if (prefs.autoPip) {
                    enterPipIfSupported()
                } else if (prefs.autoBackgroundPlay) {
                    playInBackground = true
                }
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPip = isInPictureInPictureMode
        if (!isInPictureInPictureMode) hideSystemBars()
    }

    override fun onStop() {
        super.onStop()
        if (!isInPip && !playInBackground && !isChangingConfigurations) {
            lifecycleScope.launch {
                val prefs = app.prefsRepository.preferencesFlow.first().player
                if (!prefs.autoBackgroundPlay) {
                    controller?.pause()
                }
            }
        }
    }
}

@Composable
private fun NextPlayerVideoScreen(
    payload: VideoLaunchPayload,
    isInPip: Boolean,
    onControllerReady: (MediaController) -> Unit,
    onVideoSizeChanged: (VideoSize) -> Unit,
    onEnterPip: () -> Unit,
    onBackgroundPlay: () -> Unit,
    onToggleOrientation: () -> Unit,
    onSetBrightness: (Float) -> Unit,
    getCurrentBrightness: () -> Float,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenListApplication
    val appPrefs by app.prefsRepository.preferencesFlow.collectAsState(initial = AppPreferences())
    val playerPrefs = appPrefs.player
    val scope = rememberCoroutineScope()

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxSystemVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    var mediaController by remember { mutableStateOf<MediaController?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var currentIndex by remember { mutableIntStateOf(payload.startIndex.coerceIn(0, payload.items.lastIndex)) }
    var currentTitle by remember { mutableStateOf(payload.items.getOrNull(payload.startIndex)?.title.orEmpty()) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var currentCues by remember { mutableStateOf<CueGroup>(CueGroup.EMPTY_TIME_ZERO) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }

    // Controls & gestures state
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsLocked by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(PlayerSheet.NONE) }
    var contentScaleMode by remember { mutableStateOf(playerPrefs.videoContentScale) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // HUD indicators
    var brightnessPercent by remember { mutableFloatStateOf(getCurrentBrightness()) }
    var volumePercent by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxSystemVolume)
    }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var seekPreviewPositionMs by remember { mutableLongStateOf(-1L) }
    var seekPreviewDeltaMs by remember { mutableLongStateOf(0L) }
    var doubleTapFeedback by remember { mutableStateOf<String?>(null) }
    var longPressBoosting by remember { mutableStateOf(false) }
    var speedBeforeBoost by remember { mutableFloatStateOf(1f) }

    // NextPlayer Engine State synced from service
    var videoDecoderMode by remember { mutableStateOf(playerPrefs.defaultVideoDecoder) }
    var audioDecoderMode by remember { mutableStateOf(playerPrefs.defaultAudioDecoder) }
    var activeVideoDecoder by remember { mutableStateOf("AUTO") }
    var activeAudioDecoder by remember { mutableStateOf("AUTO") }
    var playbackSpeed by remember { mutableFloatStateOf(playerPrefs.defaultPlaybackSpeed) }
    var skipSilence by remember { mutableStateOf(false) }
    var hdrEnabled by remember { mutableStateOf(playerPrefs.enableHdrPlayback) }
    var subtitleDelayMs by remember { mutableLongStateOf(0L) }
    var subtitleSpeed by remember { mutableFloatStateOf(1f) }
    var usingTranscodeHls by remember { mutableStateOf(false) }

    fun refreshEngineState(ctrl: MediaController) {
        scope.launch {
            runCatching {
                val res = ctrl.sendCustomCommand(
                    SessionCommand(PlayerCommands.GET_ENGINE_STATE, Bundle.EMPTY),
                    Bundle.EMPTY,
                ).await()
                val b = res.extras
                runCatching { videoDecoderMode = VideoDecoderMode.valueOf(b.getString(PlayerCommands.ARG_VIDEO_DECODER, "AUTO")) }
                runCatching { audioDecoderMode = AudioDecoderMode.valueOf(b.getString(PlayerCommands.ARG_AUDIO_DECODER, "AUTO")) }
                activeVideoDecoder = b.getString(PlayerCommands.ARG_ACTIVE_VIDEO_DECODER, "AUTO")
                activeAudioDecoder = b.getString(PlayerCommands.ARG_ACTIVE_AUDIO_DECODER, "AUTO")
                subtitleDelayMs = b.getLong(PlayerCommands.ARG_DELAY_MS, 0L)
                subtitleSpeed = b.getFloat(PlayerCommands.ARG_SPEED, 1f)
                skipSilence = b.getBoolean(PlayerCommands.ARG_SKIP_SILENCE, false)
                hdrEnabled = b.getBoolean(PlayerCommands.ARG_HDR_ENABLED, true)
            }
        }
    }

    // External subtitle SAF picker
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val label = uri.lastPathSegment?.substringAfterLast('/') ?: "External Subtitle"
            mediaController?.sendCustomCommand(
                SessionCommand(PlayerCommands.ADD_EXTERNAL_SUBTITLE, Bundle.EMPTY),
                Bundle().apply {
                    putString(PlayerCommands.ARG_URI, uri.toString())
                    putString(PlayerCommands.ARG_LABEL, label)
                },
            )
        }
    }

    // Connect to OpenListPlayerService (NextPlayer Core Engine)
    DisposableEffect(payload) {
        val token = SessionToken(context, ComponentName(context, OpenListPlayerService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        var attachedController: MediaController? = null

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    playbackError = null
                    attachedController?.let { refreshEngineState(it) }
                }
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
                onVideoSizeChanged(size)
            }

            override fun onCues(cueGroup: CueGroup) {
                currentCues = cueGroup
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                attachedController?.let { ctrl ->
                    currentIndex = ctrl.currentMediaItemIndex.coerceIn(0, payload.items.lastIndex)
                    currentTitle = mediaItem?.mediaMetadata?.title?.toString()
                        ?: payload.items.getOrNull(currentIndex)?.title.orEmpty()
                    refreshEngineState(ctrl)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = "${error.errorCodeName}: ${error.localizedMessage ?: "Playback failed"}"
            }
        }

        val job = scope.launch {
            runCatching {
                val ctrl = future.await()
                attachedController = ctrl
                mediaController = ctrl
                onControllerReady(ctrl)
                ctrl.addListener(listener)

                val useFfmpegExt = playerPrefs.defaultVideoDecoder == VideoDecoderMode.HW_PLUS ||
                    playerPrefs.defaultVideoDecoder == VideoDecoderMode.FFMPEG

                val mediaItems = payload.items.map { item ->
                    val subs = item.subtitles.map { sub ->
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.uri))
                            .setMimeType(sub.mimeType.ifBlank { SubtitleCharsetHelper.inferMimeType(sub.label) })
                            .setLabel(sub.label)
                            .build()
                    }
                    val extras = Bundle().apply {
                        putString(PlayerMediaMetadataKeys.REMOTE_PATH, item.remotePath)
                        putString(PlayerMediaMetadataKeys.SERVER_ID, payload.serverId)
                        putLong(PlayerMediaMetadataKeys.MEDIA_ITEM_ID, item.mediaItemId)
                        putString(PlayerMediaMetadataKeys.AUTH_TOKEN, payload.authToken)
                        putBoolean(PlayerMediaMetadataKeys.FFMPEG_EXTRACTION, useFfmpegExt)
                        putString(PlayerMediaMetadataKeys.VIDEO_DECODER_MODE, playerPrefs.defaultVideoDecoder.name)
                        putString(PlayerMediaMetadataKeys.AUDIO_DECODER_MODE, playerPrefs.defaultAudioDecoder.name)
                    }
                    MediaItem.Builder()
                        .setMediaId(item.remotePath)
                        .setUri(Uri.parse(item.streamUrl))
                        .setSubtitleConfigurations(subs)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(item.title)
                                .setArtworkUri(item.thumbUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
                                .setExtras(extras)
                                .build(),
                        )
                        .build()
                }

                ctrl.setMediaItems(mediaItems, payload.startIndex.coerceIn(0, mediaItems.lastIndex), C.TIME_UNSET)
                ctrl.prepare()
                ctrl.playWhenReady = true
                refreshEngineState(ctrl)
            }
        }

        onDispose {
            job.cancel()
            attachedController?.removeListener(listener)
            MediaController.releaseFuture(future)
        }
    }

    // Smooth 250ms position ticker
    LaunchedEffect(mediaController) {
        while (true) {
            mediaController?.let { ctrl ->
                if (seekPreviewPositionMs < 0L) {
                    currentPositionMs = ctrl.currentPosition.coerceAtLeast(0L)
                }
                durationMs = ctrl.duration.coerceAtLeast(0L)
                bufferedPositionMs = ctrl.bufferedPosition.coerceAtLeast(0L)
                playbackSpeed = ctrl.playbackParameters.speed
            }
            delay(250L)
        }
    }

    // Auto-hide controls
    LaunchedEffect(controlsVisible, isPlaying, activeSheet, controlsLocked) {
        val timeout = playerPrefs.controllerAutoHideTimeoutSec
        if (controlsVisible && isPlaying && activeSheet == PlayerSheet.NONE && !controlsLocked && timeout > 0) {
            delay(timeout * 1000L)
            controlsVisible = false
        }
    }

    // Auto-hide HUD badges
    LaunchedEffect(doubleTapFeedback) {
        if (doubleTapFeedback != null) {
            delay(800L)
            doubleTapFeedback = null
        }
    }

    val composeContentScale = when {
        isInPip -> ContentScale.Fit
        contentScaleMode == VideoContentScaleMode.BEST_FIT -> ContentScale.Fit
        contentScaleMode == VideoContentScaleMode.STRETCH -> ContentScale.FillBounds
        contentScaleMode == VideoContentScaleMode.CROP -> ContentScale.Crop
        else -> ContentScale.Inside
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 1. Video Surface with NextPlayer zoom/pan/aspect-ratio
        val ctrl = mediaController
        if (ctrl != null) {
            val videoAspect = if (videoSize.width > 0 && videoSize.height > 0) {
                (videoSize.width.toFloat() / videoSize.height.toFloat()).coerceIn(0.3f, 4f)
            } else {
                16f / 9f
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = if (isInPip) 1f else zoomScale
                        scaleY = if (isInPip) 1f else zoomScale
                        translationX = if (isInPip) 0f else panOffset.x
                        translationY = if (isInPip) 0f else panOffset.y
                    },
                contentAlignment = Alignment.Center,
            ) {
                val surfaceModifier = when (contentScaleMode) {
                    VideoContentScaleMode.STRETCH -> Modifier.fillMaxSize()
                    VideoContentScaleMode.CROP -> Modifier.fillMaxSize()
                    else -> Modifier
                        .fillMaxSize()
                        .aspectRatio(videoAspect, matchHeightConstraintsFirst = false)
                }
                PlayerSurface(
                    player = ctrl,
                    surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                    modifier = surfaceModifier,
                )
            }
        }

        // 2. Subtitle Overlay (NextPlayer custom styling / system caption style)
        AndroidView(
            factory = { ctx ->
                SubtitleView(ctx).apply {
                    setApplyEmbeddedStyles(playerPrefs.applyEmbeddedStyles)
                    setApplyEmbeddedFontSizes(playerPrefs.applyEmbeddedStyles)
                }
            },
            update = { view ->
                view.setCues(currentCues.cues)
                view.setApplyEmbeddedStyles(playerPrefs.applyEmbeddedStyles)
                view.setApplyEmbeddedFontSizes(playerPrefs.applyEmbeddedStyles)
                if (playerPrefs.useSystemCaptionStyle) {
                    val cm = view.context.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager
                    if (cm != null && cm.isEnabled) {
                        view.setStyle(CaptionStyleCompat.createFromCaptionStyle(cm.userStyle))
                    }
                    view.setUserDefaultTextSize()
                } else {
                    val typeface = when (playerPrefs.subtitleFont) {
                        SubtitleFontMode.DEFAULT -> Typeface.DEFAULT
                        SubtitleFontMode.MONOSPACE -> Typeface.MONOSPACE
                        SubtitleFontMode.SANS_SERIF -> Typeface.SANS_SERIF
                        SubtitleFontMode.SERIF -> Typeface.SERIF
                    }
                    val styledTypeface = if (playerPrefs.subtitleTextBold) {
                        Typeface.create(typeface, Typeface.BOLD)
                    } else {
                        typeface
                    }
                    val bgColor = if (playerPrefs.subtitleBackground) 0xAA000000.toInt() else AndroidColor.TRANSPARENT
                    view.setStyle(
                        CaptionStyleCompat(
                            AndroidColor.WHITE,
                            bgColor,
                            AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                            AndroidColor.BLACK,
                            styledTypeface,
                        ),
                    )
                    if (isInPip) {
                        view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION)
                    } else {
                        view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, playerPrefs.subtitleTextSizeSp.toFloat())
                    }
                }
                view.setBottomPaddingFraction(playerPrefs.subtitleOffsetY.coerceIn(0.02f, 0.4f))
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 3. Full NextPlayer Gesture Layer (Tap, Double-Tap, Long-Press 2x, Horizontal Seek, Vertical Brightness/Volume, Pinch Zoom/Pan)
        if (!isInPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(controlsLocked, playerPrefs) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (controlsLocked) return@detectTapGestures
                                val c = mediaController ?: return@detectTapGestures
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val zone = offset.x / width
                                val incMs = playerPrefs.seekIncrementSec * 1000L
                                when (playerPrefs.doubleTapGesture) {
                                    DoubleTapGestureMode.NONE -> Unit
                                    DoubleTapGestureMode.PLAY_PAUSE -> {
                                        if (c.isPlaying) c.pause() else c.play()
                                        doubleTapFeedback = if (c.isPlaying) "Play" else "Pause"
                                    }
                                    DoubleTapGestureMode.FAST_FORWARD_AND_REWIND -> {
                                        if (zone < 0.5f) {
                                            c.seekTo((c.currentPosition - incMs).coerceAtLeast(0L))
                                            doubleTapFeedback = "-${playerPrefs.seekIncrementSec}s"
                                        } else {
                                            c.seekTo((c.currentPosition + incMs).coerceAtMost(durationMs.coerceAtLeast(0L)))
                                            doubleTapFeedback = "+${playerPrefs.seekIncrementSec}s"
                                        }
                                    }
                                    DoubleTapGestureMode.BOTH -> {
                                        when {
                                            zone < 0.35f -> {
                                                c.seekTo((c.currentPosition - incMs).coerceAtLeast(0L))
                                                doubleTapFeedback = "-${playerPrefs.seekIncrementSec}s"
                                            }
                                            zone > 0.65f -> {
                                                c.seekTo((c.currentPosition + incMs).coerceAtMost(durationMs.coerceAtLeast(0L)))
                                                doubleTapFeedback = "+${playerPrefs.seekIncrementSec}s"
                                            }
                                            else -> {
                                                if (c.isPlaying) c.pause() else c.play()
                                                doubleTapFeedback = if (c.isPlaying) "Play" else "Pause"
                                            }
                                        }
                                    }
                                }
                            },
                            onLongPress = {
                                if (!controlsLocked && playerPrefs.useLongPressControls) {
                                    val c = mediaController ?: return@detectTapGestures
                                    if (c.isPlaying) {
                                        speedBeforeBoost = c.playbackParameters.speed
                                        c.setPlaybackSpeed(playerPrefs.longPressControlsSpeed)
                                        longPressBoosting = true
                                    }
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (longPressBoosting) {
                                    mediaController?.setPlaybackSpeed(speedBeforeBoost)
                                    longPressBoosting = false
                                }
                            },
                        )
                    }
                    .pointerInput(controlsLocked, playerPrefs) {
                        var dragMode = 0 // 0=none, 1=seek, 2=brightness, 3=volume
                        var startSeekPos = 0L
                        var cumulativeX = 0f
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                if (controlsLocked) return@detectDragGestures
                                dragMode = 0
                                startSeekPos = mediaController?.currentPosition ?: 0L
                                cumulativeX = 0f
                            },
                            onDragEnd = {
                                if (dragMode == 1 && seekPreviewPositionMs >= 0L) {
                                    mediaController?.seekTo(seekPreviewPositionMs)
                                    mediaController?.sendCustomCommand(
                                        SessionCommand(PlayerCommands.SET_SCRUBBING_MODE, Bundle.EMPTY),
                                        Bundle().apply { putBoolean(PlayerCommands.ARG_ENABLED, false) },
                                    )
                                }
                                if (dragMode == 2 && playerPrefs.rememberBrightness) {
                                    scope.launch {
                                        app.prefsRepository.updatePlayerPreferences {
                                            it.copy(savedBrightness = brightnessPercent)
                                        }
                                    }
                                }
                                seekPreviewPositionMs = -1L
                                seekPreviewDeltaMs = 0L
                                showBrightnessHud = false
                                showVolumeHud = false
                                dragMode = 0
                            },
                            onDragCancel = {
                                seekPreviewPositionMs = -1L
                                showBrightnessHud = false
                                showVolumeHud = false
                                dragMode = 0
                            },
                            onDrag = { change, dragAmount ->
                                if (controlsLocked) return@detectDragGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                if (dragMode == 0) {
                                    if (abs(dragAmount.x) > abs(dragAmount.y) && playerPrefs.useSeekControls) {
                                        dragMode = 1
                                        mediaController?.sendCustomCommand(
                                            SessionCommand(PlayerCommands.SET_SCRUBBING_MODE, Bundle.EMPTY),
                                            Bundle().apply { putBoolean(PlayerCommands.ARG_ENABLED, true) },
                                        )
                                    } else if (abs(dragAmount.y) > abs(dragAmount.x)) {
                                        if (change.position.x < w / 2f && playerPrefs.enableBrightnessSwipeGesture) {
                                            dragMode = 2
                                            showBrightnessHud = true
                                        } else if (change.position.x >= w / 2f && playerPrefs.enableVolumeSwipeGesture) {
                                            dragMode = 3
                                            showVolumeHud = true
                                        }
                                    }
                                }

                                when (dragMode) {
                                    1 -> {
                                        cumulativeX += dragAmount.x
                                        val deltaMs = (cumulativeX * playerPrefs.seekSensitivity * 160f).toLong()
                                        val target = (startSeekPos + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))
                                        seekPreviewPositionMs = target
                                        seekPreviewDeltaMs = target - startSeekPos
                                    }
                                    2 -> {
                                        val delta = (-dragAmount.y / h) * (1.2f * playerPrefs.brightnessGestureSensitivity + 0.4f)
                                        brightnessPercent = (brightnessPercent + delta).coerceIn(0.01f, 1f)
                                        onSetBrightness(brightnessPercent)
                                    }
                                    3 -> {
                                        val maxVolRange = if (playerPrefs.enableVolumeBoost) 2.0f else 1.0f
                                        val delta = (-dragAmount.y / h) * (1.3f * playerPrefs.volumeGestureSensitivity + 0.4f)
                                        volumePercent = (volumePercent + delta).coerceIn(0f, maxVolRange)
                                        if (volumePercent <= 1.0f) {
                                            val sysVol = (volumePercent * maxSystemVolume).roundToInt().coerceIn(0, maxSystemVolume)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, sysVol, 0)
                                            mediaController?.sendCustomCommand(
                                                SessionCommand(PlayerCommands.SET_LOUDNESS_GAIN, Bundle.EMPTY),
                                                Bundle().apply { putInt(PlayerCommands.ARG_GAIN_MB, 0) },
                                            )
                                        } else {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxSystemVolume, 0)
                                            val boostGainMb = ((volumePercent - 1.0f) * 2000f).roundToInt().coerceIn(0, 2000)
                                            mediaController?.sendCustomCommand(
                                                SessionCommand(PlayerCommands.SET_LOUDNESS_GAIN, Bundle.EMPTY),
                                                Bundle().apply { putInt(PlayerCommands.ARG_GAIN_MB, boostGainMb) },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                    .pointerInput(controlsLocked, playerPrefs.useZoomControls, playerPrefs.enablePanGesture) {
                        if (!playerPrefs.useZoomControls) return@pointerInput
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (controlsLocked) return@detectTransformGestures
                            if (zoom != 1f) {
                                zoomScale = (zoomScale * zoom).coerceIn(0.5f, 4.0f)
                                if (zoomScale <= 1.02f) {
                                    panOffset = Offset.Zero
                                }
                            }
                            if (playerPrefs.enablePanGesture && zoomScale > 1.05f) {
                                val maxX = (size.width * (zoomScale - 1f)) / 2f
                                val maxY = (size.height * (zoomScale - 1f)) / 2f
                                panOffset = Offset(
                                    x = (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (panOffset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                        }
                    },
            )
        }

        // 4. Buffering Spinner
        if (isBuffering && playbackError == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(52.dp),
                color = BrandCyan,
                strokeWidth = 3.5.dp,
            )
        }

        // 5. Gesture Feedback HUDs (Brightness, Volume/Boost, Scrubbing, Double-Tap, Long-Press 2x)
        AnimatedVisibility(
            visible = showBrightnessHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 32.dp),
        ) {
            VerticalGestureHud(
                icon = Icons.Rounded.BrightnessHigh,
                label = "${(brightnessPercent * 100).roundToInt()}%",
                progress = brightnessPercent,
                accent = Color(0xFFFBBF24),
            )
        }

        AnimatedVisibility(
            visible = showVolumeHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 32.dp),
        ) {
            VerticalGestureHud(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                label = "${(volumePercent * 100).roundToInt()}%",
                progress = (volumePercent / 2f).coerceIn(0f, 1f),
                accent = if (volumePercent > 1f) Color(0xFFF43F5E) else BrandCyan,
            )
        }

        AnimatedVisibility(
            visible = seekPreviewPositionMs >= 0L,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = FormatUtils.formatDuration(seekPreviewPositionMs),
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val sign = if (seekPreviewDeltaMs >= 0) "+" else "-"
                    Text(
                        text = "[$sign${FormatUtils.formatDuration(abs(seekPreviewDeltaMs))}]",
                        color = BrandCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = longPressBoosting || doubleTapFeedback != null,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(24.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (longPressBoosting) Icons.Rounded.FastForward else Icons.Rounded.Replay10,
                        contentDescription = null,
                        tint = BrandCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (longPressBoosting) "${playerPrefs.longPressControlsSpeed}x Speed" else doubleTapFeedback.orEmpty(),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // 6. Controls Overlay (Locked vs Full NextPlayer Controls)
        if (!isInPip) {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (controlsLocked) {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                        FilledTonalIconButton(
                            onClick = { controlsLocked = false },
                            modifier = Modifier.align(Alignment.CenterStart),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.7f),
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(Icons.Rounded.LockOpen, contentDescription = "Unlock")
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.78f),
                                    0.25f to Color.Transparent,
                                    0.72f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.85f),
                                ),
                            )
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                    ) {
                        // Top Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onClose) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = currentTitle,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DecoderChip(label = "NextLib • $activeVideoDecoder")
                                    if (usingTranscodeHls) DecoderChip(label = "HLS Transcode")
                                    if (zoomScale != 1f) DecoderChip(label = "${(zoomScale * 100).roundToInt()}%")
                                }
                            }
                            IconButton(onClick = { activeSheet = PlayerSheet.AUDIO_TRACKS }) {
                                Icon(Icons.Rounded.Audiotrack, contentDescription = "Audio Track", tint = Color.White)
                            }
                            IconButton(onClick = { activeSheet = PlayerSheet.SUBTITLES }) {
                                Icon(Icons.Rounded.Subtitles, contentDescription = "Subtitles", tint = Color.White)
                            }
                            IconButton(onClick = { activeSheet = PlayerSheet.DECODER }) {
                                Icon(Icons.Rounded.Memory, contentDescription = "Decoder", tint = Color.White)
                            }
                            IconButton(onClick = { activeSheet = PlayerSheet.STATS }) {
                                Icon(Icons.Rounded.Info, contentDescription = "Stats", tint = Color.White)
                            }
                        }

                        // Center Transport Controls
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                        ) {
                            IconButton(
                                onClick = { mediaController?.seekToPreviousMediaItem() },
                                enabled = payload.items.size > 1 && currentIndex > 0,
                                modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            IconButton(
                                onClick = {
                                    mediaController?.let { c ->
                                        c.seekTo((c.currentPosition - playerPrefs.seekIncrementSec * 1000L).coerceAtLeast(0L))
                                    }
                                },
                                modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(Icons.Rounded.Replay10, contentDescription = "Rewind", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            IconButton(
                                onClick = {
                                    mediaController?.let { c -> if (c.isPlaying) c.pause() else c.play() }
                                },
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(BrandIndigo, BrandCyan))),
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = Color.White,
                                    modifier = Modifier.size(42.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    mediaController?.let { c ->
                                        c.seekTo((c.currentPosition + playerPrefs.seekIncrementSec * 1000L).coerceAtMost(durationMs))
                                    }
                                },
                                modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(Icons.Rounded.Forward10, contentDescription = "Forward", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            IconButton(
                                onClick = { mediaController?.seekToNextMediaItem() },
                                enabled = payload.items.size > 1 && currentIndex < payload.items.lastIndex,
                                modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                        }

                        // Bottom Seekbar + NextPlayer Action Row
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = FormatUtils.formatDuration(
                                        if (seekPreviewPositionMs >= 0L) seekPreviewPositionMs else currentPositionMs,
                                    ),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Slider(
                                    value = (if (seekPreviewPositionMs >= 0L) seekPreviewPositionMs else currentPositionMs)
                                        .toFloat()
                                        .coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
                                    onValueChange = { pos -> seekPreviewPositionMs = pos.toLong() },
                                    onValueChangeFinished = {
                                        if (seekPreviewPositionMs >= 0L) {
                                            mediaController?.seekTo(seekPreviewPositionMs)
                                            currentPositionMs = seekPreviewPositionMs
                                            seekPreviewPositionMs = -1L
                                        }
                                    },
                                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = BrandCyan,
                                        activeTrackColor = BrandCyan,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                                    ),
                                )
                                Text(
                                    text = if (playerPrefs.showRemainingTime) {
                                        "-${FormatUtils.formatDuration((durationMs - currentPositionMs).coerceAtLeast(0L))}"
                                    } else {
                                        FormatUtils.formatDuration(durationMs)
                                    },
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }

                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                item {
                                    PlayerBottomPill(Icons.Rounded.Lock, "Lock") { controlsLocked = true }
                                }
                                item {
                                    PlayerBottomPill(Icons.Rounded.Speed, "${"%.2f".format(playbackSpeed)}x") {
                                        activeSheet = PlayerSheet.SPEED
                                    }
                                }
                                item {
                                    PlayerBottomPill(Icons.Rounded.AspectRatio, contentScaleMode.name.replace('_', ' ')) {
                                        activeSheet = PlayerSheet.ASPECT_RATIO
                                    }
                                }
                                item {
                                    PlayerBottomPill(Icons.Rounded.ScreenRotation, "Rotate", onToggleOrientation)
                                }
                                if (payload.items.size > 1) {
                                    item {
                                        PlayerBottomPill(Icons.AutoMirrored.Rounded.PlaylistPlay, "Queue (${payload.items.size})") {
                                            activeSheet = PlayerSheet.PLAYLIST
                                        }
                                    }
                                }
                                item {
                                    PlayerBottomPill(Icons.Rounded.PictureInPictureAlt, "PiP", onEnterPip)
                                }
                                item {
                                    PlayerBottomPill(Icons.Rounded.Headphones, "Background", onBackgroundPlay)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Error Dialog with Instant FFmpeg Software / Transcode Recovery
        if (playbackError != null) {
            AlertDialog(
                onDismissRequest = { playbackError = null },
                title = { Text("Playback Issue") },
                text = { Text(playbackError.orEmpty()) },
                confirmButton = {
                    Button(
                        onClick = {
                            playbackError = null
                            videoDecoderMode = VideoDecoderMode.FFMPEG
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_VIDEO_DECODER, Bundle.EMPTY),
                                Bundle().apply { putString(PlayerCommands.ARG_MODE, VideoDecoderMode.FFMPEG.name) },
                            )
                        },
                    ) {
                        Text("Switch to FFmpeg")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            playbackError = null
                            val item = payload.items.getOrNull(currentIndex) ?: return@TextButton
                            scope.launch {
                                runCatching {
                                    val tc = app.apiClient.fsTranscodePlay(item.remotePath)
                                    if (tc.transcode && tc.masterUrl.isNotBlank()) {
                                        val hlsUrl = if (tc.masterUrl.startsWith("http")) tc.masterUrl else "${app.apiClient.baseUrl}${tc.masterUrl}"
                                        usingTranscodeHls = true
                                        mediaController?.setMediaItem(MediaItem.fromUri(hlsUrl))
                                        mediaController?.prepare()
                                        mediaController?.play()
                                    }
                                }
                            }
                        },
                    ) {
                        Text("Try Server Transcode")
                    }
                },
            )
        }

        // 8. NextPlayer Option Bottom Sheets
        if (activeSheet != PlayerSheet.NONE) {
            ModalBottomSheet(
                onDismissRequest = { activeSheet = PlayerSheet.NONE },
                containerColor = Color(0xFF10172A),
                contentColor = Color.White,
            ) {
                when (activeSheet) {
                    PlayerSheet.AUDIO_TRACKS -> AudioTrackSheet(
                        tracks = tracks,
                        onSelect = { idx ->
                            selectTrackOnController(mediaController, C.TRACK_TYPE_AUDIO, idx)
                            activeSheet = PlayerSheet.NONE
                        },
                    )

                    PlayerSheet.SUBTITLES -> SubtitleSheet(
                        tracks = tracks,
                        delayMs = subtitleDelayMs,
                        speed = subtitleSpeed,
                        onSelect = { idx ->
                            selectTrackOnController(mediaController, C.TRACK_TYPE_TEXT, idx)
                        },
                        onPickExternal = {
                            subtitlePicker.launch(arrayOf("*/*"))
                        },
                        onDelayChange = { newDelay ->
                            subtitleDelayMs = newDelay
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_SUBTITLE_DELAY, Bundle.EMPTY),
                                Bundle().apply { putLong(PlayerCommands.ARG_DELAY_MS, newDelay) },
                            )
                        },
                        onSpeedChange = { newSpeed ->
                            subtitleSpeed = newSpeed
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_SUBTITLE_SPEED, Bundle.EMPTY),
                                Bundle().apply { putFloat(PlayerCommands.ARG_SPEED, newSpeed) },
                            )
                        },
                    )

                    PlayerSheet.SPEED -> PlaybackSpeedSheet(
                        speed = playbackSpeed,
                        skipSilence = skipSilence,
                        onSpeedChange = { s ->
                            playbackSpeed = s
                            mediaController?.setPlaybackSpeed(s)
                        },
                        onSkipSilenceToggle = { enabled ->
                            skipSilence = enabled
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_SKIP_SILENCE, Bundle.EMPTY),
                                Bundle().apply { putBoolean(PlayerCommands.ARG_ENABLED, enabled) },
                            )
                        },
                    )

                    PlayerSheet.ASPECT_RATIO -> AspectRatioSheet(
                        current = contentScaleMode,
                        onSelect = { mode ->
                            contentScaleMode = mode
                            zoomScale = 1f
                            panOffset = Offset.Zero
                            activeSheet = PlayerSheet.NONE
                        },
                    )

                    PlayerSheet.DECODER -> DecoderSheet(
                        videoMode = videoDecoderMode,
                        audioMode = audioDecoderMode,
                        hdrEnabled = hdrEnabled,
                        onVideoModeChange = { mode ->
                            videoDecoderMode = mode
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_VIDEO_DECODER, Bundle.EMPTY),
                                Bundle().apply { putString(PlayerCommands.ARG_MODE, mode.name) },
                            )
                            mediaController?.let { refreshEngineState(it) }
                        },
                        onAudioModeChange = { mode ->
                            audioDecoderMode = mode
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_AUDIO_DECODER, Bundle.EMPTY),
                                Bundle().apply { putString(PlayerCommands.ARG_MODE, mode.name) },
                            )
                            mediaController?.let { refreshEngineState(it) }
                        },
                        onHdrToggle = { enabled ->
                            hdrEnabled = enabled
                            mediaController?.sendCustomCommand(
                                SessionCommand(PlayerCommands.SET_HDR_ENABLED, Bundle.EMPTY),
                                Bundle().apply { putBoolean(PlayerCommands.ARG_ENABLED, enabled) },
                            )
                        },
                        onSwitchToTranscode = {
                            val item = payload.items.getOrNull(currentIndex) ?: return@DecoderSheet
                            scope.launch {
                                runCatching {
                                    val tc = app.apiClient.fsTranscodePlay(item.remotePath)
                                    if (tc.transcode && tc.masterUrl.isNotBlank()) {
                                        val hlsUrl = if (tc.masterUrl.startsWith("http")) tc.masterUrl else "${app.apiClient.baseUrl}${tc.masterUrl}"
                                        usingTranscodeHls = true
                                        val pos = mediaController?.currentPosition ?: 0L
                                        mediaController?.setMediaItem(MediaItem.fromUri(hlsUrl), pos)
                                        mediaController?.prepare()
                                        mediaController?.play()
                                        activeSheet = PlayerSheet.NONE
                                    }
                                }
                            }
                        },
                    )

                    PlayerSheet.PLAYLIST -> PlaylistSheet(
                        items = payload.items,
                        currentIndex = currentIndex,
                        onSelect = { idx ->
                            mediaController?.seekTo(idx, 0L)
                            mediaController?.play()
                            activeSheet = PlayerSheet.NONE
                        },
                    )

                    PlayerSheet.STATS -> PlaybackStatsSheet(
                        title = currentTitle,
                        videoSize = videoSize,
                        tracks = tracks,
                        activeVideoDecoder = activeVideoDecoder,
                        activeAudioDecoder = activeAudioDecoder,
                        bufferedPositionMs = bufferedPositionMs,
                        durationMs = durationMs,
                        speed = playbackSpeed,
                    )

                    PlayerSheet.NONE -> Unit
                }
            }
        }
    }
}

private fun selectTrackOnController(controller: MediaController?, trackType: Int, index: Int) {
    val c = controller ?: return
    val groups = c.currentTracks.groups.filter { it.type == trackType && it.isSupported }
    if (index < 0) {
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, true)
            .build()
    } else if (index in groups.indices) {
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .setOverrideForType(TrackSelectionOverride(groups[index].mediaTrackGroup, 0))
            .build()
    }
}

@Composable
private fun DecoderChip(label: String) {
    Surface(
        color = BrandIndigo.copy(alpha = 0.28f),
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = label,
            color = BrandCyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun PlayerBottomPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = Color.White.copy(alpha = 0.14f),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun VerticalGestureHud(icon: ImageVector, label: String, progress: Float, accent: Color) {
    Surface(
        color = Color.Black.copy(alpha = 0.72f),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(120.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(progress.coerceIn(0f, 1f))
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent),
                )
            }
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AudioTrackSheet(tracks: Tracks, onSelect: (Int) -> Unit) {
    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        Text("Audio Tracks", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onSelect(-1) }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = groups.none { it.isSelected }, onClick = { onSelect(-1) })
            Text("Disable Audio", modifier = Modifier.padding(start = 8.dp))
        }
        groups.forEachIndexed { idx, group ->
            val fmt = group.getTrackFormat(0)
            val title = listOfNotNull(
                fmt.label,
                fmt.language?.uppercase(),
                fmt.sampleMimeType?.substringAfter('/'),
                if (fmt.channelCount > 0) "${fmt.channelCount}ch" else null,
            ).joinToString(" • ").ifBlank { "Audio Track ${idx + 1}" }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(idx) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = group.isSelected, onClick = { onSelect(idx) })
                Text(title, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SubtitleSheet(
    tracks: Tracks,
    delayMs: Long,
    speed: Float,
    onSelect: (Int) -> Unit,
    onPickExternal: () -> Unit,
    onDelayChange: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
) {
    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Subtitles (NextLib)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            FilledTonalButton(onClick = onPickExternal) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Load File")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onSelect(-1) }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = groups.none { it.isSelected }, onClick = { onSelect(-1) })
            Text("Off", modifier = Modifier.padding(start = 8.dp))
        }
        groups.forEachIndexed { idx, group ->
            val fmt = group.getTrackFormat(0)
            val label = listOfNotNull(fmt.label, fmt.language?.uppercase(), fmt.sampleMimeType?.substringAfter('/'))
                .joinToString(" • ").ifBlank { "Subtitle ${idx + 1}" }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(idx) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = group.isSelected, onClick = { onSelect(idx) })
                Text(label, modifier = Modifier.padding(start = 8.dp))
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = Color.White.copy(alpha = 0.12f))
        Text("Subtitle Sync Delay: ${delayMs} ms", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(onClick = { onDelayChange(delayMs - 250L) }) { Text("-250ms") }
            OutlinedButton(onClick = { onDelayChange(0L) }) { Text("Reset") }
            OutlinedButton(onClick = { onDelayChange(delayMs + 250L) }) { Text("+250ms") }
        }
        Spacer(Modifier.height(10.dp))
        Text("Subtitle Speed: ${"%.2f".format(speed)}x", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = speed,
            onValueChange = onSpeedChange,
            valueRange = 0.5f..2.0f,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PlaybackSpeedSheet(
    speed: Float,
    skipSilence: Boolean,
    onSpeedChange: (Float) -> Unit,
    onSkipSilenceToggle: (Boolean) -> Unit,
) {
    val presets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f)
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        Text("Playback Speed: ${"%.2f".format(speed)}x", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Slider(value = speed, onValueChange = onSpeedChange, valueRange = 0.25f..4.0f)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets) { p ->
                FilterChip(
                    selected = abs(speed - p) < 0.03f,
                    onClick = { onSpeedChange(p) },
                    label = { Text("${p}x") },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Skip Silence", style = MaterialTheme.typography.titleMedium)
            Switch(checked = skipSilence, onCheckedChange = onSkipSilenceToggle)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun AspectRatioSheet(current: VideoContentScaleMode, onSelect: (VideoContentScaleMode) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        Text("Aspect Ratio / Zoom", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        VideoContentScaleMode.entries.forEach { mode ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(mode) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = current == mode, onClick = { onSelect(mode) })
                Text(mode.name.replace('_', ' '), modifier = Modifier.padding(start = 8.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DecoderSheet(
    videoMode: VideoDecoderMode,
    audioMode: AudioDecoderMode,
    hdrEnabled: Boolean,
    onVideoModeChange: (VideoDecoderMode) -> Unit,
    onAudioModeChange: (AudioDecoderMode) -> Unit,
    onHdrToggle: (Boolean) -> Unit,
    onSwitchToTranscode: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("NextPlayer Core Decoder", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Video Decoder", style = MaterialTheme.typography.titleSmall, color = BrandCyan)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            VideoDecoderMode.entries.forEach { mode ->
                FilterChip(
                    selected = videoMode == mode,
                    onClick = { onVideoModeChange(mode) },
                    label = { Text(mode.name.replace('_', '+'), fontSize = 11.sp) },
                )
            }
        }
        Text("Audio Decoder (FFmpeg AC3/EAC3/DTS/TrueHD)", style = MaterialTheme.typography.titleSmall, color = BrandCyan)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioDecoderMode.entries.forEach { mode ->
                FilterChip(
                    selected = audioMode == mode,
                    onClick = { onAudioModeChange(mode) },
                    label = { Text(mode.name) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("HDR Playback", style = MaterialTheme.typography.titleMedium)
                Text("Disable to SDR tone-map on Android 12+", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            Switch(checked = hdrEnabled, onCheckedChange = onHdrToggle)
        }
        OutlinedButton(onClick = onSwitchToTranscode, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.CloudSync, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Switch to OpenList Server HLS Transcode")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PlaylistSheet(items: List<VideoQueueItem>, currentIndex: Int, onSelect: (Int) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        Text("Folder Video Queue (${items.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
            itemsIndexed(items) { idx, item ->
                val selected = idx == currentIndex
                ListItem(
                    headlineContent = {
                        Text(
                            item.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (selected) BrandCyan else Color.White,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    supportingContent = { Text(FormatUtils.formatBytes(item.sizeBytes), color = Color.Gray) },
                    leadingContent = {
                        Icon(
                            if (selected) Icons.Rounded.PlayArrow else Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = if (selected) BrandCyan else Color.Gray,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onSelect(idx) },
                )
            }
        }
    }
}

@Composable
private fun PlaybackStatsSheet(
    title: String,
    videoSize: VideoSize,
    tracks: Tracks,
    activeVideoDecoder: String,
    activeAudioDecoder: String,
    bufferedPositionMs: Long,
    durationMs: Long,
    speed: Float,
) {
    val videoFmt = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.getTrackFormat(0)
    val audioFmt = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.getTrackFormat(0)
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Playback & Engine Stats", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        StatLine("File", title)
        StatLine("Resolution", "${videoSize.width} × ${videoSize.height}")
        StatLine("Video Codec", videoFmt?.codecs ?: videoFmt?.sampleMimeType ?: "Unknown")
        StatLine("Frame Rate", if ((videoFmt?.frameRate ?: 0f) > 0f) "${"%.2f".format(videoFmt?.frameRate)} fps" else "Auto")
        StatLine("Active Video Decoder", "NextLib $activeVideoDecoder")
        StatLine("Audio Codec", audioFmt?.codecs ?: audioFmt?.sampleMimeType ?: "Unknown")
        StatLine("Audio Channels / Rate", "${audioFmt?.channelCount ?: 0}ch • ${audioFmt?.sampleRate ?: 0} Hz")
        StatLine("Active Audio Decoder", "NextLib $activeAudioDecoder")
        StatLine("Buffered", "${FormatUtils.formatDuration(bufferedPositionMs)} / ${FormatUtils.formatDuration(durationMs)}")
        StatLine("Speed", "${"%.2f".format(speed)}x")
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
