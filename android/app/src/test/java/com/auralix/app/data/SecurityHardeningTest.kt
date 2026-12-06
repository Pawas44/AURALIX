package com.auralix.app.data

import com.auralix.app.data.auth.AuthLocalDataSource
import com.auralix.app.data.auth.AuthRemoteDataSource
import com.auralix.app.data.auth.DeviceKeyManager
import com.auralix.app.data.auth.IntegrityMonitor
import com.auralix.app.data.auth.SecureSessionVault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityHardeningTest {

    @Test
    fun deviceKeyManager_buildsCanonicalPayloadMatchingBackendFormat() {
        val payload = DeviceKeyManager.buildCanonicalSigningPayload(
            action = "login",
            username = " alice ",
            nonce = "nonce123",
            versionCode = 305L,
            packageName = "com.auralix.app",
            certSha256 = "d7:fb:a7:5a"
        )
        assertEquals("v1|login|alice|nonce123|305|com.auralix.app|D7FBA75A", payload)
    }

    @Test
    fun integrityMonitor_detectsTracerPidAndMapsHookTokensWithoutFalsePositives() {
        assertEquals(0, IntegrityMonitor.parseTracerPidFromStatus("Name:\tapp\nTracerPid:\t0\nUid:\t1000"))
        assertEquals(4219, IntegrityMonitor.parseTracerPidFromStatus("Name:\tapp\nTracerPid:\t4219\nUid:\t1000"))

        val cleanMaps = "/system/lib64/libc.so\n/data/app/~~abc/com.auralix.app-1/oat/arm64/base.odex"
        assertTrue(IntegrityMonitor.findSuspiciousMapsTokens(cleanMaps).isEmpty())

        val hookedMaps = """
            7f001000-7f002000 r-xp 00000000 00:00 0   /data/local/tmp/frida-agent-64.so
            7f003000-7f004000 r-xp 00000000 00:00 0   /data/adb/lspd/liblspd.so
            7f005000-7f006000 r-xp 00000000 00:00 0   [anon:gum-js-loop]
        """.trimIndent()
        val hits = IntegrityMonitor.findSuspiciousMapsTokens(hookedMaps)
        assertTrue(hits.contains("frida-agent"))
        assertTrue(hits.contains("gum-js-loop"))

        val zygiskOnlyMaps = "7f008000-7f009000 r-xp 00000000 00:00 0   /data/adb/modules/zygisk.so"
        assertTrue(IntegrityMonitor.findSuspiciousMapsTokens(zygiskOnlyMaps).isEmpty())
        assertTrue(IntegrityMonitor.findEnvironmentRiskTokens(zygiskOnlyMaps).contains("zygisk"))
    }

    @Test
    fun secureSessionVault_framesIvAndCiphertextSafely() {
        val iv = ByteArray(12) { it.toByte() }
        val ciphertext = byteArrayOf(10, 20, 30, 40, 50)
        val combined = SecureSessionVault.combineIvAndCiphertext(iv, ciphertext)
        val split = SecureSessionVault.splitIvAndCiphertext(combined)
        assertArrayEquals(iv, split!!.first)
        assertArrayEquals(ciphertext, split.second)
        assertNull(SecureSessionVault.splitIvAndCiphertext(ByteArray(12)))
    }

    @Test
    fun authLocalAndRemote_validateIsoExpiryAndErrorMapping() {
        val fixedNow = 1_700_000_000_000L
        assertTrue(AuthLocalDataSource.isExpired("2020-01-01T00:00:00Z", nowMs = fixedNow))
        assertFalse(AuthLocalDataSource.isExpired("2030-01-01T00:00:00Z", nowMs = fixedNow))
        assertFalse(AuthLocalDataSource.isExpired("", nowMs = fixedNow))
        assertEquals("Please update AURALIX to continue.", AuthRemoteDataSource.mapServerErrorMessage("found_update"))
    }
}
