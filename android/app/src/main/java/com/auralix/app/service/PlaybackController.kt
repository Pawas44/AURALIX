package com.auralix.app.service

import android.content.Context
import android.content.Intent
import android.os.Build
import com.auralix.app.audio.EqualizerEngine
import com.auralix.app.cast.CastManager
import com.auralix.app.data.AccountRepository
import com.auralix.app.data.AppSettingsRepository
import com.auralix.app.data.AuthManager
import com.auralix.app.data.GhostCacheEngine
import com.auralix.app.data.ImportTrackMeta
import com.auralix.app.data.ListenTogetherEngine
import com.auralix.app.data.ManualMatchRepository
import com.auralix.app.data.SongMatchingRepository
import com.auralix.app.data.SpotifyArtworkResolver
import com.auralix.app.data.SpotifyConnectEngine
import com.auralix.app.data.UserDataRepository
import com.auralix.app.data.VideoRepository
import com.auralix.app.data.YouTubeMatchScorer
import com.auralix.app.model.VideoItem
import com.auralix.app.playback.engine.AudioFocusManager
import com.auralix.app.playback.engine.AudioPlayerEngine
import com.auralix.app.playback.engine.PlaybackSessionManager
import com.auralix.app.playback.model.PlaybackQueue
import com.auralix.app.playback.model.PlaybackState
import com.auralix.app.playback.queue.AutoPlayManager
import com.auralix.app.playback.queue.QueueManager
import com.auralix.app.recommendation.ListeningHistoryManager
import com.auralix.app.recommendation.RecommendationEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Compatibility facade over [PlaybackSessionManager], [QueueManager], [AutoPlayManager],
 * [AudioFocusManager], and [AudioPlayerEngine].
 *
 * Preserves existing public API for all UI screens and services while delegating state and
 * engine work to focused components under `com.auralix.app.playback`.
 */
object PlaybackController {

    private val sessionManager = PlaybackSessionManager()
    private val queueManager = QueueManager()
    private val autoPlayManager = AutoPlayManager(
        queueManager = queueManager,
        resolvedIdLookup = { sessionManager.getResolvedSpotifyId(it) }
    )
    private val playerEngine = AudioPlayerEngine(
        onOfflineModeChanged = { offline -> sessionManager.setOfflineModeActive(offline) }
    )
    private val audioFocusManager = AudioFocusManager(
        isPlayingProvider = { sessionManager.isPlaying.value },
        isOfflineModeProvider = { playerEngine.isOfflineModeActive },
        onPlayRequested = { play() },
        onPauseRequested = { fromUser -> pause(fromUser = fromUser) }
    )

    val playbackState: StateFlow<PlaybackState> = sessionManager.state
    val queueState: StateFlow<PlaybackQueue> = queueManager.queueState

    val currentTrack: StateFlow<VideoItem?> = sessionManager.currentTrack
    val isPlaying: StateFlow<Boolean> = sessionManager.isPlaying
    val isBackgroundPlayEnabled: StateFlow<Boolean> = sessionManager.isBackgroundPlayEnabled
    val playbackQueue: StateFlow<List<VideoItem>> = queueManager.items
    val manualQueue: StateFlow<List<VideoItem>> = queueManager.manualQueue
    val autoQueue: StateFlow<List<VideoItem>> = queueManager.autoQueue
    val currentTimeSeconds: StateFlow<Float> = sessionManager.currentTimeSeconds
    val durationSeconds: StateFlow<Float> = sessionManager.durationSeconds
    val playbackSpeed: StateFlow<Float> = sessionManager.playbackSpeed
    val playbackQuality: StateFlow<String> = sessionManager.playbackQuality
    val isLoopEnabled: StateFlow<Boolean> = sessionManager.isLoopEnabled
    val isShuffleEnabled: StateFlow<Boolean> = queueManager.isShuffled
    val isAutoplayEnabled: StateFlow<Boolean> = sessionManager.isAutoplayEnabled
    val isCaptionsEnabled: StateFlow<Boolean> = sessionManager.isCaptionsEnabled
    val sleepTimerMinutes: StateFlow<Int?> = sessionManager.sleepTimerMinutes
    val sleepTimerRemainingSeconds: StateFlow<Int?> = sessionManager.sleepTimerRemainingSeconds
    val sleepTimerEndOnTrackFinish: StateFlow<Boolean> = sessionManager.sleepTimerEndOnTrackFinish
    val isReplenishingQueueState: StateFlow<Boolean> = queueManager.isReplenishing

