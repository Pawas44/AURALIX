package com.auralix.app.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.core.content.FileProvider
import com.auralix.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val tagName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkSize: Long
)

object AppUpdateManager {
    private val scope = CoroutineScope(Dispatchers.IO)

    private val _updateInfo = MutableStateFlow<AppReleaseInfo?>(null)
    val updateInfo = _updateInfo.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking = _isChecking.asStateFlow()

    private val _isDownloading = MutableStateFlow(false)
    val isDownloading = _isDownloading.asStateFlow()

    private val _downloadProgress = MutableStateFlow(0)
    val downloadProgress = _downloadProgress.asStateFlow()

    private val _downloadBytesText = MutableStateFlow("")
    val downloadBytesText = _downloadBytesText.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog = _showUpdateDialog.asStateFlow()

    @Volatile
    private var pendingInstallApk: File? = null

    fun dismissDialog() {
        // Mandatory update: cannot be dismissed
    }

    fun showDialogAgain() {
        if (_updateInfo.value != null) {
            _showUpdateDialog.value = true
        }
    }

    fun resumePendingInstallIfPermitted(context: Context) {
        val pending = pendingInstallApk ?: return
        if (!pending.exists()) {
            pendingInstallApk = null
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = null
            launchPackageInstaller(context, pending)
        }
    }

    private var isPeriodicCheckStarted = false

    fun startPeriodicChecks(context: Context) {
        if (isPeriodicCheckStarted) return
        isPeriodicCheckStarted = true
        scope.launch {
            while (true) {
                checkForUpdates(context, isManualCheck = false)
                kotlinx.coroutines.delay(10 * 60 * 1000L)
            }
        }
    }

