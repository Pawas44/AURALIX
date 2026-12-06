package com.auralix.app.domain.repository

import kotlinx.coroutines.flow.StateFlow

data class AuthUser(
    val username: String,
    val expiryDate: String,
    val packageType: String,
    val sessionToken: String = "",
    val expiresAt: String = ""
)

data class MandatoryUpdateState(
    val latestVersionCode: Int,
    val minimumSupportedVersionCode: Int,
    val message: String,
    val updateUrl: String
)

/**
 * Domain contract for app session authentication, server-enforced anti-downgrade, and integrity verification.
 */
interface AuthRepository {
    val isLoggedIn: StateFlow<Boolean>
    val currentUser: StateFlow<AuthUser?>
    val isLoading: StateFlow<Boolean>
    val errorMessage: StateFlow<String?>
    val mandatoryUpdate: StateFlow<MandatoryUpdateState?>
    val securityViolation: StateFlow<String?>

    fun verifyCurrentSession(): Boolean
    fun login(username: String, password: String, onResult: (Boolean, String?) -> Unit)
    fun logout()
}
