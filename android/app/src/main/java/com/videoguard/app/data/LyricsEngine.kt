package com.videoguard.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

object LyricsEngine {
    private val memoryCache = mutableMapOf<String, LyricsResult?>()

    fun isGenericOrLabel(name: String): Boolean {
        return SongMetadataExtractor.isLabelOrChannel(name)
    }

    fun extractCandidateArtists(title: String, artist: String, description: String = ""): List<String> {
        val metadata = SongMetadataExtractor.extract(title = title, rawArtist = artist, description = description)
        val list = mutableListOf<String>()
        if (metadata.primaryArtist.isNotBlank()) list.add(metadata.primaryArtist)
        list.addAll(metadata.featuredArtists)
        return list.distinct()
    }

    fun extractBestArtist(title: String, artist: String, description: String = ""): String {
        return SongMetadataExtractor.extract(title = title, rawArtist = artist, description = description).primaryArtist
    }

    fun splitArtists(raw: String): List<String> {
        return SongMetadataExtractor.splitArtists(raw)
    }

    fun cleanTrackNameRaw(name: String): String {
        return SongMetadataExtractor.extract(title = name).songTitle
    }

    fun cleanArtistRaw(name: String): String {
        return SongMetadataExtractor.cleanArtistString(name)
    }

    private const val LYRICS_CACHE_VERSION = 2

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

    suspend fun getLyrics(
        trackTitle: String,
        artistName: String,
        durationSeconds: Int = 0,
        videoId: String = "",
        context: Context? = null,
        description: String = "",
        channelName: String = "",
        album: String = ""
    ): LyricsResult? = withContext(Dispatchers.IO) {
        // 1. Intelligent Song Metadata Extraction
        val meta = SongMetadataExtractor.extract(
            title = trackTitle,
            rawArtist = artistName,
            description = description,
            album = album,
            channelName = channelName
        )

        val cleanTitle = meta.songTitle
        val primaryArtist = meta.primaryArtist
        val cacheKey = "${cleanTitle.lowercase()}_${primaryArtist.lowercase()}_$videoId"

        // 2. In-memory Cache check
        if (memoryCache.containsKey(cacheKey) && memoryCache[cacheKey] != null) {
            return@withContext memoryCache[cacheKey]
        }

        // 3. Persistent Disk Cache check (offline songs)
        if (context != null && videoId.isNotBlank()) {
            val fromDisk = getLyricsFromDisk(context, videoId)
            if (fromDisk != null) {
                memoryCache[cacheKey] = fromDisk
                return@withContext fromDisk
            }
        }

        val cacheAndReturn: (LyricsResult) -> LyricsResult = { res ->
            memoryCache[cacheKey] = res
            if (context != null && videoId.isNotBlank()) {
                saveLyricsToDisk(context, videoId, res)
            }
            res
        }

        var bestCandidate: LyricsResult? = null
        var bestCandidateScore = -1

        val channelCandidates = if (channelName.isNotBlank() && !SongMetadataExtractor.isLabelOrChannel(channelName)) {
            SongMetadataExtractor.splitArtists(channelName)
        } else emptyList()

        val allArtistsToTry = (listOfNotNull(primaryArtist.takeIf { it.isNotBlank() }) +
            meta.featuredArtists + channelCandidates).distinct()

        val considerCandidate: (LyricsResult?) -> Boolean = { cand ->
            if (cand != null) {
                if (cand.confidenceScore > bestCandidateScore ||
                    (cand.confidenceScore == bestCandidateScore && cand.isSynced && bestCandidate?.isSynced != true)
                ) {
                    bestCandidate = cand
                    bestCandidateScore = cand.confidenceScore
                }
                cand.isSynced && cand.confidenceScore >= LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD
            } else false
        }

        // -------------------------------------------------------------
        // Priority 1: Exact Song Name + Actual Artist (Duration-Aware GET & Structured Search)
        // -------------------------------------------------------------
        for (art in allArtistsToTry) {
            val direct = tryGetLrc(
                title = cleanTitle,
                artist = art,
                duration = durationSeconds,
                additionalExpectedArtists = allArtistsToTry,
                expectedVersion = meta.version
            )
            if (considerCandidate(direct)) {
                return@withContext cacheAndReturn(direct!!)
            }

            val structuredSearch = trySearchLrcStructured(
                cleanTitle = cleanTitle,
                artist = art,
                actualDuration = durationSeconds,
                additionalExpectedArtists = allArtistsToTry,
                expectedVersion = meta.version
            )
            if (considerCandidate(structuredSearch)) {
                return@withContext cacheAndReturn(structuredSearch!!)
            }
        }

        // -------------------------------------------------------------
        // Priority 2: Song Name + Artist Free-Text Search on LRCLIB
        // -------------------------------------------------------------
        val normalizedQueryTitle = SongTitleNormalizer.normalizeForSearch(cleanTitle).ifBlank { cleanTitle }
        for (art in allArtistsToTry) {
            val q = "$normalizedQueryTitle $art".trim()
            val searched = trySearchLrcQuery(
                query = q,
                expectedTitle = cleanTitle,
                expectedArtist = art,
                actualDuration = durationSeconds,
                additionalExpectedArtists = allArtistsToTry,
                expectedVersion = meta.version
            )
            if (considerCandidate(searched)) {
                return@withContext cacheAndReturn(searched!!)
            }
        }

        // -------------------------------------------------------------
        // Priority 3: YouTube Music Official Native Lyrics (Tied directly to exact videoId!)
        // Check YTM native lyrics BEFORE risking an unattributed title-only LRCLIB guess
        // -------------------------------------------------------------
        if (bestCandidate != null && bestCandidateScore >= LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD - 4) {
            val winner = bestCandidate!!
            return@withContext if (!winner.isSynced && winner.plainLyrics.isNotBlank()) {
                val durationSynced = LyricsSyncEngine.calculateEstimatedSync(winner.plainLyrics, durationSeconds)
                cacheAndReturn(durationSynced.copy(confidenceScore = winner.confidenceScore, source = "LRCLIB (Estimated)"))
            } else {
                cacheAndReturn(winner)
            }
        }

        if (videoId.isNotBlank()) {
            val ytmLyrics = fetchYouTubeMusicOfficialLyrics(videoId, durationSeconds)
            if (ytmLyrics != null) {
                return@withContext cacheAndReturn(ytmLyrics)
            }
        }

        // -------------------------------------------------------------
        // Priority 4: Strict Title-Only LRCLIB Search (Last resort when artist missing/mismatched)
        // -------------------------------------------------------------
        val searchTitleOnly = trySearchLrcQuery(
            query = normalizedQueryTitle,
            expectedTitle = cleanTitle,
            expectedArtist = primaryArtist,
            actualDuration = durationSeconds,
            additionalExpectedArtists = allArtistsToTry,
            expectedVersion = meta.version
        )
        considerCandidate(searchTitleOnly)

        // If we found an acceptable candidate with adequate confidence
        if (bestCandidate != null && bestCandidateScore >= LyricsMatchScorer.MINIMUM_CONFIDENCE_THRESHOLD) {
            val winner = bestCandidate!!
            return@withContext if (!winner.isSynced && winner.plainLyrics.isNotBlank()) {
                val durationSynced = LyricsSyncEngine.calculateEstimatedSync(winner.plainLyrics, durationSeconds)
                cacheAndReturn(durationSynced.copy(confidenceScore = winner.confidenceScore, source = "LRCLIB (Estimated)"))
            } else {
                cacheAndReturn(winner)
            }
        }

        // Do not persist failed/unmatched nil permanently if duration wasn't known yet
        if (durationSeconds > 10) {
            memoryCache[cacheKey] = null
        }
        return@withContext null
    }

