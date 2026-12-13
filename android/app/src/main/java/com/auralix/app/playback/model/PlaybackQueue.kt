package com.auralix.app.playback.model

import com.auralix.app.model.VideoItem

/**
 * Immutable representation of the active playback queue and ordering mode.
 */
data class PlaybackQueue(
    val items: List<VideoItem> = emptyList(),
    val manualQueue: List<VideoItem> = emptyList(),
    val autoQueue: List<VideoItem> = emptyList(),
    val playNextCount: Int = 0,
    val unShuffledItems: List<VideoItem> = emptyList(),
    val isShuffled: Boolean = false,
    val isPersonalizedRadioMode: Boolean = false,
    val isQueueClearedByUser: Boolean = false,
    val isReplenishing: Boolean = false
)
