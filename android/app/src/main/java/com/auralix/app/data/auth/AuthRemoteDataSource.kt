package com.auralix.app.data.auth

import android.os.Build
import com.auralix.app.domain.repository.MandatoryUpdateState
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Remote authentication & security client for the Vercel/Express backend.
 */
object AuthRemoteDataSource {

    private const val BASE_URL = "https://backend-alpha-topaz-68.vercel.app"
    private const val AUTH_URL = "$BASE_URL/api/auth/"
    private const val CHALLENGE_URL = "$BASE_URL/api/security/challenge"
    private const val VALIDATE_URL = "$BASE_URL/api/session/validate"
    private const val LOGOUT_URL = "$BASE_URL/api/auth/logout"
    private const val POLICY_URL = "$BASE_URL/api/app/policy"
    private const val EVENTS_URL = "$BASE_URL/api/security/events"

    sealed interface RemoteLoginResponse {
        data class Success(
            val expiryDate: String,
            val packageTier: String,
            val sessionToken: String,
            val expiresAt: String,
            val mandatoryUpdate: MandatoryUpdateState? = null
        ) : RemoteLoginResponse

        data class UpdateRequired(val updateState: MandatoryUpdateState) : RemoteLoginResponse
        data class SecurityRejected(val userMessage: String) : RemoteLoginResponse
        data class Failure(val userMessage: String) : RemoteLoginResponse
    }

    sealed interface SessionValidationResult {
        data class Valid(
            val expiryDate: String,
            val packageTier: String,
            val expiresAt: String,
            val mandatoryUpdate: MandatoryUpdateState? = null
        ) : SessionValidationResult

        data class UpdateRequired(val updateState: MandatoryUpdateState) : SessionValidationResult
        data class Invalid(val reason: String, val isTamperOrSecurity: Boolean = false) : SessionValidationResult
        data class NetworkError(val message: String) : SessionValidationResult
    }

    /**
     * Kept for legacy compatibility unit tests & fallback telemetry only.
     */
    fun encryptClientString(plain: String, randomKey: String): String {
        val password = randomKey + "45783944810"
        val sb = StringBuilder()
        for (i in plain.indices) {
            val charCode = plain[i].code
            if (charCode in 33..126) {
                val base = 32
                val pCode = password[i % password.length].code
                val encVal = ((charCode - base + pCode) % 95 + 95) % 95
                sb.append((encVal + base).toChar())
            } else {
                sb.append(plain[i])
            }
        }
        return sb.toString()
    }

    fun mapServerErrorMessage(rawMessage: String): String = when (rawMessage) {
        "found_update" -> "Please update AURALIX to continue."
        "Invalid username or password" -> "Invalid username or password. Please try again."
        "Account banned" -> "Your account has been banned."
        "Account disabled" -> "Your account is currently disabled."
        "Subscription expired" -> "Your subscription has expired."
        "Device not authorized" -> "This account is bound to another device. Reset device binding in control panel."
        else -> rawMessage
    }

    private fun parseVersionPolicy(policyObj: JSONObject?): MandatoryUpdateState? {
        if (policyObj == null) return null
        val required = policyObj.optBoolean("updateRequired", false)
        if (!required) return null
        return MandatoryUpdateState(
            latestVersionCode = policyObj.optInt("latestVersionCode", 0),
            minimumSupportedVersionCode = policyObj.optInt("minimumSupportedVersionCode", 0),
            message = policyObj.optString(
                "updateMessage",
                "A newer version of AURALIX is required to continue."
            ),
            updateUrl = policyObj.optString(
                "updateUrl",
                "https://github.com/Pawas44/AURALIX/releases/latest"
            )
        )
    }

