package com.openlist.android.domain.model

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

data class FileItem(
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
    val hashInfo: String = ""
) {
    val extension: String
        get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
}

data class FileDetail(
    val item: FileItem,
    val rawUrl: String,
    val directUrl: String,
    val readme: String = "",
    val header: String = "",
    val provider: String = "",
    val related: List<FileItem> = emptyList()
)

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

data class PlaybackResumeInfo(
    val serverId: String,
    val filePath: String,
    val fileName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
)
