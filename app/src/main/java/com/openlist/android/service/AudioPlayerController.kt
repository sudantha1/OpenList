package com.openlist.android.service

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.SortConfig
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

@Immutable
data class AudioPlayerUiState(
    val isVisible: Boolean = false,
    val isNowPlayingSheetOpen: Boolean = false,
    val currentTrack: FileItem? = null,
    val queue: List<FileItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

class AudioPlayerController(
    context: Context,
    private val fileRepository: FileRepository,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private var mediaController: MediaController? = null
    private var tickerJob: Job? = null
    private var playJob: Job? = null

    private val _uiState = MutableStateFlow(AudioPlayerUiState())
    val uiState: StateFlow<AudioPlayerUiState> = _uiState.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromController()
            updatePositionTicker(isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromController()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromController()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncFromController()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncFromController()
        }
    }

    private suspend fun ensureController(): MediaController = withContext(Dispatchers.Main.immediate) {
        mediaController?.let { return@withContext it }

        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, AudioPlaybackService::class.java)
        )
        val future = MediaController.Builder(appContext, sessionToken).buildAsync()
        val built = suspendCancellableCoroutine<MediaController> { cont ->
            future.addListener(
                {
                    runCatching { future.get() }
                        .onSuccess { if (cont.isActive) cont.resume(it) }
                },
                ContextCompat.getMainExecutor(appContext)
            )
            cont.invokeOnCancellation {
                future.cancel(true)
            }
        }
        built.addListener(playerListener)
        mediaController = built
        built
    }

    fun playAudioFromFolder(
        clickedTrack: FileItem,
        directoryItems: List<FileItem>,
        sortConfig: SortConfig
    ) {
        playJob?.cancel()
        playJob = scope.launch {
            val (sortedQueue, startIdx) = withContext(Dispatchers.Default) {
                val tracks = FileUtils.sortItems(directoryItems, sortConfig)
                    .filter { !it.isDir && it.category == FileCategory.AUDIO }
                    .distinctBy { it.path }
                    .ifEmpty { listOf(clickedTrack) }
                val idx = tracks.indexOfFirst { it.path == clickedTrack.path }.coerceAtLeast(0)
                tracks to idx
            }

            _uiState.update {
                it.copy(
                    isVisible = true,
                    currentTrack = sortedQueue[startIdx],
                    queue = sortedQueue,
                    currentIndex = startIdx,
                    isBuffering = true,
                    positionMs = 0L,
                    durationMs = 0L
                )
            }

            // Resolve clicked track's fresh rawUrl if available, falling back to /d/ direct stream URL
            val clickedDetail = fileRepository.getFileDetail(clickedTrack.path).getOrNull()
            val mediaItems = withContext(Dispatchers.Default) {
                sortedQueue.map { item ->
                    val streamUrl = if (item.path == clickedTrack.path && !clickedDetail?.rawUrl.isNullOrBlank()) {
                        clickedDetail!!.rawUrl
                    } else {
                        fileRepository.buildDirectLinkForItem(item)
                    }
                    val metadataBuilder = MediaMetadata.Builder()
                        .setTitle(item.name)
                        .setArtist(item.parentPath.substringAfterLast('/').ifBlank { "OpenList Audio" })
                        .setSubtitle(item.parentPath)
                    if (item.thumb.isNotBlank()) {
                        metadataBuilder.setArtworkUri(Uri.parse(item.thumb))
                    }
                    MediaItem.Builder()
                        .setMediaId(item.path)
                        .setUri(streamUrl)
                        .setMimeType(FileUtils.mimeTypeFor(item.name, FileCategory.AUDIO))
                        .setMediaMetadata(metadataBuilder.build())
                        .build()
                }
            }

            val controller = ensureController()
            withContext(Dispatchers.Main.immediate) {
                controller.setMediaItems(mediaItems, startIdx, 0L)
                controller.prepare()
                controller.play()
                syncFromController()
                updatePositionTicker(controller.isPlaying)
            }
        }
    }

    fun togglePlayPause() {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            if (controller.isPlaying) {
                controller.pause()
            } else {
                if (controller.playbackState == Player.STATE_ENDED) {
                    controller.seekTo(0L)
                }
                controller.play()
            }
            syncFromController()
        }
    }

    fun skipNext() {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
            } else if (controller.mediaItemCount > 0) {
                controller.seekTo(0, 0L)
            }
            controller.play()
            syncFromController()
        }
    }

    fun skipPrevious() {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            if (controller.currentPosition > 4_000L) {
                controller.seekTo(0L)
            } else if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
            } else {
                controller.seekTo(0L)
            }
            controller.play()
            syncFromController()
        }
    }

    fun playQueueIndex(index: Int) {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            if (index in 0 until controller.mediaItemCount) {
                controller.seekTo(index, 0L)
                controller.play()
                syncFromController()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            controller.seekTo(positionMs.coerceAtLeast(0L))
            syncFromController()
        }
    }

    fun toggleShuffle() {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            controller.shuffleModeEnabled = !controller.shuffleModeEnabled
            syncFromController()
        }
    }

    fun cycleRepeatMode() {
        scope.launch(Dispatchers.Main.immediate) {
            val controller = mediaController ?: return@launch
            controller.repeatMode = when (controller.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            syncFromController()
        }
    }

    fun setNowPlayingSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isNowPlayingSheetOpen = open) }
    }

    fun stopAndDismiss() {
        scope.launch(Dispatchers.Main.immediate) {
            tickerJob?.cancel()
            mediaController?.stop()
            mediaController?.clearMediaItems()
            _uiState.value = AudioPlayerUiState()
        }
    }

    private fun updatePositionTicker(isPlaying: Boolean) {
        tickerJob?.cancel()
        if (!isPlaying) return
        tickerJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val controller = mediaController
                if (controller != null && controller.isPlaying) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.coerceAtLeast(0L)
                    _uiState.update { cur ->
                        cur.copy(positionMs = pos, durationMs = dur)
                    }
                }
                delay(500L)
            }
        }
    }

    private fun syncFromController() {
        val controller = mediaController ?: return
        val currentQueue = _uiState.value.queue
        val idx = controller.currentMediaItemIndex.coerceAtLeast(0)
        val mediaId = controller.currentMediaItem?.mediaId
        val activeTrack = currentQueue.firstOrNull { it.path == mediaId }
            ?: currentQueue.getOrNull(idx)
            ?: _uiState.value.currentTrack

        _uiState.update { cur ->
            if (!cur.isVisible && controller.mediaItemCount == 0) {
                cur
            } else {
                cur.copy(
                    currentTrack = activeTrack,
                    currentIndex = idx.coerceIn(0, (currentQueue.size - 1).coerceAtLeast(0)),
                    isPlaying = controller.isPlaying,
                    isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                    positionMs = controller.currentPosition.coerceAtLeast(0L),
                    durationMs = controller.duration.coerceAtLeast(0L),
                    shuffleEnabled = controller.shuffleModeEnabled,
                    repeatMode = controller.repeatMode
                )
            }
        }
    }
}
