package dev.openlist.android.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.openlist.android.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "openlist_preferences")

// ==================== NEXTPLAYER ENGINE PREFERENCES ====================

@Serializable
enum class ResumeMode { YES, NO }

@Serializable
enum class ScreenOrientationMode {
    VIDEO_ORIENTATION,
    AUTOMATIC,
    LANDSCAPE,
    LANDSCAPE_REVERSE,
    LANDSCAPE_AUTO,
    PORTRAIT,
}

@Serializable
enum class VideoContentScaleMode {
    BEST_FIT,
    STRETCH,
    CROP,
    HUNDRED_PERCENT,
}

@Serializable
enum class LoopMode { OFF, ONE, ALL }

@Serializable
enum class DoubleTapGestureMode {
    BOTH,
    FAST_FORWARD_AND_REWIND,
    PLAY_PAUSE,
    NONE,
}

@Serializable
enum class SubtitleFontMode {
    DEFAULT,
    MONOSPACE,
    SANS_SERIF,
    SERIF,
}

@Serializable
enum class VideoDecoderMode {
    AUTO,
    HARDWARE,
    HW_PLUS,
    FFMPEG,
}

@Serializable
enum class AudioDecoderMode {
    AUTO,
    HARDWARE,
    FFMPEG,
}

@Serializable
data class NextPlayerPreferences(
    // Playback
    val resume: ResumeMode = ResumeMode.YES,
    val rememberBrightness: Boolean = false,
    val savedBrightness: Float = 0.5f,
    val rememberSelections: Boolean = true,
    val screenOrientation: ScreenOrientationMode = ScreenOrientationMode.VIDEO_ORIENTATION,
    val videoContentScale: VideoContentScaleMode = VideoContentScaleMode.BEST_FIT,
    val defaultPlaybackSpeed: Float = 1.0f,
    val autoplay: Boolean = true,
    val enableTunneledPlayback: Boolean = false,
    val autoPip: Boolean = true,
    val autoBackgroundPlay: Boolean = false,
    val loopMode: LoopMode = LoopMode.OFF,
    val controllerAutoHideTimeoutSec: Int = 4,
    val showRemainingTime: Boolean = false,
    val hideButtonsBackground: Boolean = false,

    // Decoder (NextLib FFmpeg + Hardware + HDR)
    val defaultVideoDecoder: VideoDecoderMode = VideoDecoderMode.AUTO,
    val defaultAudioDecoder: AudioDecoderMode = AudioDecoderMode.AUTO,
    val enableHdrPlayback: Boolean = true,
    val preferTranscodeHls: Boolean = false,

    // Gestures
    val enableVolumeSwipeGesture: Boolean = true,
    val enableBrightnessSwipeGesture: Boolean = true,
    val useSeekControls: Boolean = true,
    val useZoomControls: Boolean = true,
    val enablePanGesture: Boolean = true,
    val doubleTapGesture: DoubleTapGestureMode = DoubleTapGestureMode.BOTH,
    val useLongPressControls: Boolean = true,
    val longPressControlsSpeed: Float = 2.0f,
    val seekIncrementSec: Int = 10,
    val seekSensitivity: Float = 0.5f,
    val volumeGestureSensitivity: Float = 0.5f,
    val brightnessGestureSensitivity: Float = 0.5f,

    // Audio
    val preferredAudioLanguage: String = "",
    val pauseOnHeadsetDisconnect: Boolean = true,
    val requireAudioFocus: Boolean = true,
    val showSystemVolumePanel: Boolean = false,
    val enableVolumeBoost: Boolean = true,

    // Subtitles
    val useSystemCaptionStyle: Boolean = false,
    val preferredSubtitleLanguage: String = "",
    val subtitleTextEncoding: String = "", // empty = Auto-detect via UniversalDetector
    val subtitleTextSizeSp: Int = 20,
    val subtitleBackground: Boolean = false,
    val subtitleFont: SubtitleFontMode = SubtitleFontMode.DEFAULT,
    val subtitleTextBold: Boolean = true,
    val applyEmbeddedStyles: Boolean = true,
    val subtitleOffsetY: Float = 0.04f,
    val autoLoadSiblingSubtitles: Boolean = true,
)

// ==================== CACHE & APP PREFERENCES ====================

