package dev.baechka.hcgateway.ui.login

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.baechka.hcgateway.data.local.SyncPreferences
import dev.baechka.hcgateway.di.AppModule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isSuccess: Boolean = false
)

class LoginViewModel(
    private val appContext: Context,
    private val syncPreferences: SyncPreferences
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        LoginUiState(serverUrl = syncPreferences.getServerUrl() ?: "")
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun onServerUrlChange(url: String) {
        _uiState.value = _uiState.value.copy(serverUrl = url, errorMessage = null)
    }

    fun onUsernameChange(username: String) {
        _uiState.value = _uiState.value.copy(username = username, errorMessage = null)
    }

    fun onPasswordChange(password: String) {
        _uiState.value = _uiState.value.copy(password = password, errorMessage = null)
    }

    fun togglePasswordVisibility() {
        _uiState.value = _uiState.value.copy(passwordVisible = !_uiState.value.passwordVisible)
    }

    fun login() {
        val serverUrl = _uiState.value.serverUrl.trim()
        if (serverUrl.isBlank()) {
            _uiState.value = _uiState.value.copy(errorMessage = "Укажите URL сервера")
            return
        }

        val normalizedUrl = if (serverUrl.endsWith("/")) serverUrl else "$serverUrl/"
        syncPreferences.saveServerUrl(normalizedUrl)
        AppModule.resetApiService()

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)

            val loginUseCase = AppModule.provideLoginUseCase(appContext)
            val result = loginUseCase(
                _uiState.value.username.trim(),
                _uiState.value.password.trim()
            )

            result.fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isSuccess = true
                    )
                },
                onFailure = { exception ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        errorMessage = exception.message ?: "Ошибка входа"
                    )
                }
            )
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }
}
