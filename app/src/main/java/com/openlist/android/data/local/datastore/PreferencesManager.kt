package com.openlist.android.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.openlist.android.domain.model.AppSettings
import com.openlist.android.domain.model.ServerProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.openListDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "openlist_preferences"
)

class PreferencesManager(
    context: Context,
    private val json: Json
) {
    private val dataStore = context.applicationContext.openListDataStore

    private val safePrefsFlow: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val serverProfilesFlow: Flow<List<ServerProfile>> = safePrefsFlow.map { prefs ->
        val raw = prefs[KEY_SERVER_PROFILES] ?: return@map emptyList()
        try {
            json.decodeFromString<List<ServerProfile>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    val activeServerIdFlow: Flow<String?> = safePrefsFlow.map { prefs ->
        prefs[KEY_ACTIVE_SERVER_ID]?.takeIf { it.isNotBlank() }
    }

    val appSettingsFlow: Flow<AppSettings> = safePrefsFlow.map { prefs ->
        val raw = prefs[KEY_APP_SETTINGS] ?: return@map AppSettings()
        try {
            json.decodeFromString<AppSettings>(raw)
        } catch (_: Exception) {
            AppSettings()
        }
    }

    suspend fun saveServerProfile(profile: ServerProfile, setActive: Boolean = true) {
        dataStore.edit { prefs ->
            val existing = prefs[KEY_SERVER_PROFILES]?.let {
                runCatching { json.decodeFromString<List<ServerProfile>>(it) }.getOrNull()
            }.orEmpty()

            val updated = buildList {
                var replaced = false
                for (item in existing) {
                    if (item.id == profile.id) {
                        add(profile)
                        replaced = true
                    } else {
                        add(item)
                    }
                }
                if (!replaced) add(profile)
            }
            prefs[KEY_SERVER_PROFILES] = json.encodeToString(updated)
            if (setActive || prefs[KEY_ACTIVE_SERVER_ID].isNullOrBlank()) {
                prefs[KEY_ACTIVE_SERVER_ID] = profile.id
            }
        }
    }

    suspend fun deleteServerProfile(profileId: String) {
        dataStore.edit { prefs ->
            val existing = prefs[KEY_SERVER_PROFILES]?.let {
                runCatching { json.decodeFromString<List<ServerProfile>>(it) }.getOrNull()
            }.orEmpty()
            val remaining = existing.filterNot { it.id == profileId }
            prefs[KEY_SERVER_PROFILES] = json.encodeToString(remaining)
            if (prefs[KEY_ACTIVE_SERVER_ID] == profileId) {
                val fallback = remaining.firstOrNull()?.id.orEmpty()
                if (fallback.isNotEmpty()) {
                    prefs[KEY_ACTIVE_SERVER_ID] = fallback
                } else {
                    prefs.remove(KEY_ACTIVE_SERVER_ID)
                }
            }
        }
    }

    suspend fun setActiveServerId(profileId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_SERVER_ID] = profileId
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_APP_SETTINGS]?.let {
                runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull()
            } ?: AppSettings()
            prefs[KEY_APP_SETTINGS] = json.encodeToString(transform(current))
        }
    }

    companion object {
        private val KEY_SERVER_PROFILES = stringPreferencesKey("server_profiles_v1")
        private val KEY_ACTIVE_SERVER_ID = stringPreferencesKey("active_server_id_v1")
        private val KEY_APP_SETTINGS = stringPreferencesKey("app_settings_v1")
    }
}
