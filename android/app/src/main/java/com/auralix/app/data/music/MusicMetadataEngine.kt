package com.auralix.app.data.music

import com.auralix.app.data.AlbumItem
import com.auralix.app.data.artwork.AlbumArtworkResolver
import com.auralix.app.data.artwork.ArtworkUrlHelper
import com.auralix.app.domain.music.SongMetadataExtractor
import com.auralix.app.domain.music.SongTitleNormalizer
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class StructuredTrackMetadata(
    val trackTitle: String,
    val primaryArtist: String,
    val featuredArtists: List<String>,
    val fullArtistDisplay: String,
    val albumTitle: String,
    val releaseType: String, // "Album", "EP", "Single", "Compilation", "Soundtrack", "Mixtape"
    val collectionId: String,
    val trackNumber: Int,
    val trackCount: Int,
    val durationMs: Long,
    val artworkUrl: String,
    val releaseYear: String,
    val genre: String,
    val isrc: String = ""
)

/**
 * Structured Music Metadata Resolver (iTunes Search / Lookup + MusicBrainz/InnerTube normalization).
 *
 * Prevents relying blindly on YouTube video upload titles / record-label channel names:
 * - Separates primary artist from featured artists (e.g. "Hasan Raheem" feat. "Shahrukh, Raftaar").
 * - Classifies releases accurately as Album, EP, Single, Compilation, Soundtrack, or Mixtape.
 * - Matches canonical albums/EPs across punctuation & spelling differences (e.g. "Maybe, It's Love" EP).
 * - Upgrades artwork to crisp 800x800 studio album covers.
 */
object MusicMetadataEngine {

    private val trackCache = ConcurrentHashMap<String, StructuredTrackMetadata>()
    private val releaseTracksCache = ConcurrentHashMap<String, AlbumItem>()
    private val discographyCache = ConcurrentHashMap<String, List<AlbumItem>>()

    private val featTitleRegex = Regex("""(?i)[\(\[](?:feat\.?|ft\.?|featuring|with)\s+([^)\]]+)[\)\]]""")
    private val inlineFeatRegex = Regex("""(?i)\s+(?:feat\.?|ft\.?|featuring)\s+(.+)$""")
    private val epSuffixRegex = Regex("""(?i)\s*[-–—]\s*EP$|\s*\(EP\)$|\s*\[EP\]$""")
    private val singleSuffixRegex = Regex("""(?i)\s*[-–—]\s*Single$|\s*\(Single\)$|\s*\[Single\]$""")

    /**
     * Splits an artist string (such as "Hasan Raheem, Shahrukh & Raftaar") and optional track title
     * "(feat. Raftaar)" into `(primaryArtist, featuredArtists)`.
     */
    fun parsePrimaryAndFeaturedArtists(
        rawArtist: String,
        rawTitle: String = "",
        channelName: String = ""
    ): Pair<String, List<String>> {
        val artistTokens = mutableListOf<String>()

        fun addToken(raw: String) {
            val cleaned = SongMetadataExtractor.cleanArtistString(raw)
                .replace(Regex("""(?i)\b(official|music|records|topic|vevo)\b"""), "")
                .trim()
            if (cleaned.length >= 2 &&
                !SongMetadataExtractor.isLabelOrChannel(cleaned) &&
                artistTokens.none { it.equals(cleaned, ignoreCase = true) }
            ) {
                artistTokens.add(cleaned)
            }
        }

        // Split multi-artist delimiters carefully (preserve groups unless delimited by , / & / feat / x)
        val splitDelims = Regex("""(?i)\s*(?:,|•|\band\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\s&\s|\sx\s)\s*""")
        if (rawArtist.isNotBlank() && !SongMetadataExtractor.isLabelOrChannel(rawArtist)) {
            rawArtist.split(splitDelims).forEach { addToken(it) }
        }

        // Extract any "(feat. X)" from track title
        featTitleRegex.findAll(rawTitle).forEach { m ->
            m.groupValues[1].split(splitDelims).forEach { addToken(it) }
        }
        inlineFeatRegex.find(rawTitle)?.let { m ->
            m.groupValues[1].split(splitDelims).forEach { addToken(it) }
        }

        if (artistTokens.isEmpty() && rawTitle.contains(" - ")) {
            val extracted = SongMetadataExtractor.extract(rawTitle, rawArtist, channelName = channelName)
            if (extracted.primaryArtist.isNotBlank()) addToken(extracted.primaryArtist)
            extracted.featuredArtists.forEach { addToken(it) }
        }

        if (artistTokens.isEmpty() && channelName.isNotBlank() && !SongMetadataExtractor.isLabelOrChannel(channelName)) {
            channelName.split(splitDelims).forEach { addToken(it) }
        }

        val primary = artistTokens.firstOrNull() ?: SongMetadataExtractor.cleanArtistString(rawArtist).ifBlank { "Artist" }
        val featured = artistTokens.drop(1)
        return primary to featured
    }

