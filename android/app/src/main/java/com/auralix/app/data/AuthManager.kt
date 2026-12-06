package com.auralix.app.data

import android.content.Context
import com.auralix.app.data.auth.AuthRepositoryImpl

/**
 * Backward-compatible facade over [AuthRepositoryImpl].
 */
object AuthManager {

    val isLoggedIn = AuthRepositoryImpl.isLoggedIn
    val currentUser = AuthRepositoryImpl.currentUser
    val isLoading = AuthRepositoryImpl.isLoading
    val errorMessage = AuthRepositoryImpl.errorMessage
    val mandatoryUpdate = AuthRepositoryImpl.mandatoryUpdate
    val securityViolation = AuthRepositoryImpl.securityViolation

    fun getDeviceHwid(context: Context): String = AuthRepositoryImpl.getDeviceHwid(context)

    fun verifySessionToken(context: Context): Boolean = AuthRepositoryImpl.verifySessionToken(context)

    fun init(context: Context) = AuthRepositoryImpl.init(context)

    fun refreshAndValidateSession(context: Context, force: Boolean = false) =
        AuthRepositoryImpl.refreshAndValidateSession(context, force)

    fun clearError() = AuthRepositoryImpl.clearError()

    fun login(
        context: Context,
        usernameInput: String,
        passwordInput: String,
        onResult: (Boolean, String?) -> Unit
    ) = AuthRepositoryImpl.login(context, usernameInput, passwordInput, onResult)

    fun logout(context: Context) = AuthRepositoryImpl.logout(context)
}
