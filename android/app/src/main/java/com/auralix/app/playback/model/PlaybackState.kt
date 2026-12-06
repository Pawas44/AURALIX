package com.auralix.app.playback.model

import com.auralix.app.model.VideoItem

/**
 * Single immutable snapshot of active playback state.
 * Exposed alongside legacy individual StateFlows on PlaybackController during migration.
 */
data class PlaybackState(
    val currentTrack: VideoItem? = null,
    val isPlaying: Boolean = false,
    val currentTimeSeconds: Float = 0f,
    val durationSeconds: Float = 0f,
    val playbackSpeed: Float = 1.0f,
    val playbackQuality: String = "Auto (1080p)",
    val isLoopEnabled: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val isAutoplayEnabled: Boolean = true,
    val isCaptionsEnabled: Boolean = false,
    val isBackgroundPlayEnabled: Boolean = true,
    val isOfflineModeActive: Boolean = false,
    val sleepTimerMinutes: Int? = null,
    val sleepTimerRemainingSeconds: Int? = null,
    val sleepTimerEndOnTrackFinish: Boolean = false
)
