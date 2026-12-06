package com.auralix.app.data.library

import com.auralix.app.data.artwork.AlbumArtworkResolver
import com.auralix.app.data.music.MusicMetadataEngine
import com.auralix.app.data.youtube.YouTubeSearchEngine
import com.auralix.app.data.youtube.YouTubeSyncEngine
import com.auralix.app.domain.music.MusicContentClassifier
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import java.net.HttpURLConnection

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

object AlbumDataRepository {

    val curatedReleases: List<AlbumItem> = listOf(
        AlbumItem(
            id = "album_glory",
            title = "GLORY",
            artist = "Yo Yo Honey Singh",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273760bc21008f1b621e25e4f45",
            year = "2024",
            trackCount = 18,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_moosetape",
            title = "Moosetape",
            artist = "Sidhu Moose Wala",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273e34b9d0738e44fa789b7eb50",
            year = "2021",
            trackCount = 32,
            releaseType = "Mixtape",
            isCurated = true
        ),
        AlbumItem(
            id = "album_making_memories",
            title = "Making Memories",
            artist = "Karan Aujla, Ikky",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273bc3674681329b3f9ff43e2f9",
            year = "2023",
            trackCount = 9,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_four_you",
            title = "Four You",
            artist = "Karan Aujla",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273752e5057b2cb7980ffca3260",
            year = "2023",
            trackCount = 4,
            releaseType = "EP",
            isCurated = true
        ),
        AlbumItem(
            id = "album_still_here",
            title = "Still Here",
            artist = "KR\$NA",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b27393d6d539828d54157e841261",
            year = "2021",
            trackCount = 9,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_hard_drive",
            title = "Hard Drive Vol. 1",
            artist = "Raftaar",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b2733cba73be6be9bfec6f642646",
            year = "2022",
            trackCount = 7,
            releaseType = "Mixtape",
            isCurated = true
        ),
        AlbumItem(
            id = "album_rockstar",
            title = "Rockstar",
            artist = "A. R. Rahman, Mohit Chauhan",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273a7f80db27d5320c0f86eeff0",
            year = "2011",
            trackCount = 14,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_animal",
            title = "Animal",
            artist = "Pritam, Vishal Mishra, Manan",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b27318ff24f5a34e8f85eeecb510",
            year = "2023",
            trackCount = 14,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_ghost",
            title = "Ghost",
            artist = "Diljit Dosanjh",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b27301daec6faae61ba7f3295c2f",
            year = "2023",
            trackCount = 21,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_open_letter",
            title = "Open Letter",
            artist = "Talha Anjum, Umair",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273618146aaecf3e09886fdf06a",
            year = "2023",
            trackCount = 15,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_aashiqui2",
            title = "Aashiqui 2",
            artist = "Mithoon, Ankit Tiwari, Arijit Singh",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273cb181fa39fb39366e6eb293e",
            year = "2013",
            trackCount = 11,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_karam",
            title = "Karam",
            artist = "KSHMR",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b273860bb4f7960fa0a37e170da5",
            year = "2023",
            trackCount = 14,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_starboy",
            title = "Starboy",
            artist = "The Weeknd",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b2734718e2b124f79258be7bc452",
            year = "2016",
            trackCount = 18,
            releaseType = "Album",
            isCurated = true
        ),
        AlbumItem(
            id = "album_after_hours",
            title = "After Hours",
            artist = "The Weeknd",
            coverUrl = "https://i.scdn.co/image/ab67616d0000b2738863bc11d2aa12b54f5aeb36",
            year = "2020",
            trackCount = 14,
            releaseType = "Album",
            isCurated = true
        )
    )

