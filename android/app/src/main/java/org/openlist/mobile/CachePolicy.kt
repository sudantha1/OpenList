package org.openlist.mobile

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.concurrent.TimeUnit

/** Bounded playback cache; stale cache is discarded every two weeks. */
object CachePolicy {
    private const val MAX_BYTES = 192L * 1024L * 1024L
    private val ttlMillis = TimeUnit.DAYS.toMillis(14)
    @Volatile private var cache: SimpleCache? = null

    @Synchronized
    fun mediaCache(context: Context): SimpleCache {
        cache?.let { return it }
        val directory = File(context.cacheDir, "media-cache")
        val stamp = File(context.cacheDir, "media-cache.created")
        if (directory.exists() && stamp.exists() && System.currentTimeMillis() - stamp.lastModified() > ttlMillis) {
            directory.deleteRecursively()
            stamp.setLastModified(System.currentTimeMillis())
        }
        directory.mkdirs()
        if (!stamp.exists()) stamp.createNewFile()
        return SimpleCache(directory, LeastRecentlyUsedCacheEvictor(MAX_BYTES), StandaloneDatabaseProvider(context)).also { cache = it }
    }

    fun pruneWebCache(context: Context) {
        val marker = File(context.cacheDir, "web-cache.last-clean")
        val now = System.currentTimeMillis()
        if (!marker.exists() || now - marker.lastModified() > ttlMillis) {
            File(context.dataDir, "app_webview/Cache").deleteRecursively()
            marker.parentFile?.mkdirs()
            marker.createNewFile()
        }
    }
}
