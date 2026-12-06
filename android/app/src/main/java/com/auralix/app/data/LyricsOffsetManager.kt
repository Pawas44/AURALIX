package com.auralix.app.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.auralix.app.data.lyrics.LyricsRepositoryImpl
import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.lyrics.LyricsRomanizeMode
import com.auralix.app.domain.lyrics.LyricsSearchResultItem

/**
 * Backward-compatible facade for lyrics timing offset preferences, romanization mode,
 * clipboard export, and LRCLIB manual alternative search.
 */
object LyricsOffsetManager {

    fun init(context: Context) {
        LyricsRepositoryImpl.init(context)
    }

    fun getRomanizeMode(): LyricsRomanizeMode = LyricsRepositoryImpl.getRomanizeMode()

    fun setRomanizeMode(mode: LyricsRomanizeMode) {
        LyricsRepositoryImpl.setRomanizeMode(mode)
    }

    fun getOffsetMs(videoId: String): Long = LyricsRepositoryImpl.getOffsetMs(videoId)

    fun setOffsetMs(videoId: String, offsetMs: Long) {
        LyricsRepositoryImpl.setOffsetMs(videoId, offsetMs)
    }

    fun adjustOffsetMs(videoId: String, deltaMs: Long): Long {
        return LyricsRepositoryImpl.adjustOffsetMs(videoId, deltaMs)
    }

    fun resetOffset(videoId: String) {
        LyricsRepositoryImpl.resetOffset(videoId)
    }

    fun copyLyricsToClipboard(context: Context, lyrics: LyricsResult?, trackTitle: String, artist: String): Boolean {
        if (lyrics == null) return false
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            val textToCopy = if (lyrics.lines.isNotEmpty()) {
                lyrics.lines.joinToString("\n") { it.text }
            } else {
                lyrics.plainLyrics
            }
            if (textToCopy.isBlank()) return false
            val label = "Lyrics - $trackTitle"
            val clip = ClipData.newPlainText(label, textToCopy)
            clipboard.setPrimaryClip(clip)
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun searchAlternativeLyrics(query: String): List<LyricsSearchResultItem> {
        return LyricsRepositoryImpl.searchAlternativeLyrics(query)
    }
}
