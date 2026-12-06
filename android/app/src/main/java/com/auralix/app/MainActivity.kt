package com.auralix.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.auralix.app.service.PlaybackController
import com.auralix.app.ui.screens.MainScreen
import com.auralix.app.ui.theme.AuralixTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    companion object {
        val incomingSharedPlaylist = kotlinx.coroutines.flow.MutableStateFlow<com.auralix.app.model.UserPlaylist?>(null)
        val clipboardSharedPlaylist = kotlinx.coroutines.flow.MutableStateFlow<com.auralix.app.model.UserPlaylist?>(null)
        private var lastCheckedClipboardText = ""
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission granted or denied */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDeepLinkIntent(intent)

        // Process-wide crash protector for UI, Compose, and media playback errors
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            android.util.Log.e("AURALIX_CRASH", "Uncaught exception in thread ${thread.name}", throwable)
            val isRecoverable = throwable is IllegalStateException ||
                                throwable is IllegalArgumentException ||
                                throwable is IndexOutOfBoundsException ||
                                throwable is NullPointerException ||
                                throwable is NoSuchElementException ||
                                throwable is java.io.IOException
            if (isRecoverable) {
                android.util.Log.w("AURALIX_CRASH", "Suppressed non-fatal exception on ${thread.name}: ${throwable.message}")
            } else {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }

        // Initialize Coil with HighQualityArtworkInterceptor, MemoryCache, and DiskCache
        try {
            val imageLoader = coil.ImageLoader.Builder(this)
                .components {
                    add(com.auralix.app.data.HighQualityArtworkInterceptor())
                }
                .memoryCache {
                    coil.memory.MemoryCache.Builder(this)
                        .maxSizePercent(0.25)
                        .build()
                }
                .diskCache {
                    coil.disk.DiskCache.Builder()
                        .directory(cacheDir.resolve("image_cache"))
                        .maxSizeBytes(128L * 1024 * 1024)
                        .build()
                }
                .crossfade(true)
                .build()
            coil.Coil.setImageLoader(imageLoader)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        PlaybackController.init(this)
        com.auralix.app.cast.CastManager.init(this)
        com.auralix.app.data.AlbumArtworkResolver.init(this)
        com.auralix.app.data.AuthManager.init(this)
        com.auralix.app.data.GoogleDriveBackupEngine.init(this)
        com.auralix.app.data.ListenTogetherEngine.init(this)

        com.auralix.app.data.AppUpdateManager.checkForUpdates(this)
        com.auralix.app.data.AppUpdateManager.startPeriodicChecks(this)

        if (com.auralix.app.data.AuthManager.verifySessionToken(this)) {
            CoroutineScope(Dispatchers.IO).launch {
                com.auralix.app.data.GoogleDriveBackupEngine.checkAndAutoRestoreOnInstall(this@MainActivity)
                com.auralix.app.data.YouTubeSyncEngine.syncAllUserData()
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        enableEdgeToEdge()
        setContent {
            AuralixTheme {
                val isLoggedIn by com.auralix.app.data.AuthManager.isLoggedIn.collectAsState()
                val mandatoryUpdate by com.auralix.app.data.AuthManager.mandatoryUpdate.collectAsState()
                val securityViolation by com.auralix.app.data.AuthManager.securityViolation.collectAsState()
                val isSessionValid = com.auralix.app.data.AuthManager.verifySessionToken(this@MainActivity)
                when {
                    securityViolation != null -> {
                        com.auralix.app.ui.components.SecurityViolationScreen(
                            message = securityViolation ?: "Security verification failed.",
                            onRetry = { com.auralix.app.data.AuthManager.init(this@MainActivity) }
                        )
                    }
                    mandatoryUpdate != null -> {
                        com.auralix.app.ui.components.MandatoryUpdateScreen(
                            updateState = mandatoryUpdate!!,
                            onRetry = { com.auralix.app.data.AuthManager.init(this@MainActivity) }
                        )
                    }
                    isLoggedIn && isSessionValid -> {
                        MainScreen()
                        com.auralix.app.ui.components.AppUpdateDialog()
                    }
                    else -> {
                        com.auralix.app.ui.screens.LoginScreen()
                        com.auralix.app.ui.components.AppUpdateDialog()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        checkClipboardForSharedPlaylist()
        com.auralix.app.data.AppUpdateManager.resumePendingInstallIfPermitted(this)
        com.auralix.app.data.AppUpdateManager.checkForUpdates(this)
        com.auralix.app.data.AuthManager.refreshAndValidateSession(this)
        if (com.auralix.app.data.AuthManager.verifySessionToken(this)) {
            if (com.auralix.app.data.YouTubeSyncEngine.hasAuthCookies()) {
                CoroutineScope(Dispatchers.IO).launch {
                    com.auralix.app.data.YouTubeSyncEngine.syncAllUserData()
                }
            }
        } else if (com.auralix.app.data.AuthManager.isLoggedIn.value) {
            com.auralix.app.data.AuthManager.logout(this)
        }
    }

    private fun checkClipboardForSharedPlaylist() {
        try {
            val clipManager = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
            val clip = clipManager.primaryClip ?: return
            if (clip.itemCount > 0) {
                val rawText = clip.getItemAt(0)?.text?.toString()?.trim() ?: ""
                if (rawText.isNotBlank() && rawText != lastCheckedClipboardText) {
                    if (rawText.contains("p=") || rawText.contains("auralix") || rawText.contains("/playlist") || rawText.contains("spotify.com") || rawText.contains("youtube.com")) {
                        lastCheckedClipboardText = rawText
                        val playlist = com.auralix.app.data.PlaylistShareEngine.parseTextForPlaylist(rawText)
                        if (playlist != null) {
                            clipboardSharedPlaylist.value = playlist
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: android.content.Intent?) {
        val uri = intent?.data ?: return
        try {
            val parsedPlaylist = com.auralix.app.data.PlaylistShareEngine.parseIncomingDeepLink(uri)
            if (parsedPlaylist != null) {
                incomingSharedPlaylist.value = parsedPlaylist
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
