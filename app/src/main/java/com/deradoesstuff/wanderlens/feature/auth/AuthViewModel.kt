package com.deradoesstuff.wanderlens.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthError
import com.deradoesstuff.wanderlens.domain.model.AuthResult
import com.deradoesstuff.wanderlens.domain.model.AuthState
import com.deradoesstuff.wanderlens.domain.model.userFacingMessage
import com.deradoesstuff.wanderlens.domain.repository.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Password policy mirrored from the backend so the user is told before a round trip. */
const val MIN_PASSWORD_LENGTH = 15
const val MAX_PASSWORD_LENGTH = 128

data class AuthUiState(
    val state: AuthState = AuthState.Initializing,
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val currentPassword: String = "",
    val newPassword: String = "",
    val confirmNewPassword: String = "",
    val passwordVisible: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    /** Which form the user is on. */
    val screen: Screen = Screen.LOGIN,
) {
    enum class Screen { LOGIN, REGISTER, CHANGE_PASSWORD }

    val isSignedIn: Boolean get() = state is AuthState.Authenticated

    val account: Account? get() = (state as? AuthState.Authenticated)?.account

    /** Arabic-free local validation: the backend repeats it, and it is the authority. */
    val emailError: String?
        get() = when {
            email.isBlank() -> null
            !email.contains("@") || !email.substringAfter("@").contains(".") ->
                "Enter a valid email address."
            else -> null
        }

    val passwordError: String?
        get() = when {
            password.isEmpty() -> null
            password.length < MIN_PASSWORD_LENGTH ->
                "Use at least $MIN_PASSWORD_LENGTH characters."
            password.length > MAX_PASSWORD_LENGTH ->
                "Passwords are limited to $MAX_PASSWORD_LENGTH characters."
            else -> null
        }

    val confirmError: String?
        get() = if (confirmPassword.isNotEmpty() && confirmPassword != password) {
            "The passwords do not match."
        } else {
            null
        }

    val canSubmitLogin: Boolean
        get() = !isSubmitting && email.isNotBlank() && password.isNotEmpty() &&
            emailError == null

    val canSubmitRegister: Boolean
        get() = !isSubmitting && email.isNotBlank() && password.isNotEmpty() &&
            confirmPassword.isNotEmpty() && emailError == null &&
            passwordError == null && confirmError == null

    val canSubmitChangePassword: Boolean
        get() = !isSubmitting && currentPassword.isNotEmpty() &&
            newPassword.length >= MIN_PASSWORD_LENGTH &&
            newPassword.length <= MAX_PASSWORD_LENGTH && newPassword != currentPassword &&
            confirmNewPassword == newPassword
}

/**
 * Authentication state and forms (P10.1).
 *
 * Deliberately keeps the settled [AuthState] separate from the form fields, so a failed
 * login does not look like a signed-out session and a restored session is not overwritten
 * by a stale form.
 *
 * A network failure while verifying a restored session leaves the account signed in
 * (`offline = true`): server-side revocation cannot be checked offline, which is a
 * documented limitation rather than a silent downgrade to "no session".
 */
