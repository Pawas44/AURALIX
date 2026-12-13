package com.auralix.app.recommendation

import android.content.Context
import com.auralix.app.data.MusicContentClassifier
import com.auralix.app.data.UserDataRepository
import com.auralix.app.data.VideoRepository
import com.auralix.app.data.YouTubeSearchEngine
import com.auralix.app.data.YouTubeSyncEngine
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class SongMixShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<VideoItem>
)

data class SmartHomeFeed(
    val madeForYou: List<VideoItem> = emptyList(),
    val recommendedForYou: List<VideoItem> = emptyList(),
    val discoverWeekly: List<VideoItem> = emptyList(),
    val dailyMixes: List<DailyMix> = emptyList(),
    val songMixShelves: List<SongMixShelf> = emptyList(),
    val becauseYouListenedTo: Pair<String, List<VideoItem>>? = null,
    val yourFavouriteGenres: List<Pair<String, List<VideoItem>>> = emptyList(),
    val continueListening: List<VideoItem> = emptyList(),
    val yourMostPlayed: List<VideoItem> = emptyList(),
    val recentlyDiscovered: List<VideoItem> = emptyList(),
    val hiddenGems: List<VideoItem> = emptyList(),
    val trendingInFavouriteGenres: List<VideoItem> = emptyList(),
    val similarToPlaylist: List<VideoItem> = emptyList(),
    val moodRecommendations: List<VideoItem> = emptyList(),
    val communityPlaylists: List<com.auralix.app.model.UserPlaylist> = emptyList(),
    val isLoading: Boolean = false
)

object RecommendationEngine {

    private val _feedState = MutableStateFlow(SmartHomeFeed())
    val feedState: StateFlow<SmartHomeFeed> = _feedState.asStateFlow()

    private var isInitialized = false

    @Volatile
    private var hasCompletedInitialHomeLoad = false

    @Volatile
    private var lastLoadedAccountKey: String? = null

    fun needsInitialHomeLoad(accountKey: String): Boolean {
        return !hasCompletedInitialHomeLoad || lastLoadedAccountKey != accountKey
    }

    fun markInitialHomeLoaded(accountKey: String) {
        hasCompletedInitialHomeLoad = true
        lastLoadedAccountKey = accountKey
    }

    fun init(context: Context) {
        if (isInitialized) return
        isInitialized = true
        UserTasteProfile.get().init(context)
        DiscoverWeeklyGenerator.init(context)
    }

    /**
     * Interleaves primary and secondary track lists evenly so when both Google (YT Music)
     * and Spotify are connected, recommendations blend both ecosystems smoothly.
     */
    fun mixTracks(primary: List<VideoItem>, secondary: List<VideoItem>): List<VideoItem> {
        if (primary.isEmpty()) return secondary
        if (secondary.isEmpty()) return primary
        val out = mutableListOf<VideoItem>()
        val maxLen = maxOf(primary.size, secondary.size)
        for (i in 0 until maxLen) {
            if (i < primary.size) out.add(primary[i])
            if (i < secondary.size) out.add(secondary[i])
        }
        return out
    }

