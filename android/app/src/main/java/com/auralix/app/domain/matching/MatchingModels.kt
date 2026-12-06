package com.auralix.app.domain.matching

data class ImportTrackMeta(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSeconds: Int = 0,
    val spotifyId: String = "",
    val coverUrl: String = "",
    val featuredArtists: List<String> = emptyList()
)

data class ImportProgress(
    val stage: String,
    val current: Int,
    val total: Int,
    val currentTrackName: String = "",
    val isComplete: Boolean = false,
    val error: String? = null
)
