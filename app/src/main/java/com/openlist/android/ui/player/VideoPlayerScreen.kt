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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class PlayerResizeOption(val mode: Int, val label: String) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, "Fit"),
    FILL(AspectRatioFrameLayout.RESIZE_MODE_FILL, "Fill"),
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Zoom"),
    RATIO_16_9(AspectRatioFrameLayout.RESIZE_MODE_FILL, "16:9")
}

private sealed interface GestureHud {
    data class Brightness(val percent: Int) : GestureHud
    data class Volume(val percent: Int) : GestureHud
    data class Seek(val targetMs: Long, val deltaMs: Long) : GestureHud
}

private data class DoubleTapRippleState(
    val isLeftSide: Boolean,
    val triggerId: Int
)

private val PlayerHairline = Color.White.copy(alpha = 0.12f)
private val PlayerAccent = Color(0xFF38BDF8)
private val PlayerHudSurface = Color(0xD90B0E14)

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    exoPlayer: ExoPlayer,
    payload: PlayerMediaPayload,
    isSwitchingTrack: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPlayPrevious: () -> Unit,
    onPlayNext: () -> Unit,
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
    var playbackError by remember(exoPlayer, payload.filePath) { mutableStateOf<String?>(null) }
    var currentPositionMs by remember(exoPlayer, payload.filePath) {
        mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L))
    }
    var bufferedPositionMs by remember(exoPlayer, payload.filePath) {
        mutableLongStateOf(exoPlayer.bufferedPosition.coerceAtLeast(0L))
    }
    var durationMs by remember(exoPlayer, payload.filePath) {
        mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L))
    }
    var currentTracks by remember(exoPlayer) { mutableStateOf(exoPlayer.currentTracks) }

    var controlsVisible by remember { mutableStateOf(true) }
    var screenLocked by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeIndex by remember { mutableIntStateOf(0) }
    val currentResize = PlayerResizeOption.entries[resizeIndex]

    var showSpeedSheet by remember { mutableStateOf(false) }
    var showTrackSheet by remember { mutableStateOf(false) }
    var showResumePrompt by remember(payload.filePath) {
        mutableStateOf(
            !payload.autoResume &&
                payload.savedResume != null &&
                initialOverridePositionMs == C.TIME_UNSET
        )
    }
    var resumedBannerPosition by remember(payload.filePath) {
        mutableStateOf(
            if (payload.autoResume && initialOverridePositionMs == C.TIME_UNSET) {
                payload.savedResume?.positionMs
            } else {
                null
            }
        )
    }

    var activeHud by remember { mutableStateOf<GestureHud?>(null) }
    var hudDismissKey by remember { mutableIntStateOf(0) }
    var rippleState by remember { mutableStateOf<DoubleTapRippleState?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize(1, 1)) }
    var sliderDragging by remember { mutableStateOf(false) }
    var sliderDragPositionMs by remember { mutableLongStateOf(0L) }

    fun buildConfiguredMediaItem(subs: List<ExternalSubtitleSource>): MediaItem {
        val subtitleConfigs = subs.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.urlOrUri))
                .setMimeType(sub.mimeType)
                .setLabel(sub.label)
                .setSelectionFlags(if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        return MediaItem.Builder()
            .setUri(payload.streamUrl)
            .setMediaId(payload.filePath)
            .setSubtitleConfigurations(subtitleConfigs)
            .build()
    }

    LaunchedEffect(exoPlayer, payload.filePath, payload.streamUrl) {
        if (exoPlayer.currentMediaItem?.mediaId != payload.filePath) {
            playbackError = null
            val initialPos = when {
                initialOverridePositionMs != C.TIME_UNSET -> initialOverridePositionMs
                payload.autoResume -> payload.savedResume?.positionMs ?: 0L
                else -> 0L
            }
            exoPlayer.setMediaItem(buildConfiguredMediaItem(allSubtitles), initialPos)
            exoPlayer.setPlaybackSpeed(playbackSpeed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = if (initialOverridePositionMs != C.TIME_UNSET) {
                initialPlayWhenReady
            } else {
                true
            }
        }
    }

    LaunchedEffect(resumedBannerPosition) {
        if (resumedBannerPosition != null) {
            delay(5_500L)
            resumedBannerPosition = null
        }
    }

    LaunchedEffect(hudDismissKey) {
        if (hudDismissKey > 0) {
            delay(850L)
            activeHud = null
            rippleState = null
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, sliderDragging, screenLocked) {
        if (!controlsVisible) {
            onReapplyImmersiveBars()
        } else if (isPlaying && !sliderDragging && !payload.isAudioOnly) {
            delay(3_800L)
            controlsVisible = false
            onReapplyImmersiveBars()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    onSavePosition(
                        exoPlayer.currentPosition.coerceAtLeast(0L),
                        exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                if (playbackState == Player.STATE_ENDED) {
                    onClearSavedPosition()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Playback error (${error.errorCodeName})"
                isBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onSavePosition(
                exoPlayer.currentPosition.coerceAtLeast(0L),
                exoPlayer.duration.coerceAtLeast(0L)
            )
            exoPlayer.removeListener(listener)
            playerViewRef?.player = null
            val isStoppingOrFinishing = activity?.isFinishing == true ||
                !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (isStoppingOrFinishing && !latestIsInPip && !(latestBackgroundAudio && exoPlayer.isPlaying)) {
                onReleasePlayerIfInactive()
            }
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, lifecycleOwner) {
        currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
        val initialDuration = exoPlayer.duration
        if (initialDuration > 0L) durationMs = initialDuration

        if (!isPlaying) return@LaunchedEffect

        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var tick = 0
            while (isActive && exoPlayer.isPlaying) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0L) durationMs = d
                tick++
                if (tick % 10 == 0) {
                    onSavePosition(currentPositionMs, durationMs)
                }
                delay(500L)
            }
        }
    }

    val localSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fileName = resolveUriFileName(context, uri)
            val newSub = ExternalSubtitleSource(
                label = "$fileName (Local)",
                urlOrUri = uri.toString(),
                mimeType = FileUtils.subtitleMimeTypeFor(fileName),
                isDefault = true
            )
            val updatedList = allSubtitles.map { it.copy(isDefault = false) } + newSub
            allSubtitles = updatedList
            val resumeAt = exoPlayer.currentPosition
            val wasPlaying = exoPlayer.playWhenReady
            exoPlayer.setMediaItem(buildConfiguredMediaItem(updatedList), resumeAt)
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
            showTrackSheet = false
        }
    }

    fun launchExternalPlayer() {
        runCatching {
            val extIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(payload.streamUrl), payload.mimeType)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(extIntent, "Open in External Player"))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewportSize = it }
    ) {
        val videoSurfaceModifier = if (currentResize == PlayerResizeOption.RATIO_16_9) {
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
                    keepScreenOn = isPlaying && !payload.isAudioOnly
                    resizeMode = currentResize.mode
                    player = exoPlayer
                    playerViewRef = this
                }
            },
            update = { view ->
                playerViewRef = view
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                view.keepScreenOn = isPlaying && !payload.isAudioOnly
                view.resizeMode = currentResize.mode
            },
            modifier = videoSurfaceModifier
        )

        // Minimalist audio artwork canvas when playing pure audio streams
        if (payload.isAudioOnly && !isInPipMode) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(136.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF141923))
                        .border(1.dp, PlayerAccent.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = PlayerAccent,
                        modifier = Modifier.size(60.dp)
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

        // Gesture Layer (disabled in PiP)
        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(screenLocked, viewportSize) {
                        detectTapGestures(
                            onTap = {
                                controlsVisible = !controlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (screenLocked) return@detectTapGestures
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val isLeft = offset.x < viewportSize.width / 2f
                                val deltaMs = if (isLeft) -10_000L else 10_000L
                                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, maxDur)
                                exoPlayer.seekTo(target)
                                currentPositionMs = target
                                activeHud = GestureHud.Seek(target, deltaMs)
                                val nextTrigger = hudDismissKey + 1
                                rippleState = DoubleTapRippleState(isLeftSide = isLeft, triggerId = nextTrigger)
                                hudDismissKey = nextTrigger
                            }
                        )
                    }
                    .pointerInput(screenLocked, viewportSize) {
                        if (screenLocked) return@pointerInput
                        var isLeftSide = true
                        var initialBrightness = 0.5f
                        var initialVolumeNorm = 0.5f
                        var accumDy = 0f

                        detectVerticalDragGestures(
                            onDragStart = { startOffset ->
                                isLeftSide = startOffset.x < viewportSize.width / 2f
                                accumDy = 0f
                                val currentWinB = activity?.window?.attributes?.screenBrightness ?: -1f
                                initialBrightness = if (currentWinB in 0.01f..1.0f) currentWinB else 0.5f
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                initialVolumeNorm = curVol.toFloat() / maxVol.toFloat()
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                accumDy -= dragAmount
                                val heightPx = viewportSize.height.coerceAtLeast(200).toFloat()
                                val deltaFraction = accumDy / (heightPx * 0.72f)

                                if (isLeftSide) {
                                    val targetBrightness = (initialBrightness + deltaFraction).coerceIn(0.02f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = targetBrightness
                                        win.attributes = lp
                                    }
                                    activeHud = GestureHud.Brightness((targetBrightness * 100f).roundToInt())
                                } else {
                                    val targetNorm = (initialVolumeNorm + deltaFraction).coerceIn(0f, 1f)
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val newStreamVol = (targetNorm * maxVol).roundToInt().coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newStreamVol, 0)
                                    activeHud = GestureHud.Volume((targetNorm * 100f).roundToInt())
                                }
                            },
                            onDragEnd = { activeHud = null },
                            onDragCancel = { activeHud = null }
                        )
                    }
                    .pointerInput(screenLocked, viewportSize) {
                        if (screenLocked) return@pointerInput
                        var startPosMs = 0L
                        var pendingTargetMs = 0L
                        var accumDx = 0f

                        detectHorizontalDragGestures(
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                startPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                                pendingTargetMs = startPosMs
                                accumDx = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                accumDx += dragAmount
                                val widthPx = viewportSize.width.coerceAtLeast(200).toFloat()
                                val seekSpanMs = 90_000L
                                val deltaMs = ((accumDx / widthPx) * seekSpanMs).toLong()
                                val maxDur = durationMs.takeIf { it > 0L } ?: (startPosMs + 600_000L)
                                pendingTargetMs = (startPosMs + deltaMs).coerceIn(0L, maxDur)
                                activeHud = GestureHud.Seek(
                                    targetMs = pendingTargetMs,
                                    deltaMs = pendingTargetMs - startPosMs
                                )
                            },
                            onDragEnd = {
                                exoPlayer.seekTo(pendingTargetMs)
                                currentPositionMs = pendingTargetMs
                                activeHud = null
                            },
                            onDragCancel = {
                                activeHud = null
                            }
                        )
                    }
            )
        }

        // Double-tap Left / Right Ripple Feedback
        rippleState?.let { ripple ->
            if (!isInPipMode) {
                DoubleTapSeekRipple(
                    ripple = ripple,
                    modifier = Modifier
                        .align(if (ripple.isLeftSide) Alignment.CenterStart else Alignment.CenterEnd)
                        .fillMaxWidth(0.42f)
                        .fillMaxHeight()
                )
            }
        }

        // Buffering / Track-switching indicator
        if ((isBuffering || isSwitchingTrack) && playbackError == null) {
            CircularProgressIndicator(
                color = PlayerAccent,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
            )
        }

        // Codec / Stream Error Card with External Player fallback
        if (playbackError != null && !isInPipMode) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = PlayerHudSurface,
                border = BorderStroke(1.dp, PlayerHairline),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Codec or Stream Error",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = playbackError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                    Button(
                        onClick = ::launchExternalPlayer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open in External Player")
                    }
                }
            }
        }

        // Center Visual Pill HUD (Brightness / Volume / Seek Timestamp)
        activeHud?.let { hud ->
            if (!isInPipMode) {
                GestureHudPill(
                    hud = hud,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        // Auto-resume floating pill
        if (resumedBannerPosition != null && !isInPipMode && !screenLocked) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = PlayerHudSurface,
                border = BorderStroke(1.dp, PlayerHairline),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .systemBarsPadding()
                    .padding(top = 64.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Resumed at ${FileUtils.formatDurationMs(resumedBannerPosition ?: 0L)}",
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Start Over",
                        color = PlayerAccent,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.clickable {
                            exoPlayer.seekTo(0L)
                            onClearSavedPosition()
                            resumedBannerPosition = null
                        }
                    )
                }
            }
        }

        // Floating Screen Unlock Button when locked
        AnimatedVisibility(
            visible = !isInPipMode && screenLocked && controlsVisible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .systemBarsPadding()
                .padding(start = 20.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = PlayerHudSurface,
                border = BorderStroke(1.dp, PlayerAccent.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            screenLocked = false
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "Unlock controls",
                        tint = PlayerAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tap to Unlock", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Full Flagship Player HUD Overlay
        AnimatedVisibility(
            visible = !isInPipMode && controlsVisible && !screenLocked,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Gradient HUD Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xD9000000), Color.Transparent)
                            )
                        )
                        .systemBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = payload.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (payload.playlistCount > 1) {
                            Text(
                                text = "${payload.playlistIndex + 1} / ${payload.playlistCount} in folder",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }

                    IconButton(
                        onClick = { onToggleBackgroundAudio(!backgroundAudioEnabled) }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Headphones,
                            contentDescription = "Background Audio",
                            tint = if (backgroundAudioEnabled) PlayerAccent else Color.White
                        )
                    }

                    if (!payload.isAudioOnly) {
                        IconButton(onClick = onToggleOrientation) {
                            Icon(
                                imageVector = Icons.Outlined.ScreenRotation,
                                contentDescription = if (isLandscape) "Switch to Portrait" else "Switch to Landscape",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(
                                imageVector = Icons.Outlined.PictureInPictureAlt,
                                contentDescription = "Picture in Picture",
                                tint = Color.White
                            )
                        }
                    }

                    IconButton(onClick = ::launchExternalPlayer) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = "Open in External Player",
                            tint = Color.White
                        )
                    }
                }

                // Center Transport Controls (Prev, -10s, Play/Pause, +10s, Next)
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPlayPrevious,
                        enabled = hasPrevious,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color(0x660B0E14))
                            .border(1.dp, PlayerHairline, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipPrevious,
                            contentDescription = "Previous video",
                            tint = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.30f),
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val t = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(t)
                            currentPositionMs = t
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color(0x660B0E14))
                            .border(1.dp, PlayerHairline, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                exoPlayer.seekTo(0L)
                                exoPlayer.play()
                            } else if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                            } else {
                                exoPlayer.play()
                            }
                        },
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(PlayerAccent)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF0B0E14),
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val maxDur = durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
                            val t = (exoPlayer.currentPosition + 10_000L).coerceAtMost(maxDur)
                            exoPlayer.seekTo(t)
                            currentPositionMs = t
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color(0x660B0E14))
                            .border(1.dp, PlayerHairline, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = onPlayNext,
                        enabled = hasNext,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color(0x660B0E14))
                            .border(1.dp, PlayerHairline, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = "Next video",
                            tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.30f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Bottom Control Bar: Interactive Seekbar + Pill Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xE6000000))
                            )
                        )
                        .systemBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    val displayedPos = if (sliderDragging) sliderDragPositionMs else currentPositionMs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = FileUtils.formatDurationMs(displayedPos),
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = if (durationMs > 0L) {
                                (displayedPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            },
                            onValueChange = { fraction ->
                                if (!sliderDragging) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    sliderDragging = true
                                }
                                sliderDragPositionMs = (fraction * durationMs).toLong()
                            },
                            onValueChangeFinished = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                exoPlayer.seekTo(sliderDragPositionMs)
                                currentPositionMs = sliderDragPositionMs
                                sliderDragging = false
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = PlayerAccent,
                                activeTrackColor = PlayerAccent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        )
                        Text(
                            text = FileUtils.formatDurationMs(durationMs),
                            color = Color(0xFFCBD5E1),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerControlPill(
                            icon = Icons.Outlined.LockOpen,
                            label = "Lock",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                screenLocked = true
                            }
                        )
                        PlayerControlPill(
                            icon = Icons.Filled.SkipPrevious,
                            label = "Prev",
                            enabled = hasPrevious,
                            onClick = onPlayPrevious
                        )
                        PlayerControlPill(
                            icon = Icons.Filled.SkipNext,
                            label = "Next",
                            enabled = hasNext,
                            onClick = onPlayNext
                        )
                        PlayerControlPill(
                            icon = Icons.Outlined.Subtitles,
                            label = "Audio & Subs",
                            onClick = { showTrackSheet = true }
                        )
                        PlayerControlPill(
                            icon = Icons.Outlined.Speed,
                            label = "${playbackSpeed}x",
                            onClick = { showSpeedSheet = true }
                        )
                        if (!payload.isAudioOnly) {
                            PlayerControlPill(
                                icon = Icons.Outlined.AspectRatio,
                                label = currentResize.label,
                                onClick = {
                                    resizeIndex = (resizeIndex + 1) % PlayerResizeOption.entries.size
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Playback Speed Selector BottomSheet (0.5x to 2.0x)
    if (showSpeedSheet) {
        PlaybackSpeedBottomSheet(
            currentSpeed = playbackSpeed,
            onSelectSpeed = { spd ->
                playbackSpeed = spd
                exoPlayer.setPlaybackSpeed(spd)
                showSpeedSheet = false
            },
            onDismiss = { showSpeedSheet = false }
        )
    }

    // Audio & Subtitle Track Selector BottomSheet (Embedded + Server + Local .srt/.vtt)
    if (showTrackSheet) {
        TrackSelectorBottomSheet(
            tracks = currentTracks,
            exoPlayer = exoPlayer,
            onLoadLocalSubtitle = {
                localSubtitleLauncher.launch(
                    arrayOf(
                        "application/x-subrip",
                        "text/vtt",
                        "text/plain",
                        "application/octet-stream",
                        "*/*"
                    )
                )
            },
            onDismiss = { showTrackSheet = false }
        )
    }

    // Manual Resume Prompt Dialog (when autoResumePlayback == false)
    if (showResumePrompt && payload.savedResume != null) {
        val savedMs = payload.savedResume.positionMs
        AlertDialog(
            onDismissRequest = { showResumePrompt = false },
            title = { Text("Resume Playback?") },
            text = {
                Text("Continue watching from ${FileUtils.formatDurationMs(savedMs)}?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        exoPlayer.seekTo(savedMs)
                        showResumePrompt = false
                    }
                ) {
                    Text("Resume")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onClearSavedPosition()
                        showResumePrompt = false
                    }
                ) {
                    Text("Start Over")
                }
            }
        )
    }
}

