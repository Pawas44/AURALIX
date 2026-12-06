package com.auralix.app.data.lyrics

import android.content.Context
import android.content.SharedPreferences
import com.auralix.app.domain.lyrics.LyricLine
import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.lyrics.LyricsRomanizeMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local storage for persistent lyrics JSON cache (`filesDir/lyrics_cache`) and user offset/romanization preferences.
 */
object LyricsLocalDataSource {

    private const val LYRICS_CACHE_VERSION = 2
    private const val PREFS_NAME = "auralix_lyrics_offsets"
    private var prefs: SharedPreferences? = null

    fun initPrefs(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun getRomanizeMode(): LyricsRomanizeMode {
        val modeStr = prefs?.getString("lyrics_romanize_mode", LyricsRomanizeMode.BOTH.name)
            ?: LyricsRomanizeMode.BOTH.name
        return try {
            LyricsRomanizeMode.valueOf(modeStr)
        } catch (e: Exception) {
            LyricsRomanizeMode.BOTH
        }
    }

    fun setRomanizeMode(mode: LyricsRomanizeMode) {
        prefs?.edit()?.putString("lyrics_romanize_mode", mode.name)?.apply()
    }

    fun getOffsetMs(videoId: String): Long {
        return prefs?.getLong("offset_$videoId", 0L) ?: 0L
    }

    fun setOffsetMs(videoId: String, offsetMs: Long) {
        prefs?.edit()?.putLong("offset_$videoId", offsetMs)?.apply()
    }

    fun adjustOffsetMs(videoId: String, deltaMs: Long): Long {
        val current = getOffsetMs(videoId)
        val updated = (current + deltaMs).coerceIn(-10000L, 10000L)
        setOffsetMs(videoId, updated)
        return updated
    }

    fun resetOffset(videoId: String) {
        prefs?.edit()?.remove("offset_$videoId")?.apply()
    }

    fun getLyricsFromDisk(context: Context, videoId: String): LyricsResult? {
        if (videoId.isBlank()) return null
        return try {
            val dir = File(context.filesDir, "lyrics_cache")
            val file = File(dir, "$videoId.json")
            if (!file.exists()) return null
            val raw = file.readText()
            val json = JSONObject(raw)
            val cacheVersion = json.optInt("cacheVersion", 1)
            val isUserSelected = json.optBoolean("isUserSelected", false)
            val source = json.optString("source", "")
            // Auto-heal old unvalidated auto-fetched disk cache entries while preserving user-chosen lyrics
            if (cacheVersion < LYRICS_CACHE_VERSION && !isUserSelected && !source.startsWith("Custom")) {
                return null
            }
            val isSynced = json.optBoolean("isSynced", false)
            val isEstimated = json.optBoolean("isEstimated", false)
            val confidenceScore = json.optInt("confidenceScore", 100)
            val resolvedSource = source.ifBlank { if (isEstimated) "Estimated Sync" else "LRCLIB" }
            val plainLyrics = json.optString("plainLyrics", "")
            val linesArray = json.optJSONArray("lines") ?: JSONArray()
            val lines = mutableListOf<LyricLine>()
            for (i in 0 until linesArray.length()) {
                val lineObj = linesArray.getJSONObject(i)
                lines.add(
                    LyricLine(
                        timestampMs = lineObj.optLong("timestampMs", 0L),
                        text = lineObj.optString("text", ""),
                        romanizedText = lineObj.optString("romanizedText", "")
                    )
                )
            }
            if (lines.isNotEmpty() || plainLyrics.isNotBlank()) {
                LyricsResult(
                    lines = lines,
                    plainLyrics = plainLyrics,
                    isSynced = isSynced,
                    isEstimated = isEstimated,
                    confidenceScore = confidenceScore,
                    source = resolvedSource
                )
            } else null
        } catch (e: Exception) {
            null
        }
    }

    fun saveLyricsToDisk(context: Context, videoId: String, result: LyricsResult, isUserSelected: Boolean = false) {
        if (videoId.isBlank()) return
        try {
            val dir = File(context.filesDir, "lyrics_cache")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "$videoId.json")
            val json = JSONObject().apply {
                put("cacheVersion", LYRICS_CACHE_VERSION)
                put("isUserSelected", isUserSelected || result.source.startsWith("Custom"))
                put("isSynced", result.isSynced)
                put("isEstimated", result.isEstimated)
                put("confidenceScore", result.confidenceScore)
                put("source", result.source)
                put("plainLyrics", result.plainLyrics)
                val linesArray = JSONArray()
                for (line in result.lines) {
                    val lineObj = JSONObject().apply {
                        put("timestampMs", line.timestampMs)
                        put("text", line.text)
                        put("romanizedText", line.romanizedText)
                    }
                    linesArray.put(lineObj)
                }
                put("lines", linesArray)
            }
            file.writeText(json.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
