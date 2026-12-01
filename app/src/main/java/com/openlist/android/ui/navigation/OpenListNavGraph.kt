package com.openlist.android.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.openlist.android.R
import com.openlist.android.di.AppContainer
import com.openlist.android.domain.model.ServerStorageUsage
import com.openlist.android.ui.auth.AuthScreen
import com.openlist.android.ui.auth.AuthViewModel
import com.openlist.android.ui.components.BatchUploadBottomSheet
import com.openlist.android.ui.components.FloatingAudioMiniPlayerBar
import com.openlist.android.ui.components.MinimizedUploadFloatingPill
import com.openlist.android.ui.components.NowPlayingBottomSheet
import com.openlist.android.ui.explorer.ExplorerScreen
import com.openlist.android.ui.explorer.ExplorerViewModel
import com.openlist.android.ui.gallery.GalleryViewModel
import com.openlist.android.ui.gallery.GalleryViewerScreen
import com.openlist.android.ui.player.VideoPlayerActivity
import com.openlist.android.ui.settings.SettingsScreen
import com.openlist.android.ui.settings.SettingsViewModel
import com.openlist.android.ui.theme.OpenListDesign
import com.openlist.android.ui.transfers.TransfersScreen
import com.openlist.android.ui.transfers.TransfersViewModel
import com.openlist.android.ui.viewer.DocumentViewerScreen
import com.openlist.android.ui.viewer.DocumentViewerViewModel
import com.openlist.android.ui.viewer.PdfViewerScreen
import com.openlist.android.ui.viewer.PdfViewerViewModel
import kotlinx.coroutines.launch

object Routes {
    const val AUTH = "auth"
    const val AUTH_EDIT = "auth?profileId={profileId}"
    const val EXPLORER = "explorer"
    const val TRANSFERS = "transfers"
    const val TRANSFERS_TAB = "transfers?tab={tab}"
    const val SETTINGS = "settings"
    const val GALLERY = "gallery?dir={dir}&file={file}"
    const val DOCUMENT = "document?path={path}"
    const val PDF = "pdf?path={path}"

    fun authRoute(profileId: String? = null): String =
        if (profileId.isNullOrBlank()) AUTH else "auth?profileId=${Uri.encode(profileId)}"

    fun transfersRoute(tab: Int = 0): String = "transfers?tab=$tab"

    fun galleryRoute(dirPath: String, filePath: String): String =
        "gallery?dir=${Uri.encode(dirPath)}&file=${Uri.encode(filePath)}"

    fun documentRoute(filePath: String): String =
        "document?path=${Uri.encode(filePath)}"

    fun pdfRoute(filePath: String): String =
        "pdf?path=${Uri.encode(filePath)}"
}