    fun getUserAlbums(): List<AlbumItem> {
        val raw = mutableListOf<VideoItem>()
        UserDataRepository.playlists.value
            .filter { MusicContentClassifier.isMusicPlaylist(it) }
            .forEach { raw.addAll(it.videos) }
        raw.addAll(UserDataRepository.history.value)
        val all = MusicContentClassifier.filterMusicOnly(raw)

        val grouped = all
            .filter {
                it.album.isNotBlank() &&
                !it.album.equals("Single", ignoreCase = true) &&
                !it.album.equals("Unknown", ignoreCase = true) &&
                !it.album.equals("YouTube Music", ignoreCase = true)
            }
            .groupBy { "${it.album.trim().lowercase()}:::${it.artist.trim().lowercase()}" }

        return grouped.map { (_, group) ->
            val first = group.first()
            val albumName = first.album.trim()
            val isMixtape = albumName.contains("tape", ignoreCase = true) ||
                            albumName.contains("mix", ignoreCase = true) ||
                            albumName.contains("vol", ignoreCase = true)
            val albumId = "user_album_${albumName.hashCode()}"
            val artistName = first.artist.ifBlank { first.channelName }
            val resolvedCover = AlbumArtworkResolver.resolveArtwork(
                albumId = albumId,
                title = albumName,
                artist = artistName,
                primaryUrl = first.thumbnailUrl,
                tracks = group
            )
            AlbumItem(
                id = albumId,
                title = albumName,
                artist = artistName,
                coverUrl = resolvedCover.ifBlank { first.thumbnailUrl },
                year = "2024",
                trackCount = group.distinctBy { it.id }.size,
                releaseType = if (isMixtape) "Mixtape" else "Album",
                tracks = group.distinctBy { it.id },
                isCurated = false
            )
        }
    }

    fun getAllAlbums(): List<AlbumItem> {
        val userAlbums = getUserAlbums()
        val userAlbumTitles = userAlbums.map { it.title.lowercase() }.toSet()
        val remainingCurated = curatedReleases.filter { it.title.lowercase() !in userAlbumTitles }
        return (userAlbums + remainingCurated).distinctBy { it.id }
    }

    fun getMixtapes(): List<AlbumItem> {
        return getAllAlbums().filter {
            it.releaseType.equals("Mixtape", ignoreCase = true) ||
            it.title.contains("tape", ignoreCase = true) ||
            it.title.contains("mix", ignoreCase = true)
        }
    }

    fun getPureAlbums(): List<AlbumItem> {
        return getAllAlbums().filter {
            !it.releaseType.equals("Mixtape", ignoreCase = true) &&
            !it.title.contains("tape", ignoreCase = true)
        }
    }

    private const val INNERTUBE_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"