    private fun resolveLatestReleaseBlocking(): AppReleaseInfo? {
        // Tier 1: GitHub Web Latest Redirect
        try {
            val webUrl = URL("https://github.com/Pawas44/AURALIX/releases/latest")
            val conn = (webUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "AURALIX-Android")
            }
            try {
                val code = conn.responseCode
                val redirectLocation = if (code in 300..399) {
                    conn.getHeaderField("Location")
                } else if (code == 200) {
                    conn.url?.toString()
                } else null

                if (!redirectLocation.isNullOrBlank() && redirectLocation.contains("/tag/")) {
                    val tag = redirectLocation.substringAfterLast("/tag/").trim()
                    if (tag.isNotBlank()) {
                        return AppReleaseInfo(
                            tagName = tag,
                            releaseTitle = "AURALIX $tag",
                            releaseNotes = "New updates and security improvements are available for AURALIX.",
                            apkUrl = "https://github.com/Pawas44/AURALIX/releases/download/$tag/AURALIX.apk",
                            apkSize = 0L
                        )
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {}

        // Tier 2: GitHub REST API (exact asset URL & byte size)
        try {
            val apiUrl = URL("https://api.github.com/repos/Pawas44/AURALIX/releases/latest")
            val conn = (apiUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "AURALIX-Android")
                setRequestProperty("Accept", "application/vnd.github.v3+json")
            }
            try {
                if (conn.responseCode == 200) {
                    val responseText = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(responseText)
                    val tagName = json.optString("tag_name", "")
                    val title = json.optString("name", tagName)
                    val notes = json.optString("body", "")

                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val assetName = asset.optString("name", "")
                            if (assetName.endsWith(".apk", ignoreCase = true)) {
                                val apkUrl = asset.optString("browser_download_url")
                                val apkSize = asset.optLong("size", 0L)
                                if (apkUrl.isNotBlank()) {
                                    return AppReleaseInfo(
                                        tagName = tagName,
                                        releaseTitle = title,
                                        releaseNotes = notes,
                                        apkUrl = apkUrl,
                                        apkSize = apkSize
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {}

        // Tier 3: Public Atom Feed fallback
        try {
            val feedUrl = URL("https://github.com/Pawas44/AURALIX/releases.atom")
            val conn = (feedUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "AURALIX-Android")
            }
            try {
                if (conn.responseCode == 200) {
                    val xml = conn.inputStream.bufferedReader().use { it.readText() }
                    val tag = Regex("/releases/tag/([vV]?[0-9\\.]+)").find(xml)?.groupValues?.get(1)
                    if (!tag.isNullOrBlank()) {
                        return AppReleaseInfo(
                            tagName = tag,
                            releaseTitle = "AURALIX $tag",
                            releaseNotes = "Latest update with performance and UI polish.",
                            apkUrl = "https://github.com/Pawas44/AURALIX/releases/download/$tag/AURALIX.apk",
                            apkSize = 0L
                        )
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {}

        return null
    }

    /**
     * Checks GitHub for the latest published release.
     */
    fun checkForUpdates(
        context: Context,
        isManualCheck: Boolean = false,
        forceShowIfSame: Boolean = false
    ) {
        if (_isChecking.value || _isDownloading.value) return

        scope.launch {
            _isChecking.value = true
            val resolvedRelease = resolveLatestReleaseBlocking()

            if (resolvedRelease != null) {
                val isNewer = isNewerVersion(context, resolvedRelease.tagName)
                if (isNewer || forceShowIfSame) {
                    _updateInfo.value = resolvedRelease
                    _showUpdateDialog.value = true
                } else {
                    _updateInfo.value = null
                    _showUpdateDialog.value = false
                    if (isManualCheck) {
                        val installedVer = getInstalledVersionName(context)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context,
                                "AURALIX is up to date (v$installedVer)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            } else if (isManualCheck) {
                val installedVer = getInstalledVersionName(context)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        "You are running the latest version of AURALIX (v$installedVer)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            _isChecking.value = false
        }
    }

    private fun getInstalledVersionName(context: Context): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.APP_VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.APP_VERSION_NAME
        }
    }

    private fun getInstalledVersionCode(context: Context): Long {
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

    private fun isNewerVersion(context: Context, remoteTag: String): Boolean {
        return try {
            val cleanRemote = remoteTag.removePrefix("v").removePrefix("V").trim()
            val installedName = getInstalledVersionName(context).removePrefix("v").removePrefix("V").trim()
            val installedCode = getInstalledVersionCode(context)

            val remoteRun = cleanRemote.split(".").lastOrNull()?.toLongOrNull()
            val currentRun = installedName.split(".").lastOrNull()?.toLongOrNull()

            if (remoteRun != null) {
                val localCode = maxOf(installedCode, currentRun ?: 0L)
                if (localCode > 0L) {
                    return remoteRun > localCode
                }
            }

            val remoteParts = cleanRemote.split(".").mapNotNull { it.toIntOrNull() }
            val currentParts = installedName.split(".").mapNotNull { it.toIntOrNull() }
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Downloads an update APK and launches the in-place Android package installer (never creating a separate app).
     */
    fun downloadAndInstallFromUrl(context: Context, fallbackPageUrl: String = "") {
        if (_isDownloading.value) return

        scope.launch {
            val release = _updateInfo.value
                ?: resolveLatestReleaseBlocking()
                ?: AppReleaseInfo(
                    tagName = "latest",
                    releaseTitle = "AURALIX Update",
                    releaseNotes = "",
                    apkUrl = if (fallbackPageUrl.endsWith(".apk", ignoreCase = true)) {
                        fallbackPageUrl
                    } else {
                        "https://github.com/Pawas44/AURALIX/releases/latest/download/AURALIX.apk"
                    },
                    apkSize = 0L
                )
            _updateInfo.value = release
            downloadAndInstallInternal(context.applicationContext, release)
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        val release = _updateInfo.value
        if (release == null) {
            downloadAndInstallFromUrl(context)
            return
        }
        if (_isDownloading.value) return
        scope.launch {
            downloadAndInstallInternal(context.applicationContext, release)
        }
    }

    private suspend fun downloadAndInstallInternal(context: Context, release: AppReleaseInfo) {
        _isDownloading.value = true
        _downloadProgress.value = 0
        _downloadBytesText.value = "Preparing in-place update..."

        try {
            val targetDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
            if (!targetDir.exists()) targetDir.mkdirs()
            val targetFile = File(targetDir, "AURALIX_update.apk")
            if (targetFile.exists()) targetFile.delete()

            val urlsToTry = listOf(
                release.apkUrl,
                "https://github.com/Pawas44/AURALIX/releases/latest/download/AURALIX.apk"
            ).filter { it.isNotBlank() }.distinct()

            var downloadSuccess = false
            var lastError = "Could not download valid update APK"

            for (urlCandidate in urlsToTry) {
                var conn: HttpURLConnection? = null
                try {
                    var currentUrl = urlCandidate
                    var redirectCount = 0

                    while (true) {
                        val urlObj = URL(currentUrl)
                        conn = (urlObj.openConnection() as HttpURLConnection).apply {
                            connectTimeout = 20000
                            readTimeout = 60000
                            instanceFollowRedirects = false
                            setRequestProperty("User-Agent", "AURALIX-Android")
                        }
                        val code = conn.responseCode
                        if (code in 300..399 && redirectCount < 8) {
                            val newLocation = conn.getHeaderField("Location")
                            conn.disconnect()
                            if (!newLocation.isNullOrBlank()) {
                                currentUrl = URL(urlObj, newLocation).toString()
                                redirectCount++
                                continue
                            }
                        }
                        break
                    }

                    val activeConn = conn ?: continue
                    if (activeConn.responseCode !in 200..299) {
                        lastError = "Server returned HTTP ${activeConn.responseCode}"
                        continue
                    }

                    downloadStream(activeConn, targetFile)

                    if (isValidUpgradeApk(context, targetFile)) {
                        downloadSuccess = true
                        break
                    } else {
                        lastError = "Downloaded file failed package verification"
                        if (targetFile.exists()) targetFile.delete()
                    }
                } catch (e: Exception) {
                    lastError = e.message ?: "Download interrupted"
                } finally {
                    conn?.disconnect()
                }
            }

            if (!downloadSuccess) {
                throw IllegalStateException(lastError)
            }

            _isDownloading.value = false
            _downloadProgress.value = 100
            _downloadBytesText.value = "Update verified! Launching installer..."

            withContext(Dispatchers.Main) {
                launchPackageInstaller(context, targetFile)
            }
        } catch (e: Exception) {
            _isDownloading.value = false
            _downloadBytesText.value = "Update failed: ${e.message}"
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Update download failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun isValidUpgradeApk(context: Context, file: File): Boolean {
        // R8-shrunk APKs are ~4.5MB+; accept > 1MB as long as ZIP magic bytes & exact packageName match in-place
        if (!file.exists() || file.length() < 1_000_000L) return false
        val header = ByteArray(4)
        val read = FileInputStream(file).use { it.read(header) }
        if (read < 4 || header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte() ||
            header[2] != 3.toByte() || header[3] != 4.toByte()
        ) {
            return false
        }
        return try {
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            }
            archiveInfo?.packageName == context.packageName
        } catch (_: Exception) {
            false
        }
    }

    private fun downloadStream(conn: HttpURLConnection, targetFile: File) {
        val totalLength = conn.contentLengthLong
        var downloadedBytes = 0L

        conn.inputStream.use { input ->
            FileOutputStream(targetFile).use { output ->
                val buffer = ByteArray(16384)
                var bytesRead: Int
                var lastUpdate = 0L

                while (input.read(buffer).also { bytesRead = it } != -1) {
                    output.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead

                    val now = System.currentTimeMillis()
                    if (now - lastUpdate > 100) {
                        lastUpdate = now
                        val percent = if (totalLength > 0) {
                            ((downloadedBytes * 100) / totalLength).toInt().coerceIn(1, 99)
                        } else 50

                        val mbDownloaded = String.format(java.util.Locale.US, "%.1f", downloadedBytes / (1024f * 1024f))
                        val mbTotal = if (totalLength > 0) {
                            String.format(java.util.Locale.US, "%.1f MB", totalLength / (1024f * 1024f))
                        } else "..."

                        _downloadProgress.value = percent
                        _downloadBytesText.value = "$mbDownloaded MB / $mbTotal ($percent%)"
                    }
                }
            }
        }
    }

    private fun launchPackageInstaller(context: Context, apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                pendingInstallApk = apkFile
                Toast.makeText(
                    context,
                    "Allow 'Install unknown apps' for AURALIX — update will continue automatically.",
                    Toast.LENGTH_LONG
                ).show()
                val permissionIntent = Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permissionIntent)
                return
            }

            pendingInstallApk = null
            val apkUri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            @Suppress("DEPRECATION")
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = apkUri
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_RETURN_RESULT, false)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            try {
                val apkUri: Uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val fallbackView = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackView)
            } catch (ex: Exception) {
                Toast.makeText(context, "Could not open installer: ${ex.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