    fun formatArtistDisplay(primary: String, featured: List<String>): String {
        val cleanPrimary = primary.trim()
        if (featured.isEmpty()) return cleanPrimary
        return if (cleanPrimary.isBlank()) featured.joinToString(", ")
        else "$cleanPrimary (feat. ${featured.joinToString(", ")})"
    }

    fun normalizeReleaseTitle(rawCollectionName: String): Pair<String, String?> {
        val raw = rawCollectionName.trim()
        if (raw.isBlank()) return "" to null
        return when {
            epSuffixRegex.containsMatchIn(raw) -> raw.replace(epSuffixRegex, "").trim() to "EP"
            singleSuffixRegex.containsMatchIn(raw) -> raw.replace(singleSuffixRegex, "").trim() to "Single"
            else -> raw to null
        }
    }

    fun classifyReleaseType(
        collectionName: String,
        artistName: String = "",
        trackCount: Int = 0,
        hintedType: String = ""
    ): String {
        val lowerCol = collectionName.lowercase()
        val lowerArtist = artistName.lowercase()
        val (_, suffixType) = normalizeReleaseTitle(collectionName)
        if (suffixType != null) return suffixType

        return when {
            lowerCol.contains("soundtrack") || lowerCol.contains("motion picture") || lowerCol.contains(" ost") -> "Soundtrack"
            lowerCol.contains("mixtape") || hintedType.equals("Mixtape", ignoreCase = true) -> "Mixtape"
            lowerArtist.contains("various artists") || lowerCol.contains("greatest hits") ||
                lowerCol.contains("anthology") || lowerCol.contains("best of") ||
                lowerCol.contains("compilation") -> "Compilation"
            hintedType.equals("EP", ignoreCase = true) || (trackCount in 2..6 && lowerCol.contains("ep")) -> "EP"
            trackCount in 2..6 && !hintedType.equals("Album", ignoreCase = true) -> "EP"
            trackCount == 1 -> "Single"
            hintedType.isNotBlank() -> hintedType
            else -> "Album"
        }
    }

    fun normalizeMatchKey(text: String): String {
        return SongTitleNormalizer.cleanPunctuation(
            SongTitleNormalizer.removeEmojis(text)
                .replace(featTitleRegex, " ")
                .replace(inlineFeatRegex, " ")
                .replace(epSuffixRegex, "")
                .replace(singleSuffixRegex, "")
        ).lowercase().replace(Regex("""[^a-z0-9\u0900-\u097f]"""), "")
    }

