package com.openlist.android.ui.player

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.data.repository.PlaybackRepository
import com.openlist.android.data.repository.SettingsRepository
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileDetail
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VideoRepeatMode(val label: String) {
    OFF("Repeat Off"),
    ALL("Repeat Folder"),
    ONE("Repeat One")
}

@Immutable
data class ExternalSubtitleSource(
    val label: String,
    val urlOrUri: String,
    val mimeType: String,
    val isDefault: Boolean = false
)

@Immutable
data class PlayerMediaPayload(
    val serverId: String,
    val filePath: String,
    val title: String,
    val streamUrl: String,
    val mimeType: String,
    val isAudioOnly: Boolean,
    val externalSubtitles: List<ExternalSubtitleSource>,
    val savedResume: PlaybackResumeInfo?,
    val autoResume: Boolean,
    val backgroundAudioDefault: Boolean,
    val playlistIndex: Int = 0,
    val playlistCount: Int = 1
)

@Immutable
data class VideoPlayerUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val payload: PlayerMediaPayload? = null,
    val playlist: List<FileItem> = emptyList(),
    val shuffledOrder: List<Int> = emptyList(),
    val currentPlaylistIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: VideoRepeatMode = VideoRepeatMode.OFF
) {
    val hasPrevious: Boolean
        get() = playlist.size > 1 && (shuffleEnabled || repeatMode == VideoRepeatMode.ALL || currentPlaylistIndex > 0)

    val hasNext: Boolean
        get() = playlist.size > 1 && (shuffleEnabled || repeatMode == VideoRepeatMode.ALL || currentPlaylistIndex < playlist.lastIndex)
}

