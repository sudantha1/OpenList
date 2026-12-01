package com.openlist.android.data.repository

import com.openlist.android.data.local.db.PlaybackProgressDao
import com.openlist.android.data.local.db.PlaybackProgressEntity
import com.openlist.android.domain.model.PlaybackResumeInfo
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class PlaybackRepository(
    private val playbackProgressDao: PlaybackProgressDao
) {

    suspend fun getResumeInfo(serverId: String, filePath: String): PlaybackResumeInfo? =
        withContext(Dispatchers.IO) {
            val normPath = FileUtils.normalizePath(filePath)
            val entity = playbackProgressDao.getProgress(serverId, normPath) ?: return@withContext null
            withContext(Dispatchers.Default) {
                entity.toDomain()
            }
        }

    fun observeServerProgressMap(serverId: String): Flow<Map<String, PlaybackResumeInfo>> {
        return playbackProgressDao.observeServerProgress(serverId)
            .map { list -> list.associate { it.filePath to it.toDomain() } }
            .flowOn(Dispatchers.Default)
    }

    suspend fun saveProgress(
        serverId: String,
        filePath: String,
        fileName: String,
        positionMs: Long,
        durationMs: Long
    ) = withContext(Dispatchers.IO) {
        if (serverId.isBlank() || positionMs < 0L) return@withContext
        val normPath = FileUtils.normalizePath(filePath)

        // If playback finished (>97% of known duration), clear resume point so next open starts fresh
        if (durationMs > 10_000L && positionMs >= (durationMs * 97L) / 100L) {
            playbackProgressDao.deleteProgress(serverId, normPath)
            return@withContext
        }

        playbackProgressDao.upsertProgress(
            PlaybackProgressEntity(
                serverId = serverId,
                filePath = normPath,
                fileName = fileName,
                positionMs = positionMs,
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearProgress(serverId: String, filePath: String) = withContext(Dispatchers.IO) {
        playbackProgressDao.deleteProgress(serverId, FileUtils.normalizePath(filePath))
    }

    suspend fun clearAllProgress() = withContext(Dispatchers.IO) {
        playbackProgressDao.clearAllProgress()
    }

    private fun PlaybackProgressEntity.toDomain(): PlaybackResumeInfo {
        val fraction = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        return PlaybackResumeInfo(
            serverId = serverId,
            filePath = filePath,
            fileName = fileName,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = updatedAt,
            formattedPosition = FileUtils.formatDurationMs(positionMs),
            progressFraction = fraction
        )
    }
}
