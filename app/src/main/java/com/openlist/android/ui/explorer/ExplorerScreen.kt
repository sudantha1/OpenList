package com.openlist.android.ui.explorer

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openlist.android.domain.model.BreadcrumbSegment
import com.openlist.android.domain.model.FileCategory
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.domain.model.SortField
import com.openlist.android.domain.model.VideoPlayerMode
import com.openlist.android.domain.model.ViewMode
import com.openlist.android.ui.components.ExplorerGridSkeleton
import com.openlist.android.ui.components.ExplorerListSkeleton
import com.openlist.android.ui.components.FileThumbnailOrIcon
import com.openlist.android.ui.components.GridFilePreviewHeader
import com.openlist.android.ui.components.MarkdownContent
import com.openlist.android.ui.components.MinimalEmptyOrErrorState
import com.openlist.android.ui.components.MinimizedUploadFloatingPill
import com.openlist.android.ui.theme.OpenListDesign

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerScreen(
    viewModel: ExplorerViewModel,
    pendingSharedUris: List<Uri>,
    onConsumeSharedUris: () -> Unit,
    onOpenDrawer: () -> Unit,
    onAddServer: () -> Unit,
    onNavigateTransfers: () -> Unit,
    onNavigateSettings: () -> Unit,
    onOpenMediaPlayer: (FileItem) -> Unit,
    onOpenImageGallery: (directoryPath: String, initialFilePath: String) -> Unit,
    onOpenDocumentViewer: (FileItem) -> Unit,
    onOpenPdfViewer: (FileItem) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeServer by viewModel.activeServer.collectAsStateWithLifecycle()
    val allServers by viewModel.allServers.collectAsStateWithLifecycle()
    val progressMap by viewModel.playbackProgressMap.collectAsStateWithLifecycle()
    val batchUploadState by viewModel.batchUploadState.collectAsStateWithLifecycle()
    val activeTransferCount by viewModel.activeTransferCount.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showSortMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showServerMenu by remember { mutableStateOf(false) }
    var readmeExpanded by rememberSaveable(state.currentPath) { mutableStateOf(false) }
    var bottomBarVisible by remember { mutableStateOf(true) }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -10f) {
                    bottomBarVisible = false
                } else if (available.y > 10f) {
                    bottomBarVisible = true
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(state.currentPath, state.isMultiSelectMode) {
        bottomBarVisible = true
    }

    val sortedItems = state.sortedItems

    val uploadPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadUrisToCurrentFolder(uris)
        }
    }

    BackHandler(enabled = state.isMultiSelectMode || state.currentPath != "/") {
        viewModel.navigateUp()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ExplorerEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is ExplorerEvent.LaunchExternalUrl -> {
                    runCatching {
                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(event.url), event.mimeType)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(Intent.createChooser(viewIntent, "Open with"))
                    }.onFailure {
                        snackbarHostState.showSnackbar("No external app found to open this stream")
                    }
                }
            }
        }
    }

    fun handleItemClick(item: FileItem) {
        if (state.isMultiSelectMode) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.toggleSelection(item)
            return
        }
        when (item.category) {
            FileCategory.FOLDER -> viewModel.navigateTo(item.path)
            FileCategory.VIDEO -> {
                when (settings.videoPlayerMode) {
                    VideoPlayerMode.BUILT_IN -> onOpenMediaPlayer(item)
                    VideoPlayerMode.EXTERNAL -> viewModel.openInExternalPlayer(item)
                    VideoPlayerMode.ALWAYS_ASK -> viewModel.setAskPlayerTarget(item)
                }
            }
            FileCategory.AUDIO -> onOpenMediaPlayer(item)
            FileCategory.IMAGE -> onOpenImageGallery(state.currentPath, item.path)
            FileCategory.PDF -> onOpenPdfViewer(item)
            FileCategory.MARKDOWN, FileCategory.CODE_TEXT, FileCategory.SUBTITLE -> {
                onOpenDocumentViewer(item)
            }
            FileCategory.ARCHIVE, FileCategory.APK, FileCategory.OTHER -> {
                viewModel.showItemActions(item)
            }
        }
    }

    fun handleItemLongClick(item: FileItem) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        viewModel.toggleSelection(item)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 76.dp)
            )
        },
        topBar = {
            if (state.isMultiSelectMode) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearMultiSelect) {
                            Icon(Icons.Filled.Close, contentDescription = "Exit multi-select")
                        }
                    },
                    title = {
                        Text(
                            text = "${state.selectedPaths.size} selected",
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.selectAll()
                            }
                        ) {
                            Icon(Icons.Outlined.SelectAll, contentDescription = "Select all")
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    navigationIcon = {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(Icons.Filled.Menu, contentDescription = "Navigation menu")
                        }
                    },
                    title = {
                        Box {
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showServerMenu = true }
                                    .padding(vertical = 2.dp, horizontal = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = activeServer?.name ?: "OpenList",
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.ExpandMore,
                                        contentDescription = "Switch server",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (state.provider.isNotBlank()) {
                                    Text(
                                        text = "${state.provider}${if (state.isFromCache) " • Cached" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = showServerMenu,
                                onDismissRequest = { showServerMenu = false }
                            ) {
                                allServers.forEach { srv ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(srv.name, fontWeight = FontWeight.Medium)
                                                Text(
                                                    srv.normalizedServerUrl,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.Storage, contentDescription = null)
                                        },
                                        trailingIcon = {
                                            if (srv.id == activeServer?.id) {
                                                Icon(
                                                    Icons.Outlined.Check,
                                                    contentDescription = "Active",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        },
                                        onClick = {
                                            showServerMenu = false
                                            viewModel.switchServer(srv.id)
                                        }
                                    )
                                }
                                HorizontalDivider(color = OpenListDesign.hairlineColor)
                                DropdownMenuItem(
                                    text = { Text("Add Server Profile…") },
                                    leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                                    onClick = {
                                        showServerMenu = false
                                        onAddServer()
                                    }
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::openSearch) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = viewModel::toggleViewMode) {
                            Icon(
                                imageVector = if (settings.viewMode == ViewMode.LIST) {
                                    Icons.Outlined.GridView
                                } else {
                                    Icons.AutoMirrored.Outlined.ViewList
                                },
                                contentDescription = "Toggle list/grid view"
                            )
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort")
                            }
                            SortDropdownMenu(
                                expanded = showSortMenu,
                                currentConfig = settings.sortConfig,
                                onUpdate = viewModel::updateSortConfig,
                                onDismiss = { showSortMenu = false }
                            )
                        }
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Refresh Folder") },
                                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.refreshCurrentDirectory()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("New Folder") },
                                    leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.showCreateFolder(true)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Upload Batch…") },
                                    leadingIcon = { Icon(Icons.Outlined.CloudUpload, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        uploadPickerLauncher.launch(arrayOf("*/*"))
                                    }
                                )
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .nestedScroll(nestedScrollConnection)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Shared files banner when launched via Android ACTION_SEND / ACTION_SEND_MULTIPLE
                if (pendingSharedUris.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Upload ${pendingSharedUris.size} shared file(s)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Destination: ${state.currentPath}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = onConsumeSharedUris) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = {
                                    viewModel.uploadUrisToCurrentFolder(pendingSharedUris)
                                    onConsumeSharedUris()
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Upload")
                            }
                        }
                    }
                }

                // Horizontal Scrollable Breadcrumb Bar
                BreadcrumbBar(
                    breadcrumbs = state.breadcrumbs,
                    onBreadcrumbClick = { target -> viewModel.navigateTo(target) }
                )

                HorizontalDivider(color = OpenListDesign.hairlineColor)

                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = viewModel::refreshCurrentDirectory,
                    modifier = Modifier.fillMaxSize()
                ) {
                    AnimatedContent(
                        targetState = state.currentPath,
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180)))
                                .togetherWith(fadeOut(tween(120)))
                        },
                        label = "folderTransition"
                    ) { _ ->
                        when {
                            state.isLoadingInitial && sortedItems.isEmpty() -> {
                                if (settings.viewMode == ViewMode.LIST) {
                                    ExplorerListSkeleton()
                                } else {
                                    ExplorerGridSkeleton()
                                }
                            }
                            !state.errorMessage.isNullOrBlank() && sortedItems.isEmpty() -> {
                                MinimalEmptyOrErrorState(
                                    icon = Icons.Outlined.CloudOff,
                                    title = "Unable to load folder",
                                    subtitle = state.errorMessage.orEmpty(),
                                    actionLabel = "Retry",
                                    onAction = { viewModel.navigateTo(state.currentPath) },
                                    isError = true
                                )
                            }
                            sortedItems.isEmpty() -> {
                                MinimalEmptyOrErrorState(
                                    icon = Icons.Outlined.FolderOff,
                                    title = "This folder is empty",
                                    subtitle = "Upload photos, videos, or documents into this directory.",
                                    actionLabel = "Upload Files",
                                    onAction = { uploadPickerLauncher.launch(arrayOf("*/*")) }
                                )
                            }
                            settings.viewMode == ViewMode.LIST -> {
                                ExplorerListView(
                                    items = sortedItems,
                                    selectedPaths = state.selectedPaths,
                                    progressMap = progressMap,
                                    readme = state.readme,
                                    readmeExpanded = readmeExpanded,
                                    onToggleReadme = { readmeExpanded = !readmeExpanded },
                                    isLoadingMore = state.isLoadingMore,
                                    onNearEnd = viewModel::loadNextPageIfNeeded,
                                    onItemClick = ::handleItemClick,
                                    onItemLongClick = ::handleItemLongClick,
                                    onItemMenuClick = { viewModel.showItemActions(it) }
                                )
                            }
                            else -> {
                                ExplorerGridView(
                                    items = sortedItems,
                                    selectedPaths = state.selectedPaths,
                                    progressMap = progressMap,
                                    readme = state.readme,
                                    readmeExpanded = readmeExpanded,
                                    onToggleReadme = { readmeExpanded = !readmeExpanded },
                                    isLoadingMore = state.isLoadingMore,
                                    onNearEnd = viewModel::loadNextPageIfNeeded,
                                    onItemClick = ::handleItemClick,
                                    onItemLongClick = ::handleItemLongClick,
                                    onItemMenuClick = { viewModel.showItemActions(it) }
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Floating Stack: Minimized Upload Progress Pill + Auto-Hiding Bottom Bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MinimizedUploadFloatingPill(
                    state = batchUploadState,
                    onExpand = viewModel::expandUploadPopup,
                    onDismissOrCancelAll = viewModel::dismissUploadPopup
                )

                AnimatedVisibility(
                    visible = state.isMultiSelectMode || (bottomBarVisible && activeServer != null),
                    enter = slideInVertically(
                        initialOffsetY = { it },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeIn(tween(150)),
                    exit = slideOutVertically(
                        targetOffsetY = { it + 24 },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeOut(tween(120))
                ) {
                    if (state.isMultiSelectMode) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, OpenListDesign.hairlineColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                BatchActionButton(
                                    icon = Icons.Outlined.Download,
                                    label = "Download",
                                    onClick = viewModel::downloadSelectedItems
                                )
                                BatchActionButton(
                                    icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                                    label = "Move",
                                    onClick = { viewModel.openBatchFolderPicker(FolderTransferAction.MOVE) }
                                )
                                BatchActionButton(
                                    icon = Icons.Outlined.ContentCopy,
                                    label = "Copy",
                                    onClick = { viewModel.openBatchFolderPicker(FolderTransferAction.COPY) }
                                )
                                BatchActionButton(
                                    icon = Icons.Outlined.Delete,
                                    label = "Delete",
                                    isDestructive = true,
                                    onClick = viewModel::promptBatchDelete
                                )
                            }
                        }
                    } else {
                        ExplorerFloatingBottomBar(
                            activeTransferCount = activeTransferCount,
                            onNewFolder = { viewModel.showCreateFolder(true) },
                            onUploadFiles = { uploadPickerLauncher.launch(arrayOf("*/*")) },
                            onOpenTransfers = onNavigateTransfers,
                            onOpenSettings = onNavigateSettings
                        )
                    }
                }
            }
        }
    }

    // Single-item context bottom sheet with 1.dp hairline styling
    state.actionSheetItem?.let { targetItem ->
        ModalBottomSheet(
            onDismissRequest = { viewModel.showItemActions(null) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FileThumbnailOrIcon(item = targetItem, size = 52.dp, cornerRadius = 12.dp)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = targetItem.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = targetItem.actionSheetSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = OpenListDesign.hairlineColor)

                val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

                if (!targetItem.isDir) {
                    ListItem(
                        colors = itemColors,
                        headlineContent = { Text("Download to Device") },
                        supportingContent = { Text("Saves to Downloads/OpenList") },
                        leadingContent = { Icon(Icons.Outlined.Download, contentDescription = null) },
                        modifier = Modifier.clickable { viewModel.downloadItems(listOf(targetItem)) }
                    )
                    ListItem(
                        colors = itemColors,
                        headlineContent = { Text("Open in External App") },
                        leadingContent = { Icon(Icons.Outlined.OpenInNew, contentDescription = null) },
                        modifier = Modifier.clickable { viewModel.openInExternalPlayer(targetItem) }
                    )
                }

                ListItem(
                    colors = itemColors,
                    headlineContent = { Text("Direct Link & QR Code") },
                    leadingContent = { Icon(Icons.Outlined.QrCode2, contentDescription = null) },
                    modifier = Modifier.clickable { viewModel.openDirectLinkDialog(targetItem) }
                )
                ListItem(
                    colors = itemColors,
                    headlineContent = { Text("Rename") },
                    leadingContent = { Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null) },
                    modifier = Modifier.clickable { viewModel.promptRename(targetItem) }
                )
                ListItem(
                    colors = itemColors,
                    headlineContent = { Text("Move to…") },
                    leadingContent = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null) },
                    modifier = Modifier.clickable {
                        viewModel.openFolderPicker(FolderTransferAction.MOVE, listOf(targetItem))
                    }
                )
                ListItem(
                    colors = itemColors,
                    headlineContent = { Text("Copy to…") },
                    leadingContent = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable {
                        viewModel.openFolderPicker(FolderTransferAction.COPY, listOf(targetItem))
                    }
                )
                ListItem(
                    colors = itemColors,
                    headlineContent = {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    },
                    leadingContent = {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    modifier = Modifier.clickable { viewModel.promptDelete(listOf(targetItem)) }
                )
            }
        }
    }

    // Dialogs
    state.passwordPromptPath?.let { protectedPath ->
        FolderPasswordDialog(
            path = protectedPath,
            errorMessage = state.passwordError,
            onSubmit = viewModel::submitFolderPassword,
            onDismiss = viewModel::dismissPasswordPrompt
        )
    }

    if (state.showCreateFolderDialog) {
        CreateFolderDialog(
            isBusy = state.isActionBusy,
            onCreate = viewModel::createFolder,
            onDismiss = { viewModel.showCreateFolder(false) }
        )
    }

    state.renameTarget?.let { item ->
        RenameItemDialog(
            item = item,
            isBusy = state.isActionBusy,
            onConfirm = viewModel::confirmRename,
            onDismiss = { viewModel.promptRename(null) }
        )
    }

    if (state.deleteTargets.isNotEmpty()) {
        DeleteConfirmDialog(
            targets = state.deleteTargets,
            isBusy = state.isActionBusy,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::dismissDeletePrompt
        )
    }

    state.folderPicker?.let { pickerState ->
        FolderPickerDialog(
            state = pickerState,
            isBusy = state.isActionBusy,
            onNavigate = viewModel::browseFolderPicker,
            onConfirm = viewModel::confirmFolderTransfer,
            onDismiss = viewModel::dismissFolderPicker
        )
    }

    state.directLinkDialog?.let { linkState ->
        DirectLinkQrDialog(
            state = linkState,
            onCopied = {
                viewModel.dismissDirectLinkDialog()
            },
            onDismiss = viewModel::dismissDirectLinkDialog
        )
    }

    state.askPlayerTarget?.let { videoItem ->
        VideoPlayerChoiceDialog(
            item = videoItem,
            onBuiltIn = {
                viewModel.setAskPlayerTarget(null)
                onOpenMediaPlayer(videoItem)
            },
            onExternal = { viewModel.openInExternalPlayer(videoItem) },
            onDismiss = { viewModel.setAskPlayerTarget(null) }
        )
    }

    if (searchState.isOpen) {
        SearchBottomSheet(
            state = searchState,
            currentPath = state.currentPath,
            onQueryChange = viewModel::updateSearchQuery,
            onGlobalToggle = viewModel::updateSearchGlobal,
            onScopeChange = viewModel::updateSearchScope,
            onSearch = { viewModel.executeSearch(page = 1) },
            onLoadMore = { viewModel.executeSearch(page = searchState.page + 1) },
            onResultClick = { item ->
                viewModel.closeSearch()
                if (item.isDir) {
                    viewModel.navigateTo(item.path)
                } else {
                    handleItemClick(item)
                }
            },
            onDismiss = viewModel::closeSearch
        )
    }
}