class VideoPlayerViewModel(
    initialFilePath: String,
    private val authRepository: AuthRepository,
    private val fileRepository: FileRepository,
    private val playbackRepository: PlaybackRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private var activeFilePath: String = FileUtils.normalizePath(initialFilePath)
    private var loadJob: Job? = null

    private val _uiState = MutableStateFlow(VideoPlayerUiState())
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    init {
        loadMedia(activeFilePath)
    }

    fun loadMedia(targetPath: String = activeFilePath) {
        activeFilePath = FileUtils.normalizePath(targetPath)
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val server = authRepository.activeProfileFlow.value
            if (server == null) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "No active OpenList server selected")
                }
                return@launch
            }

            val detailResult = fileRepository.getFileDetail(activeFilePath)
            detailResult.fold(
                onSuccess = { detail ->
                    if (detail.rawUrl.isBlank()) {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = "Server returned an empty media stream URL")
                        }
                        return@fold
                    }

                    val parentDir = detail.item.parentPath
                    val cachedDir = fileRepository.getCachedDirectory(parentDir)
                    val dirItems = cachedDir?.items ?: fileRepository.listDirectory(
                        path = parentDir,
                        page = 1,
                        perPage = 200
                    ).getOrNull()?.items.orEmpty()

                    val appSettings = settingsRepository.settingsFlow.value
                    val isAudio = detail.item.category == FileCategory.AUDIO
                    val targetCategory = if (isAudio) FileCategory.AUDIO else FileCategory.VIDEO

                    val (playlist, resolvedIndex, mimeType) = withContext(Dispatchers.Default) {
                        val siblings = FileUtils.sortItems(dirItems, appSettings.sortConfig)
                            .filter { !it.isDir && it.category == targetCategory }
                            .distinctBy { it.path }
                            .ifEmpty { listOf(detail.item) }
                        val idx = siblings.indexOfFirst { it.path == detail.item.path }.coerceAtLeast(0)
                        val mime = FileUtils.mimeTypeFor(detail.item.name, detail.item.category)
                        Triple(siblings, idx, mime)
                    }

                    val subtitles = discoverMatchingSubtitles(detail, dirItems)
                    val resumeInfo = playbackRepository.getResumeInfo(server.id, detail.item.path)

                    _uiState.update { cur ->
                        val nextShuffled = if (cur.shuffleEnabled && cur.shuffledOrder.size == playlist.size) {
                            cur.shuffledOrder
                        } else {
                            buildShuffledIndices(playlist.size, resolvedIndex)
                        }
                        cur.copy(
                            isLoading = false,
                            errorMessage = null,
                            playlist = playlist,
                            shuffledOrder = nextShuffled,
                            currentPlaylistIndex = resolvedIndex,
                            payload = PlayerMediaPayload(
                                serverId = server.id,
                                filePath = detail.item.path,
                                title = detail.item.name,
                                streamUrl = detail.rawUrl,
                                mimeType = mimeType,
                                isAudioOnly = isAudio,
                                externalSubtitles = subtitles,
                                savedResume = resumeInfo?.takeIf { r -> r.positionMs >= 5_000L },
                                autoResume = appSettings.autoResumePlayback,
                                backgroundAudioDefault = isAudio || appSettings.backgroundAudioEnabled,
                                playlistIndex = resolvedIndex,
                                playlistCount = playlist.size
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to load media stream"
                        )
                    }
                }
            )
        }
    }

    fun selectPlaylistItem(item: FileItem, currentPosMs: Long, currentDurationMs: Long) {
        if (item.path == activeFilePath) return
        savePlaybackPosition(currentPosMs, currentDurationMs)
        loadMedia(item.path)
    }

    fun toggleShuffle(): Boolean {
        var nextState = false
        _uiState.update { cur ->
            nextState = !cur.shuffleEnabled
            cur.copy(
                shuffleEnabled = nextState,
                shuffledOrder = buildShuffledIndices(cur.playlist.size, cur.currentPlaylistIndex)
            )
        }
        return nextState
    }

    fun cycleRepeatMode(): VideoRepeatMode {
        var nextMode = VideoRepeatMode.OFF
        _uiState.update { cur ->
            nextMode = when (cur.repeatMode) {
                VideoRepeatMode.OFF -> VideoRepeatMode.ALL
                VideoRepeatMode.ALL -> VideoRepeatMode.ONE
                VideoRepeatMode.ONE -> VideoRepeatMode.OFF
            }
            cur.copy(repeatMode = nextMode)
        }
        return nextMode
    }

    fun playPrevious(currentPosMs: Long, currentDurationMs: Long) {
        val state = _uiState.value
        if (state.playlist.size <= 1) return
        val targetIdx = resolveAdjacentIndex(state, step = -1) ?: return
        savePlaybackPosition(currentPosMs, currentDurationMs)
        loadMedia(state.playlist[targetIdx].path)
    }

    fun playNext(currentPosMs: Long, currentDurationMs: Long, autoTriggeredOnEnd: Boolean = false) {
        val state = _uiState.value
        if (state.playlist.isEmpty()) return
        if (autoTriggeredOnEnd && state.playlist.size == 1 && state.repeatMode != VideoRepeatMode.ALL) {
            return
        }
        val targetIdx = resolveAdjacentIndex(state, step = 1) ?: return
        if (autoTriggeredOnEnd) {
            clearPlaybackPosition()
        } else {
            savePlaybackPosition(currentPosMs, currentDurationMs)
        }
        loadMedia(state.playlist[targetIdx].path)
    }

    private fun resolveAdjacentIndex(state: VideoPlayerUiState, step: Int): Int? {
        if (state.playlist.isEmpty()) return null
        if (state.shuffleEnabled && state.shuffledOrder.isNotEmpty()) {
            val posInShuffle = state.shuffledOrder.indexOf(state.currentPlaylistIndex).coerceAtLeast(0)
            val nextShufflePos = posInShuffle + step
            return when {
                nextShufflePos in state.shuffledOrder.indices -> state.shuffledOrder[nextShufflePos]
                state.repeatMode == VideoRepeatMode.ALL -> {
                    val wrapped = (nextShufflePos + state.shuffledOrder.size) % state.shuffledOrder.size
                    state.shuffledOrder[wrapped]
                }
                else -> null
            }
        }
        val candidate = state.currentPlaylistIndex + step
        return when {
            candidate in state.playlist.indices -> candidate
            state.repeatMode == VideoRepeatMode.ALL -> {
                (candidate + state.playlist.size) % state.playlist.size
            }
            else -> null
        }
    }

    private fun buildShuffledIndices(size: Int, currentIdx: Int): List<Int> {
        if (size <= 0) return emptyList()
        val safeCurrent = currentIdx.coerceIn(0, size - 1)
        val others = (0 until size).filter { it != safeCurrent }.shuffled()
        return listOf(safeCurrent) + others
    }

    private suspend fun discoverMatchingSubtitles(
        detail: FileDetail,
        directorySiblings: List<FileItem>
    ): List<ExternalSubtitleSource> {
        val candidateItems = withContext(Dispatchers.Default) {
            val baseStem = detail.item.name.substringBeforeLast('.', detail.item.name)
            buildList {
                addAll(detail.related.filter { FileUtils.isSubtitleFile(it.name) })
                addAll(
                    directorySiblings.filter { sib ->
                        !sib.isDir &&
                            FileUtils.isSubtitleFile(sib.name) &&
                            sib.name.startsWith(baseStem, ignoreCase = true)
                    }
                )
            }.distinctBy { it.path }
        }

        return candidateItems.mapIndexedNotNull { idx, subItem ->
            val subDetail = fileRepository.getFileDetail(subItem.path).getOrNull()
            val subUrl = subDetail?.rawUrl?.ifBlank { fileRepository.buildDirectLinkForItem(subItem) }
                ?: fileRepository.buildDirectLinkForItem(subItem)
            if (subUrl.isBlank()) {
                null
            } else {
                val subMime = withContext(Dispatchers.Default) {
                    FileUtils.subtitleMimeTypeFor(subItem.name)
                }
                ExternalSubtitleSource(
                    label = subItem.name,
                    urlOrUri = subUrl,
                    mimeType = subMime,
                    isDefault = idx == 0
                )
            }
        }
    }

    fun savePlaybackPosition(positionMs: Long, durationMs: Long) {
        val payload = _uiState.value.payload ?: return
        viewModelScope.launch {
            playbackRepository.saveProgress(
                serverId = payload.serverId,
                filePath = payload.filePath,
                fileName = payload.title,
                positionMs = positionMs,
                durationMs = durationMs
            )
        }
    }

    fun clearPlaybackPosition() {
        val payload = _uiState.value.payload ?: return
        viewModelScope.launch {
            playbackRepository.clearProgress(payload.serverId, payload.filePath)
        }
    }

    companion object {
        fun factory(
            filePath: String,
            authRepository: AuthRepository,
            fileRepository: FileRepository,
            playbackRepository: PlaybackRepository,
            settingsRepository: SettingsRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return VideoPlayerViewModel(
                    initialFilePath = filePath,
                    authRepository = authRepository,
                    fileRepository = fileRepository,
                    playbackRepository = playbackRepository,
                    settingsRepository = settingsRepository
                ) as T
            }
        }
    }
}