    private fun tryGetLrc(
        title: String,
        artist: String,
        duration: Int,
        additionalExpectedArtists: List<String> = emptyList(),
        expectedVersion: String = ""
    ): LyricsResult? {
        if (title.isBlank()) return null
        return try {
            val encT = URLEncoder.encode(title, "UTF-8")
            val encA = URLEncoder.encode(artist, "UTF-8")
            // Prefer duration-constrained lookup first when duration is known so exact cut is matched
            var jsonStr = if (duration > 0) {
                httpGet("https://lrclib.net/api/get?track_name=$encT&artist_name=$encA&duration=$duration")
            } else ""
            if (jsonStr.isBlank()) {
                jsonStr = httpGet("https://lrclib.net/api/get?track_name=$encT&artist_name=$encA")
            }
            if (jsonStr.isNotBlank() && jsonStr.startsWith("{")) {
                val json = JSONObject(jsonStr)
                val candTitle = json.optString("trackName", "")
                val candArtist = json.optString("artistName", "")
                val candDur = json.optDouble("duration", 0.0).toInt()
                val synced = json.optString("syncedLyrics", "")
                val plain = json.optString("plainLyrics", "")
                val isInstrumental = json.optBoolean("instrumental", false)

                val scored = LyricsMatchScorer.scoreCandidate(
                    candidateTitle = candTitle,
                    candidateArtist = candArtist,
                    candidateDurationSeconds = candDur,
                    hasSynced = synced.isNotBlank(),
                    expectedTitle = title,
                    expectedArtist = artist,
                    actualDurationSeconds = duration,
                    additionalExpectedArtists = additionalExpectedArtists,
                    expectedVersion = expectedVersion,
                    isInstrumentalCandidate = isInstrumental
                )

                if (scored.isAcceptable) {
                    parseLrcResponse(json, duration, scored.totalConfidenceScore)
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    private fun trySearchLrcStructured(
        cleanTitle: String,
        artist: String,
        actualDuration: Int,
        additionalExpectedArtists: List<String> = emptyList(),
        expectedVersion: String = ""
    ): LyricsResult? {
        return try {
            val encT = URLEncoder.encode(cleanTitle, "UTF-8")
            val encA = URLEncoder.encode(artist, "UTF-8")
            val urlStr = "https://lrclib.net/api/search?track_name=$encT&artist_name=$encA"
            evaluateSearchJson(urlStr, cleanTitle, artist, actualDuration, additionalExpectedArtists, expectedVersion)
        } catch (e: Exception) {
            null
        }
    }

    private fun trySearchLrcQuery(
        query: String,
        expectedTitle: String,
        expectedArtist: String,
        actualDuration: Int,
        additionalExpectedArtists: List<String> = emptyList(),
        expectedVersion: String = ""
    ): LyricsResult? {
        return try {
            val encQ = URLEncoder.encode(query, "UTF-8")
            val urlStr = "https://lrclib.net/api/search?q=$encQ"
            evaluateSearchJson(urlStr, expectedTitle, expectedArtist, actualDuration, additionalExpectedArtists, expectedVersion)
        } catch (e: Exception) {
            null
        }
    }

    private fun evaluateSearchJson(
        urlStr: String,
        expectedTitle: String,
        expectedArtist: String,
        actualDuration: Int,
        additionalExpectedArtists: List<String> = emptyList(),
        expectedVersion: String = ""
    ): LyricsResult? {
        val jsonStr = httpGet(urlStr)
        if (jsonStr.isBlank() || !jsonStr.startsWith("[")) return null
        val arr = JSONArray(jsonStr)

        var bestObj: JSONObject? = null
        var bestConfidence = -1
        var highestEffectiveScore = -1

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val candTitle = obj.optString("trackName", "")
            val candArtist = obj.optString("artistName", "")
            val candDur = obj.optDouble("duration", 0.0).toInt()
            val synced = obj.optString("syncedLyrics", "")
            val plain = obj.optString("plainLyrics", "")
            val isInstrumental = obj.optBoolean("instrumental", false)

            if (synced.isBlank() && plain.isBlank()) continue

            val scored = LyricsMatchScorer.scoreCandidate(
                candidateTitle = candTitle,
                candidateArtist = candArtist,
                candidateDurationSeconds = candDur,
                hasSynced = synced.isNotBlank(),
                expectedTitle = expectedTitle,
                expectedArtist = expectedArtist,
                actualDurationSeconds = actualDuration,
                additionalExpectedArtists = additionalExpectedArtists,
                expectedVersion = expectedVersion,
                isInstrumentalCandidate = isInstrumental
            )

            // Synced bonus acts as tie-breaker (+8), never overriding true artist/title/duration accuracy
            val effectiveScore = scored.totalConfidenceScore + (if (synced.isNotBlank()) 8 else 0)

            if (scored.isAcceptable && effectiveScore > highestEffectiveScore) {
                highestEffectiveScore = effectiveScore
                bestConfidence = scored.totalConfidenceScore
                bestObj = obj
            }
        }

        return if (bestObj != null) {
            parseLrcResponse(bestObj, actualDuration, bestConfidence)
        } else null
    }

    fun saveUserCustomLyrics(context: Context, videoId: String, rawText: String, durationSeconds: Int): LyricsResult {
        val parsedLines = LyricsSyncEngine.parseLrcText(rawText)
        val result = if (parsedLines.isNotEmpty()) {
            LyricsResult(
                lines = parsedLines,
                plainLyrics = rawText,
                isSynced = true,
                isEstimated = false,
                confidenceScore = 100,
                source = "Custom (Synced)"
            )
        } else {
            val durationSynced = LyricsSyncEngine.calculateEstimatedSync(rawText, durationSeconds)
            durationSynced.copy(confidenceScore = 100, source = "Custom (Plain)")
        }
        memoryCache.clear()
        saveLyricsToDisk(context, videoId, result)
        return result
    }

    fun parseCustomLrc(synced: String, plain: String): LyricsResult {
        if (synced.isNotBlank()) {
            val lines = LyricsSyncEngine.parseLrcText(synced)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    lines = lines,
                    plainLyrics = plain,
                    isSynced = true,
                    isEstimated = false,
                    confidenceScore = 100,
                    source = "LRCLIB (Synced)"
                )
            }
        }
        return autoSyncPlainLyrics(plain, 0).copy(source = "LRCLIB (Plain)")
    }

    private fun parseLrcResponse(json: JSONObject, durationSeconds: Int = 0, confidenceScore: Int = 100): LyricsResult? {
        val synced = json.optString("syncedLyrics", "")
        val plain = json.optString("plainLyrics", "")

        if (synced.isNotBlank()) {
            val lines = LyricsSyncEngine.parseLrcText(synced)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    lines = lines,
                    plainLyrics = plain,
                    isSynced = true,
                    isEstimated = false,
                    confidenceScore = confidenceScore,
                    source = "LRCLIB"
                )
            }
        }

