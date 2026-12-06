package com.auralix.app.domain.repository

import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.lyrics.LyricsRomanizeMode
import com.auralix.app.domain.lyrics.LyricsSearchResultItem
import com.auralix.app.model.VideoItem

/**
 * Domain contract for lyrics lookup, offset synchronization, and user-selected overrides.
 */
interface LyricsRepository {
    suspend fun getLyrics(track: VideoItem, durationSeconds: Int): LyricsResult?
    suspend fun searchAlternativeLyrics(query: String): List<LyricsSearchResultItem>
    fun getOffsetMs(videoId: String): Long
    fun adjustOffsetMs(videoId: String, deltaMs: Long): Long
    fun resetOffset(videoId: String)
    fun getRomanizeMode(): LyricsRomanizeMode
    fun setRomanizeMode(mode: LyricsRomanizeMode)
    fun saveCustomLyrics(videoId: String, result: LyricsResult)
}
