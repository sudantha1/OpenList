package dev.openlist.android

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dev.openlist.android.data.cache.ServerProfileEntity
import dev.openlist.android.data.model.User
import dev.openlist.android.data.prefs.AppPreferences
import dev.openlist.android.player.music.FullScreenMusicPlayerOverlay
import dev.openlist.android.player.music.MusicMiniPlayerBar
import dev.openlist.android.player.photo.PhotoViewerItem
import dev.openlist.android.player.photo.PhotoViewerOverlay
import dev.openlist.android.player.text.TextPreviewDialog
import dev.openlist.android.ui.components.OpenListLaunchSplashOverlay
import dev.openlist.android.ui.screens.*
import dev.openlist.android.ui.theme.OpenListTheme
import kotlinx.coroutines.launch

private enum class MainTab(val label: String, val icon: ImageVector) {
    DRIVE("Drive", Icons.Rounded.Folder),
    MEDIA("Media", Icons.Rounded.VideoLibrary),
    TASKS("Tasks", Icons.Rounded.SwapVert),
    ADMIN("Manage", Icons.Rounded.AdminPanelSettings),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as OpenListApplication
        setContent {
            val appPrefs by app.prefsRepository.preferencesFlow.collectAsState(initial = AppPreferences())
            OpenListTheme(
                themeMode = appPrefs.themeMode,
                dynamicColor = appPrefs.dynamicColor,
                amoledDark = appPrefs.amoledDark,
            ) {
                OpenListRootApp(app = app, appPrefs = appPrefs)
            }
        }
    }
}

