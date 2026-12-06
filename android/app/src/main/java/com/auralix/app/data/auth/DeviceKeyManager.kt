package com.auralix.app.data.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Hardware-backed Android Keystore ECDSA P-256 identity manager for cryptographic device binding
 * and single-use challenge signing.
 */
object DeviceKeyManager {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "auralix_device_ec_p256_v1"

    fun buildCanonicalSigningPayload(
        action: String,
        username: String,
        nonce: String,
        versionCode: Long,
        packageName: String,
        certSha256: String
    ): String {
        return listOf(
            "v1",
            action,
            username.trim(),
            nonce,
            versionCode.toString(),
            packageName.trim(),
            certSha256.replace(":", "").trim().uppercase()
        ).joinToString("|")
    }

    data class DeviceProof(
        val publicKeySpki: String,
        val signature: String
    )

    @Synchronized
    private fun generateFreshKeyPair(): KeyPair {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        try {
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        } catch (_: Exception) {}

        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        kpg.initialize(spec)
        return kpg.generateKeyPair()
    }

    @Synchronized
    private fun getOrCreateKeyPair(): KeyPair {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingPrivate = ks.getKey(KEY_ALIAS, null) as? PrivateKey
        val existingCert = ks.getCertificate(KEY_ALIAS)
        if (existingPrivate != null && existingCert != null) {
            return KeyPair(existingCert.publicKey, existingPrivate)
        }
        return generateFreshKeyPair()
    }

    @Synchronized
    fun getPublicKeySpkiBase64(): String {
        return try {
            val kp = getOrCreateKeyPair()
            Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    @Synchronized
    fun signChallenge(payload: String): DeviceProof {
        fun signWithPair(kp: KeyPair): DeviceProof {
            val pub = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
            val sig = Signature.getInstance("SHA256withECDSA").apply {
                initSign(kp.private)
                update(payload.toByteArray(Charsets.UTF_8))
            }
            val sigB64 = Base64.encodeToString(sig.sign(), Base64.NO_WRAP)
            return DeviceProof(publicKeySpki = pub, signature = sigB64)
        }

        return try {
            signWithPair(getOrCreateKeyPair())
        } catch (_: Exception) {
            // Regenerate atomically and return BOTH the new public key and matching signature
            try {
                signWithPair(generateFreshKeyPair())
            } catch (_: Exception) {
                DeviceProof(publicKeySpki = "", signature = "")
            }
        }
    }

    @Synchronized
    fun signPayload(payload: String): String {
        return signChallenge(payload).signature
    }
}
