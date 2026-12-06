package com.videoguard.app.service

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.videoguard.app.data.VideoRepository
import com.videoguard.app.model.VideoItem
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object PlaybackController {

    private val _currentTrack = MutableStateFlow<VideoItem?>(null)
    val currentTrack: StateFlow<VideoItem?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBackgroundPlayEnabled = MutableStateFlow(true)
    val isBackgroundPlayEnabled: StateFlow<Boolean> = _isBackgroundPlayEnabled.asStateFlow()

    private val _playbackQueue = MutableStateFlow<List<VideoItem>>(emptyList())
    val playbackQueue: StateFlow<List<VideoItem>> = _playbackQueue.asStateFlow()

    private val _currentTimeSeconds = MutableStateFlow(0f)
    val currentTimeSeconds: StateFlow<Float> = _currentTimeSeconds.asStateFlow()

    private val _durationSeconds = MutableStateFlow(0f)
    val durationSeconds: StateFlow<Float> = _durationSeconds.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _playbackQuality = MutableStateFlow("Auto (1080p)")
    val playbackQuality: StateFlow<String> = _playbackQuality.asStateFlow()

    private val _isLoopEnabled = MutableStateFlow(false)
    val isLoopEnabled: StateFlow<Boolean> = _isLoopEnabled.asStateFlow()

    private val _isShuffleEnabled = MutableStateFlow(false)
    val isShuffleEnabled: StateFlow<Boolean> = _isShuffleEnabled.asStateFlow()
    private var unShuffledQueue: List<VideoItem> = emptyList()

    private val _isAutoplayEnabled = MutableStateFlow(true)
    val isAutoplayEnabled: StateFlow<Boolean> = _isAutoplayEnabled.asStateFlow()

    private val _isCaptionsEnabled = MutableStateFlow(false)
    val isCaptionsEnabled: StateFlow<Boolean> = _isCaptionsEnabled.asStateFlow()

    private val _sleepTimerMinutes = MutableStateFlow<Int?>(null)
    val sleepTimerMinutes: StateFlow<Int?> = _sleepTimerMinutes.asStateFlow()

    private val _sleepTimerRemainingSeconds = MutableStateFlow<Int?>(null)
    val sleepTimerRemainingSeconds: StateFlow<Int?> = _sleepTimerRemainingSeconds.asStateFlow()

    private val _sleepTimerEndOnTrackFinish = MutableStateFlow(false)
    val sleepTimerEndOnTrackFinish: StateFlow<Boolean> = _sleepTimerEndOnTrackFinish.asStateFlow()

    private var sleepTimerJob: kotlinx.coroutines.Job? = null
    private var lastTrackChangeTimeMs: Long = 0L
    private var lastServiceSyncTimeMs: Long = 0L
    private var lastServiceSyncedPositionSec: Float = -1f
    private var lastServiceSyncedDurationSec: Float = -1f

    // Audio Engine Mutual Exclusion Lock
    private val audioEngineLock = Any()

    // Seek debouncing & progress sync trackers
    private var pendingSeekTarget: Float? = null
    private var lastSeekTimestampMs: Long = 0L

    // Continuous & Unlimited Playback queue trackers
    private val recentPlayedTrackIds = java.util.concurrent.ConcurrentLinkedDeque<String>()
    private var isReplenishingQueue = false
    private val _isReplenishingQueueState = MutableStateFlow(false)
    val isReplenishingQueueState: StateFlow<Boolean> = _isReplenishingQueueState.asStateFlow()
    private var isPersonalizedRadioMode = false
    private var isQueueClearedByUser = false

    // Offline native playback support
    private var offlineTickerJob: kotlinx.coroutines.Job? = null
    private var offlineMediaPlayer: android.media.MediaPlayer? = null
    private var offlineFileInputStream: java.io.FileInputStream? = null
    var isOfflineModeActive: Boolean = false
        private set

    // Fast in-memory cache for resolved Spotify tracks to ensure instantaneous (0ms) playback
    private val spotifyResolvedCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun getResolvedSpotifyId(id: String): String? {
        return spotifyResolvedCache[id]
    }

    fun cacheResolvedSpotifyId(spotifyId: String, realYtId: String, title: String? = null, artist: String? = null) {
        spotifyResolvedCache[spotifyId] = realYtId
        if (!title.isNullOrBlank()) {
            val cleanTitle = title.trim().lowercase()
            val cleanArtist = (artist?.split(",")?.firstOrNull()?.trim() ?: artist?.trim() ?: "").lowercase()
            spotifyResolvedCache["${cleanTitle}_${cleanArtist}"] = realYtId
        }
    }

    fun invalidateResolvedSpotifyId(spotifyId: String, title: String? = null, artist: String? = null) {
        spotifyResolvedCache.remove(spotifyId)
        if (!title.isNullOrBlank()) {
            val cleanTitle = title.trim().lowercase()
            val cleanArtist = (artist?.split(",")?.firstOrNull()?.trim() ?: artist?.trim() ?: "").lowercase()
            spotifyResolvedCache.remove("${cleanTitle}_${cleanArtist}")
        }
    }

    // Listener to dispatch JavaScript commands directly to the active YouTube WebView
    private var webViewCommandListener: ((String) -> Unit)? = null

    fun setCommandListener(listener: ((String) -> Unit)?) {
        webViewCommandListener = listener
    }

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        if (isOfflineModeActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                offlineMediaPlayer?.let { mp ->
                    mp.playbackParams = mp.playbackParams.setSpeed(speed)
                }
            } catch (e: Exception) {}
        } else {
            sendCommand("setPlaybackRate($speed)")
        }
        syncServiceProgress(force = true)
    }

    fun setPlaybackQuality(quality: String) {
        _playbackQuality.value = quality
        val ytQuality = when {
            quality.contains("1080") -> "hd1080"
            quality.contains("720") -> "hd720"
            quality.contains("480") -> "large"
            quality.contains("360") -> "medium"
            else -> "hd1080"
        }
        sendCommand("setPlaybackQuality('$ytQuality')")
    }

    private var _currentVolumeMultiplier = 1.0f

    fun setVolumeLevel(multiplier: Float) {
        _currentVolumeMultiplier = multiplier
        val volPercent = (multiplier * 100).toInt().coerceIn(0, 100)
        sendCommand("setVolume($volPercent)")
        try {
            offlineMediaPlayer?.setVolume(multiplier.coerceIn(0f, 1f), multiplier.coerceIn(0f, 1f))
        } catch (e: Exception) {}
    }

    fun toggleLoop() {
        _isLoopEnabled.value = !_isLoopEnabled.value
    }

    fun toggleShuffle() {
        val newState = !_isShuffleEnabled.value
        _isShuffleEnabled.value = newState
        val cur = _currentTrack.value
        val queue = _playbackQueue.value
        if (newState) {
            unShuffledQueue = queue
            if (cur != null && queue.size > 1) {
                val others = queue.filter { it.id != cur.id }.shuffled()
                _playbackQueue.value = listOf(cur) + others
            } else {
                _playbackQueue.value = queue.shuffled()
            }
        } else {
            if (unShuffledQueue.isNotEmpty()) {
                val restored = unShuffledQueue
                unShuffledQueue = emptyList()
                _playbackQueue.value = restored
            }
        }
    }

    fun toggleAutoplay() {
        _isAutoplayEnabled.value = !_isAutoplayEnabled.value
    }

    fun setAutoplay(enabled: Boolean) {
        _isAutoplayEnabled.value = enabled
    }

    fun toggleCaptions() {
        val newVal = !_isCaptionsEnabled.value
        _isCaptionsEnabled.value = newVal
        sendCommand("setCaptions($newVal)")
    }

    fun setCaptions(enabled: Boolean) {
        _isCaptionsEnabled.value = enabled
        sendCommand("setCaptions($enabled)")
    }

    fun setSleepTimer(minutes: Int?, endOnTrackFinish: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerEndOnTrackFinish.value = endOnTrackFinish

        if (endOnTrackFinish) {
            val cur = _currentTimeSeconds.value
            val dur = _durationSeconds.value
            val remain = if (dur > cur) (dur - cur).toInt().coerceAtLeast(10) else 180
            _sleepTimerRemainingSeconds.value = remain
            _sleepTimerMinutes.value = (remain + 59) / 60
            sleepTimerJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                var currentSec = remain
                val originalVol = _currentVolumeMultiplier
                val shouldFade = com.videoguard.app.data.AppSettingsRepository.isSleepTimerFadeOut.value
                val fadeWindowSec = 30
                try {
                    while (isActive && currentSec > 0) {
                        kotlinx.coroutines.delay(1000L)
                        currentSec--
                        _sleepTimerRemainingSeconds.value = currentSec
                        _sleepTimerMinutes.value = (currentSec + 59) / 60

                        if (shouldFade && currentSec <= fadeWindowSec) {
                            val factor = (currentSec.toFloat() / fadeWindowSec).coerceIn(0f, 1f)
                            setVolumeLevel(originalVol * factor)
                        }
                    }
                    pause()
                } finally {
                    setVolumeLevel(originalVol)
                    _sleepTimerRemainingSeconds.value = null
                    _sleepTimerMinutes.value = null
                    _sleepTimerEndOnTrackFinish.value = false
                }
            }
            return
        }

        if (minutes != null && minutes > 0) {
            val totalSeconds = minutes * 60
            _sleepTimerMinutes.value = minutes
            _sleepTimerRemainingSeconds.value = totalSeconds
            sleepTimerJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                var currentSec = totalSeconds
                val originalVol = _currentVolumeMultiplier
                val shouldFade = com.videoguard.app.data.AppSettingsRepository.isSleepTimerFadeOut.value
                val fadeWindowSec = 30
                try {
                    while (isActive && currentSec > 0) {
                        kotlinx.coroutines.delay(1000L)
                        currentSec--
                        _sleepTimerRemainingSeconds.value = currentSec
                        _sleepTimerMinutes.value = (currentSec + 59) / 60

                        if (shouldFade && currentSec <= fadeWindowSec) {
                            val factor = (currentSec.toFloat() / fadeWindowSec).coerceIn(0f, 1f)
                            setVolumeLevel(originalVol * factor)
                        }
                    }
                    pause()
                } finally {
                    setVolumeLevel(originalVol)
                    _sleepTimerRemainingSeconds.value = null
                    _sleepTimerMinutes.value = null
                }
            }
        } else {
            _sleepTimerRemainingSeconds.value = null
            _sleepTimerMinutes.value = null
        }
    }

    fun playTrackById(id: String) {
        val found = com.videoguard.app.data.UserDataRepository.offlineTracks.value.firstOrNull { it.id == id }
            ?: VideoRepository.getMusicTracks().firstOrNull { it.id == id }
            ?: _playbackQueue.value.firstOrNull { it.id == id }
        if (found != null) {
            val q = if (com.videoguard.app.data.UserDataRepository.isDownloaded(id)) {
                com.videoguard.app.data.UserDataRepository.offlineTracks.value
            } else {
                _playbackQueue.value
            }
            playTrack(found, q)
        }
    }

    fun formatSleepTimerRemaining(seconds: Int?): String {
        if (seconds == null || seconds <= 0) return ""
        val m = seconds / 60
        val s = seconds % 60
        return if (m > 0) {
            String.format(java.util.Locale.US, "%dm %02ds", m, s)
        } else {
            String.format(java.util.Locale.US, "%ds", s)
        }
    }

    private var appContext: Context? = null
    private var isNoisyReceiverRegistered = false
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: android.media.AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val am = audioManager ?: appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val inCall = am?.let {
            it.mode == AudioManager.MODE_IN_CALL ||
            it.mode == AudioManager.MODE_RINGTONE ||
            it.mode == AudioManager.MODE_IN_COMMUNICATION ||
            it.mode == AudioManager.MODE_CALL_SCREENING
        } ?: false

        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Incoming or answered phone call -> pause music immediately
                if (_isPlaying.value) {
                    resumeOnFocusGain = true
                    pause(fromUser = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (inCall) {
                    // Phone call or VoIP call took exclusive focus
                    if (_isPlaying.value) {
                        resumeOnFocusGain = true
                        pause(fromUser = false)
                    }
                } else if (isOfflineModeActive) {
                    // Another app took exclusive focus while offline media player is playing
                    resumeOnFocusGain = false
                    pause(fromUser = true)
                }
                // Note: For online WebView playback, we do NOT self-pause on AUDIOFOCUS_LOSS
                // because WebView's Chromium audio player requests AUDIOFOCUS_GAIN for the
                // currently loaded video, which is our own audio playback!
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                // Call ended -> resume playback smoothly
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    play()
                }
            }
        }
    }

    fun requestAudioFocus(): Boolean {
        val ctx = appContext ?: return true
        if (audioManager == null) {
            audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        }
        val am = audioManager ?: return true
        return try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val playbackAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val focusRequest = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(playbackAttributes)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                audioFocusRequest = focusRequest
                am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            true
        }
    }

    fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (e: Exception) {}
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    pause()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    pause()
                }
            }
        }
    }

    private var callMonitorJob: kotlinx.coroutines.Job? = null

    private fun startCallMonitor() {
        callMonitorJob?.cancel()
        callMonitorJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@launch
            var wasInCall = false
            while (isActive) {
                kotlinx.coroutines.delay(500L)
                val inCall = am.mode == AudioManager.MODE_IN_CALL ||
                             am.mode == AudioManager.MODE_RINGTONE ||
                             am.mode == AudioManager.MODE_IN_COMMUNICATION ||
                             am.mode == AudioManager.MODE_CALL_SCREENING

                if (inCall && !wasInCall) {
                    wasInCall = true
                    if (_isPlaying.value) {
                        resumeOnFocusGain = true
                        pause(fromUser = false)
                    }
                } else if (!inCall && wasInCall) {
                    wasInCall = false
                    if (resumeOnFocusGain) {
                        resumeOnFocusGain = false
                        play()
                    }
                }
            }
        }
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        com.videoguard.app.data.UserDataRepository.init(context)
        com.videoguard.app.data.AppSettingsRepository.init(context)
        com.videoguard.app.data.AccountRepository.init(context)
        com.videoguard.app.data.SpotifyConnectEngine.init(context)
        com.videoguard.app.recommendation.RecommendationEngine.init(context)
        com.videoguard.app.audio.EqualizerEngine.init(context)
        com.videoguard.app.data.GhostCacheEngine.init(context)
        com.videoguard.app.data.SpotifyArtworkResolver.init(context)
        com.videoguard.app.data.ManualMatchRepository.init(context)
        registerNoisyReceiver()
        startCallMonitor()
    }

    private fun registerNoisyReceiver() {
        val ctx = appContext ?: return
        if (isNoisyReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            ContextCompat.registerReceiver(
                ctx,
                noisyReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isNoisyReceiverRegistered = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun markTrackPlayed(id: String) {
        recentPlayedTrackIds.remove(id)
        recentPlayedTrackIds.addLast(id)
        while (recentPlayedTrackIds.size > 150) {
            recentPlayedTrackIds.pollFirst()
        }
    }

    /**
     * Strict Mutual Audio Exclusion:
     * Immediately stops, pauses, and releases both online WebView audio and offline MediaPlayer
     * ensuring that under no circumstances can two audio sources play simultaneously.
     */
    private fun stopOfflineAudioOnly() {
        synchronized(audioEngineLock) {
            try {
                offlineTickerJob?.cancel()
                offlineTickerJob = null
                offlineMediaPlayer?.apply {
                    try {
                        if (isPlaying) stop()
                    } catch (e: Exception) {}
                    try { reset() } catch (e: Exception) {}
                    try { release() } catch (e: Exception) {}
                }
            } catch (e: Exception) {
                // Ignore
            } finally {
                offlineMediaPlayer = null
                try { offlineFileInputStream?.close() } catch (e: Exception) {}
                offlineFileInputStream = null
                isOfflineModeActive = false
            }
        }
    }

    fun stopAllAudioSources() {
        synchronized(audioEngineLock) {
            // 1. Immediately stop and silence online WebView audio & any DOM video elements
            sendCommand("stopVideo()")
            sendCommand("setPlaybackState(false)")

            // 2. Immediately stop, reset and release offline MediaPlayer
            stopOfflineAudioOnly()
        }
    }

    fun playTrack(track: VideoItem, queue: List<VideoItem> = emptyList(), preserveQueueMode: Boolean = false) {
        val ctx = appContext
        if (ctx != null && !com.videoguard.app.data.AuthManager.verifySessionToken(ctx)) {
            com.videoguard.app.data.AuthManager.logout(ctx)
            return
        }
        val sId = track.spotifyTrackId.ifBlank { track.id.removePrefix("spotify_") }
        val manualYtId = com.videoguard.app.data.ManualMatchRepository.getManualMatch(sId, track.title, track.artist)
        val resolvedId = manualYtId ?: getResolvedSpotifyId(track.id)
        val isOffline = com.videoguard.app.data.UserDataRepository.isDownloaded(track.id) ||
                (resolvedId != null && com.videoguard.app.data.UserDataRepository.isDownloaded(resolvedId))

        if (!isOffline && (track.id.startsWith("spotify_") || track.id.startsWith("pending_") || track.id.length != 11)) {
            val cleanTitle = track.title.trim()
            val cleanArtist = track.artist.split(",").firstOrNull()?.trim() ?: track.artist.trim()
            val cacheKey = "${cleanTitle.lowercase()}_${cleanArtist.lowercase()}"
            val cachedId = resolvedId ?: spotifyResolvedCache[cacheKey]

            if (cachedId != null && cachedId.length == 11) {
                val finalThumb = com.videoguard.app.data.SpotifyArtworkResolver.resolveArtwork(
                    originalArtworkUrl = track.originalArtworkUrl.ifBlank { track.thumbnailUrl },
                    spotifyId = sId,
                    title = track.title,
                    artist = track.artist,
                    youtubeVideoId = cachedId
                )
                val targetTrack = track.copy(
                    id = cachedId,
                    thumbnailUrl = finalThumb,
                    matchedYouTubeId = cachedId
                )
                val updatedQueue = if (queue.isNotEmpty()) queue.map { if (it.id == track.id) targetTrack else it } else emptyList()
                playTrack(targetTrack, updatedQueue, preserveQueueMode)
                return
            }

            _currentTrack.value = track
            _isPlaying.value = true
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                val durSec = com.videoguard.app.data.YouTubeMatchScorer.parseDurationSec(track.duration)
                val meta = com.videoguard.app.data.ImportTrackMeta(
                    title = track.originalTitle.ifBlank { track.title },
                    artist = track.originalArtist.ifBlank { track.artist },
                    album = track.album,
                    durationSeconds = durSec,
                    spotifyId = sId,
                    coverUrl = track.originalArtworkUrl.ifBlank { track.thumbnailUrl }
                )

                // High-precision resolution via centralized SongMatchingRepository
                val resolved = com.videoguard.app.data.SongMatchingRepository.resolveTrack(meta)

                if (resolved != null && resolved.id.length == 11) {
                    spotifyResolvedCache[track.id] = resolved.id
                    spotifyResolvedCache[cacheKey] = resolved.id

                    val finalThumb = com.videoguard.app.data.SpotifyArtworkResolver.resolveArtwork(
                        originalArtworkUrl = track.originalArtworkUrl.ifBlank { track.thumbnailUrl },
                        spotifyId = sId,
                        title = track.title,
                        artist = track.artist,
                        youtubeThumbnailUrl = resolved.thumbnailUrl,
                        youtubeVideoId = resolved.id
                    )

                    val targetTrack = track.copy(
                        id = resolved.id,
                        duration = if (track.duration != "0:00" && track.duration.isNotBlank()) track.duration else resolved.duration,
                        thumbnailUrl = finalThumb,
                        originalTitle = track.originalTitle.ifBlank { track.title },
                        originalArtist = track.originalArtist.ifBlank { track.artist },
                        originalArtworkUrl = track.originalArtworkUrl.ifBlank { track.thumbnailUrl },
                        spotifyTrackId = sId,
                        matchedYouTubeId = resolved.id,
                        matchedYouTubeTitle = resolved.matchedYouTubeTitle
                    )
                    try {
                        com.videoguard.app.data.UserDataRepository.updateTrackInPlaylists(track.id, targetTrack)
                    } catch (e: Exception) {}
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val updatedQueue = if (queue.isNotEmpty()) queue.map { if (it.id == track.id) targetTrack else it } else emptyList()
                        playTrack(targetTrack, updatedQueue, preserveQueueMode)
                    }
                }
            }
            return
        }

        synchronized(audioEngineLock) {
            val resolvedSpotify = getResolvedSpotifyId(track.id)
            val hasGhost = appContext?.let {
                com.videoguard.app.data.GhostCacheEngine.isGhostCached(it, track.id) ||
                    (resolvedSpotify != null && com.videoguard.app.data.GhostCacheEngine.isGhostCached(it, resolvedSpotify))
            } ?: false
            val isDownloaded = isOffline || com.videoguard.app.data.UserDataRepository.isDownloaded(track.id) || hasGhost

            // Release any prior offline MediaPlayer without tearing down the WebView iframe on online->online transitions
            stopOfflineAudioOnly()

            lastTrackChangeTimeMs = System.currentTimeMillis()
            pendingSeekTarget = null
            lastSeekTimestampMs = 0L

            _currentTrack.value = track
            _isPlaying.value = true
            val initialDurationSec = parseDurationSeconds(track.duration)
            _currentTimeSeconds.value = 0f
            _durationSeconds.value = initialDurationSec
            lastServiceSyncTimeMs = System.currentTimeMillis()
            lastServiceSyncedPositionSec = 0f
            lastServiceSyncedDurationSec = initialDurationSec

            // Trigger WebView or offline audio FIRST for instant playback startup
            if (isDownloaded) {
                requestAudioFocus()
                startOfflinePlayback(track, initialDurationSec)
            } else {
                isOfflineModeActive = false
                sendCommand("loadVideo('${track.id}')")
                sendCommand("setPlaybackState(true)")
                requestAudioFocus()
            }

            markTrackPlayed(track.id)

            if (queue.isNotEmpty()) {
                isQueueClearedByUser = false
                if (!preserveQueueMode) {
                    isPersonalizedRadioMode = queue.size <= 1
                }
                if (_isShuffleEnabled.value && queue.size > 1) {
                    unShuffledQueue = queue
                    val trackIdx = queue.indexOfFirst { it === track || it.id == track.id }.coerceAtLeast(0)
                    val others = queue.filterIndexed { idx, _ -> idx != trackIdx }.shuffled()
                    _playbackQueue.value = listOf(queue[trackIdx]) + others
                } else {
                    unShuffledQueue = emptyList()
                    _playbackQueue.value = queue
                }
            } else if (_playbackQueue.value.none { it.id == track.id }) {
                if (!preserveQueueMode) {
                    isPersonalizedRadioMode = true
                }
                _playbackQueue.value = listOf(track)
            }

            startOrUpdateService()

            // Defer non-critical bookkeeping & EQ hardware binding off the critical startup path
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                if (!isDownloaded) {
                    com.videoguard.app.audio.EqualizerEngine.bindAudioSession(0)
                }
                com.videoguard.app.data.UserDataRepository.addToHistory(track)
                com.videoguard.app.recommendation.ListeningHistoryManager.onTrackStarted(track, initialDurationSec)
                appContext?.let { cacheCtx ->
                    com.videoguard.app.data.GhostCacheEngine.onTrackPlayed(cacheCtx, track)
                }
            }

            com.videoguard.app.data.ListenTogetherEngine.onHostTrackChanged(track)
            if (com.videoguard.app.cast.CastManager.isConnected.value) {
                com.videoguard.app.cast.CastManager.castTrack(track, 0f)
            }

            // Proactively check and replenish queue
            replenishQueueIfNeeded(track)

            // Prefetch and pre-resolve upcoming Spotify queue tracks so Next Track plays with 0ms delay!
            val upcomingSpotifyTracks = queue.dropWhile { it.id != track.id }.drop(1).take(3)
                .filter { it.id.startsWith("spotify_") || it.id.length != 11 }
            if (upcomingSpotifyTracks.isNotEmpty()) {
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    for (upNext in upcomingSpotifyTracks) {
                        val cTitle = upNext.title.trim()
                        val cArtist = upNext.artist.split(",").firstOrNull()?.trim() ?: upNext.artist.trim()
                        val k = "${cTitle.lowercase()}_${cArtist.lowercase()}"
                        val sIdNext = upNext.spotifyTrackId.ifBlank { upNext.id.removePrefix("spotify_") }
                        val manualOverride = com.videoguard.app.data.ManualMatchRepository.getManualMatch(sIdNext, upNext.title, upNext.artist)
                        if (manualOverride != null && manualOverride.length == 11) {
                            spotifyResolvedCache[upNext.id] = manualOverride
                            spotifyResolvedCache[k] = manualOverride
                        } else if (!spotifyResolvedCache.containsKey(upNext.id) && !spotifyResolvedCache.containsKey(k)) {
                            try {
                                val durSec = com.videoguard.app.data.YouTubeMatchScorer.parseDurationSec(upNext.duration)
                                val meta = com.videoguard.app.data.ImportTrackMeta(
                                    title = upNext.originalTitle.ifBlank { upNext.title },
                                    artist = upNext.originalArtist.ifBlank { upNext.artist },
                                    album = upNext.album,
                                    durationSeconds = durSec,
                                    spotifyId = sIdNext,
                                    coverUrl = upNext.originalArtworkUrl.ifBlank { upNext.thumbnailUrl }
                                )
                                val found = com.videoguard.app.data.SongMatchingRepository.resolveTrack(meta)
                                if (found != null && found.id.length == 11) {
                                    spotifyResolvedCache[upNext.id] = found.id
                                    spotifyResolvedCache[k] = found.id
                                    val finalThumb = com.videoguard.app.data.SpotifyArtworkResolver.resolveArtwork(
                                        originalArtworkUrl = upNext.originalArtworkUrl.ifBlank { upNext.thumbnailUrl },
                                        spotifyId = sIdNext,
                                        title = upNext.title,
                                        artist = upNext.artist,
                                        youtubeThumbnailUrl = found.thumbnailUrl,
                                        youtubeVideoId = found.id
                                    )
                                    val resolved = upNext.copy(
                                        id = found.id,
                                        thumbnailUrl = finalThumb,
                                        originalTitle = upNext.originalTitle.ifBlank { upNext.title },
                                        originalArtist = upNext.originalArtist.ifBlank { upNext.artist },
                                        originalArtworkUrl = upNext.originalArtworkUrl.ifBlank { upNext.thumbnailUrl },
                                        spotifyTrackId = sIdNext,
                                        matchedYouTubeId = found.id,
                                        matchedYouTubeTitle = found.matchedYouTubeTitle
                                    )
                                    com.videoguard.app.data.UserDataRepository.updateTrackInPlaylists(upNext.id, resolved)
                                }
                            } catch (e: Exception) {}
                        }
                    }
                }
            }
        }
    }

    private fun startOfflinePlayback(track: VideoItem, initialDuration: Float) {
        synchronized(audioEngineLock) {
            // Double guarantee that online WebView player is stopped
            sendCommand("stopVideo()")
            sendCommand("setPlaybackState(false)")

            isOfflineModeActive = true
            val dur = if (initialDuration > 0f) initialDuration else 180f
            _durationSeconds.value = dur
            val ctx = appContext
            if (ctx != null) {
                val resolvedId = getResolvedSpotifyId(track.id)
                try {
                    val dir = java.io.File(ctx.filesDir, "downloads")
                    val candidateIds = listOfNotNull(track.id, resolvedId).distinct()
                    val downloadedFile = candidateIds.flatMap { cid ->
                        listOf(
                            java.io.File(dir, "$cid.m4a"),
                            java.io.File(dir, "$cid.mp4"),
                            java.io.File(dir, "$cid.webm")
                        )
                    }.firstOrNull { it.exists() && it.length() > 20_000L }

                    val f = downloadedFile ?: candidateIds.firstNotNullOfOrNull { cid ->
                        com.videoguard.app.data.GhostCacheEngine.getCachedFile(ctx, cid)
                    }

                    if (f != null) {
                        try { offlineFileInputStream?.close() } catch (e: Exception) {}
                        val fis = java.io.FileInputStream(f)
                        offlineFileInputStream = fis

                        val mp = android.media.MediaPlayer()
                        offlineMediaPlayer = mp
                        mp.setAudioAttributes(
                            android.media.AudioAttributes.Builder()
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .build()
                        )
                        // Use open FileDescriptor. DO NOT close fis while MediaPlayer is using the fd!
                        mp.setDataSource(fis.fd, 0L, f.length())
                        com.videoguard.app.audio.EqualizerEngine.bindAudioSession(mp.audioSessionId)
                        com.videoguard.app.audio.EqualizerEngine.attachAuxReverb(mp)

                        mp.isLooping = _isLoopEnabled.value
                        mp.setOnErrorListener { _, what, extra ->
                            android.util.Log.e("PlaybackController", "Offline MediaPlayer error: what=$what, extra=$extra")
                            stopOfflinePlayback()
                            true // Handled: suppress native crash dialog
                        }
                        mp.setOnCompletionListener {
                            if (_isLoopEnabled.value) {
                                this@PlaybackController.seekTo(0f)
                                try { mp.start() } catch (e: Exception) {}
                            } else if (_isAutoplayEnabled.value) {
                                nextTrack()
                            } else {
                                pause()
                            }
                        }
                        mp.setOnSeekCompleteListener { seekedMp ->
                            try {
                                val pos = seekedMp.currentPosition / 1000f
                                _currentTimeSeconds.value = pos
                                pendingSeekTarget = null
                                syncServiceProgress(force = true)
                            } catch (e: Exception) {}
                        }
                        mp.setOnPreparedListener { preparedMp ->
                            try {
                                com.videoguard.app.audio.EqualizerEngine.bindAudioSession(preparedMp.audioSessionId)
                                com.videoguard.app.audio.EqualizerEngine.attachAuxReverb(preparedMp)
                                preparedMp.start()
                                val trueDurSec = preparedMp.duration / 1000f
                                if (trueDurSec > 0f) {
                                    _durationSeconds.value = trueDurSec
                                }
                                _isPlaying.value = true
                                resumeOfflineTicker()
                                startOrUpdateService()
                            } catch (e: Exception) {
                                android.util.Log.e("PlaybackController", "Error starting prepared MediaPlayer: ${e.message}", e)
                            }
                        }
                        mp.prepareAsync()
                        isOfflineModeActive = true
                    } else {
                        // File missing or incomplete: fallback smoothly to online streaming
                        isOfflineModeActive = false
                        val fallbackId = resolvedId ?: track.id
                        if (fallbackId.length == 11) {
                            sendCommand("loadVideo('$fallbackId')")
                            sendCommand("setPlaybackState(true)")
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("PlaybackController", "Failed to start offline MediaPlayer: ${e.message}", e)
                    try { offlineFileInputStream?.close() } catch (ignored: Exception) {}
                    offlineFileInputStream = null
                    try { offlineMediaPlayer?.release() } catch (ignored: Exception) {}
                    offlineMediaPlayer = null
                    isOfflineModeActive = false
                    val fallbackId = resolvedId ?: track.id
                    if (fallbackId.length == 11) {
                        sendCommand("loadVideo('$fallbackId')")
                        sendCommand("setPlaybackState(true)")
                    }
                }
            }
        }
    }

    private fun resumeOfflineTicker() {
        offlineTickerJob?.cancel()
        if (!isOfflineModeActive || offlineMediaPlayer == null) return

        val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, throwable ->
            android.util.Log.e("PlaybackController", "Offline ticker exception", throwable)
        }
        offlineTickerJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main + handler).launch {
            while (isActive && _isPlaying.value && isOfflineModeActive) {
                kotlinx.coroutines.delay(200L)
                val mp = offlineMediaPlayer ?: break
                try {
                    val pos = mp.currentPosition
                    if (pos >= 0) {
                        val sec = (pos / 1000f).coerceAtLeast(0f)
                        _currentTimeSeconds.value = sec
                    }
                    val dur = mp.duration
                    if (dur > 0) {
                        val d = dur / 1000f
                        if (kotlin.math.abs(_durationSeconds.value - d) > 0.5f) {
                            _durationSeconds.value = d
                        }
                    }
                    syncServiceProgress(force = false)
                } catch (e: Exception) {
                    // Handled safely
                }
            }
        }
    }

    fun stopOfflinePlayback() {
        synchronized(audioEngineLock) {
            isOfflineModeActive = false
            com.videoguard.app.audio.EqualizerEngine.attachAuxReverb(null)
            com.videoguard.app.audio.EqualizerEngine.bindAudioSession(0)
            offlineTickerJob?.cancel()
            offlineTickerJob = null
            try {
                offlineMediaPlayer?.apply {
                    try { if (isPlaying) stop() } catch (e: Exception) {}
                    try { reset() } catch (e: Exception) {}
                    try { release() } catch (e: Exception) {}
                }
            } catch (e: Exception) {}
            offlineMediaPlayer = null
            try { offlineFileInputStream?.close() } catch (e: Exception) {}
            offlineFileInputStream = null
        }
    }

    fun isSongFinished(): Boolean {
        val cur = _currentTimeSeconds.value
        val dur = _durationSeconds.value
        val elapsed = System.currentTimeMillis() - lastTrackChangeTimeMs
        if (dur > 10f) {
            return cur >= (dur - 8f) || (cur >= dur * 0.90f) || (elapsed > 12000L && cur >= (dur - 12f))
        }
        if (dur > 2f) {
            return cur >= (dur - 1f)
        }
        return elapsed > 5000L && cur > 5f
    }

    fun setQueue(queue: List<VideoItem>) {
        if (queue.isNotEmpty()) {
            if (queue.size > 1) {
                isQueueClearedByUser = false
            }
            _playbackQueue.value = queue
        }
    }

    /**
     * Removes an upcoming song from the active queue without stopping or restarting the active track.
     */
    fun removeFromQueue(trackId: String) {
        val activeId = _currentTrack.value?.id
        val currentQ = _playbackQueue.value.toMutableList()
        val removed = if (trackId == activeId) {
            // Preserve the currently playing instance if duplicate entries existed
            val activeIdx = currentQ.indexOfFirst { it.id == activeId }
            var changed = false
            for (i in currentQ.lastIndex downTo 0) {
                if (currentQ[i].id == trackId && i != activeIdx) {
                    currentQ.removeAt(i)
                    changed = true
                }
            }
            changed
        } else {
            currentQ.removeAll { it.id == trackId }
        }
        if (removed) {
            _playbackQueue.value = currentQ
            if (unShuffledQueue.isNotEmpty()) {
                val unQ = unShuffledQueue.toMutableList()
                if (trackId == activeId) {
                    val activeIdx = unQ.indexOfFirst { it.id == activeId }
                    for (i in unQ.lastIndex downTo 0) {
                        if (unQ[i].id == trackId && i != activeIdx) unQ.removeAt(i)
                    }
                } else {
                    unQ.removeAll { it.id == trackId }
                }
                unShuffledQueue = unQ
            }
        }
    }

    /**
     * Reorders an item inside the active playback queue.
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val currentQ = _playbackQueue.value.toMutableList()
        if (fromIndex !in currentQ.indices || toIndex !in currentQ.indices || fromIndex == toIndex) return
        val moved = currentQ.removeAt(fromIndex)
        currentQ.add(toIndex, moved)
        _playbackQueue.value = currentQ
        if (unShuffledQueue.isNotEmpty()) {
            val fromId = moved.id
            val unQ = unShuffledQueue.toMutableList()
            val uFrom = unQ.indexOfFirst { it.id == fromId }
            if (uFrom in unQ.indices) {
                val targetNeighborId = currentQ.getOrNull(toIndex + 1)?.id
                val uItem = unQ.removeAt(uFrom)
                val uTarget = if (targetNeighborId != null) {
                    unQ.indexOfFirst { it.id == targetNeighborId }.takeIf { it >= 0 } ?: unQ.size
                } else {
                    unQ.size
                }
                unQ.add(uTarget.coerceIn(0, unQ.size), uItem)
                unShuffledQueue = unQ
            }
        }
    }

    /**
     * Clears all upcoming songs from the active queue while keeping the current song playing.
     * Prevents automatic replenishment or advancing into unqueued songs after the current song ends.
     */
    fun clearUpcomingQueue() {
        isQueueClearedByUser = true
        isPersonalizedRadioMode = false
        val current = _currentTrack.value
        _playbackQueue.value = if (current != null) listOf(current) else emptyList()
        unShuffledQueue = emptyList()
    }

    /**
     * Inserts [track] immediately after the currently playing track (or starts playing if idle).
     */
    fun playNext(track: VideoItem) {
        isQueueClearedByUser = false
        val current = _currentTrack.value
        if (current == null || _playbackQueue.value.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        val queue = _playbackQueue.value.toMutableList()
        val curIdx = queue.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        // Remove any upcoming duplicate before inserting at curIdx + 1
        for (i in queue.lastIndex downTo curIdx + 1) {
            if (queue[i].id == track.id) queue.removeAt(i)
        }
        val insertIdx = (curIdx + 1).coerceIn(0, queue.size)
        queue.add(insertIdx, track)
        _playbackQueue.value = queue
    }

    /**
     * Appends [track] to the end of the playback queue (or starts playback if idle).
     */
    fun addToQueue(track: VideoItem) {
        isQueueClearedByUser = false
        val current = _currentTrack.value
        if (current == null || _playbackQueue.value.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        val queue = _playbackQueue.value.toMutableList()
        if (queue.none { it.id == track.id }) {
            queue.add(track)
            _playbackQueue.value = queue
        }
    }

    /**
     * Starts playing [seedTrack] with a fresh personalized similar-music radio queue.
     */
    fun playSimilarMusic(seedTrack: VideoItem) {
        isQueueClearedByUser = false
        isPersonalizedRadioMode = true
        playTrack(seedTrack, listOf(seedTrack))
    }

    fun setPlayingState(playing: Boolean) {
        if (isOfflineModeActive) return // Suppress WebView state interference during offline playback!
        if (!playing && System.currentTimeMillis() - lastTrackChangeTimeMs < 2500L) {
            // Ignore transient pause events reported by the player while a newly loaded track is initializing
            return
        }
        if (_isPlaying.value != playing) {
            _isPlaying.value = playing
            if (_currentTrack.value != null) {
                startOrUpdateService()
            }
        }
    }

    fun play() {
        val ctx = appContext
        if (ctx != null && !com.videoguard.app.data.AuthManager.verifySessionToken(ctx)) {
            com.videoguard.app.data.AuthManager.logout(ctx)
            return
        }
        requestAudioFocus()
        _isPlaying.value = true
        if (isOfflineModeActive) {
            try { offlineMediaPlayer?.start() } catch (e: Exception) {}
            resumeOfflineTicker()
        } else {
            sendCommand("setPlaybackState(true)")
        }
        startOrUpdateService()
        com.videoguard.app.data.ListenTogetherEngine.onHostPlayStateChanged(true, (_currentTimeSeconds.value * 1000).toLong())
        com.videoguard.app.cast.CastManager.toggleRemotePlayPause(true)
    }

    fun pause(fromUser: Boolean = true) {
        if (fromUser) {
            resumeOnFocusGain = false
        }
        lastTrackChangeTimeMs = 0L
        _isPlaying.value = false
        if (isOfflineModeActive) {
            try {
                offlineMediaPlayer?.let {
                    val cur = it.currentPosition
                    if (cur >= 0) {
                        _currentTimeSeconds.value = cur / 1000f
                    }
                    it.pause()
                }
            } catch (e: Exception) {}
            offlineTickerJob?.cancel()
        }
        // Always tell WebView to pause as well to guarantee no rogue online audio
        sendCommand("pauseVideo()")
        sendCommand("setPlaybackState(false)")
        startOrUpdateService()
        com.videoguard.app.data.ListenTogetherEngine.onHostPlayStateChanged(false, (_currentTimeSeconds.value * 1000).toLong())
        com.videoguard.app.cast.CastManager.toggleRemotePlayPause(false)
    }

    fun togglePlayPause() {
        if (_isPlaying.value) {
            pause()
        } else {
            play()
        }
    }

    fun updateProgress(current: Float, duration: Float) {
        if (isOfflineModeActive) return // Managed by offline ticker
        if (current.isNaN() || duration.isNaN() || current < 0f) return

        // Debounce stale progress updates during seeking
        val pending = pendingSeekTarget
        if (pending != null) {
            val elapsedSeek = System.currentTimeMillis() - lastSeekTimestampMs
            if (elapsedSeek < 1800L) {
                // If reported position has not reached within 2 seconds of target, discard stale pre-seek time
                if (kotlin.math.abs(current - pending) > 2.0f) {
                    return
                }
                pendingSeekTarget = null
            } else {
                pendingSeekTarget = null
            }
        }

        // Debounce stale or auto-resumed progress ticks immediately following a track change
        val elapsedTrackChange = System.currentTimeMillis() - lastTrackChangeTimeMs
        if (elapsedTrackChange < 2600L && current > 3.5f) {
            return
        }
        if (elapsedTrackChange < 5000L && pendingSeekTarget == null && current > (_currentTimeSeconds.value + 15.0f)) {
            return
        }

        val safeCurrent = current.coerceAtLeast(0f)
        _currentTimeSeconds.value = safeCurrent
        if (duration > 0f) {
            _durationSeconds.value = duration
        }
        com.videoguard.app.recommendation.ListeningHistoryManager.onProgressUpdate(safeCurrent, duration)
        syncServiceProgress(force = false)
    }

    fun seekTo(seconds: Float) {
        val dur = _durationSeconds.value
        val maxSafeTarget = if (dur > 2f) (dur - 1.0f) else dur
        val target = if (dur > 0f) seconds.coerceIn(0f, maxSafeTarget) else seconds.coerceAtLeast(0f)
        
        pendingSeekTarget = target
        lastSeekTimestampMs = System.currentTimeMillis()
        _currentTimeSeconds.value = target

        if (isOfflineModeActive) {
            try {
                offlineMediaPlayer?.seekTo((target * 1000).toInt())
            } catch (e: Exception) {}
        } else {
            sendCommand("seekTo($target)")
        }
        syncServiceProgress(force = true)
        com.videoguard.app.data.ListenTogetherEngine.onHostSeek((target * 1000).toLong())
        com.videoguard.app.cast.CastManager.seekRemote(target)
    }

    fun seekBy(seconds: Int) {
        val dur = _durationSeconds.value
        val rawNew = _currentTimeSeconds.value + seconds
        val maxSafeTarget = if (dur > 2f) (dur - 1.0f) else dur
        val newTime = if (dur > 0f) rawNew.coerceIn(0f, maxSafeTarget) else rawNew.coerceAtLeast(0f)
        
        pendingSeekTarget = newTime
        lastSeekTimestampMs = System.currentTimeMillis()
        _currentTimeSeconds.value = newTime

        if (isOfflineModeActive) {
            try {
                offlineMediaPlayer?.seekTo((newTime * 1000).toInt())
            } catch (e: Exception) {}
        } else {
            sendCommand("seekBy($seconds)")
        }
        syncServiceProgress(force = true)
        com.videoguard.app.cast.CastManager.seekRemote(newTime)
    }

    private val sessionBlockedIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val sessionBlockedKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun normalizeSongKey(title: String, artist: String): String {
        val cleanTitle = title.lowercase(java.util.Locale.ROOT)
            .replace(Regex("""\((?:official|video|audio|lyric|hd|4k|remix|version)[^)]*\)"""), "")
            .replace(Regex("""\[(?:official|video|audio|lyric|hd|4k|remix|version)[^\]]*\]"""), "")
            .replace(Regex("""[^a-z0-9]"""), "")
        val cleanArtist = artist.lowercase(java.util.Locale.ROOT)
            .replace(Regex("""[^a-z0-9]"""), "")
        return "$cleanTitle|$cleanArtist"
    }

    fun cleanSongTitle(raw: String): String {
        return raw.lowercase(java.util.Locale.ROOT)
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\[[^]]*\]"""), " ")
            .replace(Regex("""(?i)\b(official|video|audio|lyrics?|remix|hd|4k|song|full video|dance|dj|status|ringtone|slowed|reverb)\b"""), " ")
            .replace(Regex("""[^a-zA-Z0-9\u0900-\u097F]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /**
     * User explicitly marks a song as "Don't play this" (ByTune style).
     * The song and identical versions are blocked from current queue and future auto-play recommendations in this session.
     */
    fun dontPlayTrack(track: VideoItem) {
        sessionBlockedIds.add(track.id)
        val key = normalizeSongKey(track.title, track.artist)
        if (key.isNotBlank()) {
            sessionBlockedKeys.add(key)
        }

        // Remove from current active queue
        val currentQ = _playbackQueue.value.toMutableList()
        currentQ.removeAll { it.id == track.id || (key.isNotBlank() && normalizeSongKey(it.title, it.artist) == key) }
        _playbackQueue.value = currentQ

        if (unShuffledQueue.isNotEmpty()) {
            val unQ = unShuffledQueue.toMutableList()
            unQ.removeAll { it.id == track.id || (key.isNotBlank() && normalizeSongKey(it.title, it.artist) == key) }
            unShuffledQueue = unQ
        }

        // If the dismissed song is currently playing, jump to next song immediately
        if (_currentTrack.value?.id == track.id) {
            nextTrack()
        } else {
            val cur = _currentTrack.value
            if (cur != null) {
                replenishQueueIfNeeded(cur)
            }
        }
    }

    /**
     * Continuous Personalized AutoPlay That Matches User Taste + Current Song Vibe.
     * - When playing a Playlist, Album, or Mixtape (`!isPersonalizedRadioMode`), strictly preserve queue order
     *   and ONLY replenish after the final track completes.
     * - When playing a standalone Song (`isPersonalizedRadioMode`), immediately build and continuously replenish
     *   a personalized Up Next queue tailored to what type of music the user listens to + the current song's vibe.
     */
    fun replenishQueueIfNeeded(currentTrack: VideoItem) {
        if (isQueueClearedByUser || !_isAutoplayEnabled.value) return
        if (isReplenishingQueue) return
        val currentQueue = _playbackQueue.value
        val idx = currentQueue.indexOfFirst { it.id == currentTrack.id }
        val shouldReplenish = if (isPersonalizedRadioMode) {
            idx >= 0 && idx >= (currentQueue.lastIndex - 2).coerceAtLeast(0)
        } else {
            // Playlist / Album / Mixtape Integrity Rule: only replenish at the very end
            idx >= 0 && idx == currentQueue.lastIndex
        }
        if (shouldReplenish) {
            triggerQueueReplenishment(currentTrack)
        }
    }

    private fun triggerQueueReplenishment(
        seedTrack: VideoItem,
        onComplete: ((List<VideoItem>) -> Unit)? = null
    ) {
        if (isReplenishingQueue) return
        isReplenishingQueue = true
        _isReplenishingQueueState.value = true
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                val currentQueue = _playbackQueue.value.toMutableList()
                val existingIds = currentQueue.map { it.id }.toMutableSet()
                existingIds.addAll(sessionBlockedIds)

                // Pick best seed: last track in queue if extending, or playing track
                val effectiveSeed = currentQueue.lastOrNull() ?: seedTrack
                val rawCandidates = mutableListOf<VideoItem>()
                val radioRankMap = mutableMapOf<String, Int>()

                val profile = com.videoguard.app.recommendation.UserTasteProfile.get()
                val userHistory = com.videoguard.app.data.UserDataRepository.history.value
                val userPlaylists = com.videoguard.app.data.UserDataRepository.playlists.value
                val likedTracks = userPlaylists.find { it.id == "liked_videos" }?.videos ?: emptyList()
                val isSpotifyConnected = com.videoguard.app.data.SpotifyConnectEngine.isConnected.value
                val isGoogleSignedIn = com.videoguard.app.data.AccountRepository.isSignedIn ||
                    com.videoguard.app.data.YouTubeSyncEngine.hasAuthCookies()
                val spotifyTaste = if (isSpotifyConnected) {
                    com.videoguard.app.data.SpotifyConnectEngine.spotifyTasteTracks.value
                } else {
                    emptyList()
                }
                val topUserArtists = profile.getTopArtists(limit = 3).map { it.artistName }.filter { it.isNotBlank() && !profile.isArtistHidden(it) }
                val topUserGenres = profile.getTopGenres(limit = 2).map { it.genre }.filter { it.isNotBlank() }

                if (!isOfflineModeActive) {
                    kotlinx.coroutines.coroutineScope {
                        // 1. Current Song Vibe: Official YouTube Music RDAMVM Radio
                        val radioJob = async {
                            try {
                                com.videoguard.app.data.YouTubeSearchEngine.getSongRadio(effectiveSeed.id)
                            } catch (e: Exception) { emptyList() }
                        }

                        // 2. Personalized Taste Discovery for the user's preferred artists / genres
                        val tasteSearchJob = async {
                            val tasteList = mutableListOf<VideoItem>()
                            val seedArtistClean = profile.extractArtist(effectiveSeed)
                            val preferredArtist = topUserArtists.firstOrNull { !it.equals(seedArtistClean, ignoreCase = true) }
                                ?: topUserArtists.firstOrNull()
                            if (!preferredArtist.isNullOrBlank()) {
                                try {
                                    tasteList.addAll(
                                        com.videoguard.app.data.YouTubeSearchEngine.searchVideos(
                                            "$preferredArtist songs",
                                            isMusicOnly = true
                                        ).take(12)
                                    )
                                } catch (e: Exception) {}
                            }
                            val topGenre = topUserGenres.firstOrNull()
                            if (!topGenre.isNullOrBlank() && tasteList.size < 10) {
                                try {
                                    tasteList.addAll(
                                        com.videoguard.app.data.YouTubeSearchEngine.searchVideos(
                                            "$topGenre top songs",
                                            isMusicOnly = true
                                        ).take(10)
                                    )
                                } catch (e: Exception) {}
                            }
                            tasteList
                        }

                        val radio = radioJob.await()
                        radio.forEachIndexed { idx, item ->
                            if (!radioRankMap.containsKey(item.id)) radioRankMap[item.id] = idx
                        }
                        rawCandidates.addAll(radio)

                        // Blend personalized home recommendations respecting connected Google / Spotify accounts
                        try {
                            val feed = com.videoguard.app.recommendation.RecommendationEngine.feedState.value
                            val syncFeed = com.videoguard.app.data.YouTubeSyncEngine.musicFeed.value
                            val ytPool = if (isGoogleSignedIn || !isSpotifyConnected) {
                                feed.recommendedForYou +
                                    feed.madeForYou +
                                    feed.discoverWeekly +
                                    feed.trendingInFavouriteGenres +
                                    feed.hiddenGems +
                                    (feed.becauseYouListenedTo?.second ?: emptyList()) +
                                    feed.dailyMixes.flatMap { it.tracks } +
                                    syncFeed.quickPicks +
                                    syncFeed.listenAgain
                            } else {
                                emptyList()
                            }
                            if (isSpotifyConnected && isGoogleSignedIn) {
                                rawCandidates.addAll(com.videoguard.app.recommendation.RecommendationEngine.mixTracks(ytPool, spotifyTaste))
                            } else if (isSpotifyConnected) {
                                rawCandidates.addAll(spotifyTaste)
                                rawCandidates.addAll(ytPool)
                            } else {
                                rawCandidates.addAll(ytPool)
                            }
                        } catch (e: Exception) {}

                        rawCandidates.addAll(tasteSearchJob.await())

                        if (rawCandidates.size < 10) {
                            try {
                                rawCandidates.addAll(
                                    com.videoguard.app.data.YouTubeSearchEngine.getRelatedVideos(effectiveSeed, isMusicOnly = true)
                                )
                            } catch (e: Exception) {}
                        }
                    }

                    // Fallback curated music pool if online pool was sparse
                    if (rawCandidates.size < 6) {
                        rawCandidates.addAll(VideoRepository.getMusicTracks())
                    }
                }

                // Offline Tracks Fallback (or if network failed)
                if (rawCandidates.isEmpty() || isOfflineModeActive) {
                    val offline = com.videoguard.app.data.UserDataRepository.offlineTracks.value
                    val unplayedOffline = offline.filter { it.id !in existingIds && it.id != effectiveSeed.id }
                    if (unplayedOffline.isNotEmpty()) {
                        rawCandidates.addAll(unplayedOffline)
                    } else if (offline.size > 1) {
                        rawCandidates.addAll(offline.filter { it.id != effectiveSeed.id }.shuffled())
                    } else if (offline.isNotEmpty()) {
                        rawCandidates.addAll(offline)
                    }
                }

                // Failsafe fallback across sample catalogue (online only)
                if (rawCandidates.isEmpty() && !isOfflineModeActive) {
                    rawCandidates.addAll(VideoRepository.sampleVideos.filter { it.id != effectiveSeed.id })
                }

                // Build User Taste Centroid from liked songs + recent listening history
                val weightedUserTracks = mutableListOf<Pair<VideoItem, Double>>()
                likedTracks.take(25).forEach { weightedUserTracks.add(it to 3.0) }
                userHistory.take(20).forEachIndexed { idx, trk ->
                    val w = (2.0 * (1.0 - idx * 0.04)).coerceAtLeast(0.5)
                    weightedUserTracks.add(trk to w)
                }
                val hasTasteHistory = weightedUserTracks.isNotEmpty() || profile.artistAffinities.isNotEmpty()
                val userCentroid = if (hasTasteHistory) {
                    com.videoguard.app.recommendation.SongSimilarityEngine.computeProfileCentroid(weightedUserTracks)
                } else DoubleArray(0)

                val existingTitles = currentQueue.map { cleanSongTitle(it.title) }.filter { it.length >= 3 }.toMutableSet()
                val seedTitleClean = cleanSongTitle(effectiveSeed.title)
                if (seedTitleClean.length >= 3) existingTitles.add(seedTitleClean)

                val recentlyPlayedSet = recentPlayedTrackIds.toSet()
                val nowMs = System.currentTimeMillis()
                val fourHoursMs = 4L * 60 * 60 * 1000L

                val dedupCandidates = rawCandidates.distinctBy { it.id }.filter { cand ->
                    if (cand.id in existingIds || cand.id == effectiveSeed.id) return@filter false
                    val artist = profile.extractArtist(cand)
                    if (profile.isTrackHidden(cand.id) || profile.isArtistHidden(artist)) return@filter false
                    val key = normalizeSongKey(cand.title, cand.artist)
                    if (key.isNotBlank() && key in sessionBlockedKeys) return@filter false
                    val tLower = cand.title.lowercase()
                    if (tLower.contains("reaction") || tLower.contains("interview") || tLower.contains("podcast")) return@filter false
                    true
                }

                // Score candidates combining: (1) User Taste Profile + History Centroid, (2) Current Song Vibe + RDAMVM Radio
                val scoredCandidates = dedupCandidates.map { cand ->
                    val candArtist = profile.extractArtist(cand)
                    val candGenre = profile.extractGenre(cand)

                    val seedSim = com.videoguard.app.recommendation.SongSimilarityEngine.computeSimilarity(effectiveSeed, cand)
                    val radioIdx = radioRankMap[cand.id]
                    val radioScore = if (radioIdx != null) (1.0 - (radioIdx * 0.03).coerceAtMost(0.65)) else 0.0
                    val vibeScore = (seedSim * 0.65) + (radioScore * 0.35)

                    val finalScore = if (hasTasteHistory) {
                        val artistScore = (profile.getArtistAffinity(candArtist) / 20.0).coerceIn(0.0, 1.0)
                        val genreScore = (profile.getGenreAffinity(candGenre) / 15.0).coerceIn(0.0, 1.0)
                        val moodScore = ((profile.moodAffinities[cand.mood] ?: 0.0) / 8.0).coerceIn(0.0, 1.0)
                        val candVec = com.videoguard.app.recommendation.SongSimilarityEngine.extractFeatureVector(cand)
                        val centroidSim = com.videoguard.app.recommendation.SongSimilarityEngine.cosineSimilarity(candVec, userCentroid)
                        val tasteScore = (artistScore * 0.35) + (genreScore * 0.25) + (moodScore * 0.10) + (centroidSim * 0.30)

                        (tasteScore * 0.52) + (vibeScore * 0.48)
                    } else {
                        vibeScore
                    }

                    val lastPlayed = profile.trackAffinities[cand.id]?.lastPlayedMs ?: 0L
                    val isRecent = (cand.id in recentlyPlayedSet) || (lastPlayed > 0L && (nowMs - lastPlayed) < fourHoursMs)
                    val musicBoost = if (cand.isMusicTrack) 1.0 else 0.65
                    val penalty = if (isRecent) 0.25 else 1.0

                    cand to (finalScore * musicBoost * penalty)
                }.sortedByDescending { it.second }.map { it.first }

                val seedArtist = (effectiveSeed.artist.ifBlank { effectiveSeed.channelName }).lowercase(java.util.Locale.ROOT).trim()
                val artistCounts = mutableMapOf<String, Int>()
                val accepted = mutableListOf<VideoItem>()

                val orderedPool = if (_isShuffleEnabled.value) scoredCandidates.take(24).shuffled() else scoredCandidates
                for (cand in orderedPool) {
                    val candTitleClean = cleanSongTitle(cand.title)
                    if (candTitleClean.length >= 3) {
                        val isSameSong = existingTitles.any { existing ->
                            existing == candTitleClean ||
                            (candTitleClean.length >= 5 && existing.contains(candTitleClean)) ||
                            (existing.length >= 5 && candTitleClean.contains(existing))
                        }
                        if (isSameSong) continue
                    }

                    val candArtist = (cand.artist.ifBlank { cand.channelName }).lowercase(java.util.Locale.ROOT).trim()
                    val isFavOrSeed = (seedArtist.isNotBlank() && (candArtist.contains(seedArtist) || seedArtist.contains(candArtist))) ||
                        topUserArtists.any { candArtist.contains(it.lowercase()) }
                    val maxCap = if (isFavOrSeed) 3 else 2
                    val currentCount = artistCounts.getOrDefault(candArtist, 0)
                    if (currentCount < maxCap) {
                        artistCounts[candArtist] = currentCount + 1
                        accepted.add(cand)
                        existingIds.add(cand.id)
                        if (candTitleClean.length >= 3) existingTitles.add(candTitleClean)
                        if (accepted.size >= 12) break
                    }
                }

                // Spread consecutive same-artist tracks for smoother listening flow
                val diversified = com.videoguard.app.recommendation.SongDeduplicationEngine.ensureNoConsecutiveDuplicates(accepted)

                if (diversified.isNotEmpty()) {
                    currentQueue.addAll(diversified)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        _playbackQueue.value = currentQueue
                        onComplete?.invoke(currentQueue)
                    }
                } else {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        onComplete?.invoke(currentQueue)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                isReplenishingQueue = false
                _isReplenishingQueueState.value = false
            }
        }
    }

    fun nextTrack() {
        val current = _currentTrack.value ?: return

        if (isSongFinished()) {
            com.videoguard.app.recommendation.ListeningHistoryManager.onTrackCompleted(current)
        } else {
            com.videoguard.app.recommendation.ListeningHistoryManager.onTrackSkipped(current)
        }
        markTrackPlayed(current.id)

        val queue = _playbackQueue.value.ifEmpty {
            if (isQueueClearedByUser) emptyList()
            else if (isOfflineModeActive) com.videoguard.app.data.UserDataRepository.offlineTracks.value
            else VideoRepository.getMusicTracks()
        }
        val idx = queue.indexOfFirst { it.id == current.id }

        if (idx in 0 until queue.lastIndex) {
            val nextTrack = queue[idx + 1]
            playTrack(nextTrack, emptyList())
            if (idx + 1 == queue.lastIndex && _isAutoplayEnabled.value && !isQueueClearedByUser) {
                replenishQueueIfNeeded(nextTrack)
            }
        } else {
            // Reached the end of playlist queue!
            if (_isAutoplayEnabled.value && !isQueueClearedByUser) {
                triggerQueueReplenishment(current) { updatedQueue ->
                    if (isQueueClearedByUser) return@triggerQueueReplenishment
                    val newIdx = updatedQueue.indexOfFirst { it.id == current.id }
                    if (newIdx in 0 until updatedQueue.lastIndex) {
                        playTrack(updatedQueue[newIdx + 1], emptyList())
                    } else if (updatedQueue.isNotEmpty()) {
                        val fallback = updatedQueue.firstOrNull { it.id != current.id } ?: updatedQueue.first()
                        playTrack(fallback, emptyList())
                    }
                }
            } else {
                pause(fromUser = false)
            }
        }
    }

    fun prevTrack() {
        val current = _currentTrack.value ?: return

        if (_currentTimeSeconds.value > 3.0f) {
            seekTo(0f)
            return
        }

        com.videoguard.app.recommendation.ListeningHistoryManager.onTrackSkipped(current)

        val queue = _playbackQueue.value.ifEmpty {
            if (isOfflineModeActive) com.videoguard.app.data.UserDataRepository.offlineTracks.value else VideoRepository.getMusicTracks()
        }
        val idx = queue.indexOfFirst { it.id == current.id }
        val prevIdx = if (idx > 0) idx - 1 else queue.lastIndex
        if (prevIdx in queue.indices) {
            playTrack(queue[prevIdx], emptyList())
        }
    }

    fun stop() {
        stopAllAudioSources()
        _isPlaying.value = false
        _currentTrack.value = null
        _currentTimeSeconds.value = 0f
        _durationSeconds.value = 0f
        stopService()
    }

    fun toggleBackgroundPlay() {
        _isBackgroundPlayEnabled.value = !_isBackgroundPlayEnabled.value
        if (!_isBackgroundPlayEnabled.value && !_isPlaying.value) {
            stopService()
        }
    }

    private fun sendCommand(command: String) {
        try {
            webViewCommandListener?.invoke(command)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun parseDurationSeconds(durationStr: String): Float {
        val parts = durationStr.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]).toFloat()
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).toFloat()
            else -> 0f
        }
    }

    private fun syncServiceProgress(force: Boolean) {
        if (_currentTrack.value == null) return
        val now = System.currentTimeMillis()
        val cur = _currentTimeSeconds.value
        val dur = _durationSeconds.value
        val playing = _isPlaying.value
        val speed = _playbackSpeed.value

        val durationChanged = dur > 0f && kotlin.math.abs(dur - lastServiceSyncedDurationSec) > 0.5f
        val elapsedSinceSyncSec = ((now - lastServiceSyncTimeMs).coerceAtLeast(0L) / 1000f)
        val expectedPos = if (lastServiceSyncedPositionSec >= 0f) {
            lastServiceSyncedPositionSec + if (playing) elapsedSinceSyncSec * speed else 0f
        } else {
            cur
        }
        val positionJumped = kotlin.math.abs(cur - expectedPos) > 1.5f
        val periodicDue = playing && (now - lastServiceSyncTimeMs >= 4000L)

        if (force || durationChanged || positionJumped || periodicDue) {
            lastServiceSyncTimeMs = now
            lastServiceSyncedPositionSec = cur
            if (dur > 0f) {
                lastServiceSyncedDurationSec = dur
            }
            MediaPlaybackService.syncProgress(
                positionSec = cur,
                durationSec = dur,
                isPlaying = playing,
                playbackSpeed = speed
            )
        }
    }

    private fun startOrUpdateService() {
        val ctx = appContext ?: return
        val track = _currentTrack.value ?: return

        val now = System.currentTimeMillis()
        lastServiceSyncTimeMs = now
        lastServiceSyncedPositionSec = _currentTimeSeconds.value
        lastServiceSyncedDurationSec = _durationSeconds.value

        val intent = Intent(ctx, MediaPlaybackService::class.java).apply {
            action = MediaPlaybackService.ACTION_UPDATE
            putExtra(MediaPlaybackService.EXTRA_TITLE, track.title)
            putExtra(MediaPlaybackService.EXTRA_ARTIST, track.artist.ifEmpty { track.channelName })
            putExtra(MediaPlaybackService.EXTRA_IS_PLAYING, _isPlaying.value)
            putExtra(MediaPlaybackService.EXTRA_THUMBNAIL_URL, track.thumbnailUrl)
            putExtra(MediaPlaybackService.EXTRA_DURATION_SEC, _durationSeconds.value)
            putExtra(MediaPlaybackService.EXTRA_POSITION_SEC, _currentTimeSeconds.value)
            putExtra(MediaPlaybackService.EXTRA_PLAYBACK_SPEED, _playbackSpeed.value)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun stopService() {
        val ctx = appContext ?: return
        val intent = Intent(ctx, MediaPlaybackService::class.java).apply {
            action = MediaPlaybackService.ACTION_STOP
        }
        ctx.stopService(intent)
    }
}
