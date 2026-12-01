package com.openlist.android.ui.explorer

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.data.repository.PlaybackRepository
import com.openlist.android.data.repository.SettingsRepository
import com.openlist.android.domain.model.AppSettings
import com.openlist.android.domain.model.BreadcrumbSegment
import com.openlist.android.domain.model.FileDetail
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.OpenListException
import com.openlist.android.domain.model.PinnedFolder
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.domain.model.SearchScope
import com.openlist.android.domain.model.ServerProfile
import com.openlist.android.domain.model.SortConfig
import com.openlist.android.domain.model.ViewMode
import com.openlist.android.service.AudioPlayerController
import com.openlist.android.service.TransferManager
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class FolderTransferAction {
    MOVE,
    COPY
}

@Immutable
data class FolderPickerState(
    val action: FolderTransferAction,
    val sourceDir: String,
    val itemNames: List<String>,
    val currentBrowsePath: String = "/",
    val parentBrowsePath: String = "/",
    val directories: List<FileItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

@Immutable
data class DirectLinkDialogState(
    val item: FileItem,
    val directUrl: String,
    val rawUrl: String = "",
    val isResolvingRawUrl: Boolean = true
)

@Immutable
data class SearchUiState(
    val isOpen: Boolean = false,
    val keywords: String = "",
    val globalSearch: Boolean = false,
    val scope: SearchScope = SearchScope.ALL,
    val results: List<FileItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val isSearching: Boolean = false,
    val error: String? = null
)

@Immutable
data class OfflineDownloadDialogState(
    val destinationPath: String = "/",
    val availableTools: List<String> = listOf("aria2", "qBittorrent", "SimpleHttp", "Transmission"),
    val isSubmitting: Boolean = false
)

@Immutable
data class ExplorerUiState(
    val currentPath: String = "/",
    val breadcrumbs: List<BreadcrumbSegment> = listOf(BreadcrumbSegment("Root", "/")),
    val rawItems: List<FileItem> = emptyList(),
    val sortedItems: List<FileItem> = emptyList(),
    val totalItems: Int = 0,
    val currentPage: Int = 1,
    val hasMorePages: Boolean = false,
    val readme: String = "",
    val provider: String = "",
    val canWrite: Boolean = false,
    val isFromCache: Boolean = false,
    val isLoadingInitial: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val selectedPaths: Set<String> = emptySet(),
    val passwordPromptPath: String? = null,
    val passwordError: String? = null,
    val actionSheetItem: FileItem? = null,
    val showCreateFolderDialog: Boolean = false,
    val offlineDownloadDialog: OfflineDownloadDialogState? = null,
    val renameTarget: FileItem? = null,
    val deleteTargets: List<FileItem> = emptyList(),
    val folderPicker: FolderPickerState? = null,
    val directLinkDialog: DirectLinkDialogState? = null,
    val askPlayerTarget: FileItem? = null,
    val isActionBusy: Boolean = false
) {
    val isMultiSelectMode: Boolean
        get() = selectedPaths.isNotEmpty()
}

sealed interface ExplorerEvent {
    data class ShowMessage(val message: String, val actionLabel: String? = null) : ExplorerEvent
    data class LaunchExternalUrl(val url: String, val mimeType: String) : ExplorerEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class ExplorerViewModel(
    private val authRepository: AuthRepository,
    private val fileRepository: FileRepository,
    private val playbackRepository: PlaybackRepository,
    private val settingsRepository: SettingsRepository,
    private val transferManager: TransferManager,
    private val audioPlayerController: AudioPlayerController
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExplorerUiState())
    val uiState: StateFlow<ExplorerUiState> = _uiState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _events = MutableSharedFlow<ExplorerEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    val activeServer: StateFlow<ServerProfile?> = authRepository.activeProfileFlow
    val allServers: StateFlow<List<ServerProfile>> = authRepository.profilesFlow
    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
    val batchUploadState = transferManager.batchUploadStateFlow
    val activeTransferCount = transferManager.activeTransferCountFlow
    val audioPlayerState = audioPlayerController.uiState

    val pinnedFolders: StateFlow<List<PinnedFolder>> = combine(
        activeServer,
        settings.map { it.pinnedFolders }.distinctUntilChanged()
    ) { server, allPinned ->
        if (server == null) emptyList()
        else allPinned.filter { it.serverId == server.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playbackProgressMap: StateFlow<Map<String, PlaybackResumeInfo>> = activeServer
        .flatMapLatest { profile ->
            if (profile == null) flowOf(emptyMap())
            else playbackRepository.observeServerProgressMap(profile.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private var directoryLoadJob: Job? = null

    init {
        viewModelScope.launch {
            transferManager.uploadCompletedDirs.collect { uploadedDir ->
                if (uploadedDir == _uiState.value.currentPath) {
                    refreshCurrentDirectory()
                }
            }
        }

        viewModelScope.launch {
            activeServer
                .distinctUntilChangedBy { "${it?.id}_${it?.serverUrl}_${it?.token}" }
                .collect { server ->
                    if (server != null) {
                        clearMultiSelect()
                        navigateTo("/")
                    } else {
                        _uiState.value = ExplorerUiState()
                    }
                }
        }

        viewModelScope.launch {
            settings
                .map { it.sortConfig }
                .distinctUntilChanged()
                .collect { sortConfig ->
                    val currentRaw = _uiState.value.rawItems
                    if (currentRaw.isNotEmpty()) {
                        val resorted = sortItemsOnDefault(currentRaw, sortConfig)
                        _uiState.update { state ->
                            if (state.rawItems === currentRaw || state.rawItems == currentRaw) {
                                state.copy(sortedItems = resorted)
                            } else {
                                state
                            }
                        }
                    }
                }
        }
    }

    private suspend fun sortItemsOnDefault(
        items: List<FileItem>,
        sortConfig: SortConfig = settings.value.sortConfig
    ): List<FileItem> = withContext(Dispatchers.Default) {
        FileUtils.sortItems(items.distinctBy { it.path }, sortConfig)
    }

    fun navigateTo(path: String, explicitPassword: String? = null) {
        directoryLoadJob?.cancel()
        directoryLoadJob = viewModelScope.launch {
            val (normPath, crumbs) = withContext(Dispatchers.Default) {
                val normalized = FileUtils.normalizePath(path)
                normalized to FileUtils.breadcrumbSegmentsFor(normalized)
            }
            _uiState.update {
                it.copy(
                    currentPath = normPath,
                    breadcrumbs = crumbs,
                    selectedPaths = emptySet(),
                    errorMessage = null,
                    isLoadingInitial = true,
                    isRefreshing = false,
                    isLoadingMore = false
                )
            }

            // Emit Room cached listing immediately for zero-latency navigation
            val cached = fileRepository.getCachedDirectory(normPath)
            if (cached != null && cached.items.isNotEmpty()) {
                val sortedCached = sortItemsOnDefault(cached.items)
                _uiState.update {
                    it.copy(
                        rawItems = cached.items,
                        sortedItems = sortedCached,
                        totalItems = cached.total,
                        currentPage = cached.page,
                        hasMorePages = cached.hasMore,
                        readme = cached.readme,
                        provider = cached.provider,
                        canWrite = cached.canWrite,
                        isFromCache = true,
                        isLoadingInitial = false
                    )
                }
            }

            val networkResult = fileRepository.listDirectory(
                path = normPath,
                page = 1,
                perPage = FileRepository.DEFAULT_PER_PAGE,
                refresh = false,
                explicitPassword = explicitPassword
            )

            networkResult.fold(
                onSuccess = { listing ->
                    val sortedNetwork = sortItemsOnDefault(listing.items)
                    val listingCrumbs = withContext(Dispatchers.Default) {
                        FileUtils.breadcrumbSegmentsFor(listing.path)
                    }
                    _uiState.update {
                        it.copy(
                            currentPath = listing.path,
                            breadcrumbs = listingCrumbs,
                            rawItems = listing.items,
                            sortedItems = sortedNetwork,
                            totalItems = listing.total,
                            currentPage = 1,
                            hasMorePages = listing.hasMore,
                            readme = listing.readme,
                            provider = listing.provider,
                            canWrite = listing.canWrite,
                            isFromCache = false,
                            isLoadingInitial = false,
                            passwordPromptPath = null,
                            passwordError = null,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    handleDirectoryFailure(err, normPath, hasCachedItems = cached?.items?.isNotEmpty() == true)
                }
            )
        }
    }

    fun refreshCurrentDirectory() {
        val currentPath = _uiState.value.currentPath
        directoryLoadJob?.cancel()
        directoryLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }

            var result = fileRepository.listDirectory(
                path = currentPath,
                page = 1,
                perPage = FileRepository.DEFAULT_PER_PAGE,
                refresh = true
            )
            if (result.exceptionOrNull() is OpenListException.Forbidden) {
                result = fileRepository.listDirectory(
                    path = currentPath,
                    page = 1,
                    perPage = FileRepository.DEFAULT_PER_PAGE,
                    refresh = false
                )
            }

            result.fold(
                onSuccess = { listing ->
                    val sorted = sortItemsOnDefault(listing.items)
                    _uiState.update {
                        it.copy(
                            rawItems = listing.items,
                            sortedItems = sorted,
                            totalItems = listing.total,
                            currentPage = 1,
                            hasMorePages = listing.hasMore,
                            readme = listing.readme,
                            provider = listing.provider,
                            canWrite = listing.canWrite,
                            isFromCache = false,
                            isRefreshing = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isRefreshing = false) }
                    handleDirectoryFailure(err, currentPath, hasCachedItems = _uiState.value.rawItems.isNotEmpty())
                }
            )
        }
    }

    fun loadNextPageIfNeeded() {
        val state = _uiState.value
        if (state.isLoadingInitial || state.isRefreshing || state.isLoadingMore || !state.hasMorePages) {
            return
        }
        val nextPage = state.currentPage + 1
        val targetPath = state.currentPath

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val result = fileRepository.listDirectory(
                path = targetPath,
                page = nextPage,
                perPage = FileRepository.DEFAULT_PER_PAGE,
                refresh = false
            )
            result.fold(
                onSuccess = { listing ->
                    val currentSnapshot = _uiState.value
                    if (currentSnapshot.currentPath != targetPath) return@fold
                    val (merged, sortedMerged) = withContext(Dispatchers.Default) {
                        val combined = (currentSnapshot.rawItems + listing.items).distinctBy { it.path }
                        val sorted = FileUtils.sortItems(combined, settings.value.sortConfig)
                        combined to sorted
                    }
                    _uiState.update { cur ->
                        if (cur.currentPath != targetPath) return@update cur
                        cur.copy(
                            rawItems = merged,
                            sortedItems = sortedMerged,
                            totalItems = listing.total,
                            currentPage = nextPage,
                            hasMorePages = merged.size < listing.total,
                            isLoadingMore = false
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isLoadingMore = false) }
                    _events.tryEmit(ExplorerEvent.ShowMessage(err.message ?: "Failed to load more files"))
                }
            )
        }
    }

    fun navigateUp(): Boolean {
        val current = _uiState.value.currentPath
        if (_uiState.value.isMultiSelectMode) {
            clearMultiSelect()
            return true
        }
        if (current == "/") return false
        navigateTo(FileUtils.parentPathOf(current))
        return true
    }

    private fun handleDirectoryFailure(err: Throwable, path: String, hasCachedItems: Boolean) {
        if (err is OpenListException.FolderPasswordRequired) {
            _uiState.update {
                it.copy(
                    isLoadingInitial = false,
                    passwordPromptPath = path,
                    passwordError = if (it.passwordPromptPath == path) "Incorrect folder password" else null
                )
            }
        } else {
            val msg = err.message ?: "Failed to load directory"
            _uiState.update {
                it.copy(
                    isLoadingInitial = false,
                    errorMessage = if (hasCachedItems) null else msg
                )
            }
            if (hasCachedItems) {
                _events.tryEmit(ExplorerEvent.ShowMessage("Showing cached folder ($msg)"))
            }
        }
    }

    fun submitFolderPassword(password: String) {
        val targetPath = _uiState.value.passwordPromptPath ?: return
        navigateTo(targetPath, explicitPassword = password)
    }

    fun dismissPasswordPrompt() {
        val wasPromptingCurrent = _uiState.value.passwordPromptPath == _uiState.value.currentPath
        _uiState.update { it.copy(passwordPromptPath = null, passwordError = null) }
        if (wasPromptingCurrent && _uiState.value.rawItems.isEmpty() && _uiState.value.currentPath != "/") {
            navigateTo(FileUtils.parentPathOf(_uiState.value.currentPath))
        }
    }

    // View & Sort controls
    fun toggleViewMode() {
        viewModelScope.launch {
            val next = if (settings.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
            settingsRepository.setViewMode(next)
        }
    }

    fun updateSortConfig(config: SortConfig) {
        viewModelScope.launch {
            settingsRepository.setSortConfig(config)
        }
    }

    fun switchServer(profileId: String) {
        viewModelScope.launch {
            authRepository.switchServer(profileId)
        }
    }

    // Audio Mini-Player Controls
    fun playAudioTrack(item: FileItem) {
        val state = _uiState.value
        val siblings = if (item.parentPath == state.currentPath && state.sortedItems.isNotEmpty()) {
            state.sortedItems
        } else {
            listOf(item)
        }
        audioPlayerController.playAudioFromFolder(
            clickedTrack = item,
            directoryItems = siblings,
            sortConfig = settings.value.sortConfig
        )
    }

    fun toggleAudioPlayPause() = audioPlayerController.togglePlayPause()
    fun skipAudioNext() = audioPlayerController.skipNext()
    fun skipAudioPrevious() = audioPlayerController.skipPrevious()
    fun seekAudioTo(posMs: Long) = audioPlayerController.seekTo(posMs)
    fun toggleAudioShuffle() = audioPlayerController.toggleShuffle()
    fun cycleAudioRepeat() = audioPlayerController.cycleRepeatMode()
    fun playAudioQueueIndex(idx: Int) = audioPlayerController.playQueueIndex(idx)
    fun setNowPlayingSheetOpen(open: Boolean) = audioPlayerController.setNowPlayingSheetOpen(open)
    fun stopAudioPlayer() = audioPlayerController.stopAndDismiss()

    // Pinned Quick-Access Favorite Folders
    fun togglePinFolder(folder: FileItem) {
        if (!folder.isDir) return
        val server = activeServer.value ?: return
        viewModelScope.launch {
            val pinned = settingsRepository.togglePinFolder(server.id, folder)
            _uiState.update { it.copy(actionSheetItem = null) }
            _events.tryEmit(
                ExplorerEvent.ShowMessage(
                    if (pinned) "Pinned '${folder.name}' to Quick Access"
                    else "Unpinned '${folder.name}' from Quick Access"
                )
            )
        }
    }

    fun pinSelectedFolders() {
        val server = activeServer.value ?: return
        viewModelScope.launch {
            val selectedFolders = selectedItemsOnDefault().filter { it.isDir }
            if (selectedFolders.isEmpty()) return@launch
            var pinnedCount = 0
            selectedFolders.forEach { folder ->
                if (settingsRepository.togglePinFolder(server.id, folder)) {
                    pinnedCount++
                }
            }
            clearMultiSelect()
            _events.tryEmit(
                ExplorerEvent.ShowMessage(
                    if (pinnedCount > 0) "Pinned $pinnedCount folder(s) to Quick Access"
                    else "Updated Quick Access folders"
                )
            )
        }
    }

    fun unpinQuickAccessPath(path: String) {
        val server = activeServer.value ?: return
        viewModelScope.launch {
            settingsRepository.unpinFolder(server.id, path)
        }
    }

    // Remote / Offline Cloud-to-Cloud Download
    fun openOfflineDownloadDialog() {
        val targetPath = _uiState.value.currentPath
        _uiState.update {
            it.copy(
                offlineDownloadDialog = OfflineDownloadDialogState(
                    destinationPath = targetPath
                )
            )
        }
        viewModelScope.launch {
            val tools = fileRepository.getAvailableOfflineTools(targetPath)
            _uiState.update { cur ->
                val activeDialog = cur.offlineDownloadDialog ?: return@update cur
                cur.copy(offlineDownloadDialog = activeDialog.copy(availableTools = tools))
            }
        }
    }

    fun dismissOfflineDownloadDialog() {
        _uiState.update { it.copy(offlineDownloadDialog = null) }
    }

    fun submitOfflineDownload(
        destinationPath: String,
        urls: List<String>,
        tool: String,
        deletePolicy: String
    ) {
        viewModelScope.launch {
            _uiState.update { cur ->
                val dlg = cur.offlineDownloadDialog ?: return@update cur
                cur.copy(offlineDownloadDialog = dlg.copy(isSubmitting = true))
            }
            fileRepository.addOfflineDownload(
                destinationPath = destinationPath,
                urls = urls,
                tool = tool,
                deletePolicy = deletePolicy
            ).fold(
                onSuccess = { count ->
                    _uiState.update { it.copy(offlineDownloadDialog = null) }
                    _events.tryEmit(
                        ExplorerEvent.ShowMessage(
                            message = "Started $count cloud offline download(s)",
                            actionLabel = "View Tasks"
                        )
                    )
                },
                onFailure = { err ->
                    _uiState.update { cur ->
                        val dlg = cur.offlineDownloadDialog ?: return@update cur
                        cur.copy(offlineDownloadDialog = dlg.copy(isSubmitting = false))
                    }
                    _events.tryEmit(
                        ExplorerEvent.ShowMessage(err.message ?: "Failed to add offline download")
                    )
                }
            )
        }
    }

    // Multi-select
    fun toggleSelection(item: FileItem) {
        _uiState.update { state ->
            val updated = state.selectedPaths.toMutableSet()
            if (!updated.add(item.path)) {
                updated.remove(item.path)
            }
            state.copy(selectedPaths = updated)
        }
    }

    fun selectAll() {
        viewModelScope.launch {
            val allPaths = withContext(Dispatchers.Default) {
                _uiState.value.rawItems.mapTo(HashSet()) { it.path }
            }
            _uiState.update { state ->
                state.copy(selectedPaths = allPaths)
            }
        }
    }

    fun clearMultiSelect() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    private suspend fun selectedItemsOnDefault(): List<FileItem> = withContext(Dispatchers.Default) {
        val state = _uiState.value
        state.rawItems.filter { it.path in state.selectedPaths }
    }

    // Item actions & dialogs
    fun showItemActions(item: FileItem?) {
        _uiState.update { it.copy(actionSheetItem = item) }
    }

    fun showCreateFolder(show: Boolean) {
        _uiState.update { it.copy(showCreateFolderDialog = show) }
    }

    fun createFolder(folderName: String) {
        val parent = _uiState.value.currentPath
        viewModelScope.launch {
            _uiState.update { it.copy(isActionBusy = true) }
            fileRepository.createFolder(parent, folderName).fold(
                onSuccess = {
                    _uiState.update { it.copy(isActionBusy = false, showCreateFolderDialog = false) }
                    _events.tryEmit(ExplorerEvent.ShowMessage("Folder '$folderName' created"))
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isActionBusy = false) }
                    _events.tryEmit(ExplorerEvent.ShowMessage(err.message ?: "Failed to create folder"))
                }
            )
        }
    }

    fun promptRename(item: FileItem?) {
        _uiState.update { it.copy(renameTarget = item, actionSheetItem = null) }
    }

    fun confirmRename(newName: String) {
        val target = _uiState.value.renameTarget ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isActionBusy = true) }
            fileRepository.renameItem(target.path, newName).fold(
                onSuccess = {
                    _uiState.update { it.copy(isActionBusy = false, renameTarget = null) }
                    _events.tryEmit(ExplorerEvent.ShowMessage("Renamed to '$newName'"))
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isActionBusy = false) }
                    _events.tryEmit(ExplorerEvent.ShowMessage(err.message ?: "Rename failed"))
                }
            )
        }
    }

    fun promptDelete(items: List<FileItem>) {
        _uiState.update { it.copy(deleteTargets = items, actionSheetItem = null) }
    }

    fun promptBatchDelete() {
        viewModelScope.launch {
            val items = selectedItemsOnDefault()
            if (items.isNotEmpty()) {
                promptDelete(items)
            }
        }
    }

    fun dismissDeletePrompt() {
        _uiState.update { it.copy(deleteTargets = emptyList()) }
    }

    fun confirmDelete() {
        val targets = _uiState.value.deleteTargets
        if (targets.isEmpty()) return
        val dir = targets.first().parentPath
        val names = targets.map { it.name }

        viewModelScope.launch {
            _uiState.update { it.copy(isActionBusy = true) }
            fileRepository.deleteItems(dir, names).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isActionBusy = false,
                            deleteTargets = emptyList(),
                            selectedPaths = emptySet()
                        )
                    }
                    _events.tryEmit(ExplorerEvent.ShowMessage("Deleted ${names.size} item(s)"))
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isActionBusy = false) }
                    _events.tryEmit(ExplorerEvent.ShowMessage(err.message ?: "Delete failed"))
                }
            )
        }
    }

    // Move / Copy Folder Picker
    fun openFolderPicker(action: FolderTransferAction, items: List<FileItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val (srcDir, names, parentBrowse) = withContext(Dispatchers.Default) {
                val src = items.first().parentPath
                Triple(src, items.map { f -> f.name }, FileUtils.parentPathOf(src))
            }
            _uiState.update {
                it.copy(
                    actionSheetItem = null,
                    folderPicker = FolderPickerState(
                        action = action,
                        sourceDir = srcDir,
                        itemNames = names,
                        currentBrowsePath = srcDir,
                        parentBrowsePath = parentBrowse,
                        isLoading = true
                    )
                )
            }
            browseFolderPicker(srcDir)
        }
    }

    fun openBatchFolderPicker(action: FolderTransferAction) {
        viewModelScope.launch {
            val items = selectedItemsOnDefault()
            openFolderPicker(action, items)
        }
    }

    fun browseFolderPicker(path: String) {
        viewModelScope.launch {
            val (norm, parentNorm) = withContext(Dispatchers.Default) {
                val n = FileUtils.normalizePath(path)
                n to FileUtils.parentPathOf(n)
            }
            _uiState.update { state ->
                val picker = state.folderPicker ?: return@update state
                state.copy(
                    folderPicker = picker.copy(
                        currentBrowsePath = norm,
                        parentBrowsePath = parentNorm,
                        isLoading = true,
                        error = null
                    )
                )
            }
            fileRepository.listSubdirectories(norm).fold(
                onSuccess = { dirs ->
                    _uiState.update { state ->
                        val picker = state.folderPicker ?: return@update state
                        state.copy(folderPicker = picker.copy(directories = dirs, isLoading = false))
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        val picker = state.folderPicker ?: return@update state
                        state.copy(
                            folderPicker = picker.copy(
                                isLoading = false,
                                error = err.message ?: "Unable to load folders"
                            )
                        )
                    }
                }
            )
        }
    }

    fun dismissFolderPicker() {
        _uiState.update { it.copy(folderPicker = null) }
    }

    fun confirmFolderTransfer() {
        val picker = _uiState.value.folderPicker ?: return
        if (picker.sourceDir == picker.currentBrowsePath) {
            _events.tryEmit(ExplorerEvent.ShowMessage("Source and destination folders are the same"))
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isActionBusy = true) }
            val result = when (picker.action) {
                FolderTransferAction.MOVE -> fileRepository.moveItems(
                    srcDir = picker.sourceDir,
                    dstDir = picker.currentBrowsePath,
                    names = picker.itemNames
                )
                FolderTransferAction.COPY -> fileRepository.copyItems(
                    srcDir = picker.sourceDir,
                    dstDir = picker.currentBrowsePath,
                    names = picker.itemNames
                )
            }
            result.fold(
                onSuccess = {
                    val verb = if (picker.action == FolderTransferAction.MOVE) "Moved" else "Copied"
                    _uiState.update {
                        it.copy(
                            isActionBusy = false,
                            folderPicker = null,
                            selectedPaths = emptySet()
                        )
                    }
                    _events.tryEmit(
                        ExplorerEvent.ShowMessage("$verb ${picker.itemNames.size} item(s) to ${picker.currentBrowsePath}")
                    )
                    refreshCurrentDirectory()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isActionBusy = false) }
                    _events.tryEmit(ExplorerEvent.ShowMessage(err.message ?: "Operation failed"))
                }
            )
        }
    }

    // Direct Link & QR Code
    fun openDirectLinkDialog(item: FileItem) {
        val directUrl = fileRepository.buildDirectLinkForItem(item)
        _uiState.update {
            it.copy(
                actionSheetItem = null,
                directLinkDialog = DirectLinkDialogState(
                    item = item,
                    directUrl = directUrl,
                    rawUrl = "",
                    isResolvingRawUrl = !item.isDir
                )
            )
        }
        if (!item.isDir) {
            viewModelScope.launch {
                val detail: FileDetail? = fileRepository.getFileDetail(item.path).getOrNull()
                _uiState.update { state ->
                    val currentDialog = state.directLinkDialog ?: return@update state
                    if (currentDialog.item.path != item.path) return@update state
                    state.copy(
                        directLinkDialog = currentDialog.copy(
                            directUrl = detail?.directUrl?.ifBlank { directUrl } ?: directUrl,
                            rawUrl = detail?.rawUrl.orEmpty(),
                            isResolvingRawUrl = false
                        )
                    )
                }
            }
        }
    }

    fun dismissDirectLinkDialog() {
        _uiState.update { it.copy(directLinkDialog = null) }
    }

    // Uploads & Downloads
    fun uploadUrisToCurrentFolder(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val targetPath = _uiState.value.currentPath
        val pwd = fileRepository.getSessionPassword(targetPath)
        viewModelScope.launch {
            val count = transferManager.enqueueUploads(
                uris = uris,
                remoteDirectory = targetPath,
                folderPassword = pwd
            )
            if (count == 0) {
                _events.tryEmit(ExplorerEvent.ShowMessage("Unable to queue files for upload"))
            }
        }
    }

    fun expandUploadPopup() = transferManager.expandUploadPopup()
    fun minimizeUploadPopup() = transferManager.minimizeUploadPopup()
    fun dismissUploadPopup() = transferManager.dismissUploadPopup()
    fun cancelUploadTask(taskId: String) = transferManager.cancelTask(taskId)
    fun retryUploadTask(taskId: String) = transferManager.resumeOrRetryTask(taskId)
    fun cancelAllUploads() = transferManager.cancelAllUploads()

    fun downloadItems(items: List<FileItem>) {
        val pwd = fileRepository.getSessionPassword(_uiState.value.currentPath)
        viewModelScope.launch {
            val filesOnly = withContext(Dispatchers.Default) {
                items.filterNot { it.isDir }
            }
            if (filesOnly.isEmpty()) {
                _events.tryEmit(ExplorerEvent.ShowMessage("Select files to download (folders cannot be downloaded directly)"))
                return@launch
            }
            val count = transferManager.enqueueDownloads(filesOnly, folderPassword = pwd)
            _uiState.update { it.copy(actionSheetItem = null, selectedPaths = emptySet()) }
            _events.tryEmit(ExplorerEvent.ShowMessage("Queued $count download(s) to Downloads/OpenList"))
        }
    }

    fun downloadSelectedItems() {
        viewModelScope.launch {
            val selected = selectedItemsOnDefault()
            downloadItems(selected)
        }
    }

    // External Player launcher helper
    fun setAskPlayerTarget(item: FileItem?) {
        _uiState.update { it.copy(askPlayerTarget = item) }
    }

    fun openInExternalPlayer(item: FileItem) {
        _uiState.update { it.copy(askPlayerTarget = null, actionSheetItem = null) }
        viewModelScope.launch {
            fileRepository.getFileDetail(item.path).fold(
                onSuccess = { detail ->
                    val mime = FileUtils.mimeTypeFor(item.name, item.category)
                    _events.tryEmit(ExplorerEvent.LaunchExternalUrl(detail.rawUrl, mime))
                },
                onFailure = { err ->
                    _events.tryEmit(ExplorerEvent.ShowMessage(err.message ?: "Unable to resolve stream URL"))
                }
            )
        }
    }

    // Search
    fun openSearch() {
        _searchState.update { it.copy(isOpen = true, error = null) }
    }

    fun closeSearch() {
        _searchState.value = SearchUiState()
    }

    fun updateSearchQuery(query: String) {
        _searchState.update { it.copy(keywords = query, error = null) }
    }

    fun updateSearchGlobal(global: Boolean) {
        _searchState.update { it.copy(globalSearch = global) }
        if (_searchState.value.keywords.isNotBlank()) {
            executeSearch(page = 1)
        }
    }

    fun updateSearchScope(scope: SearchScope) {
        _searchState.update { it.copy(scope = scope) }
        if (_searchState.value.keywords.isNotBlank()) {
            executeSearch(page = 1)
        }
    }

    fun executeSearch(page: Int = 1) {
        val s = _searchState.value
        if (s.keywords.isBlank()) return
        val parent = if (s.globalSearch) "/" else _uiState.value.currentPath

        viewModelScope.launch {
            _searchState.update { it.copy(isSearching = true, error = null) }
            fileRepository.searchFiles(
                parentPath = parent,
                keywords = s.keywords,
                scope = s.scope,
                page = page,
                perPage = FileRepository.DEFAULT_PER_PAGE
            ).fold(
                onSuccess = { (items, total) ->
                    val merged = withContext(Dispatchers.Default) {
                        val existing = _searchState.value.results
                        if (page == 1) {
                            items.distinctBy { it.path }
                        } else {
                            (existing + items).distinctBy { it.path }
                        }
                    }
                    _searchState.update { cur ->
                        cur.copy(
                            results = merged,
                            total = total,
                            page = page,
                            isSearching = false,
                            error = null
                        )
                    }
                },
                onFailure = { err ->
                    _searchState.update {
                        it.copy(
                            isSearching = false,
                            error = err.message ?: "Search failed (verify search index is enabled on server)"
                        )
                    }
                }
            )
        }
    }

    companion object {
        fun factory(
            authRepository: AuthRepository,
            fileRepository: FileRepository,
            playbackRepository: PlaybackRepository,
            settingsRepository: SettingsRepository,
            transferManager: TransferManager,
            audioPlayerController: AudioPlayerController
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ExplorerViewModel(
                    authRepository = authRepository,
                    fileRepository = fileRepository,
                    playbackRepository = playbackRepository,
                    settingsRepository = settingsRepository,
                    transferManager = transferManager,
                    audioPlayerController = audioPlayerController
                ) as T
            }
        }
    }
}
