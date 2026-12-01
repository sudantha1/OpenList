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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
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
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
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
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Zoom")
}

private sealed interface GestureHud {
    data class Brightness(val percent: Int) : GestureHud
    data class Volume(val percent: Int) : GestureHud
    data class Seek(val targetMs: Long, val deltaMs: Long) : GestureHud
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    exoPlayer: ExoPlayer,
    payload: PlayerMediaPayload,
    initialOverridePositionMs: Long,
    initialPlayWhenReady: Boolean,
    isInPipMode: Boolean,
    backgroundAudioEnabled: Boolean,
    onToggleBackgroundAudio: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onSavePosition: (positionMs: Long, durationMs: Long) -> Unit,
    onClearSavedPosition: () -> Unit,
    onReleasePlayerIfInactive: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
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
    var isBuffering by remember(exoPlayer) { mutableStateOf(exoPlayer.playbackState == Player.STATE_BUFFERING || exoPlayer.playbackState == Player.STATE_IDLE) }
    var playbackError by remember(exoPlayer) { mutableStateOf<String?>(null) }
    var currentPositionMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L)) }
    var bufferedPositionMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.bufferedPosition.coerceAtLeast(0L)) }
    var durationMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L)) }
    var currentTracks by remember(exoPlayer) { mutableStateOf(exoPlayer.currentTracks) }

    var controlsVisible by remember { mutableStateOf(true) }
    var screenLocked by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeIndex by remember { mutableIntStateOf(0) }
    val currentResize = PlayerResizeOption.entries[resizeIndex]

    var showSpeedDialog by remember { mutableStateOf(false) }
    var showTrackDialog by remember { mutableStateOf(false) }
    var showResumePrompt by remember(payload.filePath) {
        mutableStateOf(!payload.autoResume && payload.savedResume != null && initialOverridePositionMs == C.TIME_UNSET)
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

    // Prepare media item when payload or recreated player loads (skip if already prepared on active background session)
    LaunchedEffect(exoPlayer, payload.filePath, payload.streamUrl) {
        if (exoPlayer.currentMediaItem?.mediaId != payload.filePath) {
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

    // Auto-dismiss resumed banner after 6s
    LaunchedEffect(resumedBannerPosition) {
        if (resumedBannerPosition != null) {
            delay(6_000L)
            resumedBannerPosition = null
        }
    }

    // Auto-dismiss transient double-tap HUD
    LaunchedEffect(hudDismissKey) {
        if (hudDismissKey > 0) {
            delay(900L)
            activeHud = null
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(controlsVisible, isPlaying, sliderDragging, screenLocked) {
        if (controlsVisible && isPlaying && !sliderDragging && !payload.isAudioOnly) {
            delay(4_200L)
            controlsVisible = false
        }
    }

    // Observe ExoPlayer events and strictly release onDispose when not in PiP / Background Audio
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    onSavePosition(exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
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
            onSavePosition(exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
            exoPlayer.removeListener(listener)
            playerViewRef?.player = null
            val isStoppingOrFinishing = activity?.isFinishing == true ||
                !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (isStoppingOrFinishing && !latestIsInPip && !(latestBackgroundAudio && exoPlayer.isPlaying)) {
                onReleasePlayerIfInactive()
            }
        }
    }

    // Lifecycle-aware playback position updater: pauses immediately when app is minimized or media is paused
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
            showTrackDialog = false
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
        // Video surface + embedded/external subtitle rendering via Media3 PlayerView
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
            modifier = Modifier.fillMaxSize()
        )

        // Stylish audio artwork backdrop when playing pure audio files
        if (payload.isAudioOnly && !isInPipMode) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF1E3A8A).copy(alpha = 0.45f),
                    modifier = Modifier.size(132.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(64.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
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

        // Touch & Gesture Layer (disabled in PiP)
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
                                val isLeft = offset.x < viewportSize.width / 2f
                                val deltaMs = if (isLeft) -10_000L else 10_000L
                                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, maxDur)
                                exoPlayer.seekTo(target)
                                currentPositionMs = target
                                activeHud = GestureHud.Seek(target, deltaMs)
                                hudDismissKey++
                            }
                        )
                    }
                    .pointerInput(screenLocked, viewportSize) {
                        if (screenLocked) return@pointerInput
                        var startX = 0f
                        var isLeftSide = true
                        var initialBrightness = 0.5f
                        var initialVolumeNorm = 0.5f
                        var accumDy = 0f

                        detectVerticalDragGestures(
                            onDragStart = { startOffset ->
                                startX = startOffset.x
                                isLeftSide = startX < viewportSize.width / 2f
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
                                val deltaFraction = accumDy / (heightPx * 0.75f)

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

        // Buffering indicator
        if (isBuffering && playbackError == null) {
            CircularProgressIndicator(
                color = Color(0xFF38BDF8),
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Playback error card with External Player fallback
        if (playbackError != null && !isInPipMode) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xDD0F172A),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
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
                        color = Color(0xFFCBD5E1)
                    )
                    Button(onClick = ::launchExternalPlayer) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open in External Player")
                    }
                }
            }
        }

        // Visual Gesture HUD (Brightness / Volume / Seek)
        activeHud?.let { hud ->
            if (!isInPipMode) {
                GestureHudOverlay(
                    hud = hud,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        // Auto-resume notification pill
        if (resumedBannerPosition != null && !isInPipMode && !screenLocked) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xCC0F172A),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .systemBarsPadding()
                    .padding(top = 64.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Resumed from ${FileUtils.formatDurationMs(resumedBannerPosition ?: 0L)}",
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Start Over",
                        color = Color(0xFF38BDF8),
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

        // Screen Lock minimal unlock button
        if (!isInPipMode && screenLocked && controlsVisible) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xCC0F172A),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .systemBarsPadding()
                    .padding(start = 20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clickable { screenLocked = false }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = "Unlock screen", tint = Color(0xFF38BDF8))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Full Player Controls Overlay
        AnimatedVisibility(
            visible = !isInPipMode && controlsVisible && !screenLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top bar gradient + title + actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xCC000000), Color.Transparent)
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
                    Text(
                        text = payload.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onToggleBackgroundAudio(!backgroundAudioEnabled) }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Headphones,
                            contentDescription = "Background Audio",
                            tint = if (backgroundAudioEnabled) Color(0xFF38BDF8) else Color.White
                        )
                    }
                    if (!payload.isAudioOnly) {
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

                // Center Transport Controls (-10s, Play/Pause, +10s)
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val t = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(t)
                            currentPositionMs = t
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000))
                    ) {
                        Icon(
                            Icons.Filled.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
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
                            .background(Color(0xCC38BDF8))
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF0F172A),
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
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000))
                    ) {
                        Icon(
                            Icons.Filled.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Bottom seekbar + Lock / Tracks / Speed / Aspect Ratio controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xDD000000))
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
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = if (durationMs > 0L) {
                                (displayedPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            },
                            onValueChange = { fraction ->
                                sliderDragging = true
                                sliderDragPositionMs = (fraction * durationMs).toLong()
                            },
                            onValueChangeFinished = {
                                exoPlayer.seekTo(sliderDragPositionMs)
                                currentPositionMs = sliderDragPositionMs
                                sliderDragging = false
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF38BDF8),
                                activeTrackColor = Color(0xFF38BDF8),
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        )
                        Text(
                            text = FileUtils.formatDurationMs(durationMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerControlChip(
                            icon = Icons.Outlined.LockOpen,
                            label = "Lock",
                            onClick = { screenLocked = true }
                        )
                        PlayerControlChip(
                            icon = Icons.Outlined.Subtitles,
                            label = "Tracks & Subs",
                            onClick = { showTrackDialog = true }
                        )
                        PlayerControlChip(
                            icon = Icons.Outlined.Speed,
                            label = "${playbackSpeed}x",
                            onClick = { showSpeedDialog = true }
                        )
                        if (!payload.isAudioOnly) {
                            PlayerControlChip(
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

    // Playback Speed Selector Dialog
    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback Speed") },
            text = {
                Column {
                    speeds.forEach { spd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    playbackSpeed = spd
                                    exoPlayer.setPlaybackSpeed(spd)
                                    showSpeedDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (spd == 1.0f) "1.0x (Normal)" else "${spd}x",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            if (playbackSpeed == spd) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Close") }
            }
        )
    }

    // Audio & Subtitle Track Selector Dialog
    if (showTrackDialog) {
        TrackSelectorDialog(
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
            onDismiss = { showTrackDialog = false }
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
private fun GestureHudOverlay(
    hud: GestureHud,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xCC0F172A),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (hud) {
                is GestureHud.Brightness -> {
                    Icon(Icons.Outlined.BrightnessMedium, contentDescription = null, tint = Color(0xFF38BDF8))
                    Text(
                        text = "Brightness ${hud.percent}%",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                is GestureHud.Volume -> {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, tint = Color(0xFF38BDF8))
                    Text(
                        text = "Volume ${hud.percent}%",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                is GestureHud.Seek -> {
                    val sign = if (hud.deltaMs >= 0L) "+" else "-"
                    val absDelta = kotlin.math.abs(hud.deltaMs)
                    Text(
                        text = "${FileUtils.formatDurationMs(hud.targetMs)}  ($sign${FileUtils.formatDurationMs(absDelta)})",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerControlChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White.copy(alpha = 0.14f),
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TrackSelectorDialog(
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio & Subtitle Tracks") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Audiotrack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Audio Tracks", style = MaterialTheme.typography.titleSmall)
                }

                if (audioGroups.isEmpty()) {
                    Text(
                        "Default audio stream",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                                            .build()
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                if (selected) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Subtitles", style = MaterialTheme.typography.titleSmall)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            onDismiss()
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Off", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (subtitlesDisabled) {
                        Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                                        .build()
                                    onDismiss()
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            if (selected) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                AssistChip(
                    onClick = onLoadLocalSubtitle,
                    label = { Text("Load Local .srt / .vtt File") },
                    leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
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