    val isOfflineModeActive: Boolean
        get() = playerEngine.isOfflineModeActive

    private var appContext: Context? = null
    private var sleepTimerJob: Job? = null
    private var lastServiceSyncTimeMs: Long = 0L
    private var lastServiceSyncedPositionSec: Float = -1f
    private var lastServiceSyncedDurationSec: Float = -1f
    private var currentVolumeMultiplier: Float = 1.0f

    fun getResolvedSpotifyId(id: String): String? = sessionManager.getResolvedSpotifyId(id)

    fun cacheResolvedSpotifyId(spotifyId: String, realYtId: String, title: String? = null, artist: String? = null) {
        sessionManager.cacheResolvedSpotifyId(spotifyId, realYtId, title, artist)
    }

    fun invalidateResolvedSpotifyId(spotifyId: String, title: String? = null, artist: String? = null) {
        sessionManager.invalidateResolvedSpotifyId(spotifyId, title, artist)
    }

    fun setCommandListener(listener: ((String) -> Unit)?) {
        playerEngine.setCommandListener(listener)
    }

    fun setPlaybackSpeed(speed: Float) {
        sessionManager.setPlaybackSpeed(speed)
        playerEngine.setPlaybackSpeed(speed)
        syncServiceProgress(force = true)
    }

    fun setPlaybackQuality(quality: String) {
        sessionManager.setPlaybackQuality(quality)
        val ytQuality = when {
            quality.contains("1080") -> "hd1080"
            quality.contains("720") -> "hd720"
            quality.contains("480") -> "large"
            quality.contains("360") -> "medium"
            else -> "hd1080"
        }
        playerEngine.sendCommand("setPlaybackQuality('$ytQuality')")
    }

    fun setVolumeLevel(multiplier: Float) {
        currentVolumeMultiplier = multiplier
        playerEngine.setVolumeLevel(multiplier)
    }

    fun toggleLoop() {
        val next = !sessionManager.isLoopEnabled.value
        sessionManager.setLoopEnabled(next)
        playerEngine.setLooping(next)
    }

    fun toggleShuffle() {
        val shuffled = queueManager.toggleShuffle(sessionManager.currentTrack.value)
        sessionManager.setShuffleEnabled(shuffled)
    }

    fun toggleAutoplay() {
        sessionManager.setAutoplayEnabled(!sessionManager.isAutoplayEnabled.value)
    }

    fun setAutoplay(enabled: Boolean) {
        sessionManager.setAutoplayEnabled(enabled)
    }

    fun toggleCaptions() {
        setCaptions(!sessionManager.isCaptionsEnabled.value)
    }

    fun setCaptions(enabled: Boolean) {
        sessionManager.setCaptionsEnabled(enabled)
        playerEngine.sendCommand("setCaptions($enabled)")
    }

    fun setSleepTimer(minutes: Int?, endOnTrackFinish: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null

        if (endOnTrackFinish) {
            val cur = sessionManager.currentTimeSeconds.value
            val dur = sessionManager.durationSeconds.value
            val remain = if (dur > cur) (dur - cur).toInt().coerceAtLeast(10) else 180
            sessionManager.updateSleepTimer(
                minutes = (remain + 59) / 60,
                remainingSeconds = remain,
                endOnTrackFinish = true
            )
            launchSleepCountdown(remain, endOnTrackFinish = true)
            return
        }

        if (minutes != null && minutes > 0) {
            val totalSeconds = minutes * 60
            sessionManager.updateSleepTimer(
                minutes = minutes,
                remainingSeconds = totalSeconds,
                endOnTrackFinish = false
            )
            launchSleepCountdown(totalSeconds, endOnTrackFinish = false)
        } else {
            sessionManager.updateSleepTimer(null, null, false)
        }
    }

