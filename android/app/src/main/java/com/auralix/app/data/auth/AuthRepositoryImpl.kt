package com.auralix.app.data.auth

import android.content.Context
import com.auralix.app.data.backup.GoogleDriveBackupEngine
import com.auralix.app.data.update.AppUpdateManager
import com.auralix.app.data.youtube.YouTubeSyncEngine
import com.auralix.app.domain.repository.AuthRepository
import com.auralix.app.domain.repository.AuthUser
import com.auralix.app.domain.repository.MandatoryUpdateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Default implementation of [AuthRepository] backed by Keystore AES-GCM encrypted session vault,
 * hardware-backed ECDSA device keypair, Google Play Integrity, and backend session/version authority.
 */
object AuthRepositoryImpl : AuthRepository {

    private var appContext: Context? = null

    @Volatile
    private var lastServerValidationAtMs: Long = 0L

    private val _isLoggedIn = MutableStateFlow(false)
    override val isLoggedIn = _isLoggedIn.asStateFlow()

    private val _currentUser = MutableStateFlow<AuthUser?>(null)
    override val currentUser = _currentUser.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    override val errorMessage = _errorMessage.asStateFlow()

    private val _mandatoryUpdate = MutableStateFlow<MandatoryUpdateState?>(null)
    override val mandatoryUpdate = _mandatoryUpdate.asStateFlow()

    private val _securityViolation = MutableStateFlow<String?>(null)
    override val securityViolation = _securityViolation.asStateFlow()

    fun getDeviceHwid(context: Context): String = AuthLocalDataSource.getDeviceHwid(context)

    fun verifySessionToken(context: Context): Boolean {
        if (_securityViolation.value != null || _mandatoryUpdate.value != null) return false
        return AuthLocalDataSource.verifySessionToken(context)
    }

    override fun verifyCurrentSession(): Boolean {
        val ctx = appContext ?: return false
        return verifySessionToken(ctx)
    }

    private fun handleIntegrityFailure(
        context: Context,
        assessment: IntegrityAssessment,
        username: String = _currentUser.value?.username.orEmpty(),
        sessionToken: String = _currentUser.value?.sessionToken.orEmpty()
    ) {
        val versionCode = AuthLocalDataSource.getInstalledVersionCode(context)
        val codeTag = assessment.criticalViolations.firstOrNull() ?: "INTEGRITY_CHECK"
        AuthLocalDataSource.clearSession(context)
        _currentUser.value = null
        _isLoggedIn.value = false
        _securityViolation.value =
            "Security verification failed [$codeTag]. Please install the official untouched AURALIX release."

        CoroutineScope(Dispatchers.IO).launch {
            AuthRemoteDataSource.reportSecurityEvent(
                eventType = "TAMPER_DETECTED",
                severity = "CRITICAL",
                username = username,
                versionCode = versionCode,
                packageName = assessment.packageName,
                summary = assessment.criticalViolations.joinToString(","),
                sessionToken = sessionToken
            )
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        val assessment = SecurityEngine.getLastAssessment(context)
        if (!assessment.isTrusted) {
            handleIntegrityFailure(context, assessment)
            return
        }
        _securityViolation.value = null

        val user = AuthLocalDataSource.readVerifiedUser(context)
        if (user != null) {
            _currentUser.value = user
            _isLoggedIn.value = true
            refreshAndValidateSession(context, force = true)
        } else {
            AuthLocalDataSource.clearSession(context)
            _currentUser.value = null
            _isLoggedIn.value = false
            checkServerVersionPolicyAsync(context)
        }
    }

    private fun checkServerVersionPolicyAsync(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            val versionCode = AuthLocalDataSource.getInstalledVersionCode(context)
            val update = AuthRemoteDataSource.fetchVersionPolicy(versionCode)
            if (update != null) {
                _mandatoryUpdate.value = update
            }
        }
    }

    fun refreshAndValidateSession(context: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastServerValidationAtMs < 60_000L) return

        val currentAssessment = SecurityEngine.getLastAssessment(context)
        if (!currentAssessment.isTrusted) {
            handleIntegrityFailure(context, currentAssessment)
            return
        }

        val current = _currentUser.value ?: AuthLocalDataSource.readVerifiedUser(context) ?: return
        lastServerValidationAtMs = now

