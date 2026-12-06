package com.auralix.app.data.auth

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.auralix.app.BuildConfig
import com.auralix.app.domain.repository.AuthUser

/**
 * Local session storage backed strictly by [SecureSessionVault] (Android Keystore AES-256-GCM)
 * and verified against local integrity state + server authority.
 */
object AuthLocalDataSource {

    fun getInstalledVersionCode(context: Context): Long {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val pkgCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode.toLong()
            }
            maxOf(pkgCode, BuildConfig.APP_VERSION_CODE.toLong())
        } catch (_: Exception) {
            BuildConfig.APP_VERSION_CODE.toLong()
        }
    }

    fun getInstalledVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
                ?: BuildConfig.APP_VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.APP_VERSION_NAME
        }
    }

    fun getScopedAndroidId(context: Context): String {
        return try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                ?.takeIf { it.isNotBlank() }
                ?: "AURALIX_DEV_${Build.MODEL}"
        } catch (_: Exception) {
            "AURALIX_DEV_${Build.MODEL}"
        }
    }

    fun getDeviceHwid(context: Context): String {
        val pubSpki = DeviceKeyManager.getPublicKeySpkiBase64()
        if (pubSpki.isNotBlank()) return pubSpki.take(24)
        return getScopedAndroidId(context)
    }

    fun isExpired(isoTimestamp: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isoTimestamp.isBlank()) return false
        return try {
            val epochMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                java.time.Instant.parse(isoTimestamp).toEpochMilli()
            } else {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                    .parse(isoTimestamp)?.time ?: 0L
            }
            epochMs > 0L && epochMs <= nowMs
        } catch (_: Exception) {
            false
        }
    }

    fun verifySessionToken(context: Context): Boolean {
        if (SecurityEngine.isTampered) return false
        val user = SecureSessionVault.loadSession(context) ?: return false
        if (user.username.isBlank() || user.sessionToken.isBlank()) return false
        if (isExpired(user.expiryDate)) return false
        if (user.expiresAt.isNotBlank() && isExpired(user.expiresAt)) return false
        return true
    }

    fun readVerifiedUser(context: Context): AuthUser? {
        if (SecurityEngine.isTampered) return null
        val user = SecureSessionVault.loadSession(context) ?: return null
        if (!verifySessionToken(context)) return null
        return user
    }

    fun saveSession(context: Context, user: AuthUser) {
        SecureSessionVault.saveSession(context, user)
    }

    fun clearSession(context: Context) {
        SecureSessionVault.clearSession(context)
    }
}
