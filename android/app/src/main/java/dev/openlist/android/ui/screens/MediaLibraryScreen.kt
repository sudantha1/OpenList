package dev.openlist.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.openlist.android.data.model.MediaAlbum
import dev.openlist.android.data.model.MediaItem
import dev.openlist.android.data.model.MediaStatus
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.player.music.MusicPlayerController
import dev.openlist.android.player.music.MusicTrack
import dev.openlist.android.player.photo.PhotoViewerItem
import dev.openlist.android.player.video.VideoLaunchPayload
import dev.openlist.android.player.video.VideoPlayerLauncher
import dev.openlist.android.player.video.VideoQueueItem
import dev.openlist.android.ui.theme.BrandCyan
import dev.openlist.android.ui.theme.BrandIndigo
import kotlinx.coroutines.launch

@Composable
fun MediaLibraryScreen(
    apiClient: OpenListApiClient,
    musicController: MusicPlayerController,
    onOpenPhotos: (List<PhotoViewerItem>, Int) -> Unit,
    onSnackbar: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf<MediaStatus?>(null) }
    var selectedTab by remember { mutableStateOf("video") }
    var resumeItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var mediaItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var albums by remember { mutableStateOf<List<MediaAlbum>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var keyword by remember { mutableStateOf("") }

    fun loadData(type: String = selectedTab) {
        scope.launch {
            isLoading = true
            val st = apiClient.getMediaStatus()
            status = st
            if (st.enabled) {
                resumeItems = apiClient.listMediaResume(type, limit = 15)
                runCatching {
                    when (type) {
                        "favorites" -> mediaItems = apiClient.listMediaFavorites().content.orEmpty()
                        "albums" -> albums = apiClient.listMediaAlbums(keyword = keyword).content.orEmpty()
                        else -> mediaItems = apiClient.listMedia(type, keyword = keyword).content.orEmpty()
                    }
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(selectedTab, apiClient.serverId) { loadData(selectedTab) }

    fun openMediaItem(item: MediaItem) {
        scope.launch {
            runCatching {
                val streamData = apiClient.getMediaStreamUrl(item.path)
                val fullUrl = if (streamData.url.startsWith("http")) streamData.url else "${apiClient.baseUrl}${streamData.url}"
                when (item.mediaType) {
                    "video" -> {
                        VideoPlayerLauncher.launch(
                            context,
                            VideoLaunchPayload(
                                serverId = apiClient.serverId,
                                authToken = apiClient.token,
                                items = listOf(
                                    VideoQueueItem(
                                        title = item.displayTitle,
                                        remotePath = item.path,
                                        streamUrl = fullUrl,
                                        thumbUrl = apiClient.buildMediaCoverUrl(item.cover),
                                        sizeBytes = item.size,
                                        mediaItemId = item.id,
                                    ),
                                ),
                            ),
                        )
                    }
                    "music" -> {
                        musicController.playTracks(
                            tracks = listOf(
                                MusicTrack(
                                    id = item.path,
                                    title = item.displayTitle,
                                    artist = item.albumArtist.ifBlank { item.authors.ifBlank { "OpenList" } },
                                    album = item.albumName,
                                    streamUrl = fullUrl,
                                    artworkUrl = apiClient.buildMediaCoverUrl(item.cover),
                                    remotePath = item.path,
                                    sizeBytes = item.size,
                                ),
                            ),
                            startIndex = 0,
                            authToken = apiClient.token,
                        )
                    }
                    "image" -> {
                        onOpenPhotos(
                            listOf(
                                PhotoViewerItem(
                                    name = item.displayTitle,
                                    remotePath = item.path,
                                    url = fullUrl,
                                    thumbUrl = apiClient.buildMediaCoverUrl(item.cover),
                                    sizeBytes = item.size,
                                ),
                            ),
                            0,
                        )
                    }
                    else -> onSnackbar("Opened ${item.displayTitle}")
                }
            }.onFailure { onSnackbar("Stream error: ${it.message}") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Media Library", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { loadData(selectedTab) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (status?.enabled == false && !isLoading) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(64.dp), tint = BrandCyan)
                    Spacer(Modifier.height(12.dp))
                    Text("Media Library is disabled on server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Enable it from Admin → Media Library in this app, or browse files directly from the Drive tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Scaffold
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tabs = listOf(
                    "video" to "Videos",
                    "music" to "Music",
                    "albums" to "Albums",
                    "image" to "Photos",
                    "favorites" to "Favorites",
                )
                items(tabs) { (key, label) ->
                    FilterChip(
                        selected = selectedTab == key,
                        onClick = { selectedTab = key },
                        label = { Text(label) },
                    )
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (selectedTab == "albums") {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(albums) { album ->
                        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp))
                                        .background(BrandIndigo.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (album.cover.isNotBlank()) {
                                        AsyncImage(
                                            model = apiClient.buildMediaCoverUrl(album.cover),
                                            contentDescription = album.albumName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(48.dp), tint = BrandCyan)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(album.albumName.ifBlank { "Unknown Album" }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                Text("${album.albumArtist} • ${album.trackCount} tracks", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (resumeItems.isNotEmpty() && selectedTab != "favorites") {
                        item {
                            Text("Continue Watching / Listening", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(resumeItems) { item ->
                                    MediaPosterCard(
                                        item = item,
                                        coverUrl = apiClient.buildMediaCoverUrl(item.cover),
                                        onClick = { openMediaItem(item) },
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "${selectedTab.replaceFirstChar { it.uppercase() }} (${mediaItems.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    items(mediaItems, key = { it.id }) { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { openMediaItem(item) },
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                                        .background(BrandIndigo.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val cover = apiClient.buildMediaCoverUrl(item.cover)
                                    if (cover.isNotBlank()) {
                                        AsyncImage(model = cover, contentDescription = item.displayTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    } else {
                                        Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = BrandCyan)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.displayTitle, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOf(item.genre, item.releaseDate, if (item.rating > 0) "★ ${"%.1f".format(item.rating)}" else "")
                                            .filter { it.isNotBlank() }
                                            .joinToString(" • ")
                                            .ifBlank { item.path },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { openMediaItem(item) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = BrandCyan)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaPosterCard(item: MediaItem, coverUrl: String, onClick: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.width(140.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column {
            Box(
                modifier = Modifier.fillMaxWidth().height(100.dp).background(Color(0xFF15203E)),
                contentAlignment = Alignment.Center,
            ) {
                if (coverUrl.isNotBlank()) {
                    AsyncImage(model = coverUrl, contentDescription = item.displayTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(36.dp))
                }
            }
            Text(
                item.displayTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}
