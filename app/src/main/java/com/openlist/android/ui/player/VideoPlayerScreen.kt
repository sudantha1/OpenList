package com.openlist.android.ui.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.openlist.android.domain.model.FileItem
import com.openlist.android.ui.components.FileThumbnailOrIcon
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

enum class PlayerResizeOption(val mode: Int, val label: String) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, "Fit"),
    FILL(AspectRatioFrameLayout.RESIZE_MODE_FILL, "Fill"),
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Zoom"),
    RATIO_16_9(AspectRatioFrameLayout.RESIZE_MODE_FILL, "16:9")
}

private enum class ActiveTrackSheet {
    AUDIO,
    SUBTITLE
}

private sealed interface GestureHud {
    data class Brightness(val percent: Int) : GestureHud
    data class Volume(val percent: Int) : GestureHud
    data class Seek(val targetMs: Long, val deltaMs: Long) : GestureHud
    data class ModeToast(val text: String) : GestureHud
}

private data class DoubleTapRippleState(
    val isLeftSide: Boolean,
    val accumulatedSeconds: Int,
    val tapOffset: Offset,
    val triggerId: Int
)

private val PlayerHairline = Color.White.copy(alpha = 0.12f)
private val PlayerAccent = Color(0xFF38BDF8)
private val PlayerSeekTrackPlayed = Color(0xFFA8C7FA)
private val PlayerHudSurface = Color(0xD90B0E14)
private val PlayerFloatingCircle = Color(0x73000000)

