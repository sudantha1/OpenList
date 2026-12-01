package com.openlist.android.di

import android.content.Context
import com.openlist.android.BuildConfig
import com.openlist.android.data.local.datastore.PreferencesManager
import com.openlist.android.data.local.db.OpenListDatabase
import com.openlist.android.data.local.session.FolderPasswordStore
import com.openlist.android.data.remote.OpenListApiService
import com.openlist.android.data.remote.interceptor.ActiveSessionHolder
import com.openlist.android.data.remote.interceptor.AuthInterceptor
import com.openlist.android.data.remote.interceptor.DynamicBaseUrlInterceptor
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.data.repository.FileRepository
import com.openlist.android.data.repository.PlaybackRepository
import com.openlist.android.data.repository.SettingsRepository
import com.openlist.android.service.AudioPlayerController
import com.openlist.android.service.TransferManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    val sessionHolder = ActiveSessionHolder()
    val folderPasswordStore = FolderPasswordStore()
    val preferencesManager = PreferencesManager(appContext, json)
    val database: OpenListDatabase = OpenListDatabase.create(appContext)

    private val authInterceptor = AuthInterceptor(sessionHolder)
    private val dynamicBaseUrlInterceptor = DynamicBaseUrlInterceptor(sessionHolder)
    private val sharedConnectionPool = ConnectionPool(5, 60, TimeUnit.SECONDS)

    val apiOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedConnectionPool)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(authInterceptor)
        .addInterceptor(dynamicBaseUrlInterceptor)
        .apply {
            if (BuildConfig.ENABLE_HTTP_LOGS) {
                val logging = HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                    redactHeader("Authorization")
                }
                addInterceptor(logging)
            }
        }
        .build()

    /**
     * Dedicated OkHttpClient for large file streaming, downloads, uploads, and Media3 ExoPlayer.
     * Injects Authorization ONLY when hitting the active OpenList host, avoiding header pollution on signed S3/CDN URLs.
     */
    val streamingOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedConnectionPool)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(0, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(authInterceptor)
        .build()

    /**
     * Dedicated Coil OkHttpClient capped at maxRequests = 6 and maxRequestsPerHost = 3
     * so rapid thumbnail scrolling never saturates sockets, CPU decode threads, or frame pacing.
     */
    val coilOkHttpClient: OkHttpClient = streamingOkHttpClient.newBuilder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 6
                maxRequestsPerHost = 3
            }
        )
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val apiService: OpenListApiService = Retrofit.Builder()
        .baseUrl(ActiveSessionHolder.PLACEHOLDER_BASE_URL)
        .client(apiOkHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json; charset=UTF8".toMediaType()))
        .build()
        .create(OpenListApiService::class.java)

    val authRepository = AuthRepository(
        apiService = apiService,
        preferencesManager = preferencesManager,
        sessionHolder = sessionHolder,
        directoryCacheDao = database.directoryCacheDao(),
        folderPasswordStore = folderPasswordStore,
        externalScope = appScope
    )

    val fileRepository = FileRepository(
        context = appContext,
        apiService = apiService,
        downloadHttpClient = streamingOkHttpClient,
        sessionHolder = sessionHolder,
        directoryCacheDao = database.directoryCacheDao(),
        folderPasswordStore = folderPasswordStore
    )

    val playbackRepository = PlaybackRepository(
        playbackProgressDao = database.playbackProgressDao()
    )

    val settingsRepository = SettingsRepository(
        context = appContext,
        preferencesManager = preferencesManager,
        directoryCacheDao = database.directoryCacheDao(),
        externalScope = appScope
    )

    val transferManager = TransferManager(
        context = appContext,
        transferDao = database.transferDao(),
        preferencesManager = preferencesManager,
        sessionHolder = sessionHolder,
        apiService = apiService,
        transferHttpClient = streamingOkHttpClient,
        scope = appScope
    )

    val audioPlayerController = AudioPlayerController(
        context = appContext,
        fileRepository = fileRepository,
        scope = appScope
    )
}
