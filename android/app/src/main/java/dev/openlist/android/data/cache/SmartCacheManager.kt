package dev.openlist.android.data.cache

import android.content.Context
import android.util.LruCache
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.openlist.android.OpenListApplication
import dev.openlist.android.data.prefs.AppPreferencesRepository
import dev.openlist.android.data.prefs.CachePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class CacheStats(
    val apiCacheBytes: Long = 0L,
    val apiEntryCount: Int = 0,
    val imageCacheBytes: Long = 0L,
    val mediaStreamCacheBytes: Long = 0L,
    val downloadedFilesBytes: Long = 0L,
    val downloadedFilesCount: Int = 0,
    val lastCleanupMs: Long = 0L,
) {
    val totalBytes: Long
        get() = apiCacheBytes + imageCacheBytes + mediaStreamCacheBytes + downloadedFilesBytes
}

/**
 * Multi-tier smart caching engine with strict TTL expiration & LRU size caps:
 * - Tier 0: Fast in-memory LRU cache (zero-latency folder/UI transitions)
 * - Tier 1: Room SQLite API cache (listings, metadata, driver schemas with configurable TTL)
 * - Tier 2: Coil 3 disk image/thumbnail cache (bounded MB + expiry sweep)
 * - Tier 3: Media3 SimpleCache (video/audio stream byte chunks so replays don't re-download)
 * - Tier 4: Offline/preview cached file directory (TTL + LRU eviction so storage never bloats)
 */