class AuthViewModel(
    private val repository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private var verifyJobStarted = false

    /** Restore the stored session and verify it once. Never triggers an AI call. */
    fun initialize() {
        if (verifyJobStarted) return
        verifyJobStarted = true
        val restored = repository.currentSession
        if (restored == null) {
            _state.update { it.copy(state = AuthState.Unauthenticated) }
            return
        }
        _state.update { it.copy(state = AuthState.Authenticated(restored.account, offline = true)) }
        viewModelScope.launch {
            when (val result = repository.verifySession()) {
                is AuthResult.Success ->
                    _state.update { it.copy(state = AuthState.Authenticated(result.data)) }

                is AuthResult.Failure -> when (val error = result.error) {
                    // A rejected session is over: sign in again. Local data is untouched.
                    AuthError.Unauthenticated, AuthError.SessionExpired -> _state.update {
                        it.copy(state = AuthState.SessionExpired(error.userFacingMessage()))
                    }
                    // Anything else (most often "backend down") keeps the session.
                    else -> Unit
                }
            }
        }
    }

    // ------------------------------------------------------------------- forms
    fun showLogin() = _state.update {
        it.copy(screen = AuthUiState.Screen.LOGIN, error = null, notice = null, password = "")
    }

    fun showRegister() = _state.update {
        it.copy(screen = AuthUiState.Screen.REGISTER, error = null, notice = null)
    }

    fun showChangePassword() = _state.update {
        it.copy(
            screen = AuthUiState.Screen.CHANGE_PASSWORD,
            error = null,
            notice = null,
            currentPassword = "",
            newPassword = "",
            confirmNewPassword = "",
        )
    }

    fun setEmail(value: String) = _state.update { it.copy(email = value.trim(), error = null) }
    fun setPassword(value: String) = _state.update { it.copy(password = value, error = null) }
    fun setConfirmPassword(value: String) =
        _state.update { it.copy(confirmPassword = value, error = null) }

    fun setCurrentPassword(value: String) =
        _state.update { it.copy(currentPassword = value, error = null) }

    fun setNewPassword(value: String) =
        _state.update { it.copy(newPassword = value, error = null) }

    fun setConfirmNewPassword(value: String) =
        _state.update { it.copy(confirmNewPassword = value, error = null) }

    fun togglePasswordVisibility() =
        _state.update { it.copy(passwordVisible = !it.passwordVisible) }

    fun dismissFeedback() = _state.update { it.copy(error = null, notice = null) }

    // ------------------------------------------------------------------ actions
    /** Sign in. A second tap while a request is in flight is ignored. */
    fun login() {
        val current = _state.value
        if (!current.canSubmitLogin) return
        _state.update { it.copy(isSubmitting = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                when (val result = repository.login(current.email, current.password)) {
                    is AuthResult.Success -> _state.update {
                        it.copy(
                            isSubmitting = false,
                            state = AuthState.Authenticated(result.data),
                            password = "",
                            error = null,
                        )
                    }
                    is AuthResult.Failure -> _state.update {
                        it.copy(isSubmitting = false, error = result.error.userFacingMessage())
                    }
                }
            } catch (e: CancellationException) {
                // The ViewModel is going away: never leave a spinner stuck, never swallow.
                _state.update { it.copy(isSubmitting = false) }
                throw e
            }
        }
    }

    fun register() {
        val current = _state.value
        if (!current.canSubmitRegister) return
        _state.update { it.copy(isSubmitting = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                when (val result = repository.register(current.email, current.password)) {
                    is AuthResult.Success -> _state.update {
                        it.copy(
                            isSubmitting = false,
                            state = AuthState.Authenticated(result.data),
                            password = "",
                            confirmPassword = "",
                            error = null,
                        )
                    }
                    is AuthResult.Failure -> _state.update {
                        it.copy(isSubmitting = false, error = result.error.userFacingMessage())
                    }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(isSubmitting = false) }
                throw e
            }
        }
    }

    fun changePassword() {
        val current = _state.value
        if (!current.canSubmitChangePassword) return
        _state.update { it.copy(isSubmitting = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                when (
                    val result = repository.changePassword(current.currentPassword, current.newPassword)
                ) {
                    is AuthResult.Success -> _state.update {
                        it.copy(
                            isSubmitting = false,
                            state = AuthState.Authenticated(result.data),
                            screen = AuthUiState.Screen.LOGIN,
                            currentPassword = "",
                            newPassword = "",
                            confirmNewPassword = "",
                            notice = "Password changed. Other devices were signed out.",
                        )
                    }
                    is AuthResult.Failure -> _state.update {
                        it.copy(isSubmitting = false, error = result.error.userFacingMessage())
                    }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(isSubmitting = false) }
                throw e
            }
        }
    }

    /** Sign out. The workspace is released by the caller after the state settles. */
    fun logout() {
        _state.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            try {
                repository.logout()
            } catch (e: CancellationException) {
                throw e
            } finally {
                // Local state is cleared regardless: the user asked to sign out.
                _state.update {
                    AuthUiState(
                        state = AuthState.Unauthenticated,
                        screen = it.screen,
                        notice = "Signed out. Your travel data is still on this device.",
                    )
                }
            }
        }
    }

    companion object {
        fun factory(repository: AuthRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { AuthViewModel(repository) }
        }
    }
}
