package com.openlist.android.data.remote.interceptor

import com.openlist.android.domain.model.ServerProfile
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class ActiveSessionHolder {

    @Volatile
    var activeProfile: ServerProfile? = null
        private set

    @Volatile
    var activeHttpUrl: HttpUrl? = null
        private set

    fun updateProfile(profile: ServerProfile?) {
        activeProfile = profile
        activeHttpUrl = profile?.normalizedServerUrl?.let { raw ->
            val withSlash = if (raw.endsWith("/")) raw else "$raw/"
            withSlash.toHttpUrlOrNull()
        }
    }

    companion object {
        const val PLACEHOLDER_HOST = "placeholder.openlist.invalid"
        const val PLACEHOLDER_BASE_URL = "https://placeholder.openlist.invalid/"
        const val HEADER_TARGET_SERVER_URL = "X-Target-Server-Url"
        const val HEADER_OVERRIDE_TOKEN = "X-Override-Token"
        const val HEADER_SKIP_AUTH = "X-Skip-Auth"
    }
}