    private fun executeJsonRequest(
        urlStr: String,
        method: String,
        body: JSONObject? = null,
        bearerToken: String = "",
        versionCode: Long = 0L
    ): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("User-Agent", "AURALIX-Android")
                if (versionCode > 0L) {
                    setRequestProperty("X-App-Version-Code", versionCode.toString())
                }
                if (bearerToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    OutputStreamWriter(outputStream, "UTF-8").use {
                        it.write(body.toString())
                        it.flush()
                    }
                }
            }
            val code = conn.responseCode
            val text = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            code to text
        } catch (e: Exception) {
            -1 to (e.localizedMessage ?: "Network error")
        } finally {
            conn?.disconnect()
        }
    }

    fun requestChallengeNonce(purpose: String, versionCode: Long): String? {
        val body = JSONObject().apply { put("purpose", purpose) }
        val (code, text) = executeJsonRequest(CHALLENGE_URL, "POST", body, versionCode = versionCode)
        if (code !in 200..299 || text.isBlank()) return null
        return try {
            val json = JSONObject(text)
            json.optString("nonce", "").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun fetchVersionPolicy(versionCode: Long): MandatoryUpdateState? {
        val (code, text) = executeJsonRequest(
            "$POLICY_URL?versionCode=$versionCode",
            "GET",
            versionCode = versionCode
        )
        if (code !in 200..299 || text.isBlank()) return null
        return try {
            val json = JSONObject(text)
            if (json.optBoolean("updateRequired", false) || !json.optBoolean("supported", true)) {
                MandatoryUpdateState(
                    latestVersionCode = json.optInt("latestVersionCode", 0),
                    minimumSupportedVersionCode = json.optInt("minimumSupportedVersionCode", 0),
                    message = json.optString("updateMessage", "Please update AURALIX to continue."),
                    updateUrl = json.optString("updateUrl", "https://github.com/Pawas44/AURALIX/releases/latest")
                )
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun login(
        username: String,
        password: String,
        versionCode: Long,
        versionName: String,
        packageName: String,
        certSha256: String,
        challengeNonce: String,
        devicePublicKeySpki: String,
        deviceSignature: String,
        integrityToken: String? = null,
        androidDeviceId: String = ""
    ): RemoteLoginResponse {
        val postData = JSONObject().apply {
            put("id", "login")
            put("username", username)
            put("password", password)
            put("version", versionName)
            put("version_code", versionCode)
            put("package_name", packageName)
            put("cert_sha_256", certSha256)
            put("challenge_nonce", challengeNonce)
            put("device_public_key", devicePublicKeySpki)
            put("device_signature", deviceSignature)
            if (androidDeviceId.isNotBlank()) {
                put("android_device_id", androidDeviceId)
            }
            if (!integrityToken.isNullOrBlank()) {
                put("integrity_token", integrityToken)
            }
            put("devicename", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("deviceinfo", "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        }

        val (httpCode, responseText) = executeJsonRequest(AUTH_URL, "POST", postData, versionCode = versionCode)
        if (httpCode == -1) {
            return RemoteLoginResponse.Failure("Connection error: $responseText")
        }

        return try {
            val json = JSONObject(responseText)
            val status = json.optBoolean("status", false)
            val code = json.optString("code", "")
            val message = json.optString("message", "Unknown authentication response")

            if (httpCode == 426 || code == "UPDATE_REQUIRED" || message == "found_update" || json.optBoolean("update_required", false)) {
                val updateState = parseVersionPolicy(json.optJSONObject("version_policy")) ?: MandatoryUpdateState(
                    latestVersionCode = 0,
                    minimumSupportedVersionCode = 0,
                    message = json.optString("error", "Please update AURALIX to continue."),
                    updateUrl = "https://github.com/Pawas44/AURALIX/releases/latest"
                )
                return RemoteLoginResponse.UpdateRequired(updateState)
            }

            if (status) {
                val dataObj = json.optJSONObject("data")
                val expiry = dataObj?.optString("expiry_date", "") ?: ""
                val pkg = dataObj?.optString("package", "Basic") ?: "Basic"
                val sessionToken = dataObj?.optString("session_token", "") ?: ""
                val expiresAt = dataObj?.optString("expires_at", "") ?: ""
                val optionalUpdate = parseVersionPolicy(dataObj?.optJSONObject("version_policy"))

                if (sessionToken.isBlank()) {
                    return RemoteLoginResponse.Failure("Invalid authentication response from server")
                }

                RemoteLoginResponse.Success(
                    expiryDate = expiry,
                    packageTier = pkg,
                    sessionToken = sessionToken,
                    expiresAt = expiresAt,
                    mandatoryUpdate = optionalUpdate
                )
            } else if (code in setOf("INTEGRITY_FAILED", "PLAY_INTEGRITY_FAILED", "PLAY_INTEGRITY_REQUIRED")) {
                RemoteLoginResponse.SecurityRejected("${mapServerErrorMessage(message)} [$code]")
            } else if (code == "DEVICE_PROOF_INVALID") {
                RemoteLoginResponse.Failure("Device security check failed ($code). Please tap Login again.")
            } else {
                RemoteLoginResponse.Failure(mapServerErrorMessage(message))
            }
        } catch (e: Exception) {
            RemoteLoginResponse.Failure("Invalid server response: ${e.localizedMessage ?: "Parse error"}")
        }
    }

    fun validateSession(
        sessionToken: String,
        versionCode: Long,
        versionName: String,
        packageName: String,
        certSha256: String,
        challengeNonce: String,
        devicePublicKeySpki: String,
        deviceSignature: String,
        integrityToken: String? = null
    ): SessionValidationResult {
        val body = JSONObject().apply {
            put("version", versionName)
            put("version_code", versionCode)
            put("package_name", packageName)
            put("cert_sha_256", certSha256)
            if (challengeNonce.isNotBlank()) put("challenge_nonce", challengeNonce)
            if (devicePublicKeySpki.isNotBlank()) put("device_public_key", devicePublicKeySpki)
            if (deviceSignature.isNotBlank()) put("device_signature", deviceSignature)
            if (!integrityToken.isNullOrBlank()) put("integrity_token", integrityToken)
        }

        val (httpCode, responseText) = executeJsonRequest(
            VALIDATE_URL,
            "POST",
            body,
            bearerToken = sessionToken,
            versionCode = versionCode
        )
        if (httpCode == -1) {
            return SessionValidationResult.NetworkError(responseText)
        }

        return try {
            val json = JSONObject(responseText)
            val code = json.optString("code", "")
            if (httpCode == 426 || code == "UPDATE_REQUIRED" || code == "VERSION_OUTDATED" || json.optBoolean("update_required", false)) {
                val updateState = parseVersionPolicy(json.optJSONObject("version_policy")) ?: MandatoryUpdateState(
                    latestVersionCode = 0,
                    minimumSupportedVersionCode = 0,
                    message = json.optString("error", "Please update AURALIX to continue."),
                    updateUrl = "https://github.com/Pawas44/AURALIX/releases/latest"
                )
                return SessionValidationResult.UpdateRequired(updateState)
            }

            if (httpCode in 200..299 && json.optBoolean("valid", false)) {
                val userObj = json.optJSONObject("user")
                SessionValidationResult.Valid(
                    expiryDate = userObj?.optString("expiry_date", "") ?: "",
                    packageTier = userObj?.optString("package", "Basic") ?: "Basic",
                    expiresAt = json.optString("expires_at", ""),
                    mandatoryUpdate = parseVersionPolicy(json.optJSONObject("version_policy"))
                )
            } else {
                val isSecurity = code in setOf("INTEGRITY_FAILED", "PLAY_INTEGRITY_FAILED")
                val reasonMsg = if (code == "DEVICE_PROOF_INVALID") {
                    "Session verification expired. Please sign in again."
                } else {
                    json.optString("message", "Session invalid")
                }
                SessionValidationResult.Invalid(
                    reason = reasonMsg,
                    isTamperOrSecurity = isSecurity
                )
            }
        } catch (e: Exception) {
            SessionValidationResult.NetworkError(e.localizedMessage ?: "Parse error")
        }
    }

    fun logout(sessionToken: String, versionCode: Long) {
        if (sessionToken.isBlank()) return
        executeJsonRequest(LOGOUT_URL, "POST", JSONObject(), bearerToken = sessionToken, versionCode = versionCode)
    }

    fun reportSecurityEvent(
        eventType: String,
        severity: String,
        username: String,
        versionCode: Long,
        packageName: String,
        summary: String,
        sessionToken: String = ""
    ) {
        val body = JSONObject().apply {
            put("event_type", eventType)
            put("severity", severity)
            put("username", username)
            put("version_code", versionCode)
            put("package_name", packageName)
            put("summary", summary)
        }
        executeJsonRequest(EVENTS_URL, "POST", body, bearerToken = sessionToken, versionCode = versionCode)
    }
}
