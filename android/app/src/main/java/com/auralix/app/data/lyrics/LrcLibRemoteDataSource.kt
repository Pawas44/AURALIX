package com.auralix.app.data.lyrics

import com.auralix.app.domain.lyrics.LyricsMatchScorer
import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.lyrics.LyricsSearchResultItem
import com.auralix.app.domain.lyrics.LyricsSyncEngine
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Remote lyrics data source backing LRCLIB API and YouTube Music native lyrics endpoints.
 */
object LrcLibRemoteDataSource {

    fun tryGetLrc(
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

    fun trySearchLrcStructured(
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

    fun trySearchLrcQuery(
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

    fun searchAlternativeLyrics(query: String): List<LyricsSearchResultItem> {
        val list = mutableListOf<LyricsSearchResultItem>()
        if (query.isBlank()) return list
        try {
            val encodedQ = URLEncoder.encode(query.trim(), "UTF-8")
            val urlStr = "https://lrclib.net/api/search?q=$encodedQ"
            val jsonStr = httpGet(urlStr, userAgent = "AURALIX/1.0 (Android)")
            if (jsonStr.isNotBlank() && jsonStr.startsWith("[")) {
                val arr = JSONArray(jsonStr)
                for (i in 0 until arr.length().coerceAtMost(10)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", 0L)
                    val tName = obj.optString("trackName", "")
                    val aName = obj.optString("artistName", "")
                    val dur = obj.optDouble("duration", 0.0).toInt()
                    val syn = obj.optString("syncedLyrics", "")
                    val pl = obj.optString("plainLyrics", "")
                    if (syn.isNotBlank() || pl.isNotBlank()) {
                        list.add(
                            LyricsSearchResultItem(
                                id = id,
                                trackName = tName,
                                artistName = aName,
                                durationSeconds = dur,
                                isSynced = syn.isNotBlank(),
                                syncedLyrics = syn,
                                plainLyrics = pl
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun fetchYouTubeMusicOfficialLyrics(videoId: String, durationSeconds: Int = 0): LyricsResult? {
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

    private fun httpPostJson(urlStr: String, jsonBody: String): String {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                setRequestProperty("Referer", "https://music.youtube.com/")
            }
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
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpGet(
        urlStr: String,
        userAgent: String = "AURALIX-Music/1.0 (https://github.com/Pawas44/AURALIX)"
    ): String {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", userAgent)
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                ""
            }
        } catch (e: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }
}
