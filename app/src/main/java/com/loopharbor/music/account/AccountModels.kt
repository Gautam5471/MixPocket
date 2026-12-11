package com.loopharbor.music.account

import com.loopharbor.music.data.local.GUEST_OWNER_ID

data class AuthUser(
    val uid: String,
    val email: String,
    val displayName: String,
)

data class AccountState(
    val isFirebaseConfigured: Boolean = false,
    val currentUser: AuthUser? = null,
    val ownerId: String = GUEST_OWNER_ID,
    val profileSyncPending: Boolean = false,
    val showGuestImportPrompt: Boolean = false,
    val isSyncing: Boolean = false,
    val lastSyncError: String? = null,
) {
    val isSignedIn: Boolean get() = currentUser != null
}

sealed interface AuthActionResult {
    data object Success : AuthActionResult
    data class Error(val message: String) : AuthActionResult
}

object AuthValidator {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateDisplayName(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> "Display name is required"
            trimmed.length < 2 -> "Display name must be at least 2 characters"
            trimmed.length > 50 -> "Display name must be 50 characters or fewer"
            else -> null
        }
    }

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> "Email is required"
            !EMAIL_REGEX.matches(trimmed) -> "Enter a valid email address"
            else -> null
        }
    }

    fun validatePassword(password: String): String? {
        return when {
            password.isEmpty() -> "Password is required"
            password.length < 6 -> "Password must be at least 6 characters"
            else -> null
        }
    }

    fun validateConfirmPassword(password: String, confirm: String): String? {
        return when {
            confirm.isEmpty() -> "Please confirm your password"
            password != confirm -> "Passwords do not match"
            else -> null
        }
    }
}
