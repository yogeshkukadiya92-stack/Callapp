package com.callflow.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callflow.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

data class SignupUiState(
    val name: String = "", val workspaceName: String = "", val email: String = "",
    val password: String = "", val confirmation: String = "", val loading: Boolean = false,
    val created: Boolean = false, val confirmationRequired: Boolean = false, val signedIn: Boolean = false, val error: String? = null,
)

internal fun signupValidation(state: SignupUiState): String? = when {
    state.name.trim().length !in 2..160 -> "Enter your name (2–160 characters)."
    state.workspaceName.trim().length !in 2..160 -> "Enter a workspace name (2–160 characters)."
    state.email.trim().length > 254 || !Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(state.email.trim()) -> "Enter a valid email address."
    state.password.length !in 8..128 || state.password.isBlank() -> "Use a password of 8–128 characters."
    state.password != state.confirmation -> "Passwords do not match."
    else -> null
}

@HiltViewModel
class SignupViewModel @Inject constructor(private val repository: AuthRepository) : ViewModel() {
    val state = MutableStateFlow(SignupUiState())
    fun edit(update: (SignupUiState) -> SignupUiState) {
        if (!state.value.loading) state.value = update(state.value).copy(error = null)
    }
    fun reset() { if (!state.value.loading) state.value = SignupUiState() }
    fun signup() {
        val current = state.value
        if (current.loading || current.created) return
        signupValidation(current)?.let { state.value = current.copy(error = it); return }
        state.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            repository.signup(current.name.trim(), current.workspaceName.trim(), current.email.trim().lowercase(), current.password).fold(
                onSuccess = { outcome ->
                    val email = current.email.trim().lowercase()
                    if (outcome == com.callflow.app.domain.repository.SignupResult.EMAIL_CONFIRMATION_REQUIRED) {
                        state.value = SignupUiState(email = email, created = true, confirmationRequired = true)
                    } else {
                        repository.login(email, current.password).fold(
                            onSuccess = { state.value = SignupUiState(email = email, created = true, signedIn = true) },
                            onFailure = { state.value = SignupUiState(email = email, created = true, error = "Account created. Please sign in to continue.") },
                        )
                    }
                },
                onFailure = { error -> state.value = current.copy(error = when (error) {
                    is HttpException -> when (error.code()) {
                        400 -> "Check your name, workspace, email and password."
                        409 -> "Could not create this account. Try signing in or contact support."
                        429 -> "Too many signup attempts. Please try again later."
                        404, 405 -> "Signup is not available on this connection. Contact support."
                        else -> "Signup is temporarily unavailable. Please try again later."
                    }
                    is IOException -> "Could not connect. Check your internet. If you already submitted, try signing in before retrying."
                    else -> "Could not create your account. Please try again later."
                }) },
            )
        }
    }
}