@kotlin.OptIn(ExperimentalFoundationApi::class)
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    exoPlayer: ExoPlayer,
    payload: PlayerMediaPayload,
    playlist: List<FileItem>,
    currentPlaylistIndex: Int,
    isSwitchingTrack: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: VideoRepeatMode,
    preferSoftwareDecoder: Boolean,
    onToggleDecoderMode: () -> Unit,
    onSelectPlaylistItem: (FileItem) -> Unit,
    onPlayPrevious: () -> Unit,
    onPlayNext: (autoEnded: Boolean) -> Unit,
    onToggleShuffle: () -> Boolean,
    onCycleRepeatMode: () -> VideoRepeatMode,
    initialOverridePositionMs: Long,
    initialPlayWhenReady: Boolean,
    isInPipMode: Boolean,
    isLandscape: Boolean,
    onToggleOrientation: () -> Unit,
    backgroundAudioEnabled: Boolean,
    onToggleBackgroundAudio: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onSavePosition: (positionMs: Long, durationMs: Long) -> Unit,
    onClearSavedPosition: () -> Unit,
    onReleasePlayerIfInactive: () -> Unit,
    onReapplyImmersiveBars: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    val latestIsInPip by rememberUpdatedState(isInPipMode)
    val latestBackgroundAudio by rememberUpdatedState(backgroundAudioEnabled)
    val latestRepeatMode by rememberUpdatedState(repeatMode)
    val latestHasNext by rememberUpdatedState(hasNext)
    val latestOnPlayNext by rememberUpdatedState(onPlayNext)

    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var allSubtitles by remember(payload.filePath) {
        mutableStateOf(payload.externalSubtitles)
    }

    var isPlaying by remember(exoPlayer) { mutableStateOf(exoPlayer.isPlaying) }
    var isBuffering by remember(exoPlayer) {
        mutableStateOf(
            exoPlayer.playbackState == Player.STATE_BUFFERING ||
                exoPlayer.playbackState == Player.STATE_IDLE
        )
    }
    var currentPosMs by remember(exoPlayer) {
        mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L))
    }
    var durationMs by remember(exoPlayer) {
        mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L))
    }
    var currentTracks by remember(exoPlayer) { mutableStateOf(exoPlayer.currentTracks) }
    var playbackError by remember(exoPlayer) { mutableStateOf<String?>(null) }
    var activeDecoderName by remember(exoPlayer, payload.filePath) { mutableStateOf("") }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isLocked by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeOption by remember { mutableStateOf(PlayerResizeOption.FIT) }

    var showPlaylistSheet by remember { mutableStateOf(false) }
    var activeTrackSheet by remember { mutableStateOf<ActiveTrackSheet?>(null) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showResumePrompt by remember(payload.filePath) {
        mutableStateOf(
            initialOverridePositionMs == C.TIME_UNSET &&
                payload.savedResume != null &&
                !payload.autoResume
        )
    }

    var isUserScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var lastHapticPercent by remember { mutableIntStateOf(-1) }

    var gestureHud by remember { mutableStateOf<GestureHud?>(null) }
    var hudDismissToken by remember { mutableIntStateOf(0) }
    var rippleState by remember { mutableStateOf<DoubleTapRippleState?>(null) }
    var rippleCounter by remember { mutableIntStateOf(0) }
    var lastTapTimestampMs by remember { mutableLongStateOf(0L) }
    var lastTapSideLeft by remember { mutableStateOf<Boolean?>(null) }
    var containerSize by remember { mutableStateOf(IntSize(1, 1)) }

    var brightnessFraction by remember {
        val currentWin = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (currentWin in 0.01f..1.0f) currentWin else 0.55f)
    }

    fun bumpControlsTimer() {
        interactionTick++
    }

    fun flashHud(hud: GestureHud, durationMs: Long = 850L) {
        gestureHud = hud
        hudDismissToken++
        val captured = hudDismissToken
        // Auto-clear transient HUD via LaunchedEffect keyed on hudDismissToken below
        if (durationMs <= 0L && captured > 0) {
            gestureHud = null
        }
    }

    LaunchedEffect(hudDismissToken) {
        if (hudDismissToken > 0 && gestureHud !is GestureHud.Seek) {
            delay(850L)
            if (gestureHud !is GestureHud.Seek) {
                gestureHud = null
            }
        }
    }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = queryUriFileName(context, uri) ?: "External Subtitle.srt"
            val mime = FileUtils.subtitleMimeTypeFor(fileName)
            val savedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            val updated = allSubtitles.map { it.copy(isDefault = false) } +
                ExternalSubtitleSource(
                    label = fileName,
                    urlOrUri = uri.toString(),
                    mimeType = mime,
                    isDefault = true
                )
            allSubtitles = updated
            val rebuilt = buildMediaItem(payload, updated)
            exoPlayer.setMediaItem(rebuilt, savedPos)
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
            activeTrackSheet = null
        }
    }

    // Sync Media3 repeatMode for REPEAT_MODE_ONE
    LaunchedEffect(exoPlayer, repeatMode) {
        exoPlayer.repeatMode = when (repeatMode) {
            VideoRepeatMode.ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // Prepare media item when payload or exoPlayer instance changes
    LaunchedEffect(exoPlayer, payload.filePath, payload.streamUrl) {
        val currentId = exoPlayer.currentMediaItem?.mediaId
        if (currentId != payload.filePath) {
            val startPos = when {
                initialOverridePositionMs != C.TIME_UNSET -> initialOverridePositionMs
                payload.autoResume && payload.savedResume != null -> payload.savedResume.positionMs
                else -> 0L
            }
            val mediaItem = buildMediaItem(payload, allSubtitles)
            exoPlayer.setMediaItem(mediaItem, startPos)
            exoPlayer.setPlaybackSpeed(playbackSpeed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = initialPlayWhenReady
        }
    }

    // Attach Player.Listener + AnalyticsListener (detects HW vs SW decoder) and enforce release on exit
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    playbackError = null
                    bumpControlsTimer()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
                if (playbackState == Player.STATE_ENDED) {
                    if (latestRepeatMode != VideoRepeatMode.ONE && latestHasNext) {
                        latestOnPlayNext(true)
                    } else {
                        onClearSavedPosition()
                        controlsVisible = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Playback error (${error.errorCodeName})"
                controlsVisible = true
            }
        }

        val analyticsListener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                activeDecoderName = decoderName
            }
        }

        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.removeAnalyticsListener(analyticsListener)
            playerViewRef?.player = null
            if (!latestIsInPip && !latestBackgroundAudio) {
                onReleasePlayerIfInactive()
            }
        }
    }

    // Lifecycle-gated position updater and Room persistence
    LaunchedEffect(exoPlayer, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var tickCount = 0
            while (isActive) {
                if (!isUserScrubbing) {
                    currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                }
                val d = exoPlayer.duration
                if (d > 0L) durationMs = d

                tickCount++
                if (tickCount % 16 == 0 && exoPlayer.isPlaying && durationMs > 0L) {
                    onSavePosition(currentPosMs, durationMs)
                }
                delay(if (isPlaying) 250L else 500L)
            }
        }
    }

    // Auto-hide HUD after 3.5 seconds of inactivity during active video playback
    LaunchedEffect(
        controlsVisible,
        isPlaying,
        interactionTick,
        isUserScrubbing,
        showPlaylistSheet,
        activeTrackSheet,
        showSpeedSheet
    ) {
        val anySheetOpen = showPlaylistSheet || activeTrackSheet != null || showSpeedSheet
        if (controlsVisible && isPlaying && !isUserScrubbing && !anySheetOpen && !payload.isAudioOnly) {
            delay(3_500L)
            controlsVisible = false
            onReapplyImmersiveBars()
        }
    }

    val isUsingSoftwareCodec = remember(activeDecoderName, preferSoftwareDecoder) {
        if (activeDecoderName.isNotBlank()) {
            activeDecoderName.startsWith("c2.android.", ignoreCase = true) ||
                activeDecoderName.startsWith("OMX.google.", ignoreCase = true) ||
                activeDecoderName.contains("ffmpeg", ignoreCase = true) ||
                activeDecoderName.contains("dav1d", ignoreCase = true)
        } else {
            preferSoftwareDecoder
        }
    }
    val decoderBadgeText = if (isUsingSoftwareCodec) "SW" else "HW"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
    ) {
        // Media3 Video Surface
        val videoSurfaceModifier = if (resizeOption == PlayerResizeOption.RATIO_16_9 && !payload.isAudioOnly) {
            Modifier
                .align(Alignment.Center)
                .aspectRatio(16f / 9f)
        } else {
            Modifier.fillMaxSize()
        }

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    player = exoPlayer
                    resizeMode = resizeOption.mode
                    playerViewRef = this
                }
            },
            update = { view ->
                playerViewRef = view
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                view.resizeMode = resizeOption.mode
            },
            modifier = videoSurfaceModifier
        )

        // Audio-only backdrop when playing audio files directly in VideoPlayerActivity
        if (payload.isAudioOnly) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .clip(CircleShape)
                        .background(PlayerAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = PlayerAccent,
                        modifier = Modifier.size(56.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = payload.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        }

        // Fullscreen Gesture Layer (Single Tap, Curved Edge Double-Tap Seek, Brightness/Volume/Seek Swipes)
        if (!isInPipMode) {
            var dragStartPosMs by remember { mutableLongStateOf(0L) }
            var dragDeltaMs by remember { mutableLongStateOf(0L) }
            var verticalStartSideLeft by remember { mutableStateOf(true) }
            var volumeDragAccumulator by remember { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, containerSize) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                                if (controlsVisible) {
                                    bumpControlsTimer()
                                } else {
                                    onReapplyImmersiveBars()
                                }
                            },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val width = containerSize.width.coerceAtLeast(1).toFloat()
                                val leftBoundary = width / 3f
                                val rightBoundary = width * 2f / 3f

                                when {
                                    offset.x <= leftBoundary -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val now = System.currentTimeMillis()
                                        val consecutive = (now - lastTapTimestampMs) < 900L && lastTapSideLeft == true
                                        val prevSecs = if (consecutive) (rippleState?.accumulatedSeconds ?: 0) else 0
                                        val nextSecs = prevSecs + 10
                                        lastTapTimestampMs = now
                                        lastTapSideLeft = true

                                        val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                        exoPlayer.seekTo(target)
                                        currentPosMs = target
                                        rippleCounter++
                                        rippleState = DoubleTapRippleState(
                                            isLeftSide = true,
                                            accumulatedSeconds = nextSecs,
                                            tapOffset = offset,
                                            triggerId = rippleCounter
                                        )
                                    }
                                    offset.x >= rightBoundary -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val now = System.currentTimeMillis()
                                        val consecutive = (now - lastTapTimestampMs) < 900L && lastTapSideLeft == false
                                        val prevSecs = if (consecutive) (rippleState?.accumulatedSeconds ?: 0) else 0
                                        val nextSecs = prevSecs + 10
                                        lastTapTimestampMs = now
                                        lastTapSideLeft = false

                                        val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                        val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(maxDur)
                                        exoPlayer.seekTo(target)
                                        currentPosMs = target
                                        rippleCounter++
                                        rippleState = DoubleTapRippleState(
                                            isLeftSide = false,
                                            accumulatedSeconds = nextSecs,
                                            tapOffset = offset,
                                            triggerId = rippleCounter
                                        )
                                    }
                                    else -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (exoPlayer.isPlaying) {
                                            exoPlayer.pause()
                                        } else {
                                            exoPlayer.play()
                                        }
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, containerSize, durationMs) {
                        if (isLocked) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragStartPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                                dragDeltaMs = 0L
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (durationMs <= 0L) return@detectHorizontalDragGestures
                                change.consume()
                                val widthPx = containerSize.width.coerceAtLeast(1).toFloat()
                                val seekSpanMs = minOf(durationMs, 180_000L).toFloat()
                                dragDeltaMs += ((dragAmount / widthPx) * seekSpanMs).toLong()
                                val target = (dragStartPosMs + dragDeltaMs).coerceIn(0L, durationMs)
                                gestureHud = GestureHud.Seek(targetMs = target, deltaMs = target - dragStartPosMs)
                            },
                            onDragEnd = {
                                val hud = gestureHud
                                if (hud is GestureHud.Seek) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    exoPlayer.seekTo(hud.targetMs)
                                    currentPosMs = hud.targetMs
                                }
                                gestureHud = null
                            },
                            onDragCancel = { gestureHud = null }
                        )
                    }
                    .pointerInput(isLocked, containerSize) {
                        if (isLocked) return@pointerInput
                        detectVerticalDragGestures(
                            onDragStart = { startOffset ->
                                verticalStartSideLeft = startOffset.x < (containerSize.width / 2f)
                                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                volumeDragAccumulator = curVol.toFloat() / maxVol.toFloat()
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val heightPx = containerSize.height.coerceAtLeast(1).toFloat()
                                val deltaFraction = (-dragAmount / heightPx) * 1.35f

                                if (verticalStartSideLeft) {
                                    brightnessFraction = (brightnessFraction + deltaFraction).coerceIn(0.02f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightnessFraction
                                        win.attributes = lp
                                    }
                                    gestureHud = GestureHud.Brightness((brightnessFraction * 100f).roundToInt())
                                } else {
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    volumeDragAccumulator = (volumeDragAccumulator + deltaFraction).coerceIn(0f, 1f)
                                    val newVol = (volumeDragAccumulator * maxVol).roundToInt().coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                    val pct = ((newVol.toFloat() / maxVol.toFloat()) * 100f).roundToInt()
                                    gestureHud = GestureHud.Volume(pct)
                                }
                            },
                            onDragEnd = { gestureHud = null },
                            onDragCancel = { gestureHud = null }
                        )
                    }
            )
        }

        // Curved Semi-Circle Edge Ripple Overlay ("◀◀ -10 seconds" / "▶▶ 10 seconds")
        rippleState?.let { activeRipple ->
            CurvedDoubleTapSeekOverlay(
                rippleState = activeRipple,
                onFinished = {
                    if (rippleState?.triggerId == activeRipple.triggerId) {
                        rippleState = null
                    }
                }
            )
        }

        // Buffering Spinner
        if ((isBuffering || isSwitchingTrack) && playbackError == null && !isInPipMode) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(46.dp)
            )
        }

        // Center Pill HUD for Brightness / Volume / Seek / Aspect Ratio Toast
        gestureHud?.let { hud ->
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = PlayerHudSurface,
                border = BorderStroke(1.dp, PlayerHairline),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (hud) {
                        is GestureHud.Brightness -> {
                            Icon(
                                imageVector = Icons.Outlined.BrightnessMedium,
                                contentDescription = null,
                                tint = PlayerAccent
                            )
                            Text(
                                text = "${hud.percent}%",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        is GestureHud.Volume -> {
                            Icon(
                                imageVector = if (hud.percent == 0) {
                                    Icons.AutoMirrored.Outlined.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Outlined.VolumeUp
                                },
                                contentDescription = null,
                                tint = PlayerAccent
                            )
                            Text(
                                text = "${hud.percent}%",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        is GestureHud.Seek -> {
                            Text(
                                text = "${FileUtils.formatDurationMs(hud.targetMs)} [${FileUtils.formatSignedSeekDeltaMs(hud.deltaMs)}]",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        is GestureHud.ModeToast -> {
                            Text(
                                text = hud.text,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }
        }

        // Error Banner
        playbackError?.let { errText ->
            if (!isInPipMode) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xEB141923),
                    border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.45f)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = errText,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = {
                                    playbackError = null
                                    exoPlayer.prepare()
                                    exoPlayer.play()
                                }
                            ) {
                                Text("Retry")
                            }
                            TextButton(
                                onClick = {
                                    launchExternalVideoIntent(context, payload.streamUrl, payload.mimeType)
                                }
                            ) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("External Player", color = PlayerAccent)
                            }
                        }
                    }
                }
            }
        }

        // Floating Unlock Button when Screen Lock is Active
        AnimatedVisibility(
            visible = !isInPipMode && isLocked && controlsVisible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .systemBarsPadding()
                .padding(start = 20.dp, bottom = 20.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = PlayerHudSurface,
                border = BorderStroke(1.dp, PlayerHairline),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isLocked = false
                        bumpControlsTimer()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.LockOpen,
                        contentDescription = "Unlock screen",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Exact Next-Player Style HUD Controls (Top Bar + Center |◀ ▶ ▶| + Bottom 3-Row Stack)
        AnimatedVisibility(
            visible = !isInPipMode && !isLocked && controlsVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 1. TOP BAR: Back (←) + Bold Filename on Left | HW/SW + Playlist + Audio (♪) + Subtitles on Right
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xCC000000), Color(0x55000000), Color.Transparent)
                            )
                        )
                        .systemBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    Text(
                        text = payload.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )

                    // HW / SW Decoder Pill Indicator
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleDecoderMode()
                                val nextLabel = if (!preferSoftwareDecoder) "SW Decoder" else "HW Decoder"
                                flashHud(GestureHud.ModeToast(nextLabel))
                                bumpControlsTimer()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = decoderBadgeText,
                            color = if (isUsingSoftwareCodec) PlayerAccent else Color.White,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                        )
                    }

                    // Playlist / Folder Queue Icon
                    IconButton(
                        onClick = {
                            showPlaylistSheet = true
                            bumpControlsTimer()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                            contentDescription = "Folder video queue",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // Audio Track (♪) Icon
                    IconButton(
                        onClick = {
                            activeTrackSheet = ActiveTrackSheet.AUDIO
                            bumpControlsTimer()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = "Audio tracks",
                            tint = Color.White,
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    // Subtitle Track (CC) Icon
                    IconButton(
                        onClick = {
                            activeTrackSheet = ActiveTrackSheet.SUBTITLE
                            bumpControlsTimer()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Subtitles,
                            contentDescription = "Subtitle tracks",
                            tint = Color.White,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }

                // 2. CENTER HORIZONTAL ROW: Previous (|◀)   Play/Pause (▶ / ❚❚)   Next (▶|)
                if (playbackError == null) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (hasPrevious) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPlayPrevious()
                                    bumpControlsTimer()
                                }
                            },
                            enabled = hasPrevious,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipPrevious,
                                contentDescription = "Previous video",
                                tint = Color.White.copy(alpha = if (hasPrevious) 1f else 0.35f),
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                } else {
                                    if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                        exoPlayer.seekTo(0L)
                                    }
                                    exoPlayer.play()
                                }
                                bumpControlsTimer()
                            },
                            modifier = Modifier.size(72.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(56.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                if (hasNext) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPlayNext(false)
                                    bumpControlsTimer()
                                }
                            },
                            enabled = hasNext,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = "Next video",
                                tint = Color.White.copy(alpha = if (hasNext) 1f else 0.35f),
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }

                // 3. BOTTOM CONTROL SECTION:
                //    Row 1: "08:11 / 2:25:00" on Left | "1.0" speed pill + Screen Rotate button on Right
                //    Row 2: Full-width sleek Seekbar with white thumb
                //    Row 3: Left-aligned utility icon row (Lock, Crop, PiP, Background Audio, Repeat, Shuffle)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0x80000000), Color(0xD9000000))
                            )
                        )
                        .systemBarsPadding()
                        .padding(horizontal = 18.dp)
                        .padding(top = 18.dp, bottom = 10.dp)
                ) {
                    val activeFraction = if (isUserScrubbing) {
                        scrubFraction
                    } else if (durationMs > 0L) {
                        (currentPosMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val displayCurrentMs = if (isUserScrubbing && durationMs > 0L) {
                        (scrubFraction * durationMs).toLong()
                    } else {
                        currentPosMs
                    }

                    // Row 1: Timestamp on left | Speed pill ("1.0") + Orientation Rotate on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${FileUtils.formatDurationMs(displayCurrentMs)} / ${FileUtils.formatDurationMs(durationMs)}",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp
                            )
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        // "1.0" Playback Speed Pill Button
                        Box(
                            modifier = Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(PlayerFloatingCircle)
                                .combinedClickable(
                                    onClick = {
                                        showSpeedSheet = true
                                        bumpControlsTimer()
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        playbackSpeed = 1.0f
                                        exoPlayer.setPlaybackSpeed(1.0f)
                                        flashHud(GestureHud.ModeToast("Speed: 1.0x"))
                                        bumpControlsTimer()
                                    }
                                )
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = formatSpeedCompact(playbackSpeed),
                                color = if (playbackSpeed != 1.0f) PlayerAccent else Color.White,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        // Screen Orientation Rotate Button
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(PlayerFloatingCircle)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleOrientation()
                                    flashHud(
                                        GestureHud.ModeToast(
                                            if (isLandscape) "Portrait" else "Landscape"
                                        )
                                    )
                                    bumpControlsTimer()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ScreenRotation,
                                contentDescription = "Rotate screen orientation",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Row 2: Full-width sleek Seekbar
                    Slider(
                        value = activeFraction,
                        onValueChange = { frac ->
                            isUserScrubbing = true
                            scrubFraction = frac
                            val pct = (frac * 100f).toInt()
                            if (pct != lastHapticPercent && pct % 5 == 0) {
                                lastHapticPercent = pct
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            bumpControlsTimer()
                        },
                        onValueChangeFinished = {
                            if (durationMs > 0L) {
                                val target = (scrubFraction * durationMs).toLong()
                                exoPlayer.seekTo(target)
                                currentPosMs = target
                            }
                            isUserScrubbing = false
                            lastHapticPercent = -1
                            bumpControlsTimer()
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = PlayerSeekTrackPlayed,
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Row 3: Left-aligned Bottom Utility Icon Row
                    // (Lock, Aspect Ratio/Crop, PiP, Background Audio, Loop/Repeat, Shuffle)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Screen Lock
                        BottomUtilityIcon(
                            icon = Icons.Outlined.Lock,
                            contentDescription = "Lock controls",
                            active = false,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isLocked = true
                                controlsVisible = true
                            }
                        )

                        // 2. Aspect Ratio / Crop
                        if (!payload.isAudioOnly) {
                            BottomUtilityIcon(
                                icon = Icons.Outlined.CropFree,
                                contentDescription = "Aspect ratio (${resizeOption.label})",
                                active = resizeOption != PlayerResizeOption.FIT,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val allModes = PlayerResizeOption.entries
                                    val nextMode = allModes[(allModes.indexOf(resizeOption) + 1) % allModes.size]
                                    resizeOption = nextMode
                                    flashHud(GestureHud.ModeToast(nextMode.label))
                                    bumpControlsTimer()
                                }
                            )
                        }

                        // 3. Picture-in-Picture (PiP)
                        if (!payload.isAudioOnly) {
                            BottomUtilityIcon(
                                icon = Icons.Outlined.PictureInPictureAlt,
                                contentDescription = "Picture in Picture",
                                active = false,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onEnterPip()
                                }
                            )
                        }

                        // 4. Background Audio Play (Headphones)
                        BottomUtilityIcon(
                            icon = Icons.Outlined.Headset,
                            contentDescription = "Background audio play",
                            active = backgroundAudioEnabled,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val nextVal = !backgroundAudioEnabled
                                onToggleBackgroundAudio(nextVal)
                                flashHud(
                                    GestureHud.ModeToast(
                                        if (nextVal) "Background Audio: On" else "Background Audio: Off"
                                    )
                                )
                                bumpControlsTimer()
                            }
                        )

                        // 5. Loop / Repeat Toggle
                        BottomUtilityIcon(
                            icon = if (repeatMode == VideoRepeatMode.ONE) {
                                Icons.Outlined.RepeatOne
                            } else {
                                Icons.Outlined.Repeat
                            },
                            contentDescription = repeatMode.label,
                            active = repeatMode != VideoRepeatMode.OFF,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val nextMode = onCycleRepeatMode()
                                flashHud(GestureHud.ModeToast(nextMode.label))
                                bumpControlsTimer()
                            }
                        )

                        // 6. Shuffle Toggle
                        BottomUtilityIcon(
                            icon = Icons.Outlined.Shuffle,
                            contentDescription = "Shuffle folder playback",
                            active = shuffleEnabled,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val enabled = onToggleShuffle()
                                flashHud(
                                    GestureHud.ModeToast(if (enabled) "Shuffle: On" else "Shuffle: Off")
                                )
                                bumpControlsTimer()
                            }
                        )
                    }
                }
            }
        }
    }

    // Resume Prompt when Auto-Resume is Off in Settings
    val savedResume = payload.savedResume
    if (showResumePrompt && savedResume != null) {
        AlertDialog(
            onDismissRequest = { showResumePrompt = false },
            title = { Text("Resume Playback?") },
            text = {
                Text("Continue '${payload.title}' from ${savedResume.formattedPosition}?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        exoPlayer.seekTo(savedResume.positionMs)
                        currentPosMs = savedResume.positionMs
                        showResumePrompt = false
                    }
                ) {
                    Text("Resume")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        exoPlayer.seekTo(0L)
                        currentPosMs = 0L
                        showResumePrompt = false
                    }
                ) {
                    Text("Start Over")
                }
            }
        )
    }

    // Folder Playlist / Queue BottomSheet
    if (showPlaylistSheet) {
        FolderPlaylistBottomSheet(
            playlist = playlist,
            currentIndex = currentPlaylistIndex,
            onSelectItem = { item ->
                showPlaylistSheet = false
                onSelectPlaylistItem(item)
            },
            onOpenInExternalPlayer = {
                showPlaylistSheet = false
                exoPlayer.pause()
                launchExternalVideoIntent(context, payload.streamUrl, payload.mimeType)
            },
            onDismiss = { showPlaylistSheet = false }
        )
    }

    // Playback Speed BottomSheet (0.5x to 2.0x)
    if (showSpeedSheet) {
        PlaybackSpeedBottomSheet(
            currentSpeed = playbackSpeed,
            onSelectSpeed = { speed ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                playbackSpeed = speed
                exoPlayer.setPlaybackSpeed(speed)
                showSpeedSheet = false
                bumpControlsTimer()
            },
            onDismiss = { showSpeedSheet = false }
        )
    }

    // Dedicated Audio Track OR Subtitle Track BottomSheet
    activeTrackSheet?.let { mode ->
        TrackSelectorBottomSheet(
            mode = mode,
            tracks = currentTracks,
            exoPlayer = exoPlayer,
            onLoadExternalSubtitle = {
                subtitlePickerLauncher.launch(arrayOf("*/*"))
            },
            onDismiss = { activeTrackSheet = null }
        )
    }
}

