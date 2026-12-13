package com.auralix.app.data.lyrics

import com.auralix.app.domain.lyrics.LyricsProvider
import com.auralix.app.domain.lyrics.LyricsQuery
import com.auralix.app.domain.lyrics.LyricsResult

/**
 * Secondary [LyricsProvider] retrieving official YouTube Music browse lyrics
 * when LRCLIB lacks synced or high-confidence matches for the active [LyricsQuery.videoId].
 */
object YouTubeMusicLyricsProvider : LyricsProvider {
    override val id: String = "youtube_music_lyrics"
    override val displayName: String = "YouTube Music"
    override val priority: Int = 2

    override suspend fun fetchLyrics(query: LyricsQuery): LyricsResult? {
        if (query.videoId.isBlank() || query.videoId.length != 11) return null
        return LrcLibRemoteDataSource.fetchYouTubeMusicOfficialLyrics(
            videoId = query.videoId,
            durationSeconds = query.durationSeconds
        )
    }
}