        if (plain.isNotBlank()) {
            val durationResult = LyricsSyncEngine.calculateEstimatedSync(plain, durationSeconds)
            return durationResult.copy(confidenceScore = confidenceScore, source = "LRCLIB (Estimated)")
        }

        return null
    }

    fun autoSyncPlainLyrics(plain: String, durationSeconds: Int): LyricsResult {
        return LyricsSyncEngine.calculateEstimatedSync(plain, durationSeconds)
    }

    private fun fetchYouTubeMusicOfficialLyrics(videoId: String, durationSeconds: Int = 0): LyricsResult? {
        if (videoId.isBlank()) return null
        return try {
            val nextPayload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20231214.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
                put("videoId", videoId)
            }
            val nextResStr = httpPostJson("https://music.youtube.com/youtubei/v1/next", nextPayload.toString())
            if (nextResStr.isBlank()) return null
            val nextJson = JSONObject(nextResStr)
            val tabs = nextJson.optJSONObject("contents")
                ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                ?.optJSONObject("tabbedRenderer")
                ?.optJSONObject("watchNextTabbedResultsRenderer")
                ?.optJSONArray("tabs") ?: return null

            var browseId: String? = null
            var params: String? = null

            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i)?.optJSONObject("tabRenderer") ?: continue
                val ep = tab.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
                val bId = ep?.optString("browseId") ?: ""
                val title = tab.optString("title", "").lowercase()
                if (bId.startsWith("MPLYt") || title.contains("lyrics")) {
                    browseId = bId
                    params = ep?.optString("params")
                    break
                }
            }

            if (browseId.isNullOrBlank() && tabs.length() > 1) {
                val tab = tabs.optJSONObject(1)?.optJSONObject("tabRenderer")
                val ep = tab?.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
                browseId = ep?.optString("browseId")
                params = ep?.optString("params")
            }

            if (browseId.isNullOrBlank()) return null

            val browsePayload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20231214.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
                put("browseId", browseId)
                if (!params.isNullOrBlank()) {
                    put("params", params)
                }
            }

            val browseResStr = httpPostJson("https://music.youtube.com/youtubei/v1/browse", browsePayload.toString())
            if (browseResStr.isBlank()) return null
            val browseJson = JSONObject(browseResStr)
            val contents = browseJson.optJSONObject("contents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return null

            for (i in 0 until contents.length()) {
                val item = contents.optJSONObject(i) ?: continue
                val shelf = item.optJSONObject("musicDescriptionShelfRenderer") ?: continue
                val runs = shelf.optJSONObject("description")?.optJSONArray("runs") ?: continue
                val sb = StringBuilder()
                for (r in 0 until runs.length()) {
                    sb.append(runs.optJSONObject(r)?.optString("text") ?: "")
                }
                val lyricsText = sb.toString().trim()
                if (lyricsText.isNotBlank()) {
                    val synced = LyricsSyncEngine.calculateEstimatedSync(lyricsText, durationSeconds)
                    return synced.copy(confidenceScore = 80, source = "YouTube Music")
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    private fun httpPostJson(urlStr: String, jsonBody: String): String {
        return try {
            val url = URL(urlStr)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            conn.setRequestProperty("Referer", "https://music.youtube.com/")
            conn.outputStream.use { os ->
                os.write(jsonBody.toByteArray(Charsets.UTF_8))
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                ""
            }
        } catch (e: Exception) {
            ""
        }
    }

    private fun httpGet(urlStr: String): String {
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 4000
        conn.readTimeout = 4000
        conn.setRequestProperty("User-Agent", "AURALIX-Music/1.0 (https://github.com/Pawas44/AURALIX)")
        return if (conn.responseCode in 200..299) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else {
            ""
        }
    }
}
