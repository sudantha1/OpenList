package com.openlist.android.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String) {
    DARK("Obsidian Dark"),
    AMOLED("True Black (AMOLED)"),
    SYSTEM("System Default"),
    LIGHT("Minimalist Light")
}

@Serializable
enum class VideoPlayerMode(val label: String) {
    BUILT_IN("Built-in ExoPlayer"),
    ALWAYS_ASK("Always Ask"),
    EXTERNAL("External Player")
}

@Immutable
@Serializable
data class PinnedFolder(
    val serverId: String,
    val name: String,
    val path: String,
    val pinnedAt: Long = 0L
)

@Immutable
@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val viewMode: ViewMode = ViewMode.LIST,
    val sortConfig: SortConfig = SortConfig(),
    val videoPlayerMode: VideoPlayerMode = VideoPlayerMode.BUILT_IN,
    val autoResumePlayback: Boolean = true,
    val backgroundAudioEnabled: Boolean = false,
    val pinnedFolders: List<PinnedFolder> = emptyList()
)

@Immutable
data class ServerStorageUsage(
    val usedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val mountCount: Int = 0,
    val formattedSummary: String = "",
    val usedFraction: Float = 0f
) {
    val isAvailable: Boolean
        get() = totalBytes > 0L
}

@Immutable
data class CacheStats(
    val imageMemoryBytes: Long = 0L,
    val imageDiskBytes: Long = 0L,
    val roomCacheBytes: Long = 0L,
    val cachedDirectoryCount: Int = 0,
    val formattedImageCache: String = "0 B",
    val formattedRoomCache: String = "0 B",
    val formattedTotalCache: String = "0 B"
) {
    val totalBytes: Long
        get() = imageMemoryBytes + imageDiskBytes + roomCacheBytes
}