@Composable
private fun ExplorerFloatingBottomBar(
    activeTransferCount: Int,
    onNewFolder: () -> Unit,
    onUploadFiles: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, OpenListDesign.hairlineColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BottomBarNavPillItem(
                icon = Icons.Outlined.Folder,
                label = "Files",
                selected = true,
                onClick = {}
            )

            BottomBarNavPillItem(
                icon = Icons.Outlined.SwapVert,
                label = "Transfers",
                badgeCount = activeTransferCount,
                selected = false,
                onClick = onOpenTransfers
            )

            BottomBarNavPillItem(
                icon = Icons.Outlined.CreateNewFolder,
                label = "Folder",
                selected = false,
                onClick = onNewFolder
            )

            BottomBarNavPillItem(
                icon = Icons.Outlined.Settings,
                label = "Settings",
                selected = false,
                onClick = onOpenSettings
            )

            // Primary Electric Cyan Upload Pill Button
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onUploadFiles)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudUpload,
                        contentDescription = "Upload files",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Upload",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomBarNavPillItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badgeCount: Int = 0,
    onClick: () -> Unit
) {
    val tint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        if (badgeCount > 0) {
            BadgedBox(
                badge = {
                    Badge { Text(badgeCount.toString()) }
                }
            ) {
                Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            }
        } else {
            Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun BreadcrumbBar(
    breadcrumbs: List<BreadcrumbSegment>,
    onBreadcrumbClick: (String) -> Unit
) {
    val rowState = rememberLazyListState()

    LaunchedEffect(breadcrumbs.size) {
        if (breadcrumbs.isNotEmpty()) {
            rowState.animateScrollToItem(breadcrumbs.lastIndex)
        }
    }

    LazyRow(
        state = rowState,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(breadcrumbs, key = { _, seg -> seg.path }) { index, seg ->
            val isLast = index == breadcrumbs.lastIndex
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isLast) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isLast) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                    } else {
                        OpenListDesign.hairlineColor
                    }
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onBreadcrumbClick(seg.path) }
            ) {
                Text(
                    text = seg.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isLast) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            if (!isLast) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerListView(
    items: List<FileItem>,
    selectedPaths: Set<String>,
    progressMap: Map<String, PlaybackResumeInfo>,
    readme: String,
    readmeExpanded: Boolean,
    onToggleReadme: () -> Unit,
    isLoadingMore: Boolean,
    onNearEnd: () -> Unit,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onItemMenuClick: (FileItem) -> Unit
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 8
        }
    }

    LaunchedEffect(nearEnd) {
        if (nearEnd) onNearEnd()
    }

    val hairlineColor = OpenListDesign.hairlineColor

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = 148.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (readme.isNotBlank()) {
            item(key = "__readme_header__", contentType = "readme") {
                ReadmeHeaderCard(
                    readme = readme,
                    expanded = readmeExpanded,
                    onToggle = onToggleReadme
                )
            }
        }

        items(
            items = items,
            key = { it.name },
            contentType = { if (it.isDir) "folder" else "file" }
        ) { item ->
            val isSelected = item.path in selectedPaths
            val resumeInfo = progressMap[item.path]

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .combinedClickable(
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongClick(item) }
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    FileThumbnailOrIcon(
                        item = item,
                        size = 52.dp,
                        cornerRadius = 12.dp,
                        showHairlineBorder = true
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.background)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val metaText = if (resumeInfo != null && resumeInfo.positionMs > 3_000L) {
                        "${item.listSubtitle} • Resume ${resumeInfo.formattedPosition}"
                    } else {
                        item.listSubtitle
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (resumeInfo != null && resumeInfo.durationMs > 0L) {
                        Spacer(modifier = Modifier.height(5.dp))
                        LinearProgressIndicator(
                            progress = { resumeInfo.progressFraction },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                            modifier = Modifier
                                .fillMaxWidth(0.50f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }

                IconButton(onClick = { onItemMenuClick(item) }) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "File options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(
                color = hairlineColor,
                modifier = Modifier.padding(start = 82.dp)
            )
        }

        if (isLoadingMore) {
            item(key = "__loading_more__", contentType = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerGridView(
    items: List<FileItem>,
    selectedPaths: Set<String>,
    progressMap: Map<String, PlaybackResumeInfo>,
    readme: String,
    readmeExpanded: Boolean,
    onToggleReadme: () -> Unit,
    isLoadingMore: Boolean,
    onNearEnd: () -> Unit,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onItemMenuClick: (FileItem) -> Unit
) {
    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 8
        }
    }

    LaunchedEffect(nearEnd) {
        if (nearEnd) onNearEnd()
    }

    val hairlineColor = OpenListDesign.hairlineColor
    val cardShape = remember { RoundedCornerShape(16.dp) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        state = gridState,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 148.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (readme.isNotBlank()) {
            item(key = "__grid_readme__", span = { GridItemSpan(maxLineSpan) }, contentType = "readme") {
                ReadmeHeaderCard(
                    readme = readme,
                    expanded = readmeExpanded,
                    onToggle = onToggleReadme
                )
            }
        }

        items(
            items = items,
            key = { it.name },
            contentType = { if (it.isDir) "folder" else "file" }
        ) { item ->
            val isSelected = item.path in selectedPaths
            val resumeInfo = progressMap[item.path]

            Surface(
                shape = cardShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        hairlineColor
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .combinedClickable(
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongClick(item) }
                    )
            ) {
                Column {
                    GridFilePreviewHeader(
                        item = item,
                        isSelected = isSelected,
                        resumeInfo = resumeInfo,
                        onMenuClick = { onItemMenuClick(item) }
                    )

                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.listSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (isLoadingMore) {
            item(key = "__grid_loading__", span = { GridItemSpan(maxLineSpan) }, contentType = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            }
        }
    }
}

@Composable
private fun ReadmeHeaderCard(
    readme: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, OpenListDesign.hairlineColor),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "README",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = "Toggle readme"
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = OpenListDesign.hairlineColor)
                    Spacer(modifier = Modifier.height(10.dp))
                    MarkdownContent(markdown = readme)
                }
            }
        }
    }
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    currentConfig: com.openlist.android.domain.model.SortConfig,
    onUpdate: (com.openlist.android.domain.model.SortConfig) -> Unit,
    onDismiss: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val fields = listOf(
            SortField.NAME to "Name",
            SortField.SIZE to "Size",
            SortField.MODIFIED to "Modified Date",
            SortField.TYPE to "File Type"
        )
        fields.forEach { (field, label) ->
            val selected = currentConfig.field == field
            DropdownMenuItem(
                text = { Text(label) },
                trailingIcon = {
                    if (selected) {
                        Icon(
                            imageVector = if (currentConfig.ascending) {
                                Icons.Outlined.ArrowUpward
                            } else {
                                Icons.Outlined.ArrowDownward
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                onClick = {
                    val nextAsc = if (selected) !currentConfig.ascending else true
                    onUpdate(currentConfig.copy(field = field, ascending = nextAsc))
                    onDismiss()
                }
            )
        }
        HorizontalDivider(color = OpenListDesign.hairlineColor)
        DropdownMenuItem(
            text = { Text("Pin Folders on Top") },
            leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
            trailingIcon = {
                if (currentConfig.pinFoldersTop) {
                    Icon(
                        Icons.Outlined.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            },
            onClick = {
                onUpdate(currentConfig.copy(pinFoldersTop = !currentConfig.pinFoldersTop))
                onDismiss()
            }
        )
    }
}

@Composable
private fun BatchActionButton(
    icon: ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val color = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