    /**
     * Re-generates all personalized smart home sections asynchronously.
     * - Google signed in only: YT Music recommendations only
     * - Spotify connected only: Spotify recommendations mixed with Spotify playlist/radio seeds
     * - Both connected: mixes YT Music and Spotify recommendations evenly
     */
    suspend fun refreshHomeFeed(selectedMood: String? = null, forceRefresh: Boolean = false): SmartHomeFeed =
        withContext(Dispatchers.IO) {
            _feedState.value = _feedState.value.copy(isLoading = true)

            if (forceRefresh) {
                RecommendationCache.invalidate()
            }

            val profile = UserTasteProfile.get()
            val userHistory = MusicContentClassifier.filterMusicOnly(UserDataRepository.history.value)
            val userPlaylists = UserDataRepository.playlists.value
            val isGoogleSignedIn = com.auralix.app.data.AccountRepository.isSignedIn || YouTubeSyncEngine.hasAuthCookies()
            val isSpotifyConnected = com.auralix.app.data.SpotifyConnectEngine.isConnected.value

            val spotifyTaste = if (isSpotifyConnected) {
                MusicContentClassifier.filterMusicOnly(com.auralix.app.data.SpotifyConnectEngine.spotifyTasteTracks.value)
            } else {
                emptyList()
            }
            val spotifyPlaylistTracks = if (isSpotifyConnected) {
                MusicContentClassifier.filterMusicOnly(
                    userPlaylists.filter { it.id.startsWith("spotify_") || it.iconType == "spotify" }.flatMap { it.videos }
                )
            } else {
                emptyList()
            }
            val ytOnlyPlaylists = userPlaylists.filter {
                !it.id.startsWith("spotify_") && it.iconType != "spotify" && MusicContentClassifier.isMusicPlaylist(it)
            }
            val rawLikedPlaylist = userPlaylists.find { it.id == "liked_videos" }?.videos ?: emptyList()
            val likedPlaylist = MusicContentClassifier.filterMusicOnly(rawLikedPlaylist)
            val ytPlaylistTracks = MusicContentClassifier.filterMusicOnly(ytOnlyPlaylists.flatMap { it.videos })

            val filterRecentHistory = com.auralix.app.data.AppSettingsRepository.dontRepeatSuggestions.value
            val recentPlayedIds = if (filterRecentHistory) userHistory.take(40).map { it.id }.toSet() else emptySet()

            // 1. Dynamically explore and fetch NEW songs matching user taste from YouTube Music
            val dynamicDiscoveryTracks = mutableListOf<VideoItem>()
            val topArtists: List<String> = if (isSpotifyConnected && !isGoogleSignedIn) {
                (spotifyTaste + spotifyPlaylistTracks)
                    .mapNotNull { it.artist.split(",").firstOrNull()?.trim()?.takeIf { a -> a.isNotBlank() } }
                    .distinct()
                    .take(4)
            } else {
                profile.getTopArtists(limit = 4).map { it.artistName }.filter { it.isNotBlank() }
            }
            val seedSource = if (isSpotifyConnected && !isGoogleSignedIn) {
                spotifyTaste + spotifyPlaylistTracks + userHistory
            } else {
                likedPlaylist + userHistory
            }
            val seedTracks = seedSource.filter { it.id.length == 11 }.take(3)

            // 0ms Instant Seeded Mix Shelves: show Song Mixes immediately before network radio calls complete
            if (_feedState.value.songMixShelves.isEmpty()) {
                val instantLocalPool = MusicContentClassifier.filterMusicOnly(
                    seedSource +
                        spotifyTaste +
                        ytPlaylistTracks +
                        YouTubeSyncEngine.musicFeed.value.trendingCharts +
                        VideoRepository.getMusicTracks()
                ).distinctBy { it.id }
                val usedInstant = mutableSetOf<String>()
                fun instantPick(src: List<VideoItem>): List<VideoItem> {
                    val out = mutableListOf<VideoItem>()
                    for (t in (src + instantLocalPool)) {
                        if (out.size >= 4) break
                        val key = "${com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(t.title)}:::${com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(t.artist.ifBlank { t.channelName })}"
                        if (key.length > 3 && usedInstant.add(key)) out.add(t)
                    }
                    return out
                }
                val instantShelves = listOf(
                    SongMixShelf("mix_recommended", "Recommended for You", "Tailored to your taste", instantPick(likedPlaylist + userHistory)),
                    SongMixShelf("mix_listening", "Based on Your Listening", "Inspired by your recent plays", instantPick(userHistory)),
                    SongMixShelf("mix_popular", "Popular Right Now", "Top charts & trending tracks", instantPick(YouTubeSyncEngine.musicFeed.value.trendingCharts + VideoRepository.getMusicTracks())),
                    SongMixShelf("mix_discover", "Discover New Music", "Fresh releases & similar artists", instantPick(VideoRepository.getMusicTracks().shuffled())),
                    SongMixShelf("mix_daily", "Your Daily Mix", "Mixed for non-stop listening", instantPick(spotifyTaste + ytPlaylistTracks + VideoRepository.getMusicTracks()))
                ).filter { it.tracks.isNotEmpty() }
                if (instantShelves.isNotEmpty()) {
                    _feedState.value = _feedState.value.copy(songMixShelves = instantShelves, isLoading = false)
                }
            }

            // Parallelize Song Radio + Top Artist queries cleanly to minimize startup network wait
            coroutineScope {
                val radioJobs = seedTracks.map { st ->
                    async {
                        try { YouTubeSearchEngine.getSongRadio(st.id) } catch (_: Exception) { emptyList() }
                    }
                }
                val artistJobs = topArtists.map { artist ->
                    async {
                        try { YouTubeSyncEngine.searchMusicVideosInnerTube("$artist songs").take(8) } catch (_: Exception) { emptyList() }
                    }
                }
                (radioJobs + artistJobs).awaitAll().forEach { batch ->
                    if (batch.isNotEmpty()) dynamicDiscoveryTracks.addAll(batch)
                }
            }

            // C. If selectedMood is present, fetch fresh songs for that mood!
            if (!selectedMood.isNullOrBlank()) {
                try {
                    val moodTracks = YouTubeSyncEngine.searchMusicVideosInnerTube("$selectedMood music")
                    if (moodTracks.isNotEmpty()) {
                        dynamicDiscoveryTracks.addAll(moodTracks.take(12))
                    }
                } catch (e: Exception) {}
            }

            // Collect candidate pool strictly following Google / Spotify connection mode + Music Classifier isolation
            val syncFeed = YouTubeSyncEngine.musicFeed.value
            val verifiedDiscovery = MusicContentClassifier.filterMusicOnly(dynamicDiscoveryTracks)
            val ytMusicPool = MusicContentClassifier.filterMusicOnly(
                verifiedDiscovery +
                syncFeed.quickPicks +
                syncFeed.listenAgain +
                syncFeed.recommendedVideos +
                syncFeed.trendingCharts +
                ytPlaylistTracks +
                userHistory +
                likedPlaylist +
                VideoRepository.getMusicTracks()
            ).filter { !it.album.equals("Spotify", ignoreCase = true) && !it.views.equals("Spotify", ignoreCase = true) }

            val combinedRawPool = when {
                isGoogleSignedIn && !isSpotifyConnected -> {
                    // Google signed in only: strictly YouTube Music recommendations
                    ytMusicPool
                }
                isSpotifyConnected && !isGoogleSignedIn -> {
                    // Spotify connected only: Spotify taste + Spotify playlists + matching song radio
                    mixTracks(spotifyTaste + spotifyPlaylistTracks, verifiedDiscovery) + userHistory + VideoRepository.getMusicTracks()
                }
                isGoogleSignedIn && isSpotifyConnected -> {
                    // Both Google & Spotify connected: mix both evenly
                    mixTracks(ytMusicPool, spotifyTaste + spotifyPlaylistTracks)
                }
                else -> {
                    ytMusicPool
                }
            }

            val rawCandidatePool = MusicContentClassifier.filterMusicOnly(combinedRawPool).filter { it.id !in recentPlayedIds }
            val candidatePool = SongDeduplicationEngine.deduplicate(rawCandidatePool)

            // Deduplication tracker across all smart sections (both Video ID & Canonical Song Identity)
            val placedTrackIds = mutableSetOf<String>()
            val placedCanonicalKeys = mutableSetOf<String>()

            // 1. Made For You / Selected Mood Mix (Blend familiar favorites + new exploration gems)
            val scoredMadeForYou = if (!selectedMood.isNullOrBlank()) {
                val moodCandidates = candidatePool.filter {
                    it.mood.equals(selectedMood, ignoreCase = true) ||
                    it.category.equals(selectedMood, ignoreCase = true)
                }
                val candidatesToUse = if (moodCandidates.isNotEmpty()) moodCandidates else candidatePool
                val pool = if (forceRefresh) candidatesToUse.shuffled() else candidatesToUse
                SongDeduplicationEngine.deduplicateAndFill(
                    primaryTracks = pool.filter { it.id !in placedTrackIds },
                    candidatePool = candidatePool,
                    targetCount = 16,
                    excludedKeys = placedCanonicalKeys
                )
            } else {
                val pool = if (forceRefresh) candidatePool.shuffled() else candidatePool
                val rankedTracks = RecommendationRanker.rank(
                    candidates = pool,
                    recentHistory = userHistory.take(15),
                    likedTracks = likedPlaylist,
                    discoveryFactor = if (forceRefresh) 0.55 else 0.40,
                    maxPerArtist = 2
                ).map { it.track }.filter { it.id !in placedTrackIds }
                SongDeduplicationEngine.deduplicateAndFill(
                    primaryTracks = rankedTracks,
                    candidatePool = candidatePool,
                    targetCount = 16,
                    excludedKeys = placedCanonicalKeys
                )
            }
            placedTrackIds.addAll(scoredMadeForYou.map { it.id })
            placedCanonicalKeys.addAll(scoredMadeForYou.map { SongDeduplicationEngine.getCanonicalIdentity(it).canonicalKey })

            // 2. Discover Weekly (~30 tracks, ~40% familiar / ~60% discovery, 7-day cache)
            val discoverWeeklyTracks = DiscoverWeeklyGenerator.getOrGenerateDiscoverWeekly(
                candidatePool = candidatePool,
                forceRefresh = forceRefresh
            )

            // 3. Daily Mixes (Mix 1 to Mix 5)
            val dailyMixes = DailyMixGenerator.generateDailyMixes(candidatePool)

            // 4. Because You Listened To... (Contextual seed from user history)
            val seedTrack = userHistory.firstOrNull { it.isMusicTrack } ?: userHistory.firstOrNull()
            var becauseYouListenedPair: Pair<String, List<VideoItem>>? = null
            if (seedTrack != null) {
                val seedArtist = profile.extractArtist(seedTrack).ifBlank { seedTrack.title }
                val similar = candidatePool.filter { track ->
                    track.id != seedTrack.id &&
                    track.id !in placedTrackIds &&
                    SongSimilarityEngine.computeSimilarity(seedTrack, track) > 0.40
                }.take(10)
                if (similar.isNotEmpty()) {
                    becauseYouListenedPair = Pair(seedArtist, similar)
                    placedTrackIds.addAll(similar.map { it.id })
                }
            }

            // 5. Your Favourite Genres
            val topGenres = profile.getTopGenres(limit = 3)
            val genreSections = mutableListOf<Pair<String, List<VideoItem>>>()
            for (ga in topGenres) {
                val genreTracks = candidatePool.filter { track ->
                    track.id !in placedTrackIds &&
                    profile.extractGenre(track).contains(ga.genre, ignoreCase = true)
                }.take(8)
                if (genreTracks.isNotEmpty()) {
                    genreSections.add(Pair(ga.genre, genreTracks))
                    placedTrackIds.addAll(genreTracks.map { it.id })
                }
            }

            // 6. Continue Listening (Recently played tracks)
            val continueListening = userHistory.filter { it.id !in placedTrackIds }.take(10)
            placedTrackIds.addAll(continueListening.map { it.id })

            // 7. Your Most Played
            val mostPlayed = userHistory.groupBy { it.id }
                .mapValues { it.value.size }
                .toList()
                .sortedByDescending { it.second }
                .mapNotNull { entry -> userHistory.find { it.id == entry.first } }
                .filter { it.id !in placedTrackIds }
                .take(10)
            placedTrackIds.addAll(mostPlayed.map { it.id })

            // 8. Recently Discovered (Tracks by fresh/new artists)
            val familiarArtists = profile.getTopArtists(limit = 5).map { it.artistName.lowercase() }.toSet()
            val recentlyDiscovered = candidatePool.filter { track ->
                val art = profile.extractArtist(track).lowercase()
                art.isNotBlank() && art !in familiarArtists && track.id !in placedTrackIds
            }.take(10)
            placedTrackIds.addAll(recentlyDiscovered.map { it.id })

            // 9. Hidden Gems (High discovery potential)
            val hiddenGems = candidatePool.filter { track ->
                track.id !in placedTrackIds &&
                !profile.isTrackHidden(track.id) &&
                (track.views.contains("K", ignoreCase = true) || !track.views.contains("M", ignoreCase = true))
            }.shuffled().take(10)
            placedTrackIds.addAll(hiddenGems.map { it.id })

            // 10. Trending In Your Favourite Genres
            val primaryGenre = topGenres.firstOrNull()?.genre ?: "Pop"
            val trendingInGenre = candidatePool.filter { track ->
                track.id !in placedTrackIds &&
                profile.extractGenre(track).contains(primaryGenre, ignoreCase = true)
            }.take(10)
            placedTrackIds.addAll(trendingInGenre.map { it.id })

            // 11. Similar To Your Playlist
            val playlistSeed = likedPlaylist.firstOrNull()
            val similarToPlaylist = if (playlistSeed != null) {
                candidatePool.filter { track ->
                    track.id !in placedTrackIds &&
                    track.id != playlistSeed.id &&
                    SongSimilarityEngine.computeSimilarity(playlistSeed, track) > 0.35
                }.take(10)
            } else {
                emptyList()
            }
            placedTrackIds.addAll(similarToPlaylist.map { it.id })

            // 12. Mood-based recommendations
            val targetMood = selectedMood?.ifBlank { null } ?: "Energize"
            val rawMoodTracks = candidatePool.filter { track ->
                track.id !in placedTrackIds &&
                (track.mood.equals(targetMood, ignoreCase = true) ||
                 track.category.equals(targetMood, ignoreCase = true))
            }
            val moodTracks = if (forceRefresh) rawMoodTracks.shuffled().take(10) else rawMoodTracks.take(10)

            // Recommended for you (Fall-through / high ranking general)
            val remainingCandidates = candidatePool.filter { it.id !in placedTrackIds }
            val poolToRank = if (forceRefresh) remainingCandidates.shuffled() else remainingCandidates
            val recommendedForYou = RecommendationRanker.rank(
                candidates = poolToRank,
                recentHistory = userHistory,
                likedTracks = likedPlaylist,
                discoveryFactor = if (forceRefresh) 0.45 else 0.30,
                maxPerArtist = 2
            ).map { it.track }.take(12)

            val cleanMadeForYou = SongDeduplicationEngine.ensureNoConsecutiveDuplicates(
                if (scoredMadeForYou.isNotEmpty()) scoredMadeForYou
                else SongDeduplicationEngine.deduplicateAndFill(candidatePool, candidatePool, 10, placedCanonicalKeys)
            )

            val cleanRecommended = SongDeduplicationEngine.ensureNoConsecutiveDuplicates(
                if (recommendedForYou.isNotEmpty()) recommendedForYou
                else SongDeduplicationEngine.deduplicateAndFill(candidatePool.shuffled(), candidatePool, 10, placedCanonicalKeys)
            )

            // 13. SONG MIXES — 5+ horizontally swipeable vertical mixes (exactly 4 distinct songs per mix)
            val shelfUsedKeys = mutableSetOf<String>()
            fun buildMixRow(sources: List<VideoItem>, minTarget: Int = 4, maxItems: Int = 4): List<VideoItem> {
                val picked = mutableListOf<VideoItem>()
                val combinedPool = (sources + candidatePool + VideoRepository.getMusicTracks()).distinctBy { it.id }
                for (item in combinedPool) {
                    if (picked.size >= maxItems) break
                    if (profile.isTrackHidden(item.id) || item.id.startsWith("channel_")) continue
                    val key = "${com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(item.title)}:::${com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(item.artist.ifBlank { item.channelName })}"
                    if (key.length > 3 && shelfUsedKeys.add(key)) {
                        picked.add(item)
                    }
                }
                if (picked.size < minTarget) {
                    for (fb in VideoRepository.getMusicTracks()) {
                        if (picked.size >= minTarget) break
                        if (picked.none { it.id == fb.id }) picked.add(fb)
                    }
                }
                return picked
            }

            val listeningSources = buildList {
                becauseYouListenedPair?.second?.let { addAll(it) }
                addAll(mostPlayed)
                addAll(continueListening)
                addAll(dynamicDiscoveryTracks.drop(4))
            }
            val popularSources = buildList {
                addAll(YouTubeSyncEngine.musicFeed.value.trendingCharts)
                addAll(trendingInGenre)
                addAll(VideoRepository.getMusicTracks().shuffled())
            }
            val discoverSources = buildList {
                addAll(discoverWeeklyTracks)
                addAll(hiddenGems)
                addAll(recentlyDiscovered)
            }
            val dailyMixSources = buildList {
                dailyMixes.forEach { addAll(it.tracks) }
                addAll(likedPlaylist)
                addAll(spotifyTaste)
                addAll(genreSections.flatMap { it.second })
            }

            val songMixShelves = listOf(
                SongMixShelf(
                    id = "mix_recommended",
                    title = "Recommended for You",
                    subtitle = "Tailored to your taste",
                    tracks = buildMixRow(cleanRecommended + cleanMadeForYou)
                ),
                SongMixShelf(
                    id = "mix_listening",
                    title = "Based on Your Listening",
                    subtitle = becauseYouListenedPair?.first?.let { "Inspired by $it" } ?: "Inspired by your recent plays",
                    tracks = buildMixRow(listeningSources)
                ),
                SongMixShelf(
                    id = "mix_popular",
                    title = "Popular Right Now",
                    subtitle = "Top charts & trending tracks",
                    tracks = buildMixRow(popularSources)
                ),
                SongMixShelf(
                    id = "mix_discover",
                    title = "Discover New Music",
                    subtitle = "Fresh releases & similar artists",
                    tracks = buildMixRow(discoverSources)
                ),
                SongMixShelf(
                    id = "mix_daily",
                    title = "Your Daily Mix",
                    subtitle = "Mixed for non-stop listening",
                    tracks = buildMixRow(dailyMixSources)
                )
            )

            // 14. TRENDING COMMUNITY PLAYLISTS (YT Music Community + Spotify + Audio-Verified Curated Mixes)
            val fetchedYtCommunity = try {
                YouTubeSyncEngine.fetchTrendingCommunityPlaylists()
            } catch (_: Exception) {
                emptyList()
            }
            val spotifyCommunity = if (isSpotifyConnected) {
                userPlaylists.filter {
                    (it.id.startsWith("spotify_") || it.iconType == "spotify") && it.videos.isNotEmpty()
                }.map { pl ->
                    val audioTracks = MusicContentClassifier.filterPlayableAudioTracksOnly(pl.videos)
                    pl.copy(
                        description = if (pl.description.isNotBlank()) pl.description else "Spotify • ${audioTracks.size} songs",
                        videos = audioTracks
                    )
                }.filter { it.videos.size >= 2 }
            } else emptyList()

            val fallbackPoolAudio = MusicContentClassifier.filterPlayableAudioTracksOnly(
                (syncFeed.trendingCharts + cleanMadeForYou + popularSources + VideoRepository.getMusicTracks()).distinctBy { it.id }
            )
            val curatedTrendingTracks = MusicContentClassifier.filterPlayableAudioTracksOnly(
                (syncFeed.trendingCharts + cleanMadeForYou + fallbackPoolAudio).distinctBy { it.id }
            ).take(20)
            val curatedViralTracks = MusicContentClassifier.filterPlayableAudioTracksOnly(
                (popularSources + discoverWeeklyTracks + fallbackPoolAudio).distinctBy { it.id }
            ).take(20)
            val curatedChillTracks = MusicContentClassifier.filterPlayableAudioTracksOnly(
                (hiddenGems + recentlyDiscovered + fallbackPoolAudio.reversed()).distinctBy { it.id }
            ).take(20)

            val curatedFallbackCommunity = listOf(
                com.auralix.app.model.UserPlaylist(
                    id = "community_trending_global",
                    title = "Trending Community Hits",
                    description = "YouTube & Community • ${curatedTrendingTracks.size} songs",
                    videos = curatedTrendingTracks,
                    iconType = "music_playlist"
                ),
                com.auralix.app.model.UserPlaylist(
                    id = "community_viral_mix",
                    title = "Viral & Most Played",
                    description = "AURALIX Community • ${curatedViralTracks.size} songs",
                    videos = curatedViralTracks,
                    iconType = "music_playlist"
                ),
                com.auralix.app.model.UserPlaylist(
                    id = "community_late_night",
                    title = "Late Night Chill Mix",
                    description = "Community Pick • ${curatedChillTracks.size} songs",
                    videos = curatedChillTracks,
                    iconType = "music_playlist"
                )
            ).filter { it.videos.size >= 2 }

            val combinedCommunity = (fetchedYtCommunity + spotifyCommunity + curatedFallbackCommunity)
                .distinctBy { it.id }
                .map { pl ->
                    pl.copy(videos = MusicContentClassifier.filterPlayableAudioTracksOnly(pl.videos))
                }
                .filter { it.videos.size >= 2 }
                .take(6)

            val finalFeed = SmartHomeFeed(
                madeForYou = cleanMadeForYou,
                recommendedForYou = cleanRecommended,
                discoverWeekly = discoverWeeklyTracks,
                dailyMixes = dailyMixes,
                songMixShelves = songMixShelves,
                becauseYouListenedTo = becauseYouListenedPair,
                yourFavouriteGenres = genreSections,
                continueListening = continueListening,
                yourMostPlayed = mostPlayed,
                recentlyDiscovered = recentlyDiscovered,
                hiddenGems = hiddenGems,
                trendingInFavouriteGenres = trendingInGenre,
                similarToPlaylist = similarToPlaylist,
                moodRecommendations = moodTracks,
                communityPlaylists = combinedCommunity,
                isLoading = false
            )

            _feedState.value = finalFeed
            hasCompletedInitialHomeLoad = true
            finalFeed
        }

