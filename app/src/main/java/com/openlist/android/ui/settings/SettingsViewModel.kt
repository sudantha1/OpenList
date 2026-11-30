package com.openlist.android.ui.settings

import android.content.Context
import coil.Coil
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.data.repository.PlaybackRepository
import com.openlist.android.data.repository.SettingsRepository
import com.openlist.android.domain.model.AppSettings
import com.openlist.android.domain.model.CacheStats
import com.openlist.android.domain.model.ServerProfile
import com.openlist.android.domain.model.ThemeMode
import com.openlist.android.domain.model.VideoPlayerMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val playbackRepository: PlaybackRepository
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
    val profiles: StateFlow<List<ServerProfile>> = authRepository.profilesFlow
    val activeProfile: StateFlow<ServerProfile?> = authRepository.activeProfileFlow

    private val _cacheStats = MutableStateFlow(CacheStats())
    val cacheStats: StateFlow<CacheStats> = _cacheStats.asStateFlow()

    private val _isClearingCache = MutableStateFlow(false)
    val isClearingCache: StateFlow<Boolean> = _isClearingCache.asStateFlow()

    init {
        refreshCacheStats()
    }

    fun refreshCacheStats() {
        viewModelScope.launch {
            val loader = Coil.imageLoader(appContext)
            _cacheStats.value = settingsRepository.getCacheStats(loader)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setVideoPlayerMode(mode: VideoPlayerMode) {
        viewModelScope.launch { settingsRepository.setVideoPlayerMode(mode) }
    }

    fun setAutoResumePlayback(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoResumePlayback(enabled) }
    }

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setBackgroundAudioEnabled(enabled) }
    }

    fun clearAllCaches(onDone: () -> Unit) {
        viewModelScope.launch {
            _isClearingCache.value = true
            val loader = Coil.imageLoader(appContext)
            settingsRepository.clearCaches(loader)
            _cacheStats.value = settingsRepository.getCacheStats(loader)
            _isClearingCache.value = false
            onDone()
        }
    }

    fun clearPlaybackHistory(onDone: () -> Unit) {
        viewModelScope.launch {
            playbackRepository.clearAllProgress()
            onDone()
        }
    }

    fun switchServer(profileId: String) {
        viewModelScope.launch { authRepository.switchServer(profileId) }
    }

    fun deleteServer(profileId: String) {
        viewModelScope.launch { authRepository.deleteServer(profileId) }
    }

    companion object {
        fun factory(
            context: Context,
            settingsRepository: SettingsRepository,
            authRepository: AuthRepository,
            playbackRepository: PlaybackRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    appContext = context.applicationContext,
                    settingsRepository = settingsRepository,
                    authRepository = authRepository,
                    playbackRepository = playbackRepository
                ) as T
            }
        }
    }
}
