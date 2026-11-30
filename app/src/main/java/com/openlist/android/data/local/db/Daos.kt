package com.openlist.android.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DirectoryCacheDao {

    @Query("SELECT * FROM directory_meta WHERE serverId = :serverId AND path = :path LIMIT 1")
    suspend fun getDirectoryMeta(serverId: String, path: String): DirectoryMetaEntity?

    @Query(
        "SELECT * FROM cached_files WHERE serverId = :serverId AND parentPath = :parentPath ORDER BY orderIndex ASC"
    )
    suspend fun getCachedFiles(serverId: String, parentPath: String): List<CachedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: DirectoryMetaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFiles(files: List<CachedFileEntity>)

    @Query("DELETE FROM cached_files WHERE serverId = :serverId AND parentPath = :parentPath")
    suspend fun clearDirectoryFiles(serverId: String, parentPath: String)

    @Transaction
    suspend fun replaceDirectoryPage1(
        meta: DirectoryMetaEntity,
        files: List<CachedFileEntity>
    ) {
        clearDirectoryFiles(meta.serverId, meta.path)
        upsertMeta(meta)
        if (files.isNotEmpty()) {
            upsertFiles(files)
        }
    }

    @Transaction
    suspend fun appendDirectoryPage(
        meta: DirectoryMetaEntity,
        files: List<CachedFileEntity>
    ) {
        upsertMeta(meta)
        if (files.isNotEmpty()) {
            upsertFiles(files)
        }
    }

    @Query("DELETE FROM cached_files WHERE serverId = :serverId")
    suspend fun clearServerFiles(serverId: String)

    @Query("DELETE FROM directory_meta WHERE serverId = :serverId")
    suspend fun clearServerMeta(serverId: String)

    @Query("DELETE FROM cached_files")
    suspend fun clearAllFiles()

    @Query("DELETE FROM directory_meta")
    suspend fun clearAllMeta()

    @Query("SELECT COUNT(*) FROM directory_meta")
    suspend fun countCachedDirectories(): Int
}

@Dao
interface PlaybackProgressDao {

    @Query("SELECT * FROM playback_progress WHERE serverId = :serverId AND filePath = :filePath LIMIT 1")
    suspend fun getProgress(serverId: String, filePath: String): PlaybackProgressEntity?

    @Query("SELECT * FROM playback_progress WHERE serverId = :serverId ORDER BY updatedAt DESC")
    fun observeServerProgress(serverId: String): Flow<List<PlaybackProgressEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(entity: PlaybackProgressEntity)

    @Query("DELETE FROM playback_progress WHERE serverId = :serverId AND filePath = :filePath")
    suspend fun deleteProgress(serverId: String, filePath: String)

    @Query("DELETE FROM playback_progress")
    suspend fun clearAllProgress()
}

@Dao
interface TransferDao {

    @Query("SELECT * FROM transfer_tasks ORDER BY createdAt DESC")
    fun observeAllTransfers(): Flow<List<TransferTaskEntity>>

    @Query("SELECT * FROM transfer_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransferTaskEntity?

    @Query("SELECT * FROM transfer_tasks WHERE status = 'QUEUED' ORDER BY createdAt ASC")
    suspend fun getQueuedTasks(): List<TransferTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TransferTaskEntity)

    @Query(
        "UPDATE transfer_tasks SET transferredBytes = :transferredBytes, totalBytes = :totalBytes, speedBytesPerSec = :speedBytesPerSec, status = :status, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateProgress(
        id: String,
        transferredBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        status: String,
        updatedAt: Long
    )

    @Query(
        "UPDATE transfer_tasks SET status = :status, speedBytesPerSec = 0, errorMessage = :errorMessage, savedUri = :savedUri, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateState(
        id: String,
        status: String,
        errorMessage: String = "",
        savedUri: String = "",
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE transfer_tasks SET status = 'PAUSED', speedBytesPerSec = 0 WHERE status = 'RUNNING'")
    suspend fun markInterruptedRunningTasksPaused()

    @Query("DELETE FROM transfer_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM transfer_tasks WHERE status IN ('COMPLETED', 'CANCELED')")
    suspend fun clearCompletedAndCanceled()
}
