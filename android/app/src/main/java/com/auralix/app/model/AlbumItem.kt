package com.auralix.app.model

/**
 * Represents a music album, EP, or curated release with its tracklist.
 */
data class AlbumItem(
    val id: String,
    val title: String,
    val artist: String,
    val coverUrl: String,
    val year: String = "2024",
    val trackCount: Int = 0,
    val releaseType: String = "Album", // "Album" or "Mixtape" or "EP"
    val tracks: List<VideoItem> = emptyList(),
    val isCurated: Boolean = false
)
