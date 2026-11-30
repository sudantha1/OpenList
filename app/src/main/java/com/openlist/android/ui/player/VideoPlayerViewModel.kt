package com.openlist.android.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.data.repository.PlaybackRepository
import com.openlist.android.data.repository.SettingsRepository
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileDetail
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExternalSubtitleSource(
    val label: String,
    val urlOrUri: String,
    val mimeType: String,
    val isDefault: Boolean = false
)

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
    val backgroundAudioDefault: Boolean
)

data class VideoPlayerUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val payload: PlayerMediaPayload? = null
)

class VideoPlayerViewModel(
    private val filePath: String,
    private val authRepository: AuthRepository,
    private val fileRepository: FileRepository,
    private val playbackRepository: PlaybackRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(VideoPlayerUiState())
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    init {
        loadMedia()
    }

    fun loadMedia() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val server = authRepository.activeProfileFlow.value
            if (server == null) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "No active OpenList server selected")
                }
                return@launch
            }

            val detailResult = fileRepository.getFileDetail(filePath)
            detailResult.fold(
                onSuccess = { detail ->
                    if (detail.rawUrl.isBlank()) {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = "Server returned an empty media stream URL")
                        }
                        return@fold
                    }

                    val subtitles = discoverMatchingSubtitles(detail)
                    val resumeInfo = playbackRepository.getResumeInfo(server.id, detail.item.path)
                    val appSettings = settingsRepository.settingsFlow.value
                    val isAudio = detail.item.category == FileCategory.AUDIO

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = null,
                            payload = PlayerMediaPayload(
                                serverId = server.id,
                                filePath = detail.item.path,
                                title = detail.item.name,
                                streamUrl = detail.rawUrl,
                                mimeType = FileUtils.mimeTypeFor(detail.item.name, detail.item.category),
                                isAudioOnly = isAudio,
                                externalSubtitles = subtitles,
                                savedResume = resumeInfo?.takeIf { r -> r.positionMs >= 5_000L },
                                autoResume = appSettings.autoResumePlayback,
                                backgroundAudioDefault = isAudio || appSettings.backgroundAudioEnabled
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

    private suspend fun discoverMatchingSubtitles(detail: FileDetail): List<ExternalSubtitleSource> {
        val baseStem = detail.item.name.substringBeforeLast('.', detail.item.name)
        val candidateItems = buildList {
            addAll(detail.related.filter { FileUtils.isSubtitleFile(it.name) })
            val cachedDir = fileRepository.getCachedDirectory(detail.item.parentPath)
            cachedDir?.items?.filter { sib ->
                !sib.isDir &&
                    FileUtils.isSubtitleFile(sib.name) &&
                    sib.name.startsWith(baseStem, ignoreCase = true)
            }?.let { addAll(it) }
        }.distinctBy { it.path }

        return candidateItems.mapIndexedNotNull { idx, subItem ->
            val subDetail = fileRepository.getFileDetail(subItem.path).getOrNull()
            val subUrl = subDetail?.rawUrl?.ifBlank { fileRepository.buildDirectLinkForItem(subItem) }
                ?: fileRepository.buildDirectLinkForItem(subItem)
            if (subUrl.isBlank()) null
            else ExternalSubtitleSource(
                label = subItem.name,
                urlOrUri = subUrl,
                mimeType = FileUtils.subtitleMimeTypeFor(subItem.name),
                isDefault = idx == 0
            )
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
                    filePath = filePath,
                    authRepository = authRepository,
                    fileRepository = fileRepository,
                    playbackRepository = playbackRepository,
                    settingsRepository = settingsRepository
                ) as T
            }
        }
    }
}