@Composable
private fun BottomUtilityIcon(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) PlayerAccent else Color.White,
            modifier = Modifier.size(23.dp)
        )
    }
}

@Composable
private fun CurvedDoubleTapSeekOverlay(
    rippleState: DoubleTapRippleState,
    onFinished: () -> Unit
) {
    val progress = remember(rippleState.triggerId) { Animatable(0f) }

    LaunchedEffect(rippleState.triggerId) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing)
        )
        onFinished()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val overlayAlignment = if (rippleState.isLeftSide) Alignment.CenterStart else Alignment.CenterEnd
        Box(
            modifier = Modifier
                .align(overlayAlignment)
                .fillMaxHeight()
                .fillMaxWidth(0.38f),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val curvedPath = Path().apply {
                    if (rippleState.isLeftSide) {
                        moveTo(0f, 0f)
                        lineTo(w * 0.62f, 0f)
                        quadraticTo(w * 1.18f, h * 0.5f, w * 0.62f, h)
                        lineTo(0f, h)
                        close()
                    } else {
                        moveTo(w, 0f)
                        lineTo(w * 0.38f, 0f)
                        quadraticTo(-w * 0.18f, h * 0.5f, w * 0.38f, h)
                        lineTo(w, h)
                        close()
                    }
                }

                val backdropAlpha = (1f - progress.value * 0.7f).coerceIn(0f, 1f) * 0.28f
                drawPath(
                    path = curvedPath,
                    color = Color.White.copy(alpha = backdropAlpha)
                )

                clipPath(curvedPath) {
                    val localOrigin = Offset(
                        x = if (rippleState.isLeftSide) {
                            rippleState.tapOffset.x.coerceIn(0f, w)
                        } else {
                            w * 0.6f
                        },
                        y = rippleState.tapOffset.y.coerceIn(0f, h)
                    )
                    val maxRadius = maxOf(w, h) * 0.9f
                    drawCircle(
                        color = Color.White.copy(alpha = (1f - progress.value) * 0.25f),
                        radius = maxRadius * (0.25f + 0.75f * progress.value),
                        center = localOrigin
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (rippleState.isLeftSide) {
                        Icons.Filled.FastRewind
                    } else {
                        Icons.Filled.FastForward
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (rippleState.isLeftSide) {
                        "-${rippleState.accumulatedSeconds} seconds"
                    } else {
                        "${rippleState.accumulatedSeconds} seconds"
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderPlaylistBottomSheet(
    playlist: List<FileItem>,
    currentIndex: Int,
    onSelectItem: (FileItem) -> Unit,
    onOpenInExternalPlayer: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF141923),
        contentColor = Color.White,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Folder Queue",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Text(
                        text = "${playlist.size} video(s) in current folder",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                }
                TextButton(onClick = onOpenInExternalPlayer) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        tint = PlayerAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("External Player", color = PlayerAccent)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = PlayerHairline)
            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                itemsIndexed(
                    items = playlist,
                    key = { _, item -> item.path }
                ) { index, item ->
                    val isCurrent = index == currentIndex
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isCurrent) {
                            PlayerAccent.copy(alpha = 0.14f)
                        } else {
                            Color.White.copy(alpha = 0.03f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isCurrent) PlayerAccent.copy(alpha = 0.45f) else PlayerHairline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectItem(item) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumbnailOrIcon(
                                item = item,
                                size = 44.dp,
                                cornerRadius = 10.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    color = if (isCurrent) PlayerAccent else Color.White,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${index + 1} / ${playlist.size} • ${item.formattedSize}",
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (isCurrent) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Now playing",
                                    tint = PlayerAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackSpeedBottomSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF141923),
        contentColor = Color.White,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Playback Speed",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = PlayerHairline)
            Spacer(modifier = Modifier.height(8.dp))

            speeds.forEach { spd ->
                val selected = spd == currentSpeed
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectSpeed(spd) }
                        .background(
                            if (selected) PlayerAccent.copy(alpha = 0.14f) else Color.Transparent
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (spd == 1.0f) "1.0x (Normal)" else "${spd}x",
                        color = if (selected) PlayerAccent else Color.White,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = PlayerAccent
                        )
                    }
                }
            }
        }
    }
}

