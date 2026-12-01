package com.openlist.android

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.openlist.android.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class OpenListApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    val persistentMediaCacheDir: File by lazy {
        File(filesDir, PERSISTENT_MEDIA_CACHE_DIR).apply { mkdirs() }
    }

    val singletonImageLoader: ImageLoader by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ImageLoader.Builder(this)
            .okHttpClient { container.coilOkHttpClient }
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(MEMORY_CACHE_PERCENT)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(filesDir, PERSISTENT_MEDIA_CACHE_DIR))
                    .maxSizeBytes(DISK_CACHE_SIZE_BYTES)
                    .build()
            }
            .allowHardware(true)
            .allowRgb565(true)
            .crossfade(120)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Coil.setImageLoader(this)
        createNotificationChannels()
        // Reclaim any legacy volatile cacheDir directory from older installs
        container.appScope.launch(Dispatchers.IO) {
            runCatching {
                val legacyVolatileDir = File(cacheDir, LEGACY_VOLATILE_CACHE_DIR)
                if (legacyVolatileDir.exists()) {
                    legacyVolatileDir.deleteRecursively()
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader = singletonImageLoader

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val transferChannel = NotificationChannel(
            CHANNEL_TRANSFERS,
            getString(R.string.transfer_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.transfer_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(transferChannel)
    }

    companion object {
        const val CHANNEL_TRANSFERS = "openlist_transfers_channel"
        const val PERSISTENT_MEDIA_CACHE_DIR = "persistent_media_cache"
        private const val LEGACY_VOLATILE_CACHE_DIR = "coil_image_cache"
        const val DISK_CACHE_SIZE_BYTES = 300L * 1024L * 1024L
        private const val MEMORY_CACHE_PERCENT = 0.15
    }
}
