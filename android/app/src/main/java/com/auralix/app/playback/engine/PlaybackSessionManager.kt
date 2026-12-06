package com.auralix.app.playback.engine

import com.auralix.app.model.VideoItem
import com.auralix.app.playback.model.PlaybackState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Single source of truth for playback state, progress/seek debouncing,
 * Spotify-to-YouTube ID resolution cache, and sleep timer formatting.
 */
class PlaybackSessionManager(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _currentTrack = MutableStateFlow<VideoItem?>(null)
    val currentTrack: StateFlow<VideoItem?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBackgroundPlayEnabled = MutableStateFlow(true)
    val isBackgroundPlayEnabled: StateFlow<Boolean> = _isBackgroundPlayEnabled.asStateFlow()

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

    @Volatile
    private var lastTrackChangeTimeMs: Long = 0L

    @Volatile
    private var pendingSeekTarget: Float? = null

    @Volatile
    private var lastSeekTimestampMs: Long = 0L

    private val spotifyResolvedCache = ConcurrentHashMap<String, String>()

    fun getResolvedSpotifyId(id: String): String? = spotifyResolvedCache[id]

    fun getResolvedByKey(cacheKey: String): String? = spotifyResolvedCache[cacheKey]

    fun cacheResolvedSpotifyId(
        spotifyId: String,
        realYtId: String,
        title: String? = null,
        artist: String? = null
    ) {
        spotifyResolvedCache[spotifyId] = realYtId
        if (!title.isNullOrBlank()) {
            val cleanTitle = title.trim().lowercase(Locale.ROOT)
            val cleanArtist = (artist?.split(",")?.firstOrNull()?.trim() ?: artist?.trim() ?: "").lowercase(Locale.ROOT)
            spotifyResolvedCache["${cleanTitle}_$cleanArtist"] = realYtId
        }
    }

    fun invalidateResolvedSpotifyId(
        spotifyId: String,
        title: String? = null,
        artist: String? = null
    ) {
        spotifyResolvedCache.remove(spotifyId)
        if (!title.isNullOrBlank()) {
            val cleanTitle = title.trim().lowercase(Locale.ROOT)
            val cleanArtist = (artist?.split(",")?.firstOrNull()?.trim() ?: artist?.trim() ?: "").lowercase(Locale.ROOT)
            spotifyResolvedCache.remove("${cleanTitle}_$cleanArtist")
        }
    }

    fun onTrackStarted(track: VideoItem, initialDurationSec: Float) {
        lastTrackChangeTimeMs = clockMs()
        pendingSeekTarget = null
        lastSeekTimestampMs = 0L

        _currentTrack.value = track
        _isPlaying.value = true
        _currentTimeSeconds.value = 0f
        _durationSeconds.value = initialDurationSec
        publishSnapshot()
    }

    fun setPendingTrack(track: VideoItem) {
        _currentTrack.value = track
        _isPlaying.value = true
        publishSnapshot()
    }

    fun setPlaying(playing: Boolean) {
        _isPlaying.value = playing
        publishSnapshot()
    }

    fun clearTrackChangeDebounce() {
        lastTrackChangeTimeMs = 0L
    }

    fun shouldIgnoreTransientPlayerPause(playing: Boolean): Boolean {
        return !playing && (clockMs() - lastTrackChangeTimeMs) < 2500L
    }

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        publishSnapshot()
    }

    fun setPlaybackQuality(quality: String) {
        _playbackQuality.value = quality
        publishSnapshot()
    }

    fun setLoopEnabled(enabled: Boolean) {
        _isLoopEnabled.value = enabled
        publishSnapshot()
    }

    fun setShuffleEnabled(shuffled: Boolean) {
        _state.value = _state.value.copy(isShuffleEnabled = shuffled)
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        _isAutoplayEnabled.value = enabled
        publishSnapshot()
    }

    fun setCaptionsEnabled(enabled: Boolean) {
        _isCaptionsEnabled.value = enabled
        publishSnapshot()
    }

    fun setBackgroundPlayEnabled(enabled: Boolean) {
        _isBackgroundPlayEnabled.value = enabled
        publishSnapshot()
    }

    fun setOfflineModeActive(offline: Boolean) {
        if (_state.value.isOfflineModeActive != offline) {
            _state.value = _state.value.copy(isOfflineModeActive = offline)
        }
    }

    fun updateSleepTimer(minutes: Int?, remainingSeconds: Int?, endOnTrackFinish: Boolean) {
        _sleepTimerMinutes.value = minutes
        _sleepTimerRemainingSeconds.value = remainingSeconds
        _sleepTimerEndOnTrackFinish.value = endOnTrackFinish
        publishSnapshot()
    }

    fun setPositionAndDuration(positionSec: Float, durationSec: Float) {
        val safePos = positionSec.coerceAtLeast(0f)
        _currentTimeSeconds.value = safePos
        if (durationSec > 0f) {
            _durationSeconds.value = durationSec
        }
        publishSnapshot()
    }

    /**
     * Applies an online WebView progress tick while rejecting stale pre-seek
     * and stale pre-track-change positions.
     * Returns true if the progress tick was accepted.
     */
    fun acceptOnlineProgress(current: Float, duration: Float): Boolean {
        if (current.isNaN() || duration.isNaN() || current < 0f) return false

        val now = clockMs()
        var matchedPendingSeek = false
        val pending = pendingSeekTarget
        if (pending != null) {
            val elapsedSeek = now - lastSeekTimestampMs
            if (elapsedSeek < 1800L) {
                if (abs(current - pending) > 2.0f) {
                    return false
                }
                pendingSeekTarget = null
                matchedPendingSeek = true
            } else {
                pendingSeekTarget = null
            }
        }

        if (!matchedPendingSeek) {
            val elapsedTrackChange = now - lastTrackChangeTimeMs
            if (elapsedTrackChange < 2600L && current > 3.5f) {
                return false
            }
            if (elapsedTrackChange < 5000L && pendingSeekTarget == null && current > (_currentTimeSeconds.value + 15.0f)) {
                return false
            }
        }

        setPositionAndDuration(current, duration)
        return true
    }

    fun prepareSeekTo(seconds: Float): Float {
        val dur = _durationSeconds.value
        val maxSafeTarget = if (dur > 2f) (dur - 1.0f) else dur
        val target = if (dur > 0f) seconds.coerceIn(0f, maxSafeTarget) else seconds.coerceAtLeast(0f)
        pendingSeekTarget = target
        lastSeekTimestampMs = clockMs()
        _currentTimeSeconds.value = target
        publishSnapshot()
        return target
    }

    fun prepareSeekBy(deltaSeconds: Int): Float {
        return prepareSeekTo(_currentTimeSeconds.value + deltaSeconds)
    }

    fun onSeekCompleted(positionSec: Float) {
        _currentTimeSeconds.value = positionSec.coerceAtLeast(0f)
        pendingSeekTarget = null
        publishSnapshot()
    }

    fun clearOnStop() {
        _isPlaying.value = false
        _currentTrack.value = null
        _currentTimeSeconds.value = 0f
        _durationSeconds.value = 0f
        pendingSeekTarget = null
        publishSnapshot()
    }

    fun isSongFinished(): Boolean {
        val cur = _currentTimeSeconds.value
        val dur = _durationSeconds.value
        val elapsed = clockMs() - lastTrackChangeTimeMs
        if (dur > 10f) {
            return cur >= (dur - 8f) || (cur >= dur * 0.90f) || (elapsed > 12000L && cur >= (dur - 12f))
        }
        if (dur > 2f) {
            return cur >= (dur - 1f)
        }
        return elapsed > 5000L && cur > 5f
    }

    private fun publishSnapshot() {
        _state.value = _state.value.copy(
            currentTrack = _currentTrack.value,
            isPlaying = _isPlaying.value,
            currentTimeSeconds = _currentTimeSeconds.value,
            durationSeconds = _durationSeconds.value,
            playbackSpeed = _playbackSpeed.value,
            playbackQuality = _playbackQuality.value,
            isLoopEnabled = _isLoopEnabled.value,
            isAutoplayEnabled = _isAutoplayEnabled.value,
            isCaptionsEnabled = _isCaptionsEnabled.value,
            isBackgroundPlayEnabled = _isBackgroundPlayEnabled.value,
            sleepTimerMinutes = _sleepTimerMinutes.value,
            sleepTimerRemainingSeconds = _sleepTimerRemainingSeconds.value,
            sleepTimerEndOnTrackFinish = _sleepTimerEndOnTrackFinish.value
        )
    }

    companion object {
        fun parseDurationSeconds(durationStr: String): Float {
            val parts = durationStr.trim().split(":").mapNotNull { it.toIntOrNull() }
            return when (parts.size) {
                2 -> (parts[0] * 60 + parts[1]).toFloat()
                3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).toFloat()
                else -> 0f
            }
        }

        fun formatSleepTimerRemaining(seconds: Int?): String {
            if (seconds == null || seconds <= 0) return ""
            val m = seconds / 60
            val s = seconds % 60
            return if (m > 0) {
                String.format(Locale.US, "%dm %02ds", m, s)
            } else {
                String.format(Locale.US, "%ds", s)
            }
        }
    }
}
