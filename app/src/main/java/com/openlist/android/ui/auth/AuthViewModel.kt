package com.openlist.android.ui.auth

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlist.android.data.repository.AuthRepository
import com.openlist.android.domain.model.OpenListException
import com.openlist.android.domain.model.ServerProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthMode(val title: String) {
    CREDENTIALS("Credentials"),
    TOKEN("Direct Token"),
    GUEST("Guest Mode")
}

@Immutable
data class AuthUiState(
    val editingProfileId: String? = null,
    val profileName: String = "",
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val otpCode: String = "",
    val directToken: String = "",
    val mode: AuthMode = AuthMode.CREDENTIALS,
    val isLoading: Boolean = false,
    val showOtpDialog: Boolean = false,
    val errorMessage: String? = null
)

class AuthViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    val savedProfiles: StateFlow<List<ServerProfile>> = authRepository.profilesFlow

    fun loadForEdit(profile: ServerProfile?) {
        if (profile == null) {
            _uiState.value = AuthUiState()
            return
        }
        val mode = when {
            profile.isGuest -> AuthMode.GUEST
            profile.username.isBlank() && profile.token.isNotBlank() -> AuthMode.TOKEN
            else -> AuthMode.CREDENTIALS
        }
        _uiState.value = AuthUiState(
            editingProfileId = profile.id,
            profileName = profile.name,
            serverUrl = profile.serverUrl,
            username = profile.username,
            directToken = profile.token,
            mode = mode
        )
    }

    fun onProfileNameChange(value: String) {
        _uiState.update { it.copy(profileName = value, errorMessage = null) }
    }

    fun onServerUrlChange(value: String) {
        _uiState.update { it.copy(serverUrl = value, errorMessage = null) }
    }

    fun onUsernameChange(value: String) {
        _uiState.update { it.copy(username = value, errorMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    fun onOtpChange(value: String) {
        _uiState.update { it.copy(otpCode = value, errorMessage = null) }
    }

    fun onDirectTokenChange(value: String) {
        _uiState.update { it.copy(directToken = value, errorMessage = null) }
    }

    fun onModeChange(mode: AuthMode) {
        _uiState.update { it.copy(mode = mode, errorMessage = null) }
    }

    fun dismissOtpDialog() {
        _uiState.update { it.copy(showOtpDialog = false, otpCode = "") }
    }

    fun connect(onSuccess: (ServerProfile) -> Unit) {
        val state = _uiState.value
        if (state.isLoading) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = when (state.mode) {
                AuthMode.CREDENTIALS -> authRepository.loginWithCredentials(
                    existingProfileId = state.editingProfileId,
                    profileName = state.profileName,
                    serverUrl = state.serverUrl,
                    username = state.username,
                    password = state.password,
                    otpCode = state.otpCode
                )
                AuthMode.TOKEN -> authRepository.loginWithToken(
                    existingProfileId = state.editingProfileId,
                    profileName = state.profileName,
                    serverUrl = state.serverUrl,
                    rawToken = state.directToken
                )
                AuthMode.GUEST -> authRepository.connectAsGuest(
                    existingProfileId = state.editingProfileId,
                    profileName = state.profileName,
                    serverUrl = state.serverUrl
                )
            }

            result.fold(
                onSuccess = { profile ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            showOtpDialog = false,
                            otpCode = "",
                            errorMessage = null
                        )
                    }
                    onSuccess(profile)
                },
                onFailure = { error ->
                    if (error is OpenListException.OtpRequired) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                showOtpDialog = true,
                                errorMessage = if (state.otpCode.isNotBlank()) error.message else null
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = error.message ?: "Connection failed"
                            )
                        }
                    }
                }
            )
        }
    }

    fun selectExistingProfile(profileId: String, onSwitched: () -> Unit) {
        viewModelScope.launch {
            authRepository.switchServer(profileId)
            onSwitched()
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            authRepository.deleteServer(profileId)
        }
    }

    companion object {
        fun factory(authRepository: AuthRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AuthViewModel(authRepository) as T
                }
            }
    }
}