@Composable
private fun OpenListRootApp(
    app: OpenListApplication,
    appPrefs: AppPreferences,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val savedServers by app.database.serverProfileDao().observeAll().collectAsState(initial = emptyList())
    val musicState by app.musicController.state.collectAsState()

    var showLaunchSplash by remember { mutableStateOf(true) }
    var activeServer by remember { mutableStateOf<ServerProfileEntity?>(null) }
    var currentUser by remember { mutableStateOf<User?>(null) }
    var selectedTab by remember { mutableStateOf(MainTab.DRIVE) }

    // Built-in Overlays
    var photoViewerData by remember { mutableStateOf<Pair<List<PhotoViewerItem>, Int>?>(null) }
    var textPreviewData by remember { mutableStateOf<Triple<String, String?, Boolean>?>(null) }
    var textPreviewError by remember { mutableStateOf<String?>(null) }

    fun showToast(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short) }
    }

    fun activateServer(profile: ServerProfileEntity) {
        scope.launch {
            val updated = profile.copy(lastUsedAt = System.currentTimeMillis())
            app.database.serverProfileDao().upsert(updated)
            app.prefsRepository.setActiveServerId(updated.id)
            app.apiClient.configure(updated.id, updated.baseUrl, updated.token)
            activeServer = updated
            runCatching { app.apiClient.getMe() }
                .onSuccess { currentUser = it }
                .onFailure {
                    currentUser = User(username = updated.username, role = if (updated.isGuest) 1 else 0)
                }
        }
    }

    // Auto-reconnect last active server on launch
    LaunchedEffect(savedServers, appPrefs.activeServerId) {
        if (activeServer == null && savedServers.isNotEmpty()) {
            val target = savedServers.firstOrNull { it.id == appPrefs.activeServerId } ?: savedServers.first()
            activateServer(target)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val connectedServer = activeServer
        if (connectedServer == null) {
            AuthScreen(
                apiClient = app.apiClient,
                savedServers = savedServers,
                onConnectSuccess = { activateServer(it) },
                onDeleteServer = { id ->
                    scope.launch { app.database.serverProfileDao().delete(id) }
                },
            )
        } else {
            val visibleTabs = remember(currentUser) {
                if (currentUser?.isAdmin == true) MainTab.entries
                else listOf(MainTab.DRIVE, MainTab.MEDIA, MainTab.TASKS, MainTab.SETTINGS)
            }
            if (selectedTab !in visibleTabs) selectedTab = MainTab.DRIVE

            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    Column {
                        AnimatedVisibility(
                            visible = musicState.hasActiveTrack && !musicState.isExpanded,
                            enter = slideInVertically { it } + fadeIn(),
                            exit = slideOutVertically { it } + fadeOut(),
                        ) {
                            MusicMiniPlayerBar(state = musicState, controller = app.musicController)
                        }
                        NavigationBar {
                            visibleTabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = selectedTab == tab,
                                    onClick = { selectedTab = tab },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(bottom = innerPadding.calculateBottomPadding())) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                        },
                        label = "mainTabTransition",
                    ) { tab ->
                        when (tab) {
                            MainTab.DRIVE -> FileExplorerScreen(
                                apiClient = app.apiClient,
                                currentUser = currentUser,
                                appPrefs = appPrefs,
                                musicController = app.musicController,
                                onToggleGridView = { isGrid -> scope.launch { app.prefsRepository.setGridView(isGrid) } },
                                onChangeSort = { by, asc -> scope.launch { app.prefsRepository.setSort(by, asc) } },
                                onOpenPhotos = { items, idx -> photoViewerData = items to idx },
                                onOpenTextFile = { fileName, url ->
                                    textPreviewData = Triple(fileName, null, true)
                                    textPreviewError = null
                                    scope.launch {
                                        runCatching { app.apiClient.fetchTextContent(url) }
                                            .onSuccess { content -> textPreviewData = Triple(fileName, content, false) }
                                            .onFailure { err ->
                                                textPreviewError = err.message ?: "Failed to load file"
                                                textPreviewData = Triple(fileName, null, false)
                                            }
                                    }
                                },
                                onSnackbar = ::showToast,
                            )

                            MainTab.MEDIA -> MediaLibraryScreen(
                                apiClient = app.apiClient,
                                musicController = app.musicController,
                                onOpenPhotos = { items, idx -> photoViewerData = items to idx },
                                onSnackbar = ::showToast,
                            )

                            MainTab.TASKS -> TasksAndSharesScreen(
                                apiClient = app.apiClient,
                                onSnackbar = ::showToast,
                            )

                            MainTab.ADMIN -> AdminScreen(
                                apiClient = app.apiClient,
                                currentUser = currentUser,
                                onSnackbar = ::showToast,
                            )

                            MainTab.SETTINGS -> SettingsScreen(
                                apiClient = app.apiClient,
                                currentUser = currentUser,
                                serverName = connectedServer.name,
                                appPrefs = appPrefs,
                                prefsRepo = app.prefsRepository,
                                cacheManager = app.cacheManager,
                                onSwitchServer = {
                                    activeServer = null
                                    currentUser = null
                                },
                                onLogout = {
                                    scope.launch {
                                        app.apiClient.logout()
                                        app.database.serverProfileDao().delete(connectedServer.id)
                                        activeServer = null
                                        currentUser = null
                                        showToast("Signed out")
                                    }
                                },
                                onSnackbar = ::showToast,
                            )
                        }
                    }
                }
            }
        }

        // Built-in Full-Screen Photo Viewer
        photoViewerData?.let { (items, idx) ->
            PhotoViewerOverlay(
                items = items,
                initialIndex = idx,
                authToken = app.apiClient.token,
                onDismiss = { photoViewerData = null },
                onDownload = { photo ->
                    runCatching {
                        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        val req = DownloadManager.Request(Uri.parse(photo.url))
                            .setTitle(photo.name)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, photo.name)
                        if (app.apiClient.token.isNotBlank()) {
                            req.addRequestHeader("Authorization", app.apiClient.token)
                        }
                        dm.enqueue(req)
                        showToast("Downloading ${photo.name}")
                    }.onFailure { showToast("Download failed: ${it.message}") }
                },
                onShare = { photo ->
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, photo.name)
                        putExtra(Intent.EXTRA_TEXT, photo.url)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share ${photo.name}"))
                },
            )
        }

        // Built-in Text / Code Viewer
        textPreviewData?.let { (name, content, loading) ->
            TextPreviewDialog(
                fileName = name,
                content = content,
                isLoading = loading,
                error = textPreviewError,
                onDismiss = { textPreviewData = null },
            )
        }

        // Built-in Full-Screen Music Player Overlay
        FullScreenMusicPlayerOverlay(
            state = musicState,
            controller = app.musicController,
        )

        // Branded Smooth Launch Animation Overlay
        if (showLaunchSplash) {
            OpenListLaunchSplashOverlay(onFinished = { showLaunchSplash = false })
        }
    }
}
