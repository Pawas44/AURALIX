package com.auralix.app.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.auralix.app.domain.repository.AuthUser
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed AES-256-GCM encrypted vault for authenticated session storage.
 * Zero encryption keys are stored in application source code or SharedPreferences.
 */
object SecureSessionVault {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "auralix_session_aes_gcm_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128

    private const val VAULT_PREFS = "auralix_secure_vault"
    private const val LEGACY_PREFS = "auralix_auth_prefs"
    private const val KEY_PAYLOAD = "encrypted_session_v1"

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    internal fun combineIvAndCiphertext(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val out = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        System.arraycopy(ciphertext, 0, out, iv.size, ciphertext.size)
        return out
    }

    internal fun splitIvAndCiphertext(combined: ByteArray): Pair<ByteArray, ByteArray>? {
        if (combined.size <= GCM_IV_LENGTH) return null
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
        val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
        return iv to cipherBytes
    }

    internal fun encryptPayloadWithKey(plainText: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(combineIvAndCiphertext(iv, ciphertext), Base64.NO_WRAP)
    }

    internal fun decryptPayloadWithKey(encoded: String, key: SecretKey): String? {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        val (iv, cipherBytes) = splitIvAndCiphertext(raw) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    fun saveSession(context: Context, user: AuthUser) {
        try {
            val json = JSONObject().apply {
                put("username", user.username)
                put("expiryDate", user.expiryDate)
                put("packageType", user.packageType)
                put("sessionToken", user.sessionToken)
                put("expiresAt", user.expiresAt)
            }.toString()

            val encrypted = encryptPayloadWithKey(json, getOrCreateAesKey())
            context.applicationContext
                .getSharedPreferences(VAULT_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PAYLOAD, encrypted)
                .apply()

            // Remove any legacy plain-text/local-HMAC auth prefs immediately
            context.applicationContext
                .getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        } catch (_: Exception) {
            clearSession(context)
        }
    }

    fun loadSession(context: Context): AuthUser? {
        val prefs = context.applicationContext.getSharedPreferences(VAULT_PREFS, Context.MODE_PRIVATE)
        val encrypted = prefs.getString(KEY_PAYLOAD, null) ?: return null
        return try {
            val plain = decryptPayloadWithKey(encrypted, getOrCreateAesKey()) ?: run {
                clearSession(context)
                return null
            }
            val json = JSONObject(plain)
            val username = json.optString("username", "")
            val expiryDate = json.optString("expiryDate", "")
            val packageType = json.optString("packageType", "Basic")
            val sessionToken = json.optString("sessionToken", "")
            val expiresAt = json.optString("expiresAt", "")

            if (username.isBlank() || sessionToken.isBlank()) {
                clearSession(context)
                return null
            }

            AuthUser(
                username = username,
                expiryDate = expiryDate,
                packageType = packageType,
                sessionToken = sessionToken,
                expiresAt = expiresAt
            )
        } catch (_: Exception) {
            // Keystore invalidation or tampered ciphertext -> treat cleanly as signed-out
            clearSession(context)
            null
        }
    }

    fun clearSession(context: Context) {
        try {
            context.applicationContext.getSharedPreferences(VAULT_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            context.applicationContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        } catch (_: Exception) {}
    }
}
