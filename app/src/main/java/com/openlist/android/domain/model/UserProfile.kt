package com.openlist.android.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class UserProfile(
    val id: Long = 0L,
    val username: String = "",
    val basePath: String = "/",
    val role: Int = 0,
    val disabled: Boolean = false,
    val permission: Int = 0,
    val otpEnabled: Boolean = false
) {
    val isGuest: Boolean
        get() = role == ROLE_GUEST

    val isAdmin: Boolean
        get() = role == ROLE_ADMIN

    val canSeeHidden: Boolean
        get() = isAdmin || (permission and 1) != 0

    val canAccessWithoutPassword: Boolean
        get() = isAdmin || ((permission shr 1) and 1) != 0

    val canOfflineDownload: Boolean
        get() = isAdmin || ((permission shr 2) and 1) != 0

    val canMkdirOrUpload: Boolean
        get() = isAdmin || ((permission shr 3) and 1) != 0

    val canRename: Boolean
        get() = isAdmin || ((permission shr 4) and 1) != 0

    val canMove: Boolean
        get() = isAdmin || ((permission shr 5) and 1) != 0

    val canCopy: Boolean
        get() = isAdmin || ((permission shr 6) and 1) != 0

    val canRemove: Boolean
        get() = isAdmin || ((permission shr 7) and 1) != 0

    companion object {
        const val ROLE_GENERAL = 0
        const val ROLE_GUEST = 1
        const val ROLE_ADMIN = 2
    }
}
