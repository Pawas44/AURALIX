package com.auralix.app.data.auth

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.os.Process
import com.auralix.app.BuildConfig
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.security.MessageDigest

data class IntegrityAssessment(
    val isTrusted: Boolean,
    val criticalViolations: List<String>,
    val riskSignals: List<String>,
    val signingCertSha256: String,
    val packageName: String
)

/**
 * Multi-layered anti-tampering and runtime instrumentation detector.
 * Evaluates active attack signatures without blocking clean or ordinary rooted devices unnecessarily.
 */
object IntegrityMonitor {

    const val EXPECTED_PACKAGE_NAME = "com.auralix.app"
    const val EXPECTED_SIGNATURE_SHA256 =
        "D7FBA75A6D995D7C6971F8C6ED661815CF2AD21E018C9FC746BE082392A1B3E4"

    // High-confidence active instrumentation modules mapped in process memory
    private val ACTIVE_INSTRUMENTATION_TOKENS = listOf(
        "frida-agent",
        "frida-gadget",
        "gum-js-loop",
        "re.frida.server",
        "memfd:frida"
    )

    // Root/module frameworks recorded as risk signals unless active app hooking is also present
    private val ENVIRONMENT_RISK_TOKENS = listOf(
        "zygisk",
        "riru",
        "lsposed",
        "edxposed",
        "xposed"
    )

    private val ACTIVE_HOOK_STACK_CLASSES = listOf(
        "re.frida"
    )

    private val ENVIRONMENT_STACK_CLASSES = listOf(
        "de.robv.android.xposed",
        "org.lsposed",
        "com.saurik.substrate"
    )