@Composable
private fun DoubleTapSeekRipple(
    ripple: DoubleTapRippleState,
    modifier: Modifier = Modifier
) {
    val progress = remember(ripple.triggerId) { Animatable(0f) }

    LaunchedEffect(ripple.triggerId) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxRadius = size.maxDimension * 0.72f
            val currentRadius = maxRadius * (0.25f + 0.75f * progress.value)
            val alpha = (1f - progress.value) * 0.26f
            val center = Offset(
                x = if (ripple.isLeftSide) 0f else size.width,
                y = size.height / 2f
            )
            drawCircle(
                color = PlayerAccent.copy(alpha = alpha),
                radius = currentRadius,
                center = center
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (ripple.isLeftSide) Icons.Filled.Replay10 else Icons.Filled.Forward10,
                contentDescription = null,
                tint = Color.White.copy(alpha = (1f - progress.value * 0.5f).coerceIn(0f, 1f)),
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = if (ripple.isLeftSide) "-10s" else "+10s",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White.copy(alpha = (1f - progress.value * 0.5f).coerceIn(0f, 1f))
            )
        }
    }
}

@Composable
private fun GestureHudPill(
    hud: GestureHud,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = PlayerHudSurface,
        border = BorderStroke(1.dp, PlayerHairline),
        modifier = modifier
    ) {
        when (hud) {
            is GestureHud.Brightness -> {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BrightnessMedium,
                        contentDescription = null,
                        tint = PlayerAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    LinearProgressIndicator(
                        progress = { (hud.percent / 100f).coerceIn(0f, 1f) },
                        color = PlayerAccent,
                        trackColor = Color.White.copy(alpha = 0.18f),
                        modifier = Modifier
                            .width(96.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Text(
                        text = "${hud.percent}%",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
            is GestureHud.Volume -> {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (hud.percent == 0) {
                            Icons.AutoMirrored.Outlined.VolumeOff
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeUp
                        },
                        contentDescription = null,
                        tint = PlayerAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    LinearProgressIndicator(
                        progress = { (hud.percent / 100f).coerceIn(0f, 1f) },
                        color = PlayerAccent,
                        trackColor = Color.White.copy(alpha = 0.18f),
                        modifier = Modifier
                            .width(96.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Text(
                        text = "${hud.percent}%",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
            is GestureHud.Seek -> {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = FileUtils.formatDurationMs(hud.targetMs),
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "[${FileUtils.formatSignedSeekDeltaMs(hud.deltaMs)}]",
                        color = PlayerAccent,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerControlPill(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0x99141923),
        border = BorderStroke(1.dp, PlayerHairline),
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White.copy(alpha = contentAlpha),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = Color.White.copy(alpha = contentAlpha),
                style = MaterialTheme.typography.labelMedium
            )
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
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Playback Speed",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            HorizontalDivider(color = PlayerHairline)

            speeds.forEach { spd ->
                val isSelected = currentSpeed == spd
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) PlayerAccent.copy(alpha = 0.14f) else Color.Transparent
                        )
                        .clickable { onSelectSpeed(spd) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (spd == 1.0f) "1.0x (Normal)" else "${spd}x",
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isSelected) PlayerAccent else Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSelected) {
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

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
private fun TrackSelectorBottomSheet(
    tracks: Tracks,
    exoPlayer: ExoPlayer,
    onLoadLocalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    val groupedTracks by produceState(
        initialValue = emptyList<Tracks.Group>() to emptyList<Tracks.Group>(),
        key1 = tracks
    ) {
        value = withContext(Dispatchers.Default) {
            val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            audio to text
        }
    }
    val (audioGroups, textGroups) = groupedTracks
    val subtitlesDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Audio & Subtitle Tracks",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
            HorizontalDivider(color = PlayerHairline)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Icon(Icons.Outlined.Audiotrack, contentDescription = null, tint = PlayerAccent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Audio Tracks", style = MaterialTheme.typography.titleSmall, color = PlayerAccent)
            }

            if (audioGroups.isEmpty()) {
                Text(
                    "Default audio stream",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            } else {
                audioGroups.forEachIndexed { gIdx, group ->
                    for (tIdx in 0 until group.length) {
                        val format = group.getTrackFormat(tIdx)
                        val label = buildString {
                            append(format.label ?: format.language ?: "Audio Track ${gIdx + 1}.${tIdx + 1}")
                            if (format.channelCount > 0) append(" (${format.channelCount}ch)")
                        }
                        val selected = group.isTrackSelected(tIdx)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) PlayerAccent.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                                        .build()
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selected) PlayerAccent else Color.White
                            )
                            if (selected) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = PlayerAccent)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = PlayerHairline)
            Spacer(modifier = Modifier.height(4.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Subtitles, contentDescription = null, tint = PlayerAccent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Subtitles", style = MaterialTheme.typography.titleSmall, color = PlayerAccent)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (subtitlesDisabled) PlayerAccent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Off (Disabled)",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (subtitlesDisabled) PlayerAccent else Color.White
                )
                if (subtitlesDisabled) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = PlayerAccent)
                }
            }

            textGroups.forEachIndexed { gIdx, group ->
                for (tIdx in 0 until group.length) {
                    val format = group.getTrackFormat(tIdx)
                    val label = format.label ?: format.language ?: "Subtitle ${gIdx + 1}.${tIdx + 1}"
                    val selected = !subtitlesDisabled && group.isTrackSelected(tIdx)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) PlayerAccent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .addOverride(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                                    .build()
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) PlayerAccent else Color.White
                        )
                        if (selected) {
                            Icon(Icons.Outlined.Check, contentDescription = null, tint = PlayerAccent)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            AssistChip(
                onClick = onLoadLocalSubtitle,
                label = { Text("Load External .srt / .vtt File", color = Color.White) },
                leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = PlayerAccent) },
                border = BorderStroke(1.dp, PlayerHairline)
            )
        }
    }
}

private fun resolveUriFileName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getString(idx)
                }
            }
        }
    }
    return uri.lastPathSegment ?: "subtitle.srt"
}
