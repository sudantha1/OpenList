package com.openlist.android.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class ServerProfile(
    val id: String,
    val name: String,
    val serverUrl: String,
    val username: String = "",
    val token: String = "",
    val isGuest: Boolean = false,
    val basePath: String = "/",
    val lastConnectedAt: Long = 0L
) {
    val normalizedServerUrl: String
        get() = serverUrl.trim().trimEnd('/')

    val displaySubtitle: String
        get() = when {
            isGuest -> "Guest · $normalizedServerUrl"
            username.isNotBlank() -> "$username · $normalizedServerUrl"
            else -> "Token · $normalizedServerUrl"
        }
}