    /**
     * Re-ranks search results using the listener's taste profile, liked songs, library artists,
     * and genre affinity while keeping exact query hits locked at the top.
     */
    fun tuneSearchResultsForUser(
        query: String,
        rawResults: List<VideoItem>,
        isMusicOnly: Boolean
    ): List<VideoItem> {
        if (rawResults.size <= 1) return rawResults

        val profile = UserTasteProfile.get()
        val topArtists = profile.getTopArtists(limit = 10)
        val topArtistWeights = topArtists.mapIndexed { idx, a ->
            a.artistName.lowercase().trim() to (1.0f - idx * 0.08f).coerceAtLeast(0.25f)
        }
        val topGenres = profile.getTopGenres(limit = 5).map { it.genre.lowercase().trim() }.filter { it.isNotBlank() }

        val rawLiked = UserDataRepository.playlists.value.find { it.id == "liked_videos" }?.videos.orEmpty()
        val rawHistory = UserDataRepository.history.value
        val likedPlaylist = if (isMusicOnly) MusicContentClassifier.filterMusicOnly(rawLiked) else rawLiked
        val relevantHistory = if (isMusicOnly) MusicContentClassifier.filterMusicOnly(rawHistory) else rawHistory
        val likedIds = likedPlaylist.map { it.id }.toSet()
        val historyIds = relevantHistory.map { it.id }.toSet()
        val libraryArtists = (likedPlaylist + relevantHistory.take(30))
            .map { profile.extractArtist(it).lowercase().trim() }
            .filter { it.isNotBlank() && it != "youtube music" && it != "youtube creator" }
            .toSet()

        val qLower = query.lowercase().trim()
        val qTokens = qLower.split(Regex("\\s+")).filter { it.length >= 2 }

        // Preserve channel cards at their original top spots if any
        val channels = rawResults.filter { it.category == "Channel" || it.id.startsWith("channel_") }
        val nonChannels = rawResults.filterNot { it.category == "Channel" || it.id.startsWith("channel_") }
            .filterNot { item ->
                val a = profile.extractArtist(item)
                a.isNotBlank() && profile.isArtistHidden(a)
            }

        val scored = nonChannels.mapIndexed { idx, item ->
            val titleLower = item.title.lowercase().trim()
            val artistClean = profile.extractArtist(item).lowercase().trim()
            val channelLower = item.channelName.lowercase().trim()
            val albumLower = item.album.lowercase().trim()
            val combinedText = "$titleLower $artistClean $channelLower ${item.mood.lowercase()} ${item.category.lowercase()}"

            // Base YouTube relevance score
            var score = (1.0f - idx * 0.025f).coerceAtLeast(0.10f)

            // Exact or very strong query match lock so explicitly searched songs stay #1
            val combinedMeta = "$titleLower $artistClean $channelLower"
            if (titleLower == qLower || titleLower.startsWith(qLower)) {
                score += 2.60f
            } else if (qTokens.isNotEmpty()) {
                val matchedCount = qTokens.count { combinedMeta.contains(it) }
                val matchRatio = matchedCount.toFloat() / qTokens.size.toFloat()
                if (matchedCount == qTokens.size) {
                    score += 1.65f
                } else {
                    score += (matchRatio * 0.70f) - (1f - matchRatio) * 0.85f
                }
            }

            // Gentle taste & familiarity tie-breaker (never overrides explicit query mismatch)
            topArtistWeights.firstOrNull { (fav, _) ->
                fav.isNotBlank() && (artistClean.contains(fav) || fav.contains(artistClean.ifBlank { "\u0000" }) || channelLower.contains(fav))
            }?.let { (_, w) ->
                score += 0.16f * w
            }

            // Library / Liked / History familiarity
            if (artistClean.isNotBlank() && libraryArtists.any { lib -> artistClean.contains(lib) || lib.contains(artistClean) }) {
                score += 0.10f
            }
            if (item.id in likedIds) score += 0.10f
            if (item.id in historyIds) score += 0.06f

            // Genre alignment boost
            if (topGenres.any { g -> combinedText.contains(g) }) {
                score += 0.06f
            }

            // Strong official studio audio priority in Music Mode (unless query specifically requests a video)
            if (isMusicOnly) {
                val asksVideo = qLower.contains("video") || qLower.contains(" mv") || qLower.contains("visual")
                val isAtvAudio = item.musicVideoType == "MUSIC_VIDEO_TYPE_ATV" ||
                    (item.views.equals("Song", ignoreCase = true) && item.musicVideoType != "MUSIC_VIDEO_TYPE_OMV" && item.musicVideoType != "MUSIC_VIDEO_TYPE_UGC")
                val isOmvVideo = item.musicVideoType == "MUSIC_VIDEO_TYPE_OMV" ||
                    item.musicVideoType == "MUSIC_VIDEO_TYPE_UGC" ||
                    item.views.equals("Video", ignoreCase = true) ||
                    item.category.equals("Music Video", ignoreCase = true)
                if (!asksVideo) {
                    if (isAtvAudio) score += 0.95f
                    if (isOmvVideo) score -= 0.70f
                }
                if (item.isMusicTrack || (albumLower.isNotBlank() && albumLower != "single")) {
                    score += 0.14f
                }
            }

            item to score
        }.sortedByDescending { it.second }.map { it.first }

        return (channels + scored).distinctBy { it.id }
    }

