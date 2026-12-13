package dev.openlist.android

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.openlist.android.data.cache.OpenListDatabase
import dev.openlist.android.data.cache.SmartCacheManager
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.data.prefs.AppPreferencesRepository
import dev.openlist.android.player.music.MusicPlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

class OpenListApplication : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: OpenListDatabase
        private set
    lateinit var prefsRepository: AppPreferencesRepository
        private set
    lateinit var cacheManager: SmartCacheManager
        private set
    lateinit var apiClient: OpenListApiClient
        private set
    lateinit var musicController: MusicPlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        database = OpenListDatabase.getInstance(this)
        prefsRepository = AppPreferencesRepository(this)
        cacheManager = SmartCacheManager(this, database, prefsRepository)
        apiClient = OpenListApiClient(cacheManager, prefsRepository)
        musicController = MusicPlayerController(this)

        // Run lightweight TTL cache maintenance on startup & schedule periodic WorkManager cleanup
        appScope.launch {
            val cachePrefs = prefsRepository.preferencesFlow.first().cache
            cacheManager.schedulePeriodicCleanup(cachePrefs.autoCleanupIntervalHours)
            cacheManager.runMaintenance(cachePrefs)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { apiClient.httpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheManager.imageCacheDir.toOkioPath())
                    .maxSizeBytes(250L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