    internal fun parseTracerPidFromStatus(statusContent: String): Int {
        for (rawLine in statusContent.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("TracerPid:")) {
                val value = line.substringAfter("TracerPid:").trim().toIntOrNull()
                return value ?: 0
            }
        }
        return 0
    }

    internal fun findSuspiciousMapsTokens(mapsContent: String): List<String> {
        val found = mutableSetOf<String>()
        for (rawLine in mapsContent.lineSequence()) {
            val lower = rawLine.lowercase()
            for (token in ACTIVE_INSTRUMENTATION_TOKENS) {
                if (lower.contains(token)) {
                    found.add(token)
                }
            }
            if (lower.contains("/data/local/tmp/") && lower.contains("frida") && lower.contains(".so")) {
                found.add("injected_frida_so")
            }
        }
        return found.toList()
    }

    internal fun findEnvironmentRiskTokens(mapsContent: String): List<String> {
        val found = mutableSetOf<String>()
        for (rawLine in mapsContent.lineSequence()) {
            val lower = rawLine.lowercase()
            for (token in ENVIRONMENT_RISK_TOKENS) {
                if (lower.contains(token)) {
                    found.add(token)
                }
            }
        }
        return found.toList()
    }

    fun getPrimarySigningCertSha256(context: Context): String {
        return try {
            val pm = context.packageManager
            val pkg = context.packageName
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                when {
                    info == null -> null
                    info.hasMultipleSigners() -> info.apkContentsSigners
                    else -> info.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
            } ?: return ""

            val firstSig = signatures.firstOrNull() ?: return ""
            val digest = MessageDigest.getInstance("SHA-256").digest(firstSig.toByteArray())
            digest.joinToString("") { "%02X".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    fun evaluate(context: Context): IntegrityAssessment {
        val critical = mutableListOf<String>()
        val risks = mutableListOf<String>()
        val actualPkg = context.packageName
        var certHex = ""

        // 1. Package identity verification
        if (actualPkg != EXPECTED_PACKAGE_NAME) {
            critical.add("PACKAGE_MISMATCH")
        }

        // 2. Signing certificate SHA-256 verification
        try {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = pm.getPackageInfo(actualPkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                when {
                    signingInfo == null -> null
                    signingInfo.hasMultipleSigners() -> {
                        critical.add("MULTI_SIGNER")
                        signingInfo.apkContentsSigners
                    }
                    else -> signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(actualPkg, PackageManager.GET_SIGNATURES).signatures
            }

            if (signatures.isNullOrEmpty()) {
                critical.add("MISSING_SIGNATURE")
            } else {
                var matchedExpected = false
                for (sig in signatures) {
                    val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                    val sha = digest.joinToString("") { "%02X".format(it) }
                    if (certHex.isBlank()) certHex = sha
                    if (sha.equals(EXPECTED_SIGNATURE_SHA256, ignoreCase = true)) {
                        matchedExpected = true
                        certHex = sha
                    }
                }
                if (!matchedExpected) {
                    critical.add("INVALID_SIGNING_CERT")
                }
            }
        } catch (_: Exception) {
            critical.add("SIGNATURE_READ_ERROR")
        }

        // 3. Base APK source path sanity (risk signal if OEM SELinux hides File stat)
        try {
            val sourceDir = context.applicationInfo.sourceDir.orEmpty()
            if (sourceDir.isBlank()) {
                critical.add("INVALID_APK_SOURCE")
            } else {
                val apkFile = File(sourceDir)
                if (!apkFile.exists() || apkFile.length() < 1024L) {
                    risks.add("nonstandard_apk_stat")
                }
            }
        } catch (_: Exception) {
            risks.add("apk_source_unreadable")
        }

        // 4. Release debuggable flag verification (only in release builds)
        if (!BuildConfig.DEBUG) {
            val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (debuggable) {
                critical.add("RELEASE_DEBUGGABLE")
            }
        }

        // 5. Active debugger check (release builds only; ptrace status recorded as risk signal to prevent OEM false positives)
        if (!BuildConfig.DEBUG && (Debug.isDebuggerConnected() || Debug.waitingForDebugger())) {
            critical.add("JAVA_DEBUGGER")
        }

        try {
            val statusFile = File("/proc/${Process.myPid()}/status")
            if (statusFile.exists()) {
                val tracerPid = parseTracerPidFromStatus(statusFile.readText())
                if (tracerPid > 0) {
                    risks.add("native_tracer_attached")
                }
            }
        } catch (_: Exception) {}

        // 6. Active Frida/memory hook & Java call-stack hook inspection
        try {
            val mapsFile = File("/proc/${Process.myPid()}/maps")
            if (mapsFile.exists()) {
                val activeHits = mutableSetOf<String>()
                val envHits = mutableSetOf<String>()
                BufferedReader(FileReader(mapsFile)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val content = line ?: continue
                        activeHits.addAll(findSuspiciousMapsTokens(content))
                        envHits.addAll(findEnvironmentRiskTokens(content))
                    }
                }
                if (activeHits.isNotEmpty()) {
                    critical.add("ACTIVE_INSTRUMENTATION")
                }
                if (envHits.isNotEmpty()) {
                    risks.addAll(envHits)
                }
            }
        } catch (_: Exception) {}

        // Stack-trace scan: block only active Frida frames; treat Xposed/LSPosed system frames as risk signals
        try {
            val stack = Throwable().stackTrace
            for (frame in stack) {
                val cls = frame.className.lowercase()
                if (ACTIVE_HOOK_STACK_CLASSES.any { cls.contains(it) }) {
                    critical.add("HOOK_STACK_FRAME")
                    break
                }
                if (ENVIRONMENT_STACK_CLASSES.any { cls.contains(it) }) {
                    risks.add("environment_hook_frame")
                }
            }
        } catch (_: Exception) {}

        // Known Frida agent binaries on disk (signal only unless mapped in process memory)
        val suspiciousBinaries = arrayOf(
            "/data/local/tmp/frida-server",
            "/data/local/tmp/re.frida.server",
            "/data/local/tmp/frida-agent.so",
            "/data/local/tmp/frida-agent-64.so",
            "/data/local/tmp/frida-agent-32.so"
        )
        for (path in suspiciousBinaries) {
            try {
                if (File(path).exists()) {
                    risks.add("frida_binary_on_disk")
                    break
                }
            } catch (_: Exception) {}
        }

        // 7. Root presence recorded as informational risk signal only (no false-positive block)
        val rootPaths = arrayOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/adb/magisk")
        for (path in rootPaths) {
            try {
                if (File(path).exists()) {
                    risks.add("root_binary_detected")
                    break
                }
            } catch (_: Exception) {}
        }

        return IntegrityAssessment(
            isTrusted = critical.isEmpty(),
            criticalViolations = critical.distinct(),
            riskSignals = risks.distinct(),
            signingCertSha256 = certHex,
            packageName = actualPkg
        )
    }
}
