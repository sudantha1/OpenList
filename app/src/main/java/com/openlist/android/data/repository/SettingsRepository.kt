package com.openlist.android.data.repository

import android.content.Context
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import com.openlist.android.OpenListApp
import com.openlist.android.data.local.datastore.PreferencesManager
import com.openlist.android.data.local.db.DirectoryCacheDao
import com.openlist.android.data.local.db.OpenListDatabase
import com.openlist.android.domain.model.AppSettings
import com.openlist.android.domain.model.CacheStats
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.PinnedFolder
import com.openlist.android.domain.model.SortConfig
import com.openlist.android.domain.model.ThemeMode
import com.openlist.android.domain.model.VideoPlayerMode
import com.openlist.android.domain.model.ViewMode
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.File

class SettingsRepository(
    private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val directoryCacheDao: DirectoryCacheDao,
    externalScope: CoroutineScope
) {

    val settingsFlow: StateFlow<AppSettings> = preferencesManager.appSettingsFlow
        .stateIn(externalScope, SharingStarted.Eagerly, AppSettings())

    suspend fun setThemeMode(mode: ThemeMode) {
        preferencesManager.updateSettings { it.copy(themeMode = mode) }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        preferencesManager.updateSettings { it.copy(dynamicColor = enabled) }
    }

    suspend fun setViewMode(mode: ViewMode) {
        preferencesManager.updateSettings { it.copy(viewMode = mode) }
    }

    suspend fun setSortConfig(config: SortConfig) {
        preferencesManager.updateSettings { it.copy(sortConfig = config) }
    }

    suspend fun setVideoPlayerMode(mode: VideoPlayerMode) {
        preferencesManager.updateSettings { it.copy(videoPlayerMode = mode) }
    }

    suspend fun setAutoResumePlayback(enabled: Boolean) {
        preferencesManager.updateSettings { it.copy(autoResumePlayback = enabled) }
    }

    suspend fun setBackgroundAudioEnabled(enabled: Boolean) {
        preferencesManager.updateSettings { it.copy(backgroundAudioEnabled = enabled) }
    }

    suspend fun togglePinFolder(serverId: String, folder: FileItem): Boolean {
        val normPath = FileUtils.normalizePath(folder.path)
        var wasAdded = false
        preferencesManager.updateSettings { current ->
            val exists = current.pinnedFolders.any {
                it.serverId == serverId && it.path == normPath
            }
            val nextList = if (exists) {
                wasAdded = false
                current.pinnedFolders.filterNot { it.serverId == serverId && it.path == normPath }
            } else {
                wasAdded = true
                current.pinnedFolders + PinnedFolder(
                    serverId = serverId,
                    name = folder.name.ifBlank { normPath.substringAfterLast('/').ifBlank { "Root" } },
                    path = normPath,
                    pinnedAt = System.currentTimeMillis()
                )
            }
            current.copy(pinnedFolders = nextList)
        }
        return wasAdded
    }

    suspend fun unpinFolder(serverId: String, path: String) {
        val normPath = FileUtils.normalizePath(path)
        preferencesManager.updateSettings { current ->
            current.copy(
                pinnedFolders = current.pinnedFolders.filterNot {
                    it.serverId == serverId && it.path == normPath
                }
            )
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    suspend fun getCacheStats(imageLoader: ImageLoader): CacheStats = withContext(Dispatchers.IO) {
        val memBytes = imageLoader.memoryCache?.size?.toLong() ?: 0L
        val persistentMediaDir = File(context.filesDir, OpenListApp.PERSISTENT_MEDIA_CACHE_DIR)
        val recursiveDiskBytes = directorySize(persistentMediaDir)
        val coilJournalBytes = imageLoader.diskCache?.size ?: 0L
        val diskBytes = maxOf(recursiveDiskBytes, coilJournalBytes)

        val dbBase = context.getDatabasePath(OpenListDatabase.DB_NAME)
        val dbFiles = listOf(
            dbBase,
            File(dbBase.path + "-wal"),
            File(dbBase.path + "-shm")
        )
        val previewDir = File(context.cacheDir, "previews")
        val roomAndPreviewBytes = dbFiles.sumOf { if (it.exists()) it.length() else 0L } +
            directorySize(previewDir)
        val cachedDirCount = runCatching { directoryCacheDao.countCachedDirectories() }.getOrDefault(0)

        val imageTotal = memBytes + diskBytes
        val totalBytes = imageTotal + roomAndPreviewBytes
        withContext(Dispatchers.Default) {
            CacheStats(
                imageMemoryBytes = memBytes,
                imageDiskBytes = diskBytes,
                roomCacheBytes = roomAndPreviewBytes,
                cachedDirectoryCount = cachedDirCount,
                formattedImageCache = FileUtils.formatBytes(imageTotal),
                formattedRoomCache = FileUtils.formatBytes(roomAndPreviewBytes),
                formattedTotalCache = FileUtils.formatBytes(totalBytes)
            )
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearCaches(imageLoader: ImageLoader) = withContext(Dispatchers.IO) {
        imageLoader.memoryCache?.clear()
        runCatching { imageLoader.diskCache?.clear() }
        val persistentMediaDir = File(context.filesDir, OpenListApp.PERSISTENT_MEDIA_CACHE_DIR)
        if (persistentMediaDir.exists()) {
            persistentMediaDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        directoryCacheDao.clearAllFiles()
        directoryCacheDao.clearAllMeta()
        File(context.cacheDir, "previews").deleteRecursively()
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