    private fun launchSleepCountdown(totalSeconds: Int, endOnTrackFinish: Boolean) {
        sleepTimerJob = CoroutineScope(Dispatchers.Default).launch {
            var currentSec = totalSeconds
            val originalVol = currentVolumeMultiplier
            val shouldFade = AppSettingsRepository.isSleepTimerFadeOut.value
            val fadeWindowSec = 30
            try {
                while (isActive && currentSec > 0) {
                    delay(1000L)
                    currentSec--
                    sessionManager.updateSleepTimer(
                        minutes = (currentSec + 59) / 60,
                        remainingSeconds = currentSec,
                        endOnTrackFinish = endOnTrackFinish
                    )
                    if (shouldFade && currentSec <= fadeWindowSec) {
                        val factor = (currentSec.toFloat() / fadeWindowSec).coerceIn(0f, 1f)
                        setVolumeLevel(originalVol * factor)
                    }
                }
                pause()
            } finally {
                setVolumeLevel(originalVol)
                sessionManager.updateSleepTimer(null, null, false)
            }
        }
    }

    fun playTrackById(id: String) {
        val found = UserDataRepository.offlineTracks.value.firstOrNull { it.id == id }
            ?: VideoRepository.getMusicTracks().firstOrNull { it.id == id }
            ?: queueManager.currentItems().firstOrNull { it.id == id }
        if (found != null) {
            val q = if (UserDataRepository.isDownloaded(id)) {
                UserDataRepository.offlineTracks.value
            } else {
                queueManager.currentItems()
            }
            playTrack(found, q)
        }
    }

    fun formatSleepTimerRemaining(seconds: Int?): String =
        PlaybackSessionManager.formatSleepTimerRemaining(seconds)

    fun requestAudioFocus(): Boolean = audioFocusManager.requestAudioFocus()