    suspend fun searchAlbums(query: String): List<AlbumItem> = withContext(Dispatchers.IO) {
        val outList = mutableListOf<AlbumItem>()
        if (query.isBlank()) return@withContext getAllAlbums()

        try {
            val endpoint = "https://music.youtube.com/youtubei/v1/search?key=$INNERTUBE_KEY"
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20240101.01.00")
                        put("hl", "en")
                        put("gl", "IN")
                    })
                })
                put("query", query)
                put("params", "EgWKAQIYAWoKEAkQChAFEAMQBA==")
            }

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")
                setRequestProperty("Origin", "https://music.youtube.com")
                setRequestProperty("Referer", "https://music.youtube.com/")
                setRequestProperty("X-YouTube-Client-Name", "67")
                setRequestProperty("X-YouTube-Client-Version", "1.20240101.01.00")
            }

            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                if (text.isNotBlank()) {
                    val root = JSONObject(text)
                    val tabs = root.optJSONObject("contents")
                        ?.optJSONObject("tabbedSearchResultsRenderer")
                        ?.optJSONArray("tabs")
                    val tab0 = tabs?.optJSONObject(0)?.optJSONObject("tabRenderer")?.optJSONObject("content")
                    val shelves = tab0?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
                    if (shelves != null) {
                        for (sIdx in 0 until shelves.length()) {
                            val items = shelves.optJSONObject(sIdx)?.optJSONObject("musicShelfRenderer")?.optJSONArray("contents") ?: continue
                            for (i in 0 until items.length()) {
                                val itObj = items.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                                val cols = itObj.optJSONArray("flexColumns") ?: continue
                                if (cols.length() == 0) continue

                                val runs0 = cols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs")
                                val title = runs0?.optJSONObject(0)?.optString("text", "")?.trim() ?: ""
                                if (title.isBlank()) continue

                                val itStr = itObj.toString()
                                val browseRegex = Regex(""""browseId":\s*"(MPREb_[^"]+)"""")
                                val browseMatch = browseRegex.find(itStr)
                                val browseId = browseMatch?.groupValues?.get(1) ?: ""

                                val pidRegex = Regex(""""playlistId":\s*"([^"]+)"""")
                                val pidMatch = pidRegex.find(itStr)
                                val pid = pidMatch?.groupValues?.get(1) ?: ""

                                val effectiveAlbumId = when {
                                    browseId.isNotBlank() -> browseId
                                    pid.isNotBlank() -> pid
                                    else -> "album_${kotlin.math.abs(title.hashCode())}"
                                }

                                val thumbObj = itObj.optJSONObject("thumbnail")
                                val thumbs = thumbObj?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                    ?: thumbObj?.optJSONObject("croppedSquareThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                    ?: thumbObj?.optJSONObject("thumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                    ?: thumbObj?.optJSONArray("thumbnails")
                                var thumb = if (thumbs != null && thumbs.length() > 0) {
                                    thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "") ?: ""
                                } else ""
                                thumb = AlbumArtworkResolver.cleanUrl(thumb)

                                var relType = "Album"
                                var year = "2024"
                                val artists = mutableListOf<String>()

                                if (cols.length() > 1) {
                                    val runs1 = cols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                        ?.optJSONObject("text")?.optJSONArray("runs")
                                    if (runs1 != null) {
                                        for (r in 0 until runs1.length()) {
                                            val t = runs1.optJSONObject(r)?.optString("text", "")?.trim() ?: ""
                                            if (t == "•" || t == "," || t == "&" || t.isBlank()) continue
                                            when {
                                                t.equals("Album", ignoreCase = true) ||
                                                t.equals("EP", ignoreCase = true) ||
                                                t.equals("Single", ignoreCase = true) ||
                                                t.equals("Mixtape", ignoreCase = true) -> relType = t
                                                t.matches(Regex("^\\d{4}$")) -> year = t
                                                t.length > 1 -> artists.add(t)
                                            }
                                        }
                                    }
                                }

                                val artistName = if (artists.isNotEmpty()) artists.joinToString(", ") else query
                                val resolvedCover = AlbumArtworkResolver.resolveArtwork(
                                    albumId = effectiveAlbumId,
                                    title = title,
                                    artist = artistName,
                                    primaryUrl = thumb
                                )
                                outList.add(
                                    AlbumItem(
                                        id = effectiveAlbumId,
                                        title = title,
                                        artist = artistName,
                                        coverUrl = resolvedCover.ifBlank { thumb },
                                        year = year,
                                        releaseType = relType
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        if (outList.isNotEmpty()) {
            val seenKeys = HashSet<String>()
            outList.filter { alb ->
                val k = MusicMetadataEngine.normalizeMatchKey(alb.title)
                k.isNotBlank() && seenKeys.add(k)
            }
        } else {
            getAllAlbums().filter {
                it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true)
            }
        }
    }

    suspend fun fetchArtistDiscography(artistName: String): List<AlbumItem> = withContext(Dispatchers.IO) {
        val structured = MusicMetadataEngine.fetchArtistDiscography(artistName)
        val ytAlbums = try {
            searchAlbums(artistName).filter { cand ->
                cand.artist.contains(artistName, ignoreCase = true) ||
                    artistName.contains(cand.artist.split(",").firstOrNull().orEmpty(), ignoreCase = true)
            }
        } catch (_: Exception) {
            emptyList()
        }
        val merged = (ytAlbums + structured)
        val seenKeys = HashSet<String>()
        merged.filter { alb ->
            val k = MusicMetadataEngine.normalizeMatchKey(alb.title)
            k.isNotBlank() && seenKeys.add(k)
        }.sortedWith(
            compareBy<AlbumItem> {
                when {
                    it.releaseType.equals("Album", true) -> 0
                    it.releaseType.equals("EP", true) -> 1
                    it.releaseType.equals("Mixtape", true) -> 2
                    it.releaseType.equals("Soundtrack", true) -> 3
                    it.releaseType.equals("Compilation", true) -> 4
                    else -> 5
                }
            }.thenByDescending { it.year }
        )
    }

    suspend fun getOrFetchAlbumTracks(album: AlbumItem): List<VideoItem> = withContext(Dispatchers.IO) {
        val tracksToReturn = if (album.tracks.isNotEmpty() && !album.id.startsWith("user_album_")) {
            album.tracks
        } else if (album.id.startsWith("itunes_")) {
            val matchingYt = try {
                val ytCands = searchAlbums("${album.title} ${album.artist}".trim()).ifEmpty { searchAlbums(album.title) }
                val mpreb = ytCands.firstOrNull {
                    it.id.startsWith("MPREb_") &&
                        MusicMetadataEngine.normalizeMatchKey(it.title) == MusicMetadataEngine.normalizeMatchKey(album.title)
                }
                if (mpreb != null) YouTubeSyncEngine.fetchAlbumRelease(mpreb.id)?.tracks.orEmpty() else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            MusicMetadataEngine.fetchReleaseByCollectionId(album.id, matchingYt)?.tracks.orEmpty()
                .ifEmpty { matchingYt }
                .ifEmpty { fetchAlbumTracksViaSearch(album) }
        } else if (album.id.startsWith("MPREb_") || album.id.startsWith("OLAK5uy_")) {
            val releaseTracks = YouTubeSyncEngine.fetchAlbumRelease(album.id)?.tracks.orEmpty()
            val plTracks = releaseTracks.ifEmpty { YouTubeSyncEngine.fetchPlaylistVideos(album.id) }
            if (plTracks.isNotEmpty()) {
                plTracks.map {
                    it.copy(
                        album = album.title,
                        artist = if (it.artist.isNotBlank() && it.artist != "YouTube Music") it.artist else album.artist
                    )
                }
            } else {
                fetchAlbumTracksViaSearch(album)
            }
        } else if (album.id.startsWith("PL") || album.id.startsWith("VL")) {
            val plTracks = YouTubeSyncEngine.fetchPlaylistVideos(album.id)
            if (plTracks.isNotEmpty()) {
                plTracks.map {
                    it.copy(
                        album = album.title,
                        artist = if (it.artist.isNotBlank() && it.artist != "YouTube Music") it.artist else album.artist
                    )
                }
            } else {
                fetchAlbumTracksViaSearch(album)
            }
        } else {
            // Curated (album_*) or history stub (user_album_*): resolve full official MPREb_ release first
            val remoteMatches = try {
                searchAlbums("${album.title} ${album.artist}".trim()).ifEmpty { searchAlbums(album.title) }
            } catch (_: Exception) {
                emptyList()
            }
            val canonicalId = remoteMatches.firstOrNull {
                it.id.startsWith("MPREb_") &&
                    (it.title.equals(album.title, ignoreCase = true) ||
                        it.title.contains(album.title, ignoreCase = true) ||
                        album.title.contains(it.title, ignoreCase = true))
            }?.id ?: remoteMatches.firstOrNull { it.id.startsWith("MPREb_") }?.id
            val officialTracks = if (!canonicalId.isNullOrBlank()) {
                YouTubeSyncEngine.fetchAlbumRelease(canonicalId)?.tracks.orEmpty()
            } else emptyList()
            if (officialTracks.size > album.tracks.size) {
                officialTracks
            } else if (album.tracks.isNotEmpty()) {
                album.tracks
            } else {
                fetchAlbumTracksViaSearch(album)
            }
        }

        // Cache resolved album artwork if album was previously missing it
        val resolvedCover = AlbumArtworkResolver.resolveArtwork(
            albumId = album.id,
            title = album.title,
            artist = album.artist,
            primaryUrl = album.coverUrl,
            tracks = tracksToReturn
        )
        if (resolvedCover.isNotBlank()) {
            AlbumArtworkResolver.cacheAlbumArtwork(album.id, album.title, album.artist, resolvedCover)
        }

        tracksToReturn
    }

    private suspend fun fetchAlbumTracksViaSearch(album: AlbumItem): List<VideoItem> {
        val query = "${album.title} ${album.artist} songs"
        val results = YouTubeSyncEngine.searchVideosInnerTube(query, filterToVideos = true).ifEmpty {
            YouTubeSearchEngine.searchVideos(query, isMusicOnly = true)
        }
        return results.map {
            it.copy(
                album = album.title,
                artist = if (it.artist.isNotBlank() && it.artist != "YouTube Music") it.artist else album.artist
            )
        }
    }

    fun toUserPlaylist(album: AlbumItem): UserPlaylist {
        val resolvedCover = AlbumArtworkResolver.resolveArtwork(
            albumId = album.id,
            title = album.title,
            artist = album.artist,
            primaryUrl = album.coverUrl,
            tracks = album.tracks
        )
        return UserPlaylist(
            id = album.id,
            title = album.title,
            description = "${album.releaseType.uppercase()} • ${album.artist} • ${album.year} • ${if (album.trackCount > 0) "${album.trackCount} tracks" else "Full Album"}",
            videos = album.tracks,
            isSystem = false,
            iconType = "album",
            customCoverUrl = resolvedCover.ifBlank { album.coverUrl }
        )
    }

    /**
     * Resolves the real album (or EP / Mixtape / Single release) associated with [track].
     * Never invents an album name from the song title and never returns an artist page.
     * Returns null when authentic album/release information is unavailable.
     */
    suspend fun resolveAlbumForTrack(track: VideoItem): AlbumItem? = withContext(Dispatchers.IO) {
        val rawTitle = (track.originalTitle.ifBlank { track.title }).trim()
        val rawArtist = (track.originalArtist.ifBlank { track.artist }.ifBlank { track.channelName })
            .replace(Regex(" - Topic$", RegexOption.IGNORE_CASE), "")
            .trim()
        val primaryArtist = rawArtist.split(",", "&", "feat.", "ft.", " x ", "|").firstOrNull()?.trim().orEmpty()
        val rawAlbum = track.album.trim()

        fun stripNoiseTitle(s: String): String {
            var out = s
                .replace(Regex("\\([^)]*\\)"), " ")
                .replace(Regex("\\[[^]]*]"), " ")
                .replace(Regex("(?i)\\b(official\\s*(music\\s*)?(video|audio)|lyric(al)?\\s*video|full\\s*(song|video|audio)|audio|visualizer|slowed|reverb|status|hd|4k)\\b"), " ")
                .replace(Regex("(?i)\\b(feat\\.|ft\\.).*$"), " ")
                .trim()
            if (" | " in out) {
                out = out.substringBefore(" | ").trim()
            }
            // Strip "Artist - Song" prefix if present and non-empty after hyphen
            if (" - " in out) {
                val parts = out.split(" - ", limit = 2)
                if (parts.size == 2 && parts[1].trim().length >= 2) {
                    val left = parts[0].trim()
                    if (primaryArtist.isBlank() || left.contains(primaryArtist, ignoreCase = true) || rawArtist.contains(left, ignoreCase = true)) {
                        out = parts[1].trim()
                    }
                }
            }
            return out.replace(Regex("\\s+"), " ").trim()
        }

        val cleanTitle = stripNoiseTitle(rawTitle).ifBlank { rawTitle }
        val isLabelChannel = run {
            val l = primaryArtist.lowercase()
            l.isBlank() || l == "youtube creator" || l == "youtube music" || l == "various artists" ||
                l.contains("t-series") || l.contains("sony music") || l.contains("zee music") ||
                l.contains("speed records") || l.contains("yrf") || l.contains("tips") ||
                l.contains("saregama") || l.contains("desi music") || l.contains("white hill") ||
                l.contains("jass records") || l.contains("geet mp3") || l.endsWith("vevo") ||
                l.contains("records") || l.contains("entertainment") || l.contains("official")
        }
        val effectiveArtistQuery = if (isLabelChannel) "" else primaryArtist
        val hasNamedAlbum = rawAlbum.isNotBlank() &&
            !rawAlbum.equals("Single", ignoreCase = true) &&
            !rawAlbum.equals("Unknown", ignoreCase = true) &&
            !rawAlbum.equals("Unknown Album", ignoreCase = true) &&
            !rawAlbum.equals("YouTube Music", ignoreCase = true)

        fun normalizeKey(s: String): String = stripNoiseTitle(s).lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097f]"), "")

        fun isMultiTrackAlbum(alb: AlbumItem): Boolean {
            return alb.tracks.size > 1 ||
                (!alb.releaseType.equals("Single", ignoreCase = true) && alb.trackCount != 1)
        }

        fun artistOverlaps(alb: AlbumItem, fetchedTracks: List<VideoItem>): Boolean {
            if (isLabelChannel) return true
            val trackArtists = listOf(rawArtist, primaryArtist)
                .flatMap { it.lowercase().split(Regex("[^a-z0-9\\u0900-\\u097f]+")) }
                .filter { it.length >= 2 }
                .toSet()
            if (trackArtists.isEmpty()) return true
            val pool = buildList {
                add(alb.artist)
                fetchedTracks.forEach { add(it.artist); add(it.channelName) }
            }
            return pool.any { cand ->
                val lower = cand.lowercase()
                lower.contains(primaryArtist, ignoreCase = true) ||
                    rawArtist.contains(cand, ignoreCase = true) ||
                    trackArtists.any { tok -> lower.contains(tok) }
            }
        }

        fun albumContainsSong(alb: AlbumItem, fetchedTracks: List<VideoItem>, targetKey: String): Boolean {
            if (fetchedTracks.any { it.id == track.id }) return true
            if (targetKey.isBlank()) return false
            val titleMatch = fetchedTracks.firstOrNull { candTrack ->
                val ck = normalizeKey(candTrack.title)
                ck == targetKey || (ck.length >= 6 && targetKey.length >= 6 &&
                    kotlin.math.min(ck.length, targetKey.length).toFloat() / kotlin.math.max(ck.length, targetKey.length).toFloat() >= 0.72f &&
                    (ck.contains(targetKey) || targetKey.contains(ck)))
            } ?: return false
            return artistOverlaps(alb, listOf(titleMatch))
        }

        val targetTitleKey = normalizeKey(cleanTitle)
        val localAlbums = getAllAlbums()
        var fallbackSingle: AlbumItem? = null
        var offlineStubFallback: AlbumItem? = null

        // 1. Check ONLY curated non-stub local albums (never short-circuit on partial user_album_ history groups)
        val localCuratedByTrack = localAlbums.find { alb -> !alb.id.startsWith("user_album_") && alb.tracks.any { it.id == track.id } }
        if (localCuratedByTrack != null) {
            val fetchedTracks = getOrFetchAlbumTracks(localCuratedByTrack)
            val populated = localCuratedByTrack.copy(
                tracks = fetchedTracks,
                trackCount = fetchedTracks.size.takeIf { it > 0 } ?: localCuratedByTrack.trackCount
            )
            if (isMultiTrackAlbum(populated)) {
                return@withContext populated
            }
        }
        val userStubByTrack = localAlbums.find { alb -> alb.id.startsWith("user_album_") && alb.tracks.any { it.id == track.id } }
        if (userStubByTrack != null) {
            offlineStubFallback = userStubByTrack
        }

        // 1b. Structured metadata check (iTunes Search/Lookup) - prevents singles or noisy YT titles
        //     from hiding the canonical EP / Album / Soundtrack / Compilation.
        val structuredMeta = try {
            MusicMetadataEngine.resolveStructuredMetadata(track)
        } catch (_: Exception) {
            null
        }
        if (structuredMeta != null) {
            val ytExisting = buildList {
                if (track.id.length == 11) {
                    add(track.copy(title = structuredMeta.trackTitle, originalTitle = structuredMeta.trackTitle))
                }
            }
            if (structuredMeta.trackCount > 1 || !structuredMeta.releaseType.equals("Single", ignoreCase = true)) {
                val remoteAlbumMatch = try {
                    searchAlbums("${structuredMeta.albumTitle} ${structuredMeta.primaryArtist}".trim())
                        .firstOrNull { cand ->
                            cand.id.startsWith("MPREb_") &&
                                MusicMetadataEngine.normalizeMatchKey(cand.title) == MusicMetadataEngine.normalizeMatchKey(structuredMeta.albumTitle)
                        }
                } catch (_: Exception) {
                    null
                }
                val ytReleaseTracks = if (remoteAlbumMatch != null) {
                    try {
                        YouTubeSyncEngine.fetchAlbumRelease(remoteAlbumMatch.id)?.tracks.orEmpty()
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else emptyList()

                val fullStructuredAlbum = MusicMetadataEngine.fetchReleaseByCollectionId(
                    collectionId = structuredMeta.collectionId,
                    existingTracks = (ytReleaseTracks + ytExisting).distinctBy { it.id }
                )
                if (fullStructuredAlbum != null && isMultiTrackAlbum(fullStructuredAlbum)) {
                    val bestCover = fullStructuredAlbum.coverUrl.ifBlank { remoteAlbumMatch?.coverUrl.orEmpty() }
                    return@withContext fullStructuredAlbum.copy(
                        coverUrl = bestCover,
                        releaseType = structuredMeta.releaseType
                    )
                }
            } else if (fallbackSingle == null) {
                // Genuine verified Single release: retain as Single fallback so unrelated albums never hijack it
                fallbackSingle = MusicMetadataEngine.fetchReleaseByCollectionId(
                    collectionId = structuredMeta.collectionId,
                    existingTracks = ytExisting
                )?.copy(releaseType = "Single")
            }
        }

        // 2. Query YouTube Music /next endpoint directly for this track's canonical MPREb_ album ID
        if (track.id.length == 11) {
            val innerTubeAlbum = try {
                YouTubeSyncEngine.resolveTrackAlbumFromInnerTube(track.id)
            } catch (_: Exception) {
                null
            }
            if (innerTubeAlbum != null && innerTubeAlbum.title.isNotBlank() && innerTubeAlbum.tracks.isNotEmpty()) {
                val populated = innerTubeAlbum.copy(trackCount = innerTubeAlbum.tracks.size)
                if (albumContainsSong(populated, populated.tracks, targetTitleKey)) {
                    if (isMultiTrackAlbum(populated)) {
                        return@withContext populated
                    }
                    fallbackSingle = populated
                }
            }
        }

        // 3. Explicit named album lookup (when track already carries a real album title)
        if (hasNamedAlbum) {
            val albumKey = normalizeKey(rawAlbum)
            val remoteMatches = searchAlbums("$rawAlbum $effectiveArtistQuery".trim())
                .ifEmpty { searchAlbums(rawAlbum) }
                .sortedBy { it.releaseType.equals("Single", ignoreCase = true) }
            val bestNamed = remoteMatches.firstOrNull { cand ->
                normalizeKey(cand.title) == albumKey &&
                    (isLabelChannel || cand.artist.contains(primaryArtist, ignoreCase = true) || rawArtist.contains(cand.artist, ignoreCase = true))
            } ?: remoteMatches.firstOrNull { cand ->
                normalizeKey(cand.title) == albumKey
            }

            if (bestNamed != null) {
                val fetchedTracks = getOrFetchAlbumTracks(bestNamed)
                if (fetchedTracks.isNotEmpty() && albumContainsSong(bestNamed, fetchedTracks, targetTitleKey)) {
                    val populated = bestNamed.copy(
                        tracks = fetchedTracks,
                        trackCount = fetchedTracks.size
                    )
                    if (isMultiTrackAlbum(populated)) {
                        return@withContext populated
                    }
                    if (fallbackSingle == null) fallbackSingle = populated
                }
            }

            val localCuratedByName = localAlbums.find { alb ->
                !alb.id.startsWith("user_album_") &&
                    (normalizeKey(alb.title) == albumKey ||
                        (alb.title.equals(rawAlbum, ignoreCase = true) &&
                            (isLabelChannel || alb.artist.contains(primaryArtist, ignoreCase = true))))
            }
            if (localCuratedByName != null) {
                val fetchedTracks = getOrFetchAlbumTracks(localCuratedByName)
                if (fetchedTracks.isEmpty() || albumContainsSong(localCuratedByName, fetchedTracks, targetTitleKey)) {
                    return@withContext localCuratedByName.copy(
                        tracks = fetchedTracks,
                        trackCount = fetchedTracks.size.takeIf { it > 0 } ?: localCuratedByName.trackCount
                    )
                }
            }
        }

        // 4. YouTube Music Songs search -> resolve linked canonical MPREb_ albums for Music Video / upload / Single IDs
        val query = listOf(cleanTitle, effectiveArtistQuery).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isNotBlank()) {
            var songAlbumIds = try {
                YouTubeSyncEngine.searchSongAlbumBrowseIds(query)
            } catch (_: Exception) {
                emptyList()
            }
            if (songAlbumIds.isEmpty() && cleanTitle != query) {
                songAlbumIds = try {
                    YouTubeSyncEngine.searchSongAlbumBrowseIds(cleanTitle)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            for (bid in songAlbumIds.take(4)) {
                val rel = try {
                    YouTubeSyncEngine.fetchAlbumRelease(bid)
                } catch (_: Exception) {
                    null
                } ?: continue
                if (!albumContainsSong(rel, rel.tracks, targetTitleKey)) continue
                if (isMultiTrackAlbum(rel)) {
                    return@withContext rel
                }
                if (fallbackSingle == null) fallbackSingle = rel
            }

            // 5. YouTube Music Albums search (prioritize multi-track Albums/EPs/Mixtapes before Singles)
            val remoteCandidates = try {
                searchAlbums(query).ifEmpty { searchAlbums(cleanTitle) }
            } catch (_: Exception) {
                emptyList()
            }

            val multiTrackFirst = remoteCandidates.sortedBy { it.releaseType.equals("Single", ignoreCase = true) }
            for (candidate in multiTrackFirst.take(5)) {
                val fetchedTracks = try {
                    getOrFetchAlbumTracks(candidate)
                } catch (_: Exception) {
                    emptyList()
                }
                val containsTrack = fetchedTracks.isNotEmpty() && albumContainsSong(candidate, fetchedTracks, targetTitleKey)
                val isExplicitSingleMatch = candidate.releaseType.equals("Single", ignoreCase = true) &&
                    targetTitleKey.isNotBlank() &&
                    normalizeKey(candidate.title) == targetTitleKey &&
                    artistOverlaps(candidate, fetchedTracks)

                if (containsTrack || isExplicitSingleMatch) {
                    val finalTracks = fetchedTracks.ifEmpty { listOf(track.copy(album = candidate.title)) }
                    val populated = candidate.copy(
                        tracks = finalTracks,
                        trackCount = finalTracks.size.takeIf { it > 0 } ?: candidate.trackCount
                    )
                    if (isMultiTrackAlbum(populated)) {
                        return@withContext populated
                    }
                    if (fallbackSingle == null) fallbackSingle = populated
                }
            }
        }

        // 6. Return Single release (or offline stub) only if no full multi-track Album/EP/Mixtape exists
        fallbackSingle ?: offlineStubFallback
    }
}
