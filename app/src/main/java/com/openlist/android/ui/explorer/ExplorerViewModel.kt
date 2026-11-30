package com.openlist.android.ui.explorer

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.data.repository.PlaybackRepository
import com.openlist.android.data.repository.SettingsRepository
import com.openlist.android.domain.model.AppSettings
import com.openlist.android.domain.model.FileDetail
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.OpenListException
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.domain.model.SearchScope
import com.openlist.android.domain.model.ServerProfile
import com.openlist.android.domain.model.SortConfig
import com.openlist.android.domain.model.ViewMode
import com.openlist.android.service.TransferManager
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FolderTransferAction {
    MOVE,
    COPY
}

data class FolderPickerState(
    val action: FolderTransferAction,
    val sourceDir: String,
    val itemNames: List<String>,
    val currentBrowsePath: String = "/",
    val directories: List<FileItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class DirectLinkDialogState(
    val item: FileItem,
    val directUrl: String,
    val rawUrl: String = "",
    val isResolvingRawUrl: Boolean = true
)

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

data class ExplorerUiState(
    val currentPath: String = "/",
    val rawItems: List<FileItem> = emptyList(),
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
    data class ShowMessage(val message: String) : ExplorerEvent
    data class LaunchExternalUrl(val url: String, val mimeType: String) : ExplorerEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class ExplorerViewModel(
    private val authRepository: AuthRepository,
    private val fileRepository: FileRepository,
    private val playbackRepository: PlaybackRepository,
    private val settingsRepository: SettingsRepository,
    private val transferManager: TransferManager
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

    val playbackProgressMap: StateFlow<Map<String, PlaybackResumeInfo>> = activeServer
        .flatMapLatest { profile ->
            if (profile == null) flowOf(emptyMap())
            else playbackRepository.observeServerProgressMap(profile.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private var directoryLoadJob: Job? = null

    init {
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
    }

    fun sortedItems(items: List<FileItem>, sortConfig: SortConfig): List<FileItem> {
        return FileUtils.sortItems(items, sortConfig)
    }

    fun navigateTo(path: String, explicitPassword: String? = null) {
        val normPath = FileUtils.normalizePath(path)
        directoryLoadJob?.cancel()
        directoryLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    currentPath = normPath,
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
                _uiState.update {
                    it.copy(
                        rawItems = cached.items,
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
                    _uiState.update {
                        it.copy(
                            currentPath = listing.path,
                            rawItems = listing.items,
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

            // Try server-side cache refresh first; if forbidden (e.g. guest/read-only), fall back to normal list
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
                    _uiState.update {
                        it.copy(
                            rawItems = listing.items,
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
                    _uiState.update { cur ->
                        if (cur.currentPath != targetPath) return@update cur
                        val merged = (cur.rawItems + listing.items).distinctBy { it.path }
                        cur.copy(
                            rawItems = merged,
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
        _uiState.update { state ->
            state.copy(selectedPaths = state.rawItems.map { it.path }.toSet())
        }
    }

    fun clearMultiSelect() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    private fun selectedItems(): List<FileItem> {
        val state = _uiState.value
        return state.rawItems.filter { it.path in state.selectedPaths }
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
        val items = selectedItems()
        if (items.isNotEmpty()) {
            promptDelete(items)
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
        val srcDir = items.first().parentPath
        val initialBrowse = srcDir
        _uiState.update {
            it.copy(
                actionSheetItem = null,
                folderPicker = FolderPickerState(
                    action = action,
                    sourceDir = srcDir,
                    itemNames = items.map { f -> f.name },
                    currentBrowsePath = initialBrowse,
                    isLoading = true
                )
            )
        }
        browseFolderPicker(initialBrowse)
    }

    fun openBatchFolderPicker(action: FolderTransferAction) {
        openFolderPicker(action, selectedItems())
    }

    fun browseFolderPicker(path: String) {
        val norm = FileUtils.normalizePath(path)
        viewModelScope.launch {
            _uiState.update { state ->
                val picker = state.folderPicker ?: return@update state
                state.copy(folderPicker = picker.copy(currentBrowsePath = norm, isLoading = true, error = null))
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
            if (count > 0) {
                _events.tryEmit(ExplorerEvent.ShowMessage("Uploading $count file(s) in background"))
            }
        }
    }

    fun downloadItems(items: List<FileItem>) {
        val filesOnly = items.filterNot { it.isDir }
        if (filesOnly.isEmpty()) {
            _events.tryEmit(ExplorerEvent.ShowMessage("Select files to download (folders cannot be downloaded directly)"))
            return
        }
        val pwd = fileRepository.getSessionPassword(_uiState.value.currentPath)
        viewModelScope.launch {
            val count = transferManager.enqueueDownloads(filesOnly, folderPassword = pwd)
            _uiState.update { it.copy(actionSheetItem = null, selectedPaths = emptySet()) }
            _events.tryEmit(ExplorerEvent.ShowMessage("Queued $count download(s) to Downloads/OpenList"))
        }
    }

    fun downloadSelectedItems() {
        downloadItems(selectedItems())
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
                    _searchState.update { cur ->
                        val merged = if (page == 1) items else (cur.results + items).distinctBy { it.path }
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
            transferManager: TransferManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ExplorerViewModel(
                    authRepository = authRepository,
                    fileRepository = fileRepository,
                    playbackRepository = playbackRepository,
                    settingsRepository = settingsRepository,
                    transferManager = transferManager
                ) as T
            }
        }
    }
}
