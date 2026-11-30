package com.openlist.android.data.repository

import com.openlist.android.data.local.datastore.PreferencesManager
import com.openlist.android.data.local.db.DirectoryCacheDao
import com.openlist.android.data.local.session.FolderPasswordStore
import com.openlist.android.data.remote.OpenListApiService
import com.openlist.android.data.remote.dto.LoginRequest
import com.openlist.android.data.remote.dto.MeData
import com.openlist.android.data.remote.interceptor.ActiveSessionHolder
import com.openlist.android.data.remote.interceptor.AuthInterceptor
import com.openlist.android.domain.model.OpenListException
import com.openlist.android.domain.model.ServerProfile
import com.openlist.android.domain.model.UserProfile
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

class AuthRepository(
    private val apiService: OpenListApiService,
    private val preferencesManager: PreferencesManager,
    private val sessionHolder: ActiveSessionHolder,
    private val directoryCacheDao: DirectoryCacheDao,
    private val folderPasswordStore: FolderPasswordStore,
    externalScope: CoroutineScope
) {

    val profilesFlow: StateFlow<List<ServerProfile>> = preferencesManager.serverProfilesFlow
        .stateIn(externalScope, SharingStarted.Eagerly, emptyList())

    val activeProfileFlow: StateFlow<ServerProfile?> = combine(
        preferencesManager.serverProfilesFlow,
        preferencesManager.activeServerIdFlow
    ) { profiles, activeId ->
        val selected = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
        sessionHolder.updateProfile(selected)
        selected
    }.stateIn(externalScope, SharingStarted.Eagerly, null)

    fun normalizeAndValidateUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Server URL cannot be empty"))
        }
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val clean = withScheme.trimEnd('/')
        val parsed = "$clean/".toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid Server URL format"))
        if (parsed.host.isBlank()) {
            return Result.failure(IllegalArgumentException("Server host is missing"))
        }
        return Result.success(clean)
    }

    suspend fun loginWithCredentials(
        existingProfileId: String? = null,
        profileName: String,
        serverUrl: String,
        username: String,
        password: String,
        otpCode: String = ""
    ): Result<ServerProfile> = runCatching {
        val cleanUrl = normalizeAndValidateUrl(serverUrl).getOrThrow()
        if (username.isBlank()) {
            throw IllegalArgumentException("Username is required")
        }

        val loginResp = try {
            apiService.login(
                request = LoginRequest(
                    username = username.trim(),
                    password = password,
                    otpCode = otpCode.trim()
                ),
                targetServerUrl = cleanUrl
            )
        } catch (e: Exception) {
            throw OpenListException.NetworkFailure(
                e.message ?: "Unable to connect to OpenList server",
                e
            )
        }

        when (loginResp.code) {
            200 -> Unit
            402 -> throw OpenListException.OtpRequired(
                loginResp.message.ifBlank { "Two-factor authentication code required" }
            )
            401 -> throw OpenListException.Unauthorized(
                loginResp.message.ifBlank { "Invalid username or password" }
            )
            else -> throw OpenListException.ApiFailure(
                loginResp.code,
                loginResp.message.ifBlank { "Login failed (code ${loginResp.code})" }
            )
        }

        val token = loginResp.data?.token?.trim().orEmpty()
        if (token.isEmpty()) {
            throw OpenListException.ApiFailure(500, "Server returned an empty token")
        }

        val meResp = apiService.getMe(
            targetServerUrl = cleanUrl,
            overrideToken = token
        )
        val meData = if (meResp.code == 200) meResp.data else null

        val resolvedName = profileName.trim().ifBlank {
            extractDefaultProfileName(cleanUrl, username.trim())
        }
        val profile = ServerProfile(
            id = existingProfileId ?: UUID.randomUUID().toString(),
            name = resolvedName,
            serverUrl = cleanUrl,
            username = meData?.username?.ifBlank { username.trim() } ?: username.trim(),
            token = token,
            isGuest = false,
            basePath = FileUtils.normalizePath(meData?.basePath ?: "/"),
            lastConnectedAt = System.currentTimeMillis()
        )

        sessionHolder.updateProfile(profile)
        preferencesManager.saveServerProfile(profile, setActive = true)
        profile
    }

    suspend fun loginWithToken(
        existingProfileId: String? = null,
        profileName: String,
        serverUrl: String,
        rawToken: String
    ): Result<ServerProfile> = runCatching {
        val cleanUrl = normalizeAndValidateUrl(serverUrl).getOrThrow()
        val cleanToken = AuthInterceptor.sanitizeToken(rawToken)
        if (cleanToken.isEmpty()) {
            throw IllegalArgumentException("JWT / API token cannot be empty")
        }

        val meResp = try {
            apiService.getMe(
                targetServerUrl = cleanUrl,
                overrideToken = cleanToken
            )
        } catch (e: Exception) {
            throw OpenListException.NetworkFailure(
                e.message ?: "Unable to verify token against server",
                e
            )
        }

        if (meResp.code == 401) {
            throw OpenListException.Unauthorized(
                meResp.message.ifBlank { "Token is invalid or expired" }
            )
        }
        if (meResp.code != 200 || meResp.data == null) {
            throw OpenListException.ApiFailure(
                meResp.code,
                meResp.message.ifBlank { "Failed to verify token (code ${meResp.code})" }
            )
        }

        val me = meResp.data
        val resolvedName = profileName.trim().ifBlank {
            extractDefaultProfileName(cleanUrl, me.username.ifBlank { "Token" })
        }
        val profile = ServerProfile(
            id = existingProfileId ?: UUID.randomUUID().toString(),
            name = resolvedName,
            serverUrl = cleanUrl,
            username = me.username,
            token = cleanToken,
            isGuest = me.role == UserProfile.ROLE_GUEST,
            basePath = FileUtils.normalizePath(me.basePath),
            lastConnectedAt = System.currentTimeMillis()
        )

        sessionHolder.updateProfile(profile)
        preferencesManager.saveServerProfile(profile, setActive = true)
        profile
    }

    suspend fun connectAsGuest(
        existingProfileId: String? = null,
        profileName: String,
        serverUrl: String
    ): Result<ServerProfile> = runCatching {
        val cleanUrl = normalizeAndValidateUrl(serverUrl).getOrThrow()

        val meResp = try {
            apiService.getMe(
                targetServerUrl = cleanUrl,
                skipAuth = "true"
            )
        } catch (e: Exception) {
            throw OpenListException.NetworkFailure(
                e.message ?: "Unable to connect to OpenList server",
                e
            )
        }

        if (meResp.code == 401 || meResp.data?.disabled == true) {
            throw OpenListException.Unauthorized(
                meResp.message.ifBlank { "Guest browsing is disabled on this server. Please sign in." }
            )
        }
        if (meResp.code != 200) {
            throw OpenListException.ApiFailure(
                meResp.code,
                meResp.message.ifBlank { "Unable to verify guest access (code ${meResp.code})" }
            )
        }

        val me = meResp.data
        val resolvedName = profileName.trim().ifBlank {
            extractDefaultProfileName(cleanUrl, "Guest")
        }
        val profile = ServerProfile(
            id = existingProfileId ?: UUID.randomUUID().toString(),
            name = resolvedName,
            serverUrl = cleanUrl,
            username = "guest",
            token = "",
            isGuest = true,
            basePath = FileUtils.normalizePath(me?.basePath ?: "/"),
            lastConnectedAt = System.currentTimeMillis()
        )

        sessionHolder.updateProfile(profile)
        preferencesManager.saveServerProfile(profile, setActive = true)
        profile
    }

    suspend fun fetchActiveUserProfile(): Result<UserProfile> = runCatching {
        val active = activeProfileFlow.value ?: throw OpenListException.NoActiveServer()
        val resp = apiService.getMe(
            skipAuth = if (active.isGuest) "true" else null
        )
        if (resp.code == 401) {
            throw OpenListException.Unauthorized(resp.message.ifBlank { "Session expired" })
        }
        if (resp.code != 200 || resp.data == null) {
            throw OpenListException.ApiFailure(resp.code, resp.message.ifBlank { "Failed to load user profile" })
        }
        resp.data.toDomain()
    }

    suspend fun switchServer(profileId: String) {
        val target = profilesFlow.value.firstOrNull { it.id == profileId } ?: return
        sessionHolder.updateProfile(target)
        preferencesManager.setActiveServerId(profileId)
    }

    suspend fun deleteServer(profileId: String) {
        folderPasswordStore.clearForServer(profileId)
        directoryCacheDao.clearServerFiles(profileId)
        directoryCacheDao.clearServerMeta(profileId)
        preferencesManager.deleteServerProfile(profileId)
    }

    private fun extractDefaultProfileName(cleanUrl: String, userLabel: String): String {
        val host = "$cleanUrl/".toHttpUrlOrNull()?.host ?: cleanUrl
        return "$host ($userLabel)"
    }

    private fun MeData.toDomain(): UserProfile = UserProfile(
        id = id,
        username = username,
        basePath = FileUtils.normalizePath(basePath),
        role = role,
        disabled = disabled,
        permission = permission,
        otpEnabled = otp
    )
}