private data class SelectableTrackOption(
    val label: String,
    val group: Tracks.Group,
    val trackIndex: Int,
    val isSelected: Boolean
)

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
private fun TrackSelectorBottomSheet(
    mode: ActiveTrackSheet,
    tracks: Tracks,
    exoPlayer: ExoPlayer,
    onLoadExternalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val trackListsState by produceState(
        initialValue = emptyList<SelectableTrackOption>() to emptyList<SelectableTrackOption>(),
        tracks
    ) {
        value = withContext(Dispatchers.Default) {
            val audios = buildList {
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_AUDIO) {
                        for (i in 0 until group.length) {
                            val fmt = group.getTrackFormat(i)
                            val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" } ?: "Audio"
                            val label = fmt.label ?: "$lang #${size + 1}"
                            val extra = buildList {
                                fmt.sampleMimeType?.substringAfter('/')?.uppercase(Locale.US)?.let { add(it) }
                                if (fmt.channelCount > 0) add("${fmt.channelCount}ch")
                            }.joinToString(" • ")
                            add(
                                SelectableTrackOption(
                                    label = if (extra.isEmpty()) label else "$label ($extra)",
                                    group = group,
                                    trackIndex = i,
                                    isSelected = group.isTrackSelected(i)
                                )
                            )
                        }
                    }
                }
            }
            val subs = buildList {
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_TEXT) {
                        for (i in 0 until group.length) {
                            val fmt = group.getTrackFormat(i)
                            val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" } ?: "Subtitle"
                            val label = fmt.label ?: "$lang #${size + 1}"
                            add(
                                SelectableTrackOption(
                                    label = label,
                                    group = group,
                                    trackIndex = i,
                                    isSelected = group.isTrackSelected(i)
                                )
                            )
                        }
                    }
                }
            }
            audios to subs
        }
    }
    val audioOptions = trackListsState.first
    val subtitleOptions = trackListsState.second

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF141923),
        contentColor = Color.White,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (mode == ActiveTrackSheet.AUDIO) {
                Text(
                    text = "Audio Tracks",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                HorizontalDivider(color = PlayerHairline)

                val audioDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes
                    .contains(C.TRACK_TYPE_AUDIO)

                TrackChoiceRow(
                    title = "Mute / Disable Audio",
                    selected = audioDisabled,
                    onClick = {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                            .build()
                        onDismiss()
                    }
                )

                if (audioOptions.isEmpty()) {
                    Text(
                        text = "Default audio stream active",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                } else {
                    audioOptions.forEach { opt ->
                        TrackChoiceRow(
                            title = opt.label,
                            selected = !audioDisabled && opt.isSelected,
                            onClick = {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                    .setOverrideForType(
                                        TrackSelectionOverride(opt.group.mediaTrackGroup, opt.trackIndex)
                                    )
                                    .build()
                                onDismiss()
                            }
                        )
                    }
                }
            } else {
                Text(
                    text = "Subtitles",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                HorizontalDivider(color = PlayerHairline)

                val subsDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes
                    .contains(C.TRACK_TYPE_TEXT)

                TrackChoiceRow(
                    title = "Off (Disable Subtitles)",
                    selected = subsDisabled || subtitleOptions.none { it.isSelected },
                    onClick = {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .build()
                        onDismiss()
                    }
                )

                subtitleOptions.forEach { opt ->
                    TrackChoiceRow(
                        title = opt.label,
                        selected = !subsDisabled && opt.isSelected,
                        onClick = {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(
                                    TrackSelectionOverride(opt.group.mediaTrackGroup, opt.trackIndex)
                                )
                                .build()
                            onDismiss()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = PlayerAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, PlayerAccent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onLoadExternalSubtitle)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.UploadFile,
                            contentDescription = null,
                            tint = PlayerAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Load External Subtitle (.srt / .vtt)",
                            color = PlayerAccent,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .background(if (selected) PlayerAccent.copy(alpha = 0.14f) else Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = if (selected) PlayerAccent else Color.White,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Selected",
                tint = PlayerAccent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun formatSpeedCompact(speed: Float): String {
    return if (speed % 1.0f == 0f) {
        String.format(Locale.US, "%.1f", speed)
    } else {
        speed.toString().trimEnd('0').trimEnd('.')
    }
}

private fun buildMediaItem(
    payload: PlayerMediaPayload,
    subtitles: List<ExternalSubtitleSource>
): MediaItem {
    val subConfigs = subtitles.map { sub ->
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.urlOrUri))
            .setMimeType(sub.mimeType)
            .setLabel(sub.label)
            .setSelectionFlags(if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
            .build()
    }
    return MediaItem.Builder()
        .setMediaId(payload.filePath)
        .setUri(payload.streamUrl)
        .setMimeType(payload.mimeType)
        .setSubtitleConfigurations(subConfigs)
        .build()
}

private fun launchExternalVideoIntent(context: Context, streamUrl: String, mimeType: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), mimeType)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open in External Player"))
    }
}

private fun queryUriFileName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
