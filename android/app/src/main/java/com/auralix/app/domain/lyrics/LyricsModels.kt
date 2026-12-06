package com.auralix.app.domain.lyrics

data class LyricLine(
    val timestampMs: Long,
    val text: String,
    val romanizedText: String = ""
)

data class LyricsResult(
    val lines: List<LyricLine>,
    val plainLyrics: String,
    val isSynced: Boolean,
    val isEstimated: Boolean = false,
    val confidenceScore: Int = 100,
    val source: String = "LRCLIB"
)

enum class LyricsRomanizeMode {
    BOTH,       // Native text + Romanized pronunciation underneath
    ROMANIZED,  // Only Romanized English script
    NATIVE      // Only original Native script
}

data class LyricsSearchResultItem(
    val id: Long,
    val trackName: String,
    val artistName: String,
    val durationSeconds: Int,
    val isSynced: Boolean,
    val syncedLyrics: String,
    val plainLyrics: String
)
