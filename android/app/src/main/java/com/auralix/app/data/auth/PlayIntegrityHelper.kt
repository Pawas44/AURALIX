package com.auralix.app.data.auth

import android.content.Context
import com.auralix.app.BuildConfig
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Client-side wrapper for Google Play Integrity classic request using server-issued nonces.
 * Never evaluates verdicts locally; returns the encrypted token for server-side verification.
 */
object PlayIntegrityHelper {

    sealed interface IntegrityTokenOutcome {
        data class Token(val value: String) : IntegrityTokenOutcome
        data class Unavailable(val reason: String) : IntegrityTokenOutcome
    }

    suspend fun requestIntegrityToken(
        context: Context,
        serverNonce: String
    ): IntegrityTokenOutcome {
        val cloudProjectNumber = BuildConfig.PLAY_CLOUD_PROJECT_NUMBER
        if (cloudProjectNumber <= 0L) {
            return IntegrityTokenOutcome.Unavailable("PLAY_CLOUD_PROJECT_NUMBER not configured")
        }
        if (serverNonce.isBlank()) {
            return IntegrityTokenOutcome.Unavailable("Missing server nonce")
        }

        val tokenOrNull = withTimeoutOrNull(6000L) {
            suspendCancellableCoroutine { cont ->
                try {
                    val manager = IntegrityManagerFactory.create(context.applicationContext)
                    val request = IntegrityTokenRequest.builder()
                        .setCloudProjectNumber(cloudProjectNumber)
                        .setNonce(serverNonce)
                        .build()

                    manager.requestIntegrityToken(request)
                        .addOnSuccessListener { response ->
                            if (cont.isActive) {
                                cont.resume(IntegrityTokenOutcome.Token(response.token()))
                            }
                        }
                        .addOnFailureListener { exc ->
                            if (cont.isActive) {
                                cont.resume(
                                    IntegrityTokenOutcome.Unavailable(
                                        exc.message ?: "Play Integrity request failed"
                                    )
                                )
                            }
                        }
                } catch (e: Throwable) {
                    if (cont.isActive) {
                        cont.resume(
                            IntegrityTokenOutcome.Unavailable(
                                e.message ?: "Play Integrity SDK unavailable"
                            )
                        )
                    }
                }
            }
        }

        return tokenOrNull ?: IntegrityTokenOutcome.Unavailable("Play Integrity timeout")
    }
}