    private fun bigramSimilarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val bigramsA = (0 until a.length - 1).map { a.substring(it, it + 2) }.toMutableList()
        val bigramsB = (0 until b.length - 1).map { b.substring(it, it + 2) }.toMutableList()
        var matches = 0
        for (bg in bigramsA) {
            val idx = bigramsB.indexOf(bg)
            if (idx >= 0) {
                matches++
                bigramsB.removeAt(idx)
            }
        }
        return (2.0 * matches) / ((a.length - 1) + (b.length - 1))
    }

    private fun parseDurationSec(duration: String): Int {
        val parts = duration.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun httpGetJson(urlString: String): JSONObject? {
        return try {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; AuralixMusic/1.0)")
            }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                if (text.isNotBlank()) JSONObject(text) else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves structured track metadata (canonical Title, Primary Artist, Featured Artists,
     * Original Album/EP/Soundtrack/Compilation, Release Type, Track Count, HD Square Art).
     */
    suspend fun resolveStructuredMetadata(track: VideoItem): StructuredTrackMetadata? = withContext(Dispatchers.IO) {
        val extracted = SongMetadataExtractor.extract(
            title = track.originalTitle.ifBlank { track.title },
            rawArtist = track.originalArtist.ifBlank { track.artist },
            description = track.description,
            album = track.album,
            channelName = track.channelName
        )
        val cleanTitle = extracted.songTitle.ifBlank {
            track.title.replace(featTitleRegex, "").replace(inlineFeatRegex, "").trim()
        }
        val (primaryGuess, featuredGuess) = parsePrimaryAndFeaturedArtists(
            rawArtist = extracted.primaryArtist.ifBlank { track.artist },
            rawTitle = track.title,
            channelName = track.channelName
        )
        val artistQuery = if (SongMetadataExtractor.isLabelOrChannel(primaryGuess) || primaryGuess == "Artist" || primaryGuess == "YouTube Music") "" else primaryGuess
        val cacheKey = "${normalizeMatchKey(cleanTitle)}:::${normalizeMatchKey(artistQuery)}"
        trackCache[cacheKey]?.let { return@withContext it }

        val targetTitleKey = normalizeMatchKey(cleanTitle)
        if (targetTitleKey.isBlank()) return@withContext null
        val targetDurationSec = parseDurationSec(track.duration)
        val expectedArtists = (listOf(artistQuery) + featuredGuess + extracted.featuredArtists)
            .map { normalizeMatchKey(it) }
            .filter { it.length >= 2 }

        val queries = linkedSetOf(
            listOf(cleanTitle, artistQuery).filter { it.isNotBlank() }.joinToString(" "),
            cleanTitle
        )

        val candidates = mutableListOf<Pair<Double, StructuredTrackMetadata>>()
        for (q in queries) {
            if (q.isBlank()) continue
            val enc = URLEncoder.encode(q, "UTF-8")
            val json = httpGetJson("https://itunes.apple.com/search?term=$enc&media=music&entity=song&limit=10") ?: continue
            val results = json.optJSONArray("results") ?: continue
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val tName = obj.optString("trackName", "").trim()
                val aName = obj.optString("artistName", "").trim()
                val rawCol = obj.optString("collectionName", "").trim()
                val colId = obj.optLong("collectionId", 0L)
                if (tName.isBlank() || colId == 0L) continue

                val candTitleKey = normalizeMatchKey(tName)
                val titleSim = bigramSimilarity(targetTitleKey, candTitleKey)
                val titleHit = candTitleKey == targetTitleKey ||
                    (targetTitleKey.length >= 4 && (candTitleKey.contains(targetTitleKey) || targetTitleKey.contains(candTitleKey))) ||
                    titleSim >= 0.65
                if (!titleHit) continue

                var score = if (candTitleKey == targetTitleKey) 100.0 else titleSim * 85.0

                // Artist verification (strict reject if primary artist clearly disagrees)
                val candArtistKey = normalizeMatchKey(aName)
                if (expectedArtists.isNotEmpty()) {
                    val primaryExp = normalizeMatchKey(artistQuery)
                    val artistOverlapCount = expectedArtists.count { exp ->
                        candArtistKey.contains(exp) || exp.contains(candArtistKey)
                    }
                    val primaryMatched = primaryExp.isBlank() || candArtistKey.contains(primaryExp) || primaryExp.contains(candArtistKey)
                    if (artistOverlapCount > 0 && primaryMatched) {
                        score += 45.0 * artistOverlapCount
                    } else if (artistOverlapCount > 0) {
                        score += 18.0
                    } else if (artistQuery.isNotBlank() && primaryExp.length >= 3) {
                        // Wrong artist track with same title -> reject instead of attaching unrelated album
                        continue
                    }
                }

                // Duration closeness verification
                val trackMs = obj.optLong("trackTimeMillis", 0L)
                if (targetDurationSec > 10 && trackMs > 0L) {
                    val diff = kotlin.math.abs((trackMs / 1000L).toInt() - targetDurationSec)
                    if (diff > 40 && artistQuery.isBlank()) continue
                    score += when {
                        diff <= 4 -> 28.0
                        diff <= 15 -> 16.0
                        diff <= 35 -> 0.0
                        else -> -35.0
                    }
                }

                val trackCount = obj.optInt("trackCount", 0)
                val trackNum = obj.optInt("trackNumber", 1)
                val (cleanAlbumTitle, _) = normalizeReleaseTitle(rawCol)
                val releaseType = classifyReleaseType(rawCol, aName, trackCount)

                // Strongly prefer full Album / EP / Soundtrack over standalone Single re-issues
                when (releaseType) {
                    "EP" -> score += if (trackCount > 1) 34.0 else 18.0
                    "Album", "Soundtrack" -> score += if (trackCount > 1) 32.0 else 15.0
                    "Compilation" -> score += 10.0
                    "Single" -> score -= 8.0
                }

                // Album hint tie-breaker if track already came with album hint
                if (track.album.isNotBlank() && !track.album.equals("Single", ignoreCase = true)) {
                    val albSim = bigramSimilarity(normalizeMatchKey(track.album), normalizeMatchKey(cleanAlbumTitle))
                    if (albSim >= 0.7) score += 20.0
                }

                val (parsedPrimary, parsedFeat) = parsePrimaryAndFeaturedArtists(aName, tName)
                val art100 = obj.optString("artworkUrl100", "")
                val artHd = ArtworkUrlHelper.getHighResArtworkUrl(art100)
                val year = obj.optString("releaseDate", "").take(4).ifBlank { "2024" }
                val meta = StructuredTrackMetadata(
                    trackTitle = tName,
                    primaryArtist = parsedPrimary,
                    featuredArtists = parsedFeat,
                    fullArtistDisplay = formatArtistDisplay(parsedPrimary, parsedFeat),
                    albumTitle = cleanAlbumTitle.ifBlank { tName },
                    releaseType = releaseType,
                    collectionId = "itunes_$colId",
                    trackNumber = trackNum,
                    trackCount = trackCount,
                    durationMs = trackMs,
                    artworkUrl = artHd,
                    releaseYear = year,
                    genre = obj.optString("primaryGenreName", "Music")
                )
                candidates.add(score to meta)
            }
            if (candidates.any { it.first >= 120.0 }) break
        }

        val best = candidates.maxByOrNull { it.first }?.takeIf { it.first >= 65.0 }?.second
        if (best != null) {
            trackCache[cacheKey] = best
        }
        best
    }

    /**
     * Enriches a single [VideoItem] with structured metadata (primary + featured artist, canonical Album/EP,
     * release type, and studio HD artwork), preserving the original playable YouTube ID.
     */
    suspend fun enrichTrack(track: VideoItem): VideoItem {
        val meta = resolveStructuredMetadata(track) ?: run {
            val (p, f) = parsePrimaryAndFeaturedArtists(track.artist, track.title, track.channelName)
            return track.copy(
                featuredArtists = if (track.featuredArtists.isNotBlank()) track.featuredArtists else f.joinToString(", "),
                originalArtist = track.originalArtist.ifBlank { formatArtistDisplay(p, f) },
                releaseType = track.releaseType.ifBlank {
                    classifyReleaseType(track.album, p)
                }
            )
        }
        val bestCover = if (ArtworkArtworkPriority.isStudioUrl(meta.artworkUrl)) meta.artworkUrl else track.thumbnailUrl
        return track.copy(
            artist = meta.primaryArtist,
            featuredArtists = meta.featuredArtists.joinToString(", "),
            album = meta.albumTitle,
            albumId = meta.collectionId,
            releaseType = meta.releaseType,
            releaseYear = meta.releaseYear,
            originalTitle = track.originalTitle.ifBlank { meta.trackTitle },
            originalArtist = meta.fullArtistDisplay,
            originalArtworkUrl = track.originalArtworkUrl.ifBlank { meta.artworkUrl },
            thumbnailUrl = bestCover.ifBlank { track.thumbnailUrl }
        )
    }

    /**
     * Fetches the complete release (`AlbumItem` with full ordered tracklist) by `itunes_<collectionId>`,
     * cross-matching against any known YouTube tracks so playable IDs remain intact.
     */
    suspend fun fetchReleaseByCollectionId(
        collectionId: String,
        existingTracks: List<VideoItem> = emptyList()
    ): AlbumItem? = withContext(Dispatchers.IO) {
        val numericId = collectionId.removePrefix("itunes_").toLongOrNull() ?: return@withContext null
        val cacheKey = "itunes_$numericId"
        releaseTracksCache[cacheKey]?.let { cached ->
            if (cached.tracks.isNotEmpty() && existingTracks.isEmpty()) return@withContext cached
        }

        val json = httpGetJson("https://itunes.apple.com/lookup?id=$numericId&entity=song&limit=60") ?: return@withContext null
        val results = json.optJSONArray("results") ?: return@withContext null
        if (results.length() == 0) return@withContext null

        var headerObj: JSONObject? = null
        val trackObjs = mutableListOf<JSONObject>()
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            when (obj.optString("wrapperType")) {
                "collection" -> headerObj = obj
                "track" -> trackObjs.add(obj)
            }
        }
        if (trackObjs.isEmpty()) return@withContext null

        val rawColName = headerObj?.optString("collectionName").orEmpty()
            .ifBlank { trackObjs.first().optString("collectionName") }
        val rawColArtist = headerObj?.optString("artistName").orEmpty()
            .ifBlank { trackObjs.first().optString("artistName") }
        val (cleanColTitle, _) = normalizeReleaseTitle(rawColName)
        val totalTracks = headerObj?.optInt("trackCount", trackObjs.size)?.takeIf { it > 0 } ?: trackObjs.size
        val releaseType = classifyReleaseType(rawColName, rawColArtist, totalTracks)
        val art100 = headerObj?.optString("artworkUrl100").orEmpty()
            .ifBlank { trackObjs.first().optString("artworkUrl100") }
        val hdCover = ArtworkUrlHelper.getHighResArtworkUrl(art100)
        val year = headerObj?.optString("releaseDate").orEmpty().take(4).ifBlank { "2024" }
        val (headerPrimary, headerFeat) = parsePrimaryAndFeaturedArtists(rawColArtist, "")
        val headerArtistDisplay = formatArtistDisplay(headerPrimary, headerFeat)

        // Map existing YT tracks by normalized title so we reuse direct YT videoIds when present
        val ytByKey = existingTracks.filter { it.id.length == 11 }
            .associateBy { normalizeMatchKey(it.title) }

        val mappedTracks = trackObjs
            .sortedWith(compareBy({ it.optInt("discNumber", 1) }, { it.optInt("trackNumber", 0) }))
            .map { obj ->
                val tName = obj.optString("trackName", "").trim()
                val aName = obj.optString("artistName", rawColArtist).trim()
                val iTunesTrackId = obj.optLong("trackId", 0L)
                val durMs = obj.optLong("trackTimeMillis", 0L)
                val durSec = (durMs / 1000L).toInt().coerceAtLeast(1)
                val durText = if (durMs > 0L) String.format("%d:%02d", durSec / 60, durSec % 60) else "3:30"
                val (pArt, fArts) = parsePrimaryAndFeaturedArtists(aName, tName)
                val matchingYt = ytByKey[normalizeMatchKey(tName)]
                val resolvedArt = ArtworkUrlHelper.getHighResArtworkUrl(obj.optString("artworkUrl100", "").ifBlank { hdCover })

                VideoItem(
                    id = matchingYt?.id ?: "itunes_${numericId}_$iTunesTrackId",
                    title = tName,
                    channelName = pArt,
                    channelAvatarUrl = resolvedArt,
                    subscriberCount = releaseType,
                    thumbnailUrl = resolvedArt,
                    views = "Song",
                    uploadTime = year,
                    duration = durText,
                    description = "$tName — ${formatArtistDisplay(pArt, fArts)} • $cleanColTitle",
                    isMusicTrack = true,
                    artist = pArt,
                    album = cleanColTitle,
                    category = "Music",
                    originalTitle = tName,
                    originalArtist = formatArtistDisplay(pArt, fArts),
                    originalArtworkUrl = resolvedArt,
                    matchedYouTubeId = matchingYt?.id.orEmpty(),
                    matchedYouTubeTitle = matchingYt?.title.orEmpty(),
                    featuredArtists = fArts.joinToString(", "),
                    releaseType = releaseType,
                    albumId = cacheKey,
                    releaseYear = year
                )
            }

        val item = AlbumItem(
            id = cacheKey,
            title = cleanColTitle.ifBlank { rawColName },
            artist = headerArtistDisplay,
            coverUrl = hdCover,
            year = year,
            trackCount = mappedTracks.size,
            releaseType = releaseType,
            tracks = mappedTracks
        )
        releaseTracksCache[cacheKey] = item
        AlbumArtworkResolver.cacheAlbumArtwork(cacheKey, item.title, item.artist, hdCover)
        item
    }

    /**
     * Fetches a deduplicated discography (Albums, EPs, Mixtapes, Soundtracks) for an artist.
     */
    suspend fun fetchArtistDiscography(artistName: String): List<AlbumItem> = withContext(Dispatchers.IO) {
        val cleanArtist = SongMetadataExtractor.cleanArtistString(artistName)
        if (cleanArtist.isBlank() || SongMetadataExtractor.isLabelOrChannel(cleanArtist)) return@withContext emptyList()
        val cacheKey = normalizeMatchKey(cleanArtist)
        discographyCache[cacheKey]?.let { return@withContext it }

        val enc = URLEncoder.encode(cleanArtist, "UTF-8")
        val json = httpGetJson("https://itunes.apple.com/search?term=$enc&media=music&entity=album&limit=25")
        val results = json?.optJSONArray("results") ?: return@withContext emptyList()

        val out = mutableListOf<AlbumItem>()
        val seenKeys = mutableSetOf<String>()
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val colId = obj.optLong("collectionId", 0L)
            val rawTitle = obj.optString("collectionName", "").trim()
            val aName = obj.optString("artistName", "").trim()
            if (colId == 0L || rawTitle.isBlank()) continue

            val targetArtKey = normalizeMatchKey(cleanArtist)
            val candArtKey = normalizeMatchKey(aName)
            if (targetArtKey.isNotBlank() && !candArtKey.contains(targetArtKey) && !targetArtKey.contains(candArtKey)) {
                continue
            }

            val (cleanTitle, _) = normalizeReleaseTitle(rawTitle)
            val trackCount = obj.optInt("trackCount", 0)
            val releaseType = classifyReleaseType(rawTitle, aName, trackCount)
            val key = normalizeMatchKey(cleanTitle)
            if (key.isBlank() || !seenKeys.add(key)) continue

            val coverHd = ArtworkUrlHelper.getHighResArtworkUrl(obj.optString("artworkUrl100", ""))
            val year = obj.optString("releaseDate", "").take(4).ifBlank { "2024" }
            out.add(
                AlbumItem(
                    id = "itunes_$colId",
                    title = cleanTitle.ifBlank { rawTitle },
                    artist = aName,
                    coverUrl = coverHd,
                    year = year,
                    trackCount = trackCount,
                    releaseType = releaseType
                )
            )
        }

        val sorted = out.sortedWith(
            compareBy<AlbumItem> {
                when (it.releaseType) {
                    "Album" -> 0
                    "EP" -> 1
                    "Mixtape" -> 2
                    "Soundtrack" -> 3
                    "Compilation" -> 4
                    else -> 5
                }
            }.thenByDescending { it.year }
        )
        if (sorted.isNotEmpty()) discographyCache[cacheKey] = sorted
        sorted
    }

    private object ArtworkArtworkPriority {
        fun isStudioUrl(url: String): Boolean {
            return url.contains("mzstatic.com") ||
                url.contains("scdn.co") ||
                url.contains("googleusercontent.com") ||
                url.contains("ggpht.com")
        }
    }
}
