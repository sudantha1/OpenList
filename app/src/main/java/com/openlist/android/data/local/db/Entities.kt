package com.openlist.android.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "directory_meta",
    primaryKeys = ["serverId", "path"]
)
data class DirectoryMetaEntity(
    val serverId: String,
    val path: String,
    val total: Int,
    val readme: String,
    val header: String,
    val canWrite: Boolean,
    val provider: String,
    val cachedAt: Long
)

@Entity(
    tableName = "cached_files",
    primaryKeys = ["serverId", "path"],
    indices = [Index(value = ["serverId", "parentPath"])]
)
data class CachedFileEntity(
    val serverId: String,
    val path: String,
    val parentPath: String,
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val modifiedEpochMs: Long,
    val modifiedRaw: String,
    val createdRaw: String,
    val sign: String,
    val thumb: String,
    val rawType: Int,
    val hashInfo: String,
    val orderIndex: Int,
    val cachedAt: Long
)

@Entity(
    tableName = "playback_progress",
    primaryKeys = ["serverId", "filePath"]
)
data class PlaybackProgressEntity(
    val serverId: String,
    val filePath: String,
    val fileName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
)

@Entity(tableName = "transfer_tasks")
data class TransferTaskEntity(
    @PrimaryKey
    val id: String,
    val serverId: String,
    val type: String,
    val fileName: String,
    val remotePath: String,
    val localUriOrPath: String,
    val savedUri: String,
    val mimeType: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val speedBytesPerSec: Long,
    val status: String,
    val errorMessage: String,
    val folderPassword: String,
    val createdAt: Long,
    val updatedAt: Long
)
