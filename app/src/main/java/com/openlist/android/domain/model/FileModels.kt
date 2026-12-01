package com.openlist.android.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class FileCategory {
    FOLDER,
    VIDEO,
    AUDIO,
    IMAGE,
    PDF,
    MARKDOWN,
    CODE_TEXT,
    ARCHIVE,
    APK,
    SUBTITLE,
    OTHER
}

@Serializable
enum class SortField {
    NAME,
    SIZE,
    MODIFIED,
    TYPE
}

@Serializable
enum class ViewMode {
    LIST,
    GRID
}

@Immutable
@Serializable
data class SortConfig(
    val field: SortField = SortField.NAME,
    val ascending: Boolean = true,
    val pinFoldersTop: Boolean = true
)

enum class SearchScope(val apiValue: Int, val label: String) {
    ALL(0, "All"),
    FOLDERS(1, "Folders"),
    FILES(2, "Files")
}

@Immutable
data class BreadcrumbSegment(
    val label: String,
    val path: String
)

@Immutable
data class FileItem(
    val serverId: String = "",
    val name: String,
    val path: String,
    val parentPath: String,
    val size: Long,
    val isDir: Boolean,
    val modifiedEpochMs: Long,
    val modifiedRaw: String,
    val createdRaw: String = "",
    val sign: String = "",
    val thumb: String = "",
    val rawType: Int = 0,
    val category: FileCategory,
    val hashInfo: String = "",
    val badgeLabel: String = "",
    val formattedSize: String = "",
    val formattedModified: String = "—",
    val listSubtitle: String = "—",
    val actionSheetSubtitle: String = "—",
    val searchSubtitle: String = ""
) {
    val extension: String
        get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()

    val modified: String
        get() = modifiedRaw.ifBlank { modifiedEpochMs.toString() }

    /**
     * Deterministic cache key ("${serverId}_${item.path}_${item.modified}") so changing
     * session tokens or signed URLs never invalidates already-cached thumbnails.
     */
    fun deterministicCacheKey(fallbackServerId: String = ""): String {
        val resolvedServer = serverId.ifBlank { fallbackServerId }
        return "${resolvedServer}_${path}_${modified}"
    }
}

@Immutable
data class FileDetail(
    val item: FileItem,
    val rawUrl: String,
    val directUrl: String,
    val readme: String = "",
    val header: String = "",
    val provider: String = "",
    val related: List<FileItem> = emptyList()
)

@Immutable
data class DirectoryListing(
    val path: String,
    val items: List<FileItem>,
    val total: Int,
    val readme: String = "",
    val header: String = "",
    val canWrite: Boolean = false,
    val provider: String = "",
    val page: Int = 1,
    val perPage: Int = 50,
    val fromCache: Boolean = false
) {
    val hasMore: Boolean
        get() = items.size < total
}

@Immutable
data class PlaybackResumeInfo(
    val serverId: String,
    val filePath: String,
    val fileName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val formattedPosition: String = "00:00",
    val progressFraction: Float = 0f
)
