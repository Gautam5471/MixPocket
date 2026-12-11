package com.loopharbor.music.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loopharbor.music.LoopHarborApplication
import com.loopharbor.music.account.AccountState
import com.loopharbor.music.account.AuthActionResult
import com.loopharbor.music.account.AuthValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthFormUiState(
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val accountManager = (application as LoopHarborApplication).accountManager

    val accountState: StateFlow<AccountState> = accountManager.accountState

    private val _formState = MutableStateFlow(AuthFormUiState())
    val formState: StateFlow<AuthFormUiState> = _formState.asStateFlow()

    fun clearFormMessages() {
        _formState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun signUp(
        displayName: String,
        email: String,
        password: String,
        confirmPassword: String,
        onSuccess: () -> Unit,
    ) {
        if (_formState.value.isSubmitting) return
        val validationError = AuthValidator.validateDisplayName(displayName)
            ?: AuthValidator.validateEmail(email)
            ?: AuthValidator.validatePassword(password)
            ?: AuthValidator.validateConfirmPassword(password, confirmPassword)
        if (validationError != null) {
            _formState.update { it.copy(errorMessage = validationError, infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSubmitting = true, errorMessage = null, infoMessage = null) }
            when (val res = accountManager.signUp(displayName, email, password)) {
                AuthActionResult.Success -> {
                    _formState.update { it.copy(isSubmitting = false) }
                    onSuccess()
                }
                is AuthActionResult.Error -> {
                    _formState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun logIn(
        email: String,
        password: String,
        onSuccess: () -> Unit,
    ) {
        if (_formState.value.isSubmitting) return
        val validationError = AuthValidator.validateEmail(email)
            ?: AuthValidator.validatePassword(password)
        if (validationError != null) {
            _formState.update { it.copy(errorMessage = validationError, infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSubmitting = true, errorMessage = null, infoMessage = null) }
            when (val res = accountManager.logIn(email, password)) {
                AuthActionResult.Success -> {
                    _formState.update { it.copy(isSubmitting = false) }
                    onSuccess()
                }
                is AuthActionResult.Error -> {
                    _formState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun sendPasswordReset(email: String) {
        if (_formState.value.isSubmitting) return
        val validationError = AuthValidator.validateEmail(email)
        if (validationError != null) {
            _formState.update { it.copy(errorMessage = validationError, infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSubmitting = true, errorMessage = null, infoMessage = null) }
            when (val res = accountManager.sendPasswordReset(email)) {
                AuthActionResult.Success -> {
                    _formState.update {
                        it.copy(
                            isSubmitting = false,
                            infoMessage = "Password reset email sent to ${email.trim()}.",
                        )
                    }
                }
                is AuthActionResult.Error -> {
                    _formState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun signOut() {
        accountManager.signOut()
    }

    fun retryProfileSync() {
        accountManager.retryProfileSync()
    }
}