class SmartCacheManager(
    private val context: Context,
    private val database: OpenListDatabase,
    private val prefsRepo: AppPreferencesRepository,
) {
    private val apiDao = database.apiCacheDao()
    private val fileDao = database.cachedFileDao()

    // In-memory LRU holding up to ~8MB of deserialized/raw JSON responses for instant frame-perfect navigation
    private val memoryCache = object : LruCache<String, MemoryEntry>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: MemoryEntry): Int =
            value.payload.length.coerceAtLeast(64)
    }

    private data class MemoryEntry(
        val payload: String,
        val expiresAt: Long,
    )

    val imageCacheDir: File = File(context.cacheDir, "openlist_image_cache").apply { mkdirs() }
    val mediaStreamCacheDir: File = File(context.cacheDir, "openlist_media_stream_cache").apply { mkdirs() }
    val downloadedFilesDir: File = File(context.cacheDir, "openlist_file_cache").apply { mkdirs() }
    val subtitleCacheDir: File = File(context.cacheDir, "openlist_subtitles").apply { mkdirs() }

    @Volatile
    private var mediaSimpleCache: SimpleCache? = null

    fun getOrCreateMediaCache(maxSizeMb: Int = 512): SimpleCache {
        return mediaSimpleCache ?: synchronized(this) {
            mediaSimpleCache ?: run {
                val evictor = LeastRecentlyUsedCacheEvictor(maxSizeMb.coerceIn(64, 4096).toLong() * 1024L * 1024L)
                val dbProvider = StandaloneDatabaseProvider(context.applicationContext)
                SimpleCache(mediaStreamCacheDir, evictor, dbProvider)
            }.also { mediaSimpleCache = it }
        }
    }

    suspend fun getApiResponse(key: String): String? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        memoryCache.get(key)?.let { mem ->
            if (mem.expiresAt > now) return@withContext mem.payload
            memoryCache.remove(key)
        }

        val entry = apiDao.get(key) ?: return@withContext null
        if (entry.expiresAt <= now) {
            apiDao.deleteByKeys(listOf(key))
            return@withContext null
        }

        apiDao.touch(key, now)
        memoryCache.put(key, MemoryEntry(entry.payloadJson, entry.expiresAt))
        entry.payloadJson
    }

    suspend fun putApiResponse(
        key: String,
        serverId: String,
        endpoint: String,
        payloadJson: String,
        ttlMs: Long,
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val expiresAt = now + ttlMs
        memoryCache.put(key, MemoryEntry(payloadJson, expiresAt))
        apiDao.upsert(
            ApiCacheEntity(
                cacheKey = key,
                serverId = serverId,
                endpoint = endpoint,
                payloadJson = payloadJson,
                sizeBytes = payloadJson.toByteArray().size.toLong(),
                createdAt = now,
                lastAccessedAt = now,
                expiresAt = expiresAt,
            ),
        )
    }

    suspend fun invalidateDirectory(serverId: String, path: String) = withContext(Dispatchers.IO) {
        val normalized = path.ifBlank { "/" }
        val prefix = "$serverId::fs_list::$normalized"
        memoryCache.snapshot().keys
            .filter { it.startsWith("$serverId::fs_list::") || it.startsWith("$serverId::fs_get::") }
            .forEach { memoryCache.remove(it) }
        apiDao.deleteByPrefix(serverId, prefix)
        apiDao.deleteByPrefix(serverId, "$serverId::fs_get::$normalized")
    }

    suspend fun invalidateServerApiCache(serverId: String) = withContext(Dispatchers.IO) {
        memoryCache.evictAll()
        apiDao.deleteForServer(serverId)
    }

    fun buildFileCacheKey(serverId: String, remotePath: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest("$serverId::$remotePath".toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun getCachedFile(serverId: String, remotePath: String): File? = withContext(Dispatchers.IO) {
        val key = buildFileCacheKey(serverId, remotePath)
        val entity = fileDao.get(key) ?: return@withContext null
        val now = System.currentTimeMillis()
        val file = File(entity.localPath)
        if (entity.expiresAt <= now || !file.exists()) {
            file.delete()
            fileDao.delete(key)
            return@withContext null
        }
        fileDao.touch(key, now)
        file
    }

    suspend fun saveCachedFile(
        serverId: String,
        remotePath: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        ttlHours: Int = 72,
    ): File = withContext(Dispatchers.IO) {
        val key = buildFileCacheKey(serverId, remotePath)
        val safeExt = fileName.substringAfterLast('.', "").take(8).replace(Regex("[^a-zA-Z0-9]"), "")
        val outFile = File(downloadedFilesDir, if (safeExt.isNotEmpty()) "$key.$safeExt" else key)
        outFile.writeBytes(bytes)
        val now = System.currentTimeMillis()
        fileDao.upsert(
            CachedFileEntity(
                cacheKey = key,
                serverId = serverId,
                remotePath = remotePath,
                localPath = outFile.absolutePath,
                mimeType = mimeType,
                sizeBytes = outFile.length(),
                createdAt = now,
                lastAccessedAt = now,
                expiresAt = now + ttlHours * 3600_000L,
            ),
        )
        outFile
    }

    suspend fun runMaintenance(prefs: CachePreferences? = null) = withContext(Dispatchers.IO) {
        val cfg = prefs ?: prefsRepo.preferencesFlow.first().cache
        val now = System.currentTimeMillis()

        // 1. Delete expired API cache entries
        apiDao.deleteExpired(now)

        // Enforce 32 MB cap on SQLite API JSON cache via LRU
        val maxApiBytes = 32L * 1024L * 1024L
        if (apiDao.totalSizeBytes() > maxApiBytes) {
            val oldest = apiDao.oldestEntries(200)
            apiDao.deleteByKeys(oldest.map { it.cacheKey })
        }

        // 2. Delete expired downloaded/preview files + orphan files
        val expiredFiles = fileDao.getExpired(now)
        expiredFiles.forEach { entity ->
            runCatching { File(entity.localPath).delete() }
            fileDao.delete(entity.cacheKey)
        }

        // Enforce LRU budget for downloaded/preview files
        val fileBudgetBytes = (cfg.totalCacheLimitMb * 0.35).toLong().coerceAtLeast(64L) * 1024L * 1024L
        var currentFilesBytes = fileDao.totalSizeBytes()
        if (currentFilesBytes > fileBudgetBytes) {
            for (item in fileDao.getAllOldestFirst()) {
                if (currentFilesBytes <= (fileBudgetBytes * 0.8).toLong()) break
                runCatching { File(item.localPath).delete() }
                fileDao.delete(item.cacheKey)
                currentFilesBytes -= item.sizeBytes
            }
        }

        // 3. Delete stale image cache files older than TTL & enforce image disk cap
        val imageTtlMs = (cfg.downloadedFileTtlHours.coerceAtLeast(24)).toLong() * 3600_000L
        pruneDirectoryByTtlAndSize(
            dir = imageCacheDir,
            maxAgeMs = imageTtlMs,
            maxBytes = cfg.imageCacheMaxMb.toLong() * 1024L * 1024L,
            now = now,
        )

        // 4. Delete old subtitle temp files (> 7 days)
        pruneDirectoryByTtlAndSize(
            dir = subtitleCacheDir,
            maxAgeMs = TimeUnit.DAYS.toMillis(7),
            maxBytes = 32L * 1024L * 1024L,
            now = now,
        )

        // 5. Evict in-memory expired entries
        memoryCache.snapshot().forEach { (k, v) ->
            if (v.expiresAt <= now) memoryCache.remove(k)
        }

        prefsRepo.recordCacheCleanup(now)
    }

    private fun pruneDirectoryByTtlAndSize(dir: File, maxAgeMs: Long, maxBytes: Long, now: Long) {
        if (!dir.exists()) return
        val files = dir.walkTopDown().filter { it.isFile }.toMutableList()
        // Delete expired
        val remaining = mutableListOf<File>()
        for (f in files) {
            if (now - f.lastModified() > maxAgeMs) {
                runCatching { f.delete() }
            } else {
                remaining.add(f)
            }
        }
        // Enforce LRU size cap
        var total = remaining.sumOf { it.length() }
        if (total > maxBytes) {
            remaining.sortBy { it.lastModified() }
            val target = (maxBytes * 0.8).toLong()
            for (f in remaining) {
                if (total <= target) break
                val len = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    total -= len
                }
            }
        }
    }

    suspend fun getCacheStats(): CacheStats = withContext(Dispatchers.IO) {
        val lastCleanup = prefsRepo.preferencesFlow.first().cache.lastCleanupTimestamp
        CacheStats(
            apiCacheBytes = apiDao.totalSizeBytes(),
            apiEntryCount = apiDao.count(),
            imageCacheBytes = directorySize(imageCacheDir),
            mediaStreamCacheBytes = directorySize(mediaStreamCacheDir),
            downloadedFilesBytes = fileDao.totalSizeBytes(),
            downloadedFilesCount = fileDao.count(),
            lastCleanupMs = lastCleanup,
        )
    }

    suspend fun clearApiCache() = withContext(Dispatchers.IO) {
        memoryCache.evictAll()
        apiDao.clearAll()
    }

    suspend fun clearImageCache() = withContext(Dispatchers.IO) {
        deleteChildren(imageCacheDir)
    }

    suspend fun clearMediaStreamCache() = withContext(Dispatchers.IO) {
        synchronized(this) {
            runCatching { mediaSimpleCache?.release() }
            mediaSimpleCache = null
        }
        deleteChildren(mediaStreamCacheDir)
    }

    suspend fun clearDownloadedFilesCache() = withContext(Dispatchers.IO) {
        fileDao.clearAll()
        deleteChildren(downloadedFilesDir)
        deleteChildren(subtitleCacheDir)
    }

    suspend fun clearAllCaches() {
        clearApiCache()
        clearImageCache()
        clearMediaStreamCache()
        clearDownloadedFilesCache()
        prefsRepo.recordCacheCleanup(System.currentTimeMillis())
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun deleteChildren(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }

    fun schedulePeriodicCleanup(intervalHours: Int = 12) {
        val work = PeriodicWorkRequestBuilder<CacheCleanupWorker>(
            intervalHours.coerceIn(4, 72).toLong(),
            TimeUnit.HOURS,
        )
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "openlist_smart_cache_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            work,
        )
    }
}

class CacheCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return runCatching {
            val app = applicationContext as? OpenListApplication
            app?.cacheManager?.runMaintenance()
            Result.success()
        }.getOrElse { Result.retry() }
    }
}