        CoroutineScope(Dispatchers.IO).launch {
            val versionCode = AuthLocalDataSource.getInstalledVersionCode(context)
            val versionName = AuthLocalDataSource.getInstalledVersionName(context)
            val nonce = AuthRemoteDataSource.requestChallengeNonce("validate", versionCode).orEmpty()
            val proof = if (nonce.isNotBlank()) {
                val payload = DeviceKeyManager.buildCanonicalSigningPayload(
                    action = "validate",
                    username = current.username,
                    nonce = nonce,
                    versionCode = versionCode,
                    packageName = currentAssessment.packageName,
                    certSha256 = currentAssessment.signingCertSha256
                )
                DeviceKeyManager.signChallenge(payload)
            } else {
                DeviceKeyManager.DeviceProof(
                    publicKeySpki = DeviceKeyManager.getPublicKeySpkiBase64(),
                    signature = ""
                )
            }
            val pubKey = proof.publicKeySpki
            val signature = proof.signature

            val piToken = if (nonce.isNotBlank()) {
                when (val pi = PlayIntegrityHelper.requestIntegrityToken(context, nonce)) {
                    is PlayIntegrityHelper.IntegrityTokenOutcome.Token -> pi.value
                    is PlayIntegrityHelper.IntegrityTokenOutcome.Unavailable -> null
                }
            } else null

            when (
                val res = AuthRemoteDataSource.validateSession(
                    sessionToken = current.sessionToken,
                    versionCode = versionCode,
                    versionName = versionName,
                    packageName = currentAssessment.packageName,
                    certSha256 = currentAssessment.signingCertSha256,
                    challengeNonce = nonce,
                    devicePublicKeySpki = pubKey,
                    deviceSignature = signature,
                    integrityToken = piToken
                )
            ) {
                is AuthRemoteDataSource.SessionValidationResult.Valid -> {
                    val refreshed = current.copy(
                        expiryDate = res.expiryDate.ifBlank { current.expiryDate },
                        packageType = res.packageTier.ifBlank { current.packageType },
                        expiresAt = res.expiresAt.ifBlank { current.expiresAt }
                    )
                    AuthLocalDataSource.saveSession(context, refreshed)
                    _currentUser.value = refreshed
                    _isLoggedIn.value = true
                    _mandatoryUpdate.value = res.mandatoryUpdate
                }

                is AuthRemoteDataSource.SessionValidationResult.UpdateRequired -> {
                    AuthLocalDataSource.clearSession(context)
                    _currentUser.value = null
                    _isLoggedIn.value = false
                    _mandatoryUpdate.value = res.updateState
                }

                is AuthRemoteDataSource.SessionValidationResult.Invalid -> {
                    AuthLocalDataSource.clearSession(context)
                    _currentUser.value = null
                    _isLoggedIn.value = false
                    if (res.isTamperOrSecurity) {
                        _securityViolation.value = res.reason
                    } else {
                        _errorMessage.value = res.reason
                    }
                }

                is AuthRemoteDataSource.SessionValidationResult.NetworkError -> {
                    // Fail safely when local vault token is still valid and non-tampered; server check retries on next resume
                }
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    override fun login(username: String, password: String, onResult: (Boolean, String?) -> Unit) {
        val ctx = appContext
        if (ctx == null) {
            val err = "Authentication service not initialized"
            _errorMessage.value = err
            onResult(false, err)
            return
        }
        login(ctx, username, password, onResult)
    }

    fun login(
        context: Context,
        usernameInput: String,
        passwordInput: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        appContext = context.applicationContext
        val username = usernameInput.trim()
        val password = passwordInput.trim()

        val assessment = SecurityEngine.getLastAssessment(context)
        if (!assessment.isTrusted) {
            handleIntegrityFailure(context, assessment, username = username)
            val err = _securityViolation.value ?: "Security verification failed"
            onResult(false, err)
            return
        }

        if (username.isBlank() || password.isBlank()) {
            val err = "Please enter both username and password"
            _errorMessage.value = err
            onResult(false, err)
            return
        }

        _isLoading.value = true
        _errorMessage.value = null

        CoroutineScope(Dispatchers.IO).launch {
            val versionCode = AuthLocalDataSource.getInstalledVersionCode(context)
            val versionName = AuthLocalDataSource.getInstalledVersionName(context)
            val nonce = AuthRemoteDataSource.requestChallengeNonce("login", versionCode)
            if (nonce.isNullOrBlank()) {
                _isLoading.value = false
                val err = "Could not establish secure session challenge with server."
                _errorMessage.value = err
                withContext(Dispatchers.Main) { onResult(false, err) }
                return@launch
            }

            val prePayload = DeviceKeyManager.buildCanonicalSigningPayload(
                action = "login",
                username = username,
                nonce = nonce,
                versionCode = versionCode,
                packageName = assessment.packageName,
                certSha256 = assessment.signingCertSha256
            )
            val proof = DeviceKeyManager.signChallenge(prePayload)
            val pubKey = proof.publicKeySpki
            val signature = proof.signature
            val piToken = when (val pi = PlayIntegrityHelper.requestIntegrityToken(context, nonce)) {
                is PlayIntegrityHelper.IntegrityTokenOutcome.Token -> pi.value
                is PlayIntegrityHelper.IntegrityTokenOutcome.Unavailable -> null
            }

            when (
                val res = AuthRemoteDataSource.login(
                    username = username,
                    password = password,
                    versionCode = versionCode,
                    versionName = versionName,
                    packageName = assessment.packageName,
                    certSha256 = assessment.signingCertSha256,
                    challengeNonce = nonce,
                    devicePublicKeySpki = pubKey,
                    deviceSignature = signature,
                    integrityToken = piToken,
                    androidDeviceId = AuthLocalDataSource.getScopedAndroidId(context)
                )
            ) {
                is AuthRemoteDataSource.RemoteLoginResponse.Success -> {
                    val user = AuthUser(
                        username = username,
                        expiryDate = res.expiryDate,
                        packageType = res.packageTier,
                        sessionToken = res.sessionToken,
                        expiresAt = res.expiresAt
                    )
                    AuthLocalDataSource.saveSession(context, user)
                    lastServerValidationAtMs = System.currentTimeMillis()
                    _mandatoryUpdate.value = res.mandatoryUpdate
                    _securityViolation.value = null
                    _currentUser.value = user
                    _isLoggedIn.value = true
                    _isLoading.value = false
                    _errorMessage.value = null

                    CoroutineScope(Dispatchers.IO).launch {
                        GoogleDriveBackupEngine.checkAndAutoRestoreOnInstall(context)
                        YouTubeSyncEngine.syncAllUserData()
                        AppUpdateManager.checkForUpdates(context)
                        AppUpdateManager.startPeriodicChecks(context)
                    }

                    withContext(Dispatchers.Main) {
                        onResult(true, null)
                    }
                }

                is AuthRemoteDataSource.RemoteLoginResponse.UpdateRequired -> {
                    _isLoading.value = false
                    _mandatoryUpdate.value = res.updateState
                    _errorMessage.value = res.updateState.message
                    withContext(Dispatchers.Main) { onResult(false, res.updateState.message) }
                }

                is AuthRemoteDataSource.RemoteLoginResponse.SecurityRejected -> {
                    _isLoading.value = false
                    _securityViolation.value = res.userMessage
                    _errorMessage.value = res.userMessage
                    withContext(Dispatchers.Main) { onResult(false, res.userMessage) }
                }

                is AuthRemoteDataSource.RemoteLoginResponse.Failure -> {
                    _isLoading.value = false
                    _errorMessage.value = res.userMessage
                    withContext(Dispatchers.Main) { onResult(false, res.userMessage) }
                }
            }
        }
    }

    override fun logout() {
        val ctx = appContext
        if (ctx != null) {
            logout(ctx)
        } else {
            _currentUser.value = null
            _isLoggedIn.value = false
            _errorMessage.value = null
        }
    }

    fun logout(context: Context) {
        val existingToken = _currentUser.value?.sessionToken
            ?: AuthLocalDataSource.readVerifiedUser(context)?.sessionToken
            ?: ""
        val versionCode = AuthLocalDataSource.getInstalledVersionCode(context)

        AuthLocalDataSource.clearSession(context)
        _currentUser.value = null
        _isLoggedIn.value = false
        _errorMessage.value = null

        if (existingToken.isNotBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                AuthRemoteDataSource.logout(existingToken, versionCode)
            }
        }
    }
}