    /**
     * Suggests a taste-aligned expansion query (e.g. "sad songs Talha Anjum") when searching a generic/mood phrase.
     */
    fun getPersonalizedSearchExpansionQuery(query: String, isMusicOnly: Boolean): String? {
        if (!isMusicOnly) return null
        val trimmed = query.trim()
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 3) return null
        val lower = trimmed.lowercase()
        val profile = UserTasteProfile.get()
        val topArtist = profile.getTopArtists(limit = 3)
            .map { it.artistName.trim() }
            .firstOrNull { it.isNotBlank() && !lower.contains(it.lowercase()) }
            ?: return null
        return "$trimmed $topArtist"
    }

    /**
     * Builds dynamic Search preset chips tailored to the user's top artists & genres.
     */
    fun getPersonalizedPresetChips(isMusic: Boolean): List<String> {
        if (!isMusic) {
            return listOf("Trending News", "Tech Review", "Coding", "Podcasts", "Documentaries", "Live Music")
        }
        val profile = UserTasteProfile.get()
        val favArtists = profile.getTopArtists(limit = 4).map { it.artistName.trim() }.filter { it.isNotBlank() }
        val favGenres = profile.getTopGenres(limit = 2).map { "${it.genre} songs".trim() }.filter { it.length > 6 }
        val historyArtists = MusicContentClassifier.filterMusicOnly(UserDataRepository.history.value)
            .map { profile.extractArtist(it).trim() }
            .filter { it.isNotBlank() && it != "YouTube Music" && it != "YouTube Creator" }
            .distinct()
            .take(3)
        val combined = (favArtists + historyArtists + favGenres + listOf(
            "Lofi Beats", "The Weeknd", "Late Night Mix", "Workout Mix"
        )).distinct()
        return combined.take(8)
    }
}
