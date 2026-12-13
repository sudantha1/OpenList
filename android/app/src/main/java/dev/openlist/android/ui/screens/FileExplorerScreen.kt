package dev.openlist.android.ui.screens

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.openlist.android.data.model.*
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.data.prefs.AppPreferences
import dev.openlist.android.data.prefs.FileSortBy
import dev.openlist.android.player.music.MusicPlayerController
import dev.openlist.android.player.music.MusicTrack
import dev.openlist.android.player.photo.PhotoViewerItem
import dev.openlist.android.player.video.VideoLaunchPayload
import dev.openlist.android.player.video.VideoPlayerLauncher
import dev.openlist.android.player.video.VideoQueueItem
import dev.openlist.android.player.video.VideoSubtitleSource
import dev.openlist.android.ui.theme.BrandAmber
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandEmerald
import dev.openlist.android.ui.theme.BrandIndigo
import dev.openlist.android.ui.theme.BrandRose
import dev.openlist.android.util.FormatUtils
import kotlinx.coroutines.launch

@Composable
fun FileExplorerScreen(
    apiClient: OpenListApiClient,
    currentUser: User?,
    appPrefs: AppPreferences,
    musicController: MusicPlayerController,
    onToggleGridView: (Boolean) -> Unit,
    onChangeSort: (FileSortBy, Boolean) -> Unit,
    onOpenPhotos: (List<PhotoViewerItem>, Int) -> Unit,
    onOpenTextFile: (String, String) -> Unit,
    onSnackbar: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var currentPath by remember { mutableStateOf("/") }
    var folderPassword by remember { mutableStateOf("") }
    var fsData by remember { mutableStateOf<FsListData?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Selection & Dialog States
    var selectedNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeItemSheet by remember { mutableStateOf<FsItem?>(null) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var showRenameDialogFor by remember { mutableStateOf<FsItem?>(null) }
    var showMoveCopyMode by remember { mutableStateOf<String?>(null) } // "move" or "copy"
    var showOfflineDownloadDialog by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showArchiveDialogFor by remember { mutableStateOf<FsItem?>(null) }
    var showShareDialogFor by remember { mutableStateOf<List<String>?>(null) }
    var uploadProgress by remember { mutableStateOf<Pair<String, Float>?>(null) }

    fun loadDirectory(path: String = currentPath, forceRefresh: Boolean = false) {
        scope.launch {
            if (forceRefresh) isRefreshing = true else isLoading = true
            errorMessage = null
            runCatching {
                apiClient.fsList(path = path, password = folderPassword, refresh = forceRefresh)
            }.onSuccess { data ->
                fsData = data
                selectedNames = emptySet()
            }.onFailure { err ->
                val msg = err.message ?: "Failed to load folder"
                if (msg.contains("password", ignoreCase = true)) {
                    showPasswordDialog = true
                }
                errorMessage = msg
            }
            isLoading = false
            isRefreshing = false
        }
    }

    LaunchedEffect(currentPath, apiClient.serverId) {
        loadDirectory(currentPath, forceRefresh = false)
    }

    BackHandler(enabled = selectedNames.isNotEmpty() || currentPath != "/") {
        if (selectedNames.isNotEmpty()) {
            selectedNames = emptySet()
        } else {
            currentPath = FormatUtils.parentPath(currentPath)
        }
    }

    // Upload file picker
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            var fileName = "upload_${System.currentTimeMillis()}"
            var fileSize = -1L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                    if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                }
            }
            val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val remotePath = FormatUtils.joinPath(currentPath, fileName)
            uploadProgress = fileName to 0f
            runCatching {
                apiClient.fsUploadStream(
                    contentResolver = context.contentResolver,
                    uri = uri,
                    remotePath = remotePath,
                    contentLength = fileSize,
                    mimeType = mimeType,
                ) { sent, total ->
                    val frac = if (total > 0L) (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                    uploadProgress = fileName to frac
                }
            }.onSuccess {
                onSnackbar("Uploaded $fileName")
                loadDirectory(currentPath, forceRefresh = true)
            }.onFailure { err ->
                onSnackbar("Upload failed: ${err.message}")
            }
            uploadProgress = null
        }
    }

    val sortedItems = remember(fsData, appPrefs.sortBy, appPrefs.sortAscending) {
        val raw = fsData?.content.orEmpty()
        val comparator = when (appPrefs.sortBy) {
            FileSortBy.NAME -> compareBy<FsItem> { it.name.lowercase() }
            FileSortBy.SIZE -> compareBy<FsItem> { it.size }
            FileSortBy.MODIFIED -> compareBy<FsItem> { it.modified }
            FileSortBy.TYPE -> compareBy<FsItem> { it.extension }
        }
        val ordered = if (appPrefs.sortAscending) raw.sortedWith(comparator) else raw.sortedWith(comparator.reversed())
        ordered.sortedByDescending { it.isDir }
    }

    fun launchVideoInNextPlayer(clickedVideo: FsItem) {
        val folderVideos = sortedItems.filter { it.isVideo }
        val folderSubs = sortedItems.filter { it.isSubtitle }
        val startIdx = folderVideos.indexOfFirst { it.name == clickedVideo.name }.coerceAtLeast(0)

        val queue = folderVideos.map { v ->
            val vPath = FormatUtils.joinPath(currentPath, v.name)
            val baseName = v.name.substringBeforeLast('.')
            val matchedSubs = folderSubs
                .filter { it.name.startsWith(baseName, ignoreCase = true) }
                .map { s ->
                    val sPath = FormatUtils.joinPath(currentPath, s.name)
                    VideoSubtitleSource(
                        uri = apiClient.buildDownloadUrl(sPath, s.sign),
                        label = s.name,
                    )
                }
            VideoQueueItem(
                title = v.name,
                remotePath = vPath,
                streamUrl = apiClient.buildDownloadUrl(vPath, v.sign),
                fallbackProxyUrl = apiClient.buildDownloadUrl(vPath, v.sign, proxy = true),
                thumbUrl = v.thumb,
                sizeBytes = v.size,
                subtitles = matchedSubs,
            )
        }

        VideoPlayerLauncher.launch(
            context = context,
            payload = VideoLaunchPayload(
                serverId = apiClient.serverId,
                authToken = apiClient.token,
                items = queue,
                startIndex = startIdx,
                headers = apiClient.authHeaders(),
            ),
        )
    }

    fun launchAudioInMusicPlayer(clickedAudio: FsItem) {
        val audios = sortedItems.filter { it.isAudio }
        val startIdx = audios.indexOfFirst { it.name == clickedAudio.name }.coerceAtLeast(0)
        val tracks = audios.map { a ->
            val aPath = FormatUtils.joinPath(currentPath, a.name)
            MusicTrack(
                id = aPath,
                title = a.name.substringBeforeLast('.'),
                artist = currentPath.trim('/').ifBlank { "OpenList" },
                streamUrl = apiClient.buildDownloadUrl(aPath, a.sign),
                artworkUrl = a.thumb,
                remotePath = aPath,
                sizeBytes = a.size,
            )
        }
        musicController.playTracks(tracks, startIdx, apiClient.token, expand = true)
    }

    fun openPhotoGallery(clickedImage: FsItem) {
        val images = sortedItems.filter { it.isImage }
        val startIdx = images.indexOfFirst { it.name == clickedImage.name }.coerceAtLeast(0)
        val viewerItems = images.map { img ->
            val p = FormatUtils.joinPath(currentPath, img.name)
            PhotoViewerItem(
                name = img.name,
                remotePath = p,
                url = apiClient.buildDownloadUrl(p, img.sign),
                thumbUrl = img.thumb,
                sizeBytes = img.size,
                modified = img.modified,
            )
        }
        onOpenPhotos(viewerItems, startIdx)
    }

    fun enqueueSystemDownload(item: FsItem) {
        val path = FormatUtils.joinPath(currentPath, item.name)
        val url = apiClient.buildDownloadUrl(path, item.sign)
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(item.name)
                .setDescription("Downloading from OpenList")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, item.name)
            if (apiClient.token.isNotBlank()) {
                req.addRequestHeader("Authorization", apiClient.token)
            }
            dm.enqueue(req)
            onSnackbar("Downloading ${item.name}...")
        }.onFailure { err ->
            onSnackbar("Download error: ${err.message}")
        }
    }

    fun handleItemClick(item: FsItem) {
        if (selectedNames.isNotEmpty()) {
            selectedNames = if (item.name in selectedNames) selectedNames - item.name else selectedNames + item.name
            return
        }
        when {
            item.isDir -> currentPath = FormatUtils.joinPath(currentPath, item.name)
            item.isVideo -> launchVideoInNextPlayer(item)
            item.isAudio -> launchAudioInMusicPlayer(item)
            item.isImage -> openPhotoGallery(item)
            item.isText -> {
                val p = FormatUtils.joinPath(currentPath, item.name)
                onOpenTextFile(item.name, apiClient.buildDownloadUrl(p, item.sign))
            }
            item.isArchive -> showArchiveDialogFor = item
            else -> activeItemSheet = item
        }
    }

    Scaffold(
        topBar = {
            if (selectedNames.isNotEmpty()) {
                TopAppBar(
                    title = { Text("${selectedNames.size} selected", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { selectedNames = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { showMoveCopyMode = "move" }) {
                            Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move")
                        }
                        IconButton(onClick = { showMoveCopyMode = "copy" }) {
                            Icon(Icons.Rounded.FileCopy, contentDescription = "Copy")
                        }
                        IconButton(onClick = {
                            val paths = selectedNames.map { FormatUtils.joinPath(currentPath, it) }
                            showShareDialogFor = paths
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share")
                        }
                        IconButton(onClick = {
                            val toDelete = selectedNames.toList()
                            scope.launch {
                                runCatching { apiClient.fsRemove(currentPath, toDelete) }
                                    .onSuccess {
                                        onSnackbar("Deleted ${toDelete.size} item(s)")
                                        loadDirectory(currentPath, forceRefresh = true)
                                    }
                                    .onFailure { onSnackbar("Delete failed: ${it.message}") }
                            }
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = BrandRose)
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = currentPath.trimEnd('/').substringAfterLast('/').ifBlank { "OpenList Drive" },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${sortedItems.size} items${fsData?.provider?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        if (currentPath != "/") {
                            IconButton(onClick = { currentPath = FormatUtils.parentPath(currentPath) }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up")
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showSearchSheet = true }) {
                            Icon(Icons.Rounded.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { onToggleGridView(!appPrefs.isGridView) }) {
                            Icon(
                                if (appPrefs.isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = "Toggle Layout",
                            )
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.Rounded.Sort, contentDescription = "Sort")
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                FileSortBy.entries.forEach { sort ->
                                    DropdownMenuItem(
                                        text = { Text("Sort by ${sort.name.lowercase().replaceFirstChar { it.uppercase() }}") },
                                        trailingIcon = {
                                            if (appPrefs.sortBy == sort) {
                                                Icon(
                                                    if (appPrefs.sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        },
                                        onClick = {
                                            val asc = if (appPrefs.sortBy == sort) !appPrefs.sortAscending else true
                                            onChangeSort(sort, asc)
                                            showSortMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (currentUser?.canWrite == true || currentUser?.canAddOfflineDownload == true || fsData?.write == true) {
                Box {
                    FloatingActionButton(
                        onClick = { showCreateMenu = true },
                        containerColor = BrandIndigo,
                        contentColor = Color.White,
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Actions")
                    }
                    DropdownMenu(expanded = showCreateMenu, onDismissRequest = { showCreateMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("New Folder") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
                            onClick = {
                                showCreateMenu = false
                                showMkdirDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Upload File") },
                            leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null) },
                            onClick = {
                                showCreateMenu = false
                                uploadPicker.launch(arrayOf("*/*"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Offline Download (Aria2 / qBit / etc.)") },
                            leadingIcon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null) },
                            onClick = {
                                showCreateMenu = false
                                showOfflineDownloadDialog = true
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Smooth Breadcrumb Bar
            BreadcrumbBar(
                currentPath = currentPath,
                onNavigate = { currentPath = it },
            )

            // Active Upload Progress Banner
            AnimatedVisibility(visible = uploadProgress != null) {
                uploadProgress?.let { (name, progress) ->
                    Surface(
                        color = BrandIndigo.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Uploading $name (${(progress * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            // Folder Header Note if present
            if (!fsData?.header.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = fsData?.header.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { loadDirectory(currentPath, forceRefresh = true) },
                modifier = Modifier.weight(1f),
            ) {
                when {
                    isLoading && fsData == null -> FileShimmerList()
                    errorMessage != null && sortedItems.isEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(56.dp), tint = BrandRose)
                            Spacer(Modifier.height(12.dp))
                            Text(errorMessage.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { loadDirectory(currentPath, forceRefresh = true) }) { Text("Retry") }
                        }
                    }
                    sortedItems.isEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            Text("This folder is empty", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    else -> {
                        AnimatedContent(targetState = appPrefs.isGridView, label = "layoutToggle") { isGrid ->
                            if (isGrid) {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 152.dp),
                                    contentPadding = PaddingValues(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    items(sortedItems, key = { "${currentPath}/${it.name}" }) { item ->
                                        FileGridCard(
                                            item = item,
                                            selected = item.name in selectedNames,
                                            onClick = { handleItemClick(item) },
                                            onLongClick = { selectedNames = selectedNames + item.name },
                                            onMoreClick = { activeItemSheet = item },
                                            modifier = Modifier.animateItem(),
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    items(sortedItems, key = { "${currentPath}/${it.name}" }) { item ->
                                        FileListRow(
                                            item = item,
                                            selected = item.name in selectedNames,
                                            onClick = { handleItemClick(item) },
                                            onLongClick = { selectedNames = selectedNames + item.name },
                                            onMoreClick = { activeItemSheet = item },
                                            modifier = Modifier.animateItem(),
                                        )
                                    }
                                    if (!fsData?.readme.isNullOrBlank()) {
                                        item(key = "readme_footer") {
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                shape = RoundedCornerShape(16.dp),
                                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 72.dp),
                                            ) {
                                                Column(modifier = Modifier.padding(14.dp)) {
                                                    Text("README", style = MaterialTheme.typography.labelLarge, color = BrandCyan)
                                                    Spacer(Modifier.height(6.dp))
                                                    Text(fsData?.readme.orEmpty(), style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ==================== FILE DETAIL & ACTIONS BOTTOM SHEET ====================
    activeItemSheet?.let { item ->
        val fullPath = FormatUtils.joinPath(currentPath, item.name)
        val directUrl = apiClient.buildDownloadUrl(fullPath, item.sign)
        ModalBottomSheet(onDismissRequest = { activeItemSheet = null }) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    text = "${if (item.isDir) "Folder" else FormatUtils.formatBytes(item.size)} • ${FormatUtils.formatIsoDateShort(item.modified)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))

                // Prominent Primary Play / View CTA
                when {
                    item.isVideo -> {
                        Button(
                            onClick = {
                                activeItemSheet = null
                                launchVideoInNextPlayer(item)
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Play Video (NextPlayer Engine)", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    item.isAudio -> {
                        Button(
                            onClick = {
                                activeItemSheet = null
                                launchAudioInMusicPlayer(item)
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Play in Music Player", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    item.isImage -> {
                        Button(
                            onClick = {
                                activeItemSheet = null
                                openPhotoGallery(item)
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.Photo, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Open in Photo Viewer", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }

                if (!item.isDir) {
                    ActionSheetRow(Icons.Rounded.Download, "Download to Device") {
                        activeItemSheet = null
                        enqueueSystemDownload(item)
                    }
                    ActionSheetRow(Icons.Rounded.Link, "Copy Direct Link") {
                        clipboard.setText(AnnotatedString(directUrl))
                        activeItemSheet = null
                        onSnackbar("Direct link copied")
                    }
                }
                if (item.isArchive) {
                    ActionSheetRow(Icons.Rounded.FolderZip, "Inspect / Extract Archive") {
                        activeItemSheet = null
                        showArchiveDialogFor = item
                    }
                }
                if (currentUser?.canShare == true) {
                    ActionSheetRow(Icons.Rounded.Share, "Create Share Link") {
                        activeItemSheet = null
                        showShareDialogFor = listOf(fullPath)
                    }
                }
                if (currentUser?.canRename == true) {
                    ActionSheetRow(Icons.Rounded.Edit, "Rename") {
                        activeItemSheet = null
                        showRenameDialogFor = item
                    }
                }
                if (currentUser?.canMove == true) {
                    ActionSheetRow(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to...") {
                        activeItemSheet = null
                        selectedNames = setOf(item.name)
                        showMoveCopyMode = "move"
                    }
                }
                if (currentUser?.canCopy == true) {
                    ActionSheetRow(Icons.Rounded.FileCopy, "Copy to...") {
                        activeItemSheet = null
                        selectedNames = setOf(item.name)
                        showMoveCopyMode = "copy"
                    }
                }
                if (currentUser?.canRemove == true) {
                    ActionSheetRow(Icons.Rounded.Delete, "Delete", tint = BrandRose) {
                        activeItemSheet = null
                        scope.launch {
                            runCatching { apiClient.fsRemove(currentPath, listOf(item.name)) }
                                .onSuccess {
                                    onSnackbar("Deleted ${item.name}")
                                    loadDirectory(currentPath, forceRefresh = true)
                                }
                                .onFailure { onSnackbar("Delete failed: ${it.message}") }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // ==================== DIALOGS ====================
    if (showMkdirDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showMkdirDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder name") }, singleLine = true)
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMkdirDialog = false
                        scope.launch {
                            runCatching { apiClient.fsMkdir(FormatUtils.joinPath(currentPath, name.trim())) }
                                .onSuccess {
                                    onSnackbar("Created folder $name")
                                    loadDirectory(currentPath, forceRefresh = true)
                                }
                                .onFailure { onSnackbar("Error: ${it.message}") }
                        }
                    },
                    enabled = name.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showMkdirDialog = false }) { Text("Cancel") } },
        )
    }

    showRenameDialogFor?.let { item ->
        var newName by remember(item) { mutableStateOf(item.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialogFor = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("New name") }, singleLine = true)
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRenameDialogFor = null
                        scope.launch {
                            runCatching { apiClient.fsRename(FormatUtils.joinPath(currentPath, item.name), newName.trim()) }
                                .onSuccess {
                                    onSnackbar("Renamed to $newName")
                                    loadDirectory(currentPath, forceRefresh = true)
                                }
                                .onFailure { onSnackbar("Rename failed: ${it.message}") }
                        }
                    },
                    enabled = newName.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialogFor = null }) { Text("Cancel") } },
        )
    }

    showMoveCopyMode?.let { mode ->
        var destDir by remember { mutableStateOf(currentPath) }
        val names = selectedNames.toList()
        AlertDialog(
            onDismissRequest = { showMoveCopyMode = null },
            title = { Text(if (mode == "move") "Move ${names.size} item(s)" else "Copy ${names.size} item(s)") },
            text = {
                OutlinedTextField(value = destDir, onValueChange = { destDir = it }, label = { Text("Destination folder path") }, singleLine = true)
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMoveCopyMode = null
                        scope.launch {
                            runCatching {
                                if (mode == "move") apiClient.fsMove(currentPath, destDir.trim(), names)
                                else apiClient.fsCopy(currentPath, destDir.trim(), names)
                            }.onSuccess {
                                onSnackbar("${mode.replaceFirstChar { it.uppercase() }} task submitted")
                                selectedNames = emptySet()
                                loadDirectory(currentPath, forceRefresh = true)
                            }.onFailure { onSnackbar("Failed: ${it.message}") }
                        }
                    },
                ) { Text(mode.replaceFirstChar { it.uppercase() }) }
            },
            dismissButton = { TextButton(onClick = { showMoveCopyMode = null }) { Text("Cancel") } },
        )
    }

    if (showOfflineDownloadDialog) {
        var urlsText by remember { mutableStateOf("") }
        var tools by remember { mutableStateOf<List<String>>(emptyList()) }
        var selectedTool by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            tools = apiClient.getOfflineDownloadTools(currentPath)
            selectedTool = tools.firstOrNull().orEmpty()
        }
        AlertDialog(
            onDismissRequest = { showOfflineDownloadDialog = false },
            title = { Text("Add Offline Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = urlsText,
                        onValueChange = { urlsText = it },
                        label = { Text("URLs / Magnet links (one per line)") },
                        minLines = 3,
                        maxLines = 5,
                    )
                    if (tools.isNotEmpty()) {
                        Text("Download Tool:", style = MaterialTheme.typography.labelMedium)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tools.forEach { t ->
                                FilterChip(selected = selectedTool == t, onClick = { selectedTool = t }, label = { Text(t) })
                            }
                        }
                    } else {
                        Text("No offline download tools configured on server", style = MaterialTheme.typography.bodySmall, color = BrandAmber)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val urls = urlsText.lines().map { it.trim() }.filter { it.isNotBlank() }
                        showOfflineDownloadDialog = false
                        scope.launch {
                            runCatching { apiClient.fsAddOfflineDownload(urls, currentPath, selectedTool) }
                                .onSuccess { onSnackbar("Added ${urls.size} offline download(s)") }
                                .onFailure { onSnackbar("Error: ${it.message}") }
                        }
                    },
                    enabled = urlsText.isNotBlank() && selectedTool.isNotBlank(),
                ) { Text("Start") }
            },
            dismissButton = { TextButton(onClick = { showOfflineDownloadDialog = false }) { Text("Cancel") } },
        )
    }

    if (showPasswordDialog) {
        var pwd by remember { mutableStateOf(folderPassword) }
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            title = { Text("Folder Password Required") },
            text = {
                OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text("Password") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    folderPassword = pwd
                    showPasswordDialog = false
                    loadDirectory(currentPath, forceRefresh = true)
                }) { Text("Unlock") }
            },
            dismissButton = { TextButton(onClick = { showPasswordDialog = false }) { Text("Cancel") } },
        )
    }

    showShareDialogFor?.let { paths ->
        var pwd by remember { mutableStateOf("") }
        var remark by remember { mutableStateOf("") }
        var maxViews by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showShareDialogFor = null },
            title = { Text("Create Share Link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${paths.size} item(s) selected", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text("Password (optional)") }, singleLine = true)
                    OutlinedTextField(value = maxViews, onValueChange = { maxViews = it }, label = { Text("Max accesses (0 = unlimited)") }, singleLine = true)
                    OutlinedTextField(value = remark, onValueChange = { remark = it }, label = { Text("Remark (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    showShareDialogFor = null
                    scope.launch {
                        runCatching {
                            apiClient.createShare(
                                files = paths,
                                pwd = pwd.trim(),
                                maxAccessed = maxViews.toIntOrNull() ?: 0,
                                remark = remark.trim(),
                            )
                        }.onSuccess { share ->
                            val url = apiClient.buildShareUrl(share.id)
                            clipboard.setText(AnnotatedString(url))
                            onSnackbar("Share created & copied: $url")
                        }.onFailure { onSnackbar("Share failed: ${it.message}") }
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showShareDialogFor = null }) { Text("Cancel") } },
        )
    }

    showArchiveDialogFor?.let { archiveItem ->
        var archivePass by remember { mutableStateOf("") }
        var meta by remember { mutableStateOf<ArchiveMetaData?>(null) }
        var loadingMeta by remember { mutableStateOf(true) }
        val archivePath = FormatUtils.joinPath(currentPath, archiveItem.name)

        LaunchedEffect(archiveItem) {
            runCatching { apiClient.fsArchiveMeta(archivePath, folderPassword, archivePass) }
                .onSuccess { meta = it }
            loadingMeta = false
        }

        AlertDialog(
            onDismissRequest = { showArchiveDialogFor = null },
            title = { Text("Archive: ${archiveItem.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (loadingMeta) {
                        CircularProgressIndicator()
                    } else {
                        Text("${meta?.content?.size ?: 0} top-level entries", style = MaterialTheme.typography.bodySmall)
                        meta?.content?.take(8)?.forEach { node ->
                            Text("• ${node.name} (${FormatUtils.formatBytes(node.size)})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    OutlinedTextField(
                        value = archivePass,
                        onValueChange = { archivePass = it },
                        label = { Text("Archive Password (if encrypted)") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showArchiveDialogFor = null
                    scope.launch {
                        runCatching {
                            apiClient.fsArchiveDecompress(
                                srcDir = currentPath,
                                dstDir = currentPath,
                                names = listOf(archiveItem.name),
                                archivePass = archivePass,
                            )
                        }.onSuccess { onSnackbar("Extraction task started") }
                            .onFailure { onSnackbar("Extract failed: ${it.message}") }
                    }
                }) { Text("Extract Here") }
            },
            dismissButton = { TextButton(onClick = { showArchiveDialogFor = null }) { Text("Close") } },
        )
    }

    if (showSearchSheet) {
        GlobalSearchSheet(
            apiClient = apiClient,
            currentPath = currentPath,
            onDismiss = { showSearchSheet = false },
            onSelectResult = { res ->
                showSearchSheet = false
                if (res.isDir) {
                    currentPath = res.fullPath
                } else {
                    currentPath = res.parent.ifBlank { "/" }
                }
            },
        )
    }
}

@Composable
private fun BreadcrumbBar(currentPath: String, onNavigate: (String) -> Unit) {
    val segments = remember(currentPath) {
        currentPath.trim('/').split('/').filter { it.isNotBlank() }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AssistChip(
            onClick = { onNavigate("/") },
            label = { Text("Home") },
            leadingIcon = { Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(16.dp)) },
        )
        segments.forEachIndexed { idx, seg ->
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            val target = "/" + segments.take(idx + 1).joinToString("/")
            AssistChip(
                onClick = { onNavigate(target) },
                label = { Text(seg, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun FileListRow(
    item: FsItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (selected) BrandIndigo.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainer
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        color = bgColor,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FileThumbnailBox(item = item, sizeDp = 48)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (item.isDir) "Folder" else FormatUtils.formatBytes(item.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (item.modified.isNotBlank()) {
                        Text(
                            text = FormatUtils.formatIsoDateShort(item.modified),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (item.isVideo) {
                        Surface(color = BrandIndigo.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                            Text(
                                "PLAY",
                                color = BrandCyan,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onMoreClick) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Options")
            }
        }
    }
}

@Composable
private fun FileGridCard(
    item: FsItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        color = if (selected) BrandIndigo.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (item.thumb.isNotBlank()) {
                    AsyncImage(
                        model = item.thumb,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    val (icon, color) = fileIconAndTint(item)
                    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(44.dp))
                }
                if (item.isVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
                    }
                }
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.align(Alignment.TopEnd).size(30.dp),
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More", modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (item.isDir) "Folder" else FormatUtils.formatBytes(item.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun FileThumbnailBox(item: FsItem, sizeDp: Int = 46) {
    val (icon, tint) = fileIconAndTint(item)
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        if (item.thumb.isNotBlank()) {
            AsyncImage(
                model = item.thumb,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((sizeDp * 0.56f).dp))
        }
    }
}

fun fileIconAndTint(item: FsItem) = when {
    item.isDir -> Icons.Rounded.Folder to BrandAmber
    item.isVideo -> Icons.Rounded.Movie to BrandIndigo
    item.isAudio -> Icons.Rounded.MusicNote to BrandCyan
    item.isImage -> Icons.Rounded.Image to BrandEmerald
    item.isArchive -> Icons.Rounded.FolderZip to Color(0xFFA855F7)
    item.isText -> Icons.Rounded.Description to Color(0xFF60A5FA)
    else -> Icons.Rounded.InsertDriveFile to Color(0xFF94A3B8)
}

@Composable
private fun ActionSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Text(title, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

@Composable
private fun FileShimmerList() {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "shimmerAlpha",
    )
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(10) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)),
            )
        }
    }
}

@Composable
private fun GlobalSearchSheet(
    apiClient: OpenListApiClient,
    currentPath: String,
    onDismiss: () -> Unit,
    onSelectResult: (FsSearchItem) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var scopeFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Folders, 2=Files
    var results by remember { mutableStateOf<List<FsSearchItem>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Search OpenList", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Keywords") },
                trailingIcon = {
                    IconButton(onClick = {
                        if (query.isBlank()) return@IconButton
                        scope.launch {
                            searching = true
                            error = null
                            runCatching { apiClient.fsSearch(parent = "/", keywords = query.trim(), scope = scopeFilter) }
                                .onSuccess { results = it.content.orEmpty() }
                                .onFailure { error = it.message }
                            searching = false
                        }
                    }) {
                        Icon(Icons.Rounded.Search, contentDescription = "Go")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "All", 1 to "Folders", 2 to "Files").forEach { (id, label) ->
                    FilterChip(selected = scopeFilter == id, onClick = { scopeFilter = id }, label = { Text(label) })
                }
            }
            Spacer(Modifier.height(10.dp))
            if (searching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (error != null) {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(results) { res ->
                    ListItem(
                        headlineContent = { Text(res.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${res.parent} • ${FormatUtils.formatBytes(res.size)}") },
                        leadingContent = {
                            Icon(
                                if (res.isDir) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                contentDescription = null,
                                tint = if (res.isDir) BrandAmber else BrandCyan,
                            )
                        },
                        modifier = Modifier.combinedClickable(onClick = { onSelectResult(res) }),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