@Serializable
data class CachePreferences(
    val enabled: Boolean = true,
    val apiTtlMinutes: Int = 15,
    val imageCacheMaxMb: Int = 250,
    val mediaStreamCacheMaxMb: Int = 512,
    val downloadedFileTtlHours: Int = 72,
    val totalCacheLimitMb: Int = 1024,
    val autoCleanupIntervalHours: Int = 12,
    val lastCleanupTimestamp: Long = 0L,
)

enum class FileSortBy { NAME, SIZE, MODIFIED, TYPE }

data class AppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val amoledDark: Boolean = false,
    val isGridView: Boolean = false,
    val sortBy: FileSortBy = FileSortBy.NAME,
    val sortAscending: Boolean = true,
    val showHiddenFiles: Boolean = false,
    val activeServerId: String = "",
    val player: NextPlayerPreferences = NextPlayerPreferences(),
    val cache: CachePreferences = CachePreferences(),
)

class AppPreferencesRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val AMOLED_DARK = booleanPreferencesKey("amoled_dark")
        val IS_GRID_VIEW = booleanPreferencesKey("is_grid_view")
        val SORT_BY = stringPreferencesKey("sort_by")
        val SORT_ASC = booleanPreferencesKey("sort_asc")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden")
        val ACTIVE_SERVER_ID = stringPreferencesKey("active_server_id")
        val PLAYER_PREFS_JSON = stringPreferencesKey("player_prefs_json")
        val CACHE_PREFS_JSON = stringPreferencesKey("cache_prefs_json")
        val LAST_CLEANUP = longPreferencesKey("last_cleanup_ts")
    }

    val preferencesFlow: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        val playerPrefs = prefs[Keys.PLAYER_PREFS_JSON]?.let {
            runCatching { json.decodeFromString<NextPlayerPreferences>(it) }.getOrNull()
        } ?: NextPlayerPreferences()

        val cachePrefs = prefs[Keys.CACHE_PREFS_JSON]?.let {
            runCatching { json.decodeFromString<CachePreferences>(it) }.getOrNull()
        } ?: CachePreferences()

        AppPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let {
                runCatching { AppThemeMode.valueOf(it) }.getOrNull()
            } ?: AppThemeMode.DARK,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            amoledDark = prefs[Keys.AMOLED_DARK] ?: false,
            isGridView = prefs[Keys.IS_GRID_VIEW] ?: false,
            sortBy = prefs[Keys.SORT_BY]?.let {
                runCatching { FileSortBy.valueOf(it) }.getOrNull()
            } ?: FileSortBy.NAME,
            sortAscending = prefs[Keys.SORT_ASC] ?: true,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
            activeServerId = prefs[Keys.ACTIVE_SERVER_ID] ?: "",
            player = playerPrefs,
            cache = cachePrefs.copy(
                lastCleanupTimestamp = prefs[Keys.LAST_CLEANUP] ?: cachePrefs.lastCleanupTimestamp,
            ),
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAmoledDark(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AMOLED_DARK] = enabled }
    }

    suspend fun setGridView(isGrid: Boolean) {
        context.dataStore.edit { it[Keys.IS_GRID_VIEW] = isGrid }
    }

    suspend fun setSort(sortBy: FileSortBy, ascending: Boolean) {
        context.dataStore.edit {
            it[Keys.SORT_BY] = sortBy.name
            it[Keys.SORT_ASC] = ascending
        }
    }

    suspend fun setActiveServerId(id: String) {
        context.dataStore.edit { it[Keys.ACTIVE_SERVER_ID] = id }
    }

    suspend fun updatePlayerPreferences(transform: (NextPlayerPreferences) -> NextPlayerPreferences) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.PLAYER_PREFS_JSON]?.let {
                runCatching { json.decodeFromString<NextPlayerPreferences>(it) }.getOrNull()
            } ?: NextPlayerPreferences()
            prefs[Keys.PLAYER_PREFS_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun updateCachePreferences(transform: (CachePreferences) -> CachePreferences) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CACHE_PREFS_JSON]?.let {
                runCatching { json.decodeFromString<CachePreferences>(it) }.getOrNull()
            } ?: CachePreferences()
            prefs[Keys.CACHE_PREFS_JSON] = json.encodeToString(transform(current))
        }
    }

    suspend fun recordCacheCleanup(timestamp: Long) {
        context.dataStore.edit { it[Keys.LAST_CLEANUP] = timestamp }
    }
}