@Composable
fun OpenListNavGraph(
    container: AppContainer,
    pendingSharedUris: List<Uri>,
    onConsumeSharedUris: () -> Unit,
    openTransfersTrigger: Int
) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val activeProfile by container.authRepository.activeProfileFlow.collectAsStateWithLifecycle()
    val allProfiles by container.authRepository.profilesFlow.collectAsStateWithLifecycle()
    val activeTransferCount by container.transferManager.activeTransferCountFlow.collectAsStateWithLifecycle()
    val batchUploadState by container.transferManager.batchUploadStateFlow.collectAsStateWithLifecycle()
    val audioState by container.audioPlayerController.uiState.collectAsStateWithLifecycle()
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle()

    var drawerNavigatePath by remember { mutableStateOf<String?>(null) }
    var storageUsage by remember { mutableStateOf<ServerStorageUsage?>(null) }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route.orEmpty()

    val pinnedFoldersForActive = remember(activeProfile, settings.pinnedFolders) {
        val srvId = activeProfile?.id ?: return@remember emptyList()
        settings.pinnedFolders.filter { it.serverId == srvId }
    }

    LaunchedEffect(activeProfile?.id, activeProfile?.token, activeProfile?.serverUrl) {
        storageUsage = if (activeProfile != null) {
            container.fileRepository.getServerStorageUsage()
        } else {
            null
        }
    }

    LaunchedEffect(activeProfile, currentRoute) {
        if (activeProfile == null && !currentRoute.startsWith(Routes.AUTH)) {
            navController.navigate(Routes.AUTH) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    LaunchedEffect(openTransfersTrigger) {
        if (openTransfersTrigger > 0 && activeProfile != null) {
            navController.navigate(Routes.transfersRoute(0)) {
                launchSingleTop = true
            }
        }
    }

    val drawerGesturesEnabled = currentRoute == Routes.EXPLORER ||
        currentRoute.startsWith(Routes.TRANSFERS) ||
        currentRoute == Routes.SETTINGS

    val startDestination = if (activeProfile != null) Routes.EXPLORER else Routes.AUTH

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerGesturesEnabled,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                drawerTonalElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_app_logo),
                            contentDescription = "OpenList Logo",
                            modifier = Modifier.size(46.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OpenList",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = activeProfile?.name ?: "No server connected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Server Storage Usage Indicator (gracefully hidden if non-admin or unavailable)
                    storageUsage?.takeIf { it.isAvailable }?.let { quota ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, OpenListDesign.hairlineColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Server Storage",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${(quota.usedFraction * 100f).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { quota.usedFraction },
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                                Text(
                                    text = quota.formattedSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = OpenListDesign.hairlineColor,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                        label = { Text("Files Explorer") },
                        selected = currentRoute == Routes.EXPLORER,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(Routes.EXPLORER) {
                                popUpTo(Routes.EXPLORER) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.SwapVert, contentDescription = null) },
                        label = { Text("Transfers & Tasks") },
                        badge = {
                            if (activeTransferCount > 0) {
                                Badge { Text(activeTransferCount.toString()) }
                            }
                        },
                        selected = currentRoute.startsWith(Routes.TRANSFERS),
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(Routes.transfersRoute(0)) {
                                launchSingleTop = true
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                        label = { Text("Settings") },
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(Routes.SETTINGS) {
                                launchSingleTop = true
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    // Pinned Quick Access Folders in Navigation Drawer
                    if (pinnedFoldersForActive.isNotEmpty()) {
                        HorizontalDivider(
                            color = OpenListDesign.hairlineColor,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                        Text(
                            text = "QUICK ACCESS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp)
                        )
                        pinnedFoldersForActive.forEach { pinned ->
                            NavigationDrawerItem(
                                icon = {
                                    Icon(
                                        Icons.Outlined.PushPin,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                label = {
                                    Column {
                                        Text(
                                            text = pinned.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = pinned.path,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                badge = {
                                    IconButton(
                                        onClick = {
                                            val srvId = activeProfile?.id ?: return@IconButton
                                            scope.launch {
                                                container.settingsRepository.unpinFolder(srvId, pinned.path)
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = "Unpin folder",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                },
                                selected = false,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    drawerNavigatePath = pinned.path
                                    navController.navigate(Routes.EXPLORER) {
                                        popUpTo(Routes.EXPLORER) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                        }
                    }

                    if (allProfiles.isNotEmpty()) {
                        HorizontalDivider(
                            color = OpenListDesign.hairlineColor,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                        Text(
                            text = "SERVERS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp)
                        )
                        allProfiles.forEach { srv ->
                            val isCurrent = srv.id == activeProfile?.id
                            NavigationDrawerItem(
                                icon = { Icon(Icons.Outlined.Storage, contentDescription = null) },
                                label = {
                                    Column {
                                        Text(
                                            text = srv.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = srv.normalizedServerUrl,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                badge = {
                                    if (isCurrent) {
                                        Icon(
                                            Icons.Outlined.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                selected = isCurrent,
                                onClick = {
                                    scope.launch {
                                        drawerState.close()
                                        container.authRepository.switchServer(srv.id)
                                        navController.navigate(Routes.EXPLORER) {
                                            popUpTo(Routes.EXPLORER) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                        label = { Text("Add OpenList Server") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(Routes.authRoute())
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = {
                    fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180))
                },
                exitTransition = {
                    fadeOut(tween(140))
                },
                popEnterTransition = {
                    fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180))
                },
                popExitTransition = {
                    fadeOut(tween(140))
                }
            ) {
                composable(
                    route = Routes.AUTH_EDIT,
                    arguments = listOf(
                        navArgument("profileId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val editId = backStackEntry.arguments?.getString("profileId")
                    val authVm: AuthViewModel = viewModel(
                        factory = AuthViewModel.factory(container.authRepository)
                    )
                    LaunchedEffect(editId) {
                        val target = allProfiles.firstOrNull { it.id == editId }
                        authVm.loadForEdit(target)
                    }
                    AuthScreen(
                        viewModel = authVm,
                        canNavigateBack = activeProfile != null && navController.previousBackStackEntry != null,
                        onBack = { navController.popBackStack() },
                        onConnected = {
                            navController.navigate(Routes.EXPLORER) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    )
                }

                composable(Routes.EXPLORER) {
                    val explorerVm: ExplorerViewModel = viewModel(
                        factory = ExplorerViewModel.factory(
                            authRepository = container.authRepository,
                            fileRepository = container.fileRepository,
                            playbackRepository = container.playbackRepository,
                            settingsRepository = container.settingsRepository,
                            transferManager = container.transferManager,
                            audioPlayerController = container.audioPlayerController
                        )
                    )
                    ExplorerScreen(
                        viewModel = explorerVm,
                        pendingSharedUris = pendingSharedUris,
                        onConsumeSharedUris = onConsumeSharedUris,
                        externalNavigatePath = drawerNavigatePath,
                        onConsumeExternalNavigatePath = { drawerNavigatePath = null },
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onAddServer = { navController.navigate(Routes.authRoute()) },
                        onNavigateTransfers = { initialTab ->
                            navController.navigate(Routes.transfersRoute(initialTab)) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateSettings = {
                            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                        },
                        onOpenVideoPlayer = { item ->
                            context.startActivity(
                                VideoPlayerActivity.createIntent(context, item.path)
                            )
                        },
                        onOpenImageGallery = { dirPath, filePath ->
                            navController.navigate(Routes.galleryRoute(dirPath, filePath))
                        },
                        onOpenDocumentViewer = { item ->
                            navController.navigate(Routes.documentRoute(item.path))
                        },
                        onOpenPdfViewer = { item ->
                            navController.navigate(Routes.pdfRoute(item.path))
                        }
                    )
                }

                composable(
                    route = Routes.TRANSFERS_TAB,
                    arguments = listOf(
                        navArgument("tab") {
                            type = NavType.IntType
                            defaultValue = 0
                        }
                    )
                ) { entry ->
                    val tabIndex = entry.arguments?.getInt("tab") ?: 0
                    val transfersVm: TransfersViewModel = viewModel(
                        factory = TransfersViewModel.factory(
                            transferManager = container.transferManager,
                            fileRepository = container.fileRepository
                        )
                    )
                    TransfersScreen(
                        viewModel = transfersVm,
                        initialTab = tabIndex,
                        onOpenDrawer = { scope.launch { drawerState.open() } }
                    )
                }

                composable(Routes.SETTINGS) {
                    val settingsVm: SettingsViewModel = viewModel(
                        factory = SettingsViewModel.factory(
                            context = context,
                            settingsRepository = container.settingsRepository,
                            authRepository = container.authRepository,
                            playbackRepository = container.playbackRepository
                        )
                    )
                    SettingsScreen(
                        viewModel = settingsVm,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onAddServer = { navController.navigate(Routes.authRoute()) },
                        onEditServer = { profile ->
                            navController.navigate(Routes.authRoute(profile.id))
                        }
                    )
                }

                composable(
                    route = Routes.GALLERY,
                    arguments = listOf(
                        navArgument("dir") { type = NavType.StringType },
                        navArgument("file") { type = NavType.StringType }
                    )
                ) { entry ->
                    val dirPath = entry.arguments?.getString("dir").orEmpty()
                    val filePath = entry.arguments?.getString("file").orEmpty()
                    val galleryVm: GalleryViewModel = viewModel(
                        key = "gallery_${dirPath}_$filePath",
                        factory = GalleryViewModel.factory(
                            directoryPath = dirPath,
                            initialFilePath = filePath,
                            sortConfig = settings.sortConfig,
                            fileRepository = container.fileRepository,
                            transferManager = container.transferManager
                        )
                    )
                    GalleryViewerScreen(
                        viewModel = galleryVm,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = Routes.DOCUMENT,
                    arguments = listOf(navArgument("path") { type = NavType.StringType })
                ) { entry ->
                    val path = entry.arguments?.getString("path").orEmpty()
                    val docVm: DocumentViewerViewModel = viewModel(
                        key = "doc_$path",
                        factory = DocumentViewerViewModel.factory(
                            filePath = path,
                            fileRepository = container.fileRepository,
                            transferManager = container.transferManager
                        )
                    )
                    DocumentViewerScreen(
                        viewModel = docVm,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = Routes.PDF,
                    arguments = listOf(navArgument("path") { type = NavType.StringType })
                ) { entry ->
                    val path = entry.arguments?.getString("path").orEmpty()
                    val pdfVm: PdfViewerViewModel = viewModel(
                        key = "pdf_$path",
                        factory = PdfViewerViewModel.factory(
                            filePath = path,
                            fileRepository = container.fileRepository,
                            transferManager = container.transferManager
                        )
                    )
                    PdfViewerScreen(
                        viewModel = pdfVm,
                        onBack = { navController.popBackStack() }
                    )
                }
            }

            // Show floating upload pill + audio mini-player on non-Explorer, non-Gallery screens
            if (currentRoute != Routes.EXPLORER &&
                !currentRoute.startsWith("gallery") &&
                !currentRoute.startsWith(Routes.AUTH)
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MinimizedUploadFloatingPill(
                        state = batchUploadState,
                        onExpand = container.transferManager::expandUploadPopup,
                        onDismissOrCancelAll = container.transferManager::dismissUploadPopup
                    )
                    FloatingAudioMiniPlayerBar(
                        state = audioState,
                        onExpand = { container.audioPlayerController.setNowPlayingSheetOpen(true) },
                        onTogglePlayPause = container.audioPlayerController::togglePlayPause,
                        onNext = container.audioPlayerController::skipNext,
                        onClose = container.audioPlayerController::stopAndDismiss
                    )
                }
            }

            // Global Expandable Batch Upload Queue Modal
            BatchUploadBottomSheet(
                state = batchUploadState,
                onMinimize = container.transferManager::minimizeUploadPopup,
                onDismissFinished = container.transferManager::dismissUploadPopup,
                onCancelTask = container.transferManager::cancelTask,
                onRetryTask = container.transferManager::resumeOrRetryTask,
                onCancelBatch = container.transferManager::cancelAllUploads
            )

            // Global Now Playing Audio Bottom Sheet
            if (audioState.isNowPlayingSheetOpen && audioState.currentTrack != null) {
                NowPlayingBottomSheet(
                    state = audioState,
                    onTogglePlayPause = container.audioPlayerController::togglePlayPause,
                    onPrevious = container.audioPlayerController::skipPrevious,
                    onNext = container.audioPlayerController::skipNext,
                    onSeekTo = container.audioPlayerController::seekTo,
                    onToggleShuffle = container.audioPlayerController::toggleShuffle,
                    onCycleRepeat = container.audioPlayerController::cycleRepeatMode,
                    onSelectQueueIndex = container.audioPlayerController::playQueueIndex,
                    onDismiss = { container.audioPlayerController.setNowPlayingSheetOpen(false) }
                )
            }
        }
    }
}
