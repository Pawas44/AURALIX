package com.auralix.app.data.auth

import android.content.Context

/**
 * Facade coordinating layered APK integrity, instrumentation, and debugger checks.
 * Preserves public methods referenced by existing callers while delegating to [IntegrityMonitor].
 */
object SecurityEngine {

    @Volatile
    var isTampered: Boolean = false
        private set

    @Volatile
    var lastViolations: List<String> = emptyList()
        private set

    fun verifyAppIntegrity(context: Context): Boolean {
        val assessment = IntegrityMonitor.evaluate(context)
        isTampered = !assessment.isTrusted
        lastViolations = assessment.criticalViolations
        return assessment.isTrusted
    }

    fun getLastAssessment(context: Context): IntegrityAssessment {
        val assessment = IntegrityMonitor.evaluate(context)
        isTampered = !assessment.isTrusted
        lastViolations = assessment.criticalViolations
        return assessment
    }

    fun verifySigningCertificate(context: Context): Boolean {
        val cert = IntegrityMonitor.getPrimarySigningCertSha256(context)
        return cert.equals(IntegrityMonitor.EXPECTED_SIGNATURE_SHA256, ignoreCase = true)
    }

    fun detectFridaOrInstrumentation(): Boolean {
        // Safe non-context runtime maps/tracer probe
        return try {
            val mapsFile = java.io.File("/proc/${android.os.Process.myPid()}/maps")
            if (!mapsFile.exists()) false
            else IntegrityMonitor.findSuspiciousMapsTokens(mapsFile.readText()).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun detectActiveDebugger(): Boolean {
        return android.os.Debug.isDebuggerConnected() || android.os.Debug.waitingForDebugger()
    }
}
