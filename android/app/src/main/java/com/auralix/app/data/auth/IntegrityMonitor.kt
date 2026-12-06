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
 * Distinguishes active attack/repackaging from benign rooted environments.
 */
object IntegrityMonitor {

    const val EXPECTED_PACKAGE_NAME = "com.auralix.app"
    const val EXPECTED_SIGNATURE_SHA256 =
        "D7FBA75A6D995D7C6971F8C6ED661815CF2AD21E018C9FC746BE082392A1B3E4"

    private val SUSPICIOUS_MAP_TOKENS = listOf(
        "frida",
        "frida-agent",
        "frida-gadget",
        "gum-js-loop",
        "re.frida.server",
        "xposed",
        "lsposed",
        "lspd",
        "edxp",
        "edxposed",
        "riru",
        "zygisk",
        "substrate",
        "cydia"
    )

    private val SUSPICIOUS_STACK_CLASSES = listOf(
        "de.robv.android.xposed",
        "org.lsposed",
        "com.saurik.substrate",
        "re.frida"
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
            for (token in SUSPICIOUS_MAP_TOKENS) {
                if (lower.contains(token)) {
                    found.add(token)
                }
            }
            if ((lower.contains("/data/local/tmp/") && lower.contains(".so")) ||
                lower.contains("memfd:frida")
            ) {
                found.add("injected_so")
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

        // 1. Package identity check (prevents package renaming / dual-app clones)
        if (actualPkg != EXPECTED_PACKAGE_NAME) {
            critical.add("package_mismatch")
        }

        // 2. Signing certificate SHA-256 verification
        try {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = pm.getPackageInfo(actualPkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                when {
                    signingInfo == null -> null
                    signingInfo.hasMultipleSigners() -> {
                        critical.add("unexpected_multi_signer")
                        signingInfo.apkContentsSigners
                    }
                    else -> signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(actualPkg, PackageManager.GET_SIGNATURES).signatures
            }

            if (signatures.isNullOrEmpty()) {
                critical.add("missing_signature")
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
                    critical.add("invalid_signing_cert")
                }
            }
        } catch (_: Exception) {
            critical.add("signature_read_error")
        }

        // 3. Base APK & DEX path sanity
        try {
            val sourceDir = context.applicationInfo.sourceDir.orEmpty()
            val apkFile = File(sourceDir)
            if (sourceDir.isBlank() || !apkFile.exists() || apkFile.length() < 1024L) {
                critical.add("invalid_apk_source")
            } else if (
                !sourceDir.startsWith("/data/app/") &&
                !sourceDir.startsWith("/system/") &&
                !sourceDir.startsWith("/product/") &&
                !sourceDir.startsWith("/vendor/")
            ) {
                risks.add("nonstandard_install_path")
            }
        } catch (_: Exception) {
            risks.add("apk_source_unreadable")
        }

        // 4. Release debuggable flag verification (only in non-debug builds)
        if (!BuildConfig.DEBUG) {
            val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (debuggable) {
                critical.add("release_flag_debuggable")
            }
        }

        // 5. Debugger / TracerPid detection
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
            critical.add("java_debugger_attached")
        }

        try {
            val statusFile = File("/proc/${Process.myPid()}/status")
            if (statusFile.exists()) {
                val tracerPid = parseTracerPidFromStatus(statusFile.readText())
                if (tracerPid > 0) {
                    critical.add("native_tracer_attached")
                }
            }
        } catch (_: Exception) {}

        // 6. Memory maps, ClassLoader, & stack-trace instrumentation inspection
        try {
            val mapsFile = File("/proc/${Process.myPid()}/maps")
            if (mapsFile.exists()) {
                val hits = mutableSetOf<String>()
                BufferedReader(FileReader(mapsFile)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val content = line ?: continue
                        hits.addAll(findSuspiciousMapsTokens(content))
                    }
                }
                if (hits.isNotEmpty()) {
                    critical.add("runtime_hook_library:${hits.first()}")
                }
            }
        } catch (_: Exception) {}

        // Stack-trace hook frame scan
        try {
            val stack = Throwable().stackTrace
            for (frame in stack) {
                val cls = frame.className.lowercase()
                if (SUSPICIOUS_STACK_CLASSES.any { cls.contains(it) }) {
                    critical.add("hook_stack_frame")
                    break
                }
            }
        } catch (_: Exception) {}

        // Known Frida artifacts on disk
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
                    critical.add("frida_binary_present")
                    break
                }
            } catch (_: Exception) {}
        }

        // 7. Nuanced root risk signals (does NOT trigger critical failure alone to avoid false positives)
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