    fun abandonAudioFocus() = audioFocusManager.abandonAudioFocus()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        CastManager.setPlaybackStateProvider {
            sessionManager.currentTrack.value to sessionManager.currentTimeSeconds.value
        }
        UserDataRepository.init(context)
        AppSettingsRepository.init(context)
        AccountRepository.init(context)
        SpotifyConnectEngine.init(context)
        RecommendationEngine.init(context)
        EqualizerEngine.init(context)
        GhostCacheEngine.init(context)
        SpotifyArtworkResolver.init(context)
        ManualMatchRepository.init(context)
        audioFocusManager.init(appCtx)
    }

    fun stopAllAudioSources() {
        playerEngine.stopAllAudioSources()
    }

    fun playTrack(track: VideoItem, queue: List<VideoItem> = emptyList(), preserveQueueMode: Boolean = false) {
        val ctx = appContext
        if (ctx != null && !AuthManager.verifySessionToken(ctx)) {
            AuthManager.logout(ctx)
            return
        }

        val sId = track.spotifyTrackId.ifBlank { track.id.removePrefix("spotify_") }
        val manualYtId = ManualMatchRepository.getManualMatch(sId, track.title, track.artist)
        val resolvedId = manualYtId ?: sessionManager.getResolvedSpotifyId(track.id)
        val isOffline = UserDataRepository.isDownloaded(track.id) ||
            (resolvedId != null && UserDataRepository.isDownloaded(resolvedId))

        if (!isOffline && (track.id.startsWith("spotify_") || track.id.startsWith("pending_") || track.id.length != 11)) {
            resolveAndPlaySpotifyTrack(track, sId, resolvedId, queue, preserveQueueMode)
            return
        }

        val resolvedSpotify = sessionManager.getResolvedSpotifyId(track.id)
        val hasGhost = ctx?.let {
            GhostCacheEngine.isGhostCached(it, track.id) ||
                (resolvedSpotify != null && GhostCacheEngine.isGhostCached(it, resolvedSpotify))
        } ?: false
        val isDownloaded = isOffline || UserDataRepository.isDownloaded(track.id) || hasGhost

        val initialDurationSec = PlaybackSessionManager.parseDurationSeconds(track.duration)
        queueManager.markTrackPlayed(track.id)
        queueManager.applyQueueForTrack(track, queue, preserveQueueMode)
        sessionManager.setShuffleEnabled(queueManager.isShuffled.value)
        sessionManager.onTrackStarted(track, initialDurationSec)
        lastServiceSyncTimeMs = System.currentTimeMillis()
        lastServiceSyncedPositionSec = 0f
        lastServiceSyncedDurationSec = initialDurationSec

        if (isDownloaded && ctx != null) {
            requestAudioFocus()
            val dur = if (initialDurationSec > 0f) initialDurationSec else 180f
            sessionManager.setPositionAndDuration(0f, dur)
            playerEngine.startOfflineTrack(
                context = ctx,
                track = track,
                resolvedId = resolvedSpotify,
                isLoopEnabled = sessionManager.isLoopEnabled.value,
                isPlayingProvider = { sessionManager.isPlaying.value },
                currentDurationProvider = { sessionManager.durationSeconds.value },
                onPrepared = { trueDurSec ->
                    sessionManager.setPositionAndDuration(
                        sessionManager.currentTimeSeconds.value,
                        trueDurSec
                    )
                    sessionManager.setPlaying(true)
                    startOrUpdateService()
                },
                onProgressTick = { posSec, durSec ->
                    sessionManager.setPositionAndDuration(posSec, durSec)
                    syncServiceProgress(force = false)
                },
                onSeekComplete = { posSec ->
                    sessionManager.onSeekCompleted(posSec)
                    syncServiceProgress(force = true)
                },
                onCompletion = {
                    if (sessionManager.isLoopEnabled.value) {
                        seekTo(0f)
                        playerEngine.restartOfflinePlayer()
                    } else if (sessionManager.isAutoplayEnabled.value) {
                        nextTrack()
                    } else {
                        pause()
                    }
                },
                onFallbackOnline = {
                    // Online playback already triggered inside AudioPlayerEngine
                }
            )
        } else {
            playerEngine.startOnlineTrack(track.id)
            requestAudioFocus()
        }

        startOrUpdateService()

        CoroutineScope(Dispatchers.Default).launch {
            if (!isDownloaded) {
                EqualizerEngine.bindAudioSession(0)
            }
            UserDataRepository.addToHistory(track)
            ListeningHistoryManager.onTrackStarted(track, initialDurationSec)
            appContext?.let { cacheCtx ->
                GhostCacheEngine.onTrackPlayed(cacheCtx, track)
            }
        }

        ListenTogetherEngine.onHostTrackChanged(track)
        if (CastManager.isConnected.value) {
            CastManager.castTrack(track, 0f)
        }

        replenishQueueIfNeeded(track)
        prefetchUpcomingSpotifyTracks(track, queue.ifEmpty { queueManager.currentItems() })
    }

    private fun resolveAndPlaySpotifyTrack(
        track: VideoItem,
        sId: String,
        resolvedId: String?,
        queue: List<VideoItem>,
        preserveQueueMode: Boolean
    ) {
        val cleanTitle = track.title.trim()
        val cleanArtist = track.artist.split(",").firstOrNull()?.trim() ?: track.artist.trim()
        val cacheKey = "${cleanTitle.lowercase()}_${cleanArtist.lowercase()}"
        val cachedId = resolvedId ?: sessionManager.getResolvedByKey(cacheKey)

        if (cachedId != null && cachedId.length == 11) {
            val finalThumb = SpotifyArtworkResolver.resolveArtwork(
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
            queueManager.replaceTrack(track.id, targetTrack)
            val updatedQueue = if (queue.isNotEmpty()) queue.map { if (it.id == track.id) targetTrack else it } else emptyList()
            playTrack(targetTrack, updatedQueue, preserveQueueMode)
            return
        }

        queueManager.applyQueueForTrack(track, queue, preserveQueueMode)
        sessionManager.setShuffleEnabled(queueManager.isShuffled.value)
        sessionManager.setPendingTrack(track)
        CoroutineScope(Dispatchers.IO).launch {
            val durSec = YouTubeMatchScorer.parseDurationSec(track.duration)
            val meta = ImportTrackMeta(
                title = track.originalTitle.ifBlank { track.title },
                artist = track.originalArtist.ifBlank { track.artist },
                album = track.album,
                durationSeconds = durSec,
                spotifyId = sId,
                coverUrl = track.originalArtworkUrl.ifBlank { track.thumbnailUrl }
            )
            val resolved = SongMatchingRepository.resolveTrack(meta)
            if (resolved != null && resolved.id.length == 11) {
                sessionManager.cacheResolvedSpotifyId(track.id, resolved.id, track.title, track.artist)
                val finalThumb = SpotifyArtworkResolver.resolveArtwork(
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
                    UserDataRepository.updateTrackInPlaylists(track.id, targetTrack)
                } catch (_: Exception) {}
                withContext(Dispatchers.Main) {
                    queueManager.replaceTrack(track.id, targetTrack)
                    val updatedQueue = if (queue.isNotEmpty()) queue.map { if (it.id == track.id) targetTrack else it } else emptyList()
                    playTrack(targetTrack, updatedQueue, preserveQueueMode)
                }
            }
        }
    }

    private fun prefetchUpcomingSpotifyTracks(current: VideoItem, queue: List<VideoItem>) {
        val upcoming = queue.dropWhile { it.id != current.id }.drop(1).take(3)
            .filter { it.id.startsWith("spotify_") || it.id.length != 11 }
        if (upcoming.isEmpty()) return

        CoroutineScope(Dispatchers.IO).launch {
            for (upNext in upcoming) {
                val cTitle = upNext.title.trim()
                val cArtist = upNext.artist.split(",").firstOrNull()?.trim() ?: upNext.artist.trim()
                val k = "${cTitle.lowercase()}_${cArtist.lowercase()}"
                val sIdNext = upNext.spotifyTrackId.ifBlank { upNext.id.removePrefix("spotify_") }
                val manualOverride = ManualMatchRepository.getManualMatch(sIdNext, upNext.title, upNext.artist)
                if (manualOverride != null && manualOverride.length == 11) {
                    sessionManager.cacheResolvedSpotifyId(upNext.id, manualOverride, upNext.title, upNext.artist)
                } else if (sessionManager.getResolvedSpotifyId(upNext.id) == null && sessionManager.getResolvedByKey(k) == null) {
                    try {
                        val durSec = YouTubeMatchScorer.parseDurationSec(upNext.duration)
                        val meta = ImportTrackMeta(
                            title = upNext.originalTitle.ifBlank { upNext.title },
                            artist = upNext.originalArtist.ifBlank { upNext.artist },
                            album = upNext.album,
                            durationSeconds = durSec,
                            spotifyId = sIdNext,
                            coverUrl = upNext.originalArtworkUrl.ifBlank { upNext.thumbnailUrl }
                        )
                        val found = SongMatchingRepository.resolveTrack(meta)
                        if (found != null && found.id.length == 11) {
                            sessionManager.cacheResolvedSpotifyId(upNext.id, found.id, upNext.title, upNext.artist)
                            val finalThumb = SpotifyArtworkResolver.resolveArtwork(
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
                            UserDataRepository.updateTrackInPlaylists(upNext.id, resolved)
                        }
                    } catch (_: Exception) {}
                }
            }
        }
    }

    fun stopOfflinePlayback() {
        playerEngine.stopOfflinePlayback()
    }

    fun isSongFinished(): Boolean = sessionManager.isSongFinished()

    fun setQueue(queue: List<VideoItem>) {
        queueManager.setQueue(queue)
    }

    fun removeFromQueue(trackId: String) {
        queueManager.removeFromQueue(trackId, sessionManager.currentTrack.value?.id)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        queueManager.moveQueueItem(fromIndex, toIndex)
    }

    fun clearUpcomingQueue() {
        queueManager.clearUpcomingQueue(sessionManager.currentTrack.value)
    }

    fun clearManualQueue() {
        queueManager.clearManualQueue(sessionManager.currentTrack.value)
    }

    fun playNext(track: VideoItem) {
        if (!queueManager.playNext(track, sessionManager.currentTrack.value)) {
            playTrack(track, listOf(track))
        }
    }

    fun addToQueue(track: VideoItem) {
        if (!queueManager.addToQueue(track, sessionManager.currentTrack.value)) {
            playTrack(track, listOf(track))
        }
    }

    fun playSimilarMusic(seedTrack: VideoItem) {
        queueManager.preparePersonalizedRadio()
        playTrack(seedTrack, listOf(seedTrack))
    }

    fun setPlayingState(playing: Boolean) {
        if (playerEngine.isOfflineModeActive) return
        if (sessionManager.shouldIgnoreTransientPlayerPause(playing)) return
        if (sessionManager.isPlaying.value != playing) {
            sessionManager.setPlaying(playing)
            if (sessionManager.currentTrack.value != null) {
                startOrUpdateService()
            }
        }
    }

    fun play() {
        val ctx = appContext
        if (ctx != null && !AuthManager.verifySessionToken(ctx)) {
            AuthManager.logout(ctx)
            return
        }
        requestAudioFocus()
        sessionManager.setPlaying(true)
        playerEngine.play(
            isPlayingProvider = { sessionManager.isPlaying.value },
            currentDurationProvider = { sessionManager.durationSeconds.value },
            onProgressTick = { posSec, durSec ->
                sessionManager.setPositionAndDuration(posSec, durSec)
                syncServiceProgress(force = false)
            }
        )
        startOrUpdateService()
        ListenTogetherEngine.onHostPlayStateChanged(true, (sessionManager.currentTimeSeconds.value * 1000).toLong())
        CastManager.toggleRemotePlayPause(true)
    }

    fun pause(fromUser: Boolean = true) {
        if (fromUser) {
            audioFocusManager.clearPendingResume()
        }
        sessionManager.clearTrackChangeDebounce()
        sessionManager.setPlaying(false)
        playerEngine.pause { posSec ->
            sessionManager.setPositionAndDuration(posSec, 0f)
        }
        startOrUpdateService()
        ListenTogetherEngine.onHostPlayStateChanged(false, (sessionManager.currentTimeSeconds.value * 1000).toLong())
        CastManager.toggleRemotePlayPause(false)
    }

    fun togglePlayPause() {
        if (sessionManager.isPlaying.value) {
            pause()
        } else {
            play()
        }
    }

    fun updateProgress(current: Float, duration: Float) {
        if (playerEngine.isOfflineModeActive) return
        if (!sessionManager.acceptOnlineProgress(current, duration)) return
        ListeningHistoryManager.onProgressUpdate(sessionManager.currentTimeSeconds.value, duration)
        syncServiceProgress(force = false)
    }

    fun seekTo(seconds: Float) {
        val target = sessionManager.prepareSeekTo(seconds)
        playerEngine.seekTo(target)
        syncServiceProgress(force = true)
        ListenTogetherEngine.onHostSeek((target * 1000).toLong())
        CastManager.seekRemote(target)
    }

    fun seekBy(seconds: Int) {
        val newTime = sessionManager.prepareSeekBy(seconds)
        playerEngine.seekBy(seconds, newTime)
        syncServiceProgress(force = true)
        CastManager.seekRemote(newTime)
    }

    fun normalizeSongKey(title: String, artist: String): String =
        QueueManager.normalizeSongKey(title, artist)

    fun cleanSongTitle(raw: String): String =
        QueueManager.cleanSongTitle(raw)

    fun dontPlayTrack(track: VideoItem) {
        queueManager.blockTrack(track)
        if (sessionManager.currentTrack.value?.id == track.id) {
            nextTrack()
        } else {
            sessionManager.currentTrack.value?.let { replenishQueueIfNeeded(it) }
        }
    }

    fun replenishQueueIfNeeded(currentTrack: VideoItem) {
        autoPlayManager.replenishIfNeeded(
            currentTrack = currentTrack,
            isAutoplayEnabled = sessionManager.isAutoplayEnabled.value,
            isOfflineMode = playerEngine.isOfflineModeActive
        )
    }

    fun nextTrack() {
        val current = sessionManager.currentTrack.value ?: return

        if (isSongFinished()) {
            ListeningHistoryManager.onTrackCompleted(current)
        } else {
            ListeningHistoryManager.onTrackSkipped(current)
        }
        queueManager.markTrackPlayed(current.id)

        val fallback = if (playerEngine.isOfflineModeActive) {
            UserDataRepository.offlineTracks.value
        } else {
            VideoRepository.getMusicTracks()
        }
        val candidate = queueManager.nextTrackCandidate(current, fallback)

        if (candidate != null) {
            playTrack(candidate, emptyList())
        } else if (sessionManager.isAutoplayEnabled.value && !queueManager.currentState().isQueueClearedByUser) {
            autoPlayManager.triggerReplenishment(current, playerEngine.isOfflineModeActive) { updatedQueue ->
                if (queueManager.currentState().isQueueClearedByUser) return@triggerReplenishment
                val nextUp = queueManager.nextTrackCandidate(current, updatedQueue)
                    ?: updatedQueue.dropWhile { it.id != current.id }.drop(1).firstOrNull()
                    ?: updatedQueue.firstOrNull { it.id != current.id }
                if (nextUp != null) {
                    playTrack(nextUp, emptyList())
                }
            }
        } else {
            pause(fromUser = false)
        }
    }

    fun prevTrack() {
        val current = sessionManager.currentTrack.value ?: return
        if (sessionManager.currentTimeSeconds.value > 3.0f) {
            seekTo(0f)
            return
        }

        ListeningHistoryManager.onTrackSkipped(current)
        val fallback = if (playerEngine.isOfflineModeActive) {
            UserDataRepository.offlineTracks.value
        } else {
            VideoRepository.getMusicTracks()
        }
        val candidate = queueManager.prevTrackCandidate(current, fallback)
        if (candidate != null) {
            playTrack(candidate, emptyList())
        }
    }

    fun stop() {
        stopAllAudioSources()
        sessionManager.clearOnStop()
        stopService()
    }

    fun toggleBackgroundPlay() {
        val next = !sessionManager.isBackgroundPlayEnabled.value
        sessionManager.setBackgroundPlayEnabled(next)
        if (!next && !sessionManager.isPlaying.value) {
            stopService()
        }
    }

    private fun syncServiceProgress(force: Boolean) {
        if (sessionManager.currentTrack.value == null) return
        val now = System.currentTimeMillis()
        val cur = sessionManager.currentTimeSeconds.value
        val dur = sessionManager.durationSeconds.value
        val playing = sessionManager.isPlaying.value
        val speed = sessionManager.playbackSpeed.value

        val durationChanged = dur > 0f && abs(dur - lastServiceSyncedDurationSec) > 0.5f
        val elapsedSinceSyncSec = ((now - lastServiceSyncTimeMs).coerceAtLeast(0L) / 1000f)
        val expectedPos = if (lastServiceSyncedPositionSec >= 0f) {
            lastServiceSyncedPositionSec + if (playing) elapsedSinceSyncSec * speed else 0f
        } else {
            cur
        }
        val positionJumped = abs(cur - expectedPos) > 1.5f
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
        val track = sessionManager.currentTrack.value ?: return

        val now = System.currentTimeMillis()
        lastServiceSyncTimeMs = now
        lastServiceSyncedPositionSec = sessionManager.currentTimeSeconds.value
        lastServiceSyncedDurationSec = sessionManager.durationSeconds.value

        val intent = Intent(ctx, MediaPlaybackService::class.java).apply {
            action = MediaPlaybackService.ACTION_UPDATE
            putExtra(MediaPlaybackService.EXTRA_TITLE, track.title)
            putExtra(MediaPlaybackService.EXTRA_ARTIST, track.artist.ifEmpty { track.channelName })
            putExtra(MediaPlaybackService.EXTRA_IS_PLAYING, sessionManager.isPlaying.value)
            putExtra(MediaPlaybackService.EXTRA_THUMBNAIL_URL, track.thumbnailUrl)
            putExtra(MediaPlaybackService.EXTRA_DURATION_SEC, sessionManager.durationSeconds.value)
            putExtra(MediaPlaybackService.EXTRA_POSITION_SEC, sessionManager.currentTimeSeconds.value)
            putExtra(MediaPlaybackService.EXTRA_PLAYBACK_SPEED, sessionManager.playbackSpeed.value)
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
