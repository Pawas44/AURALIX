package com.auralix.app.playback.queue

import com.auralix.app.data.AccountRepository
import com.auralix.app.data.ImportTrackMeta
import com.auralix.app.data.ManualMatchRepository
import com.auralix.app.data.SongMatchingRepository
import com.auralix.app.data.SpotifyConnectEngine
import com.auralix.app.data.UserDataRepository
import com.auralix.app.data.VideoRepository
import com.auralix.app.data.YouTubeMatchScorer
import com.auralix.app.data.YouTubeSearchEngine
import com.auralix.app.data.YouTubeSyncEngine
import com.auralix.app.domain.music.MusicContentClassifier
import com.auralix.app.model.VideoItem
import com.auralix.app.recommendation.RecommendationEngine
import com.auralix.app.recommendation.SongDeduplicationEngine
import com.auralix.app.recommendation.SongSimilarityEngine
import com.auralix.app.recommendation.UserTasteProfile
import com.auralix.app.service.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Handles continuous personalized Up Next / Radio replenishment seeded on the
 * currently playing track and active auto-queue tail, combining YouTube Music
 * radio seeds, similar-artist/mood discovery queries, and user taste affinity
 * while respecting pending manual queues and avoiding repetition.
 */
class AutoPlayManager(
    private val queueManager: QueueManager
) {
    fun replenishIfNeeded(
        currentTrack: VideoItem,
        isAutoplayEnabled: Boolean,
        isOfflineMode: Boolean
    ) {
        if (!queueManager.shouldReplenishFor(currentTrack, isAutoplayEnabled)) return
        triggerReplenishment(currentTrack, isOfflineMode)
    }

    fun triggerReplenishment(
        seedTrack: VideoItem,
        isOfflineMode: Boolean,
        onComplete: ((List<VideoItem>) -> Unit)? = null
    ) {
        if (queueManager.currentState().isReplenishing) return
        queueManager.setReplenishing(true)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val stateSnapshot = queueManager.currentState()
                val currentQueue = queueManager.currentItems().toMutableList()
                val existingIds = (currentQueue + stateSnapshot.manualQueue + stateSnapshot.autoQueue)
                    .map { it.id }
                    .toMutableSet()
                existingIds.addAll(queueManager.getBlockedIdsSnapshot())

                // Never use a manually queued item as the radio seed: anchor on active track or auto-tail
                val autoTail = stateSnapshot.autoQueue.lastOrNull()
                val effectiveSeed = autoTail ?: seedTrack
                val primaryAnchor = seedTrack
                val rawCandidates = mutableListOf<VideoItem>()
                val radioRankMap = mutableMapOf<String, Int>()
                val staticMixIds = mutableSetOf<String>()

                val profile = UserTasteProfile.get()
                val userHistory = UserDataRepository.history.value
                val userPlaylists = UserDataRepository.playlists.value
                val likedTracks = userPlaylists.find { it.id == "liked_videos" }?.videos ?: emptyList()
                val isSpotifyConnected = SpotifyConnectEngine.isConnected.value
                val isGoogleSignedIn = AccountRepository.isSignedIn || YouTubeSyncEngine.hasAuthCookies()
                val spotifyTaste = if (isSpotifyConnected) SpotifyConnectEngine.spotifyTasteTracks.value else emptyList()
                val topUserArtists = profile.getTopArtists(limit = 4)
                    .map { it.artistName }
                    .filter { it.isNotBlank() && !profile.isArtistHidden(it) }
                val topUserGenres = profile.getTopGenres(limit = 3)
                    .map { it.genre }
                    .filter { it.isNotBlank() }

                if (!isOfflineMode) {
                    val radioSeedId = resolvePlayableYouTubeId(effectiveSeed)
                    val anchorSeedId = if (primaryAnchor.id != effectiveSeed.id) {
                        resolvePlayableYouTubeId(primaryAnchor)
                    } else {
                        radioSeedId
                    }

                    coroutineScope {
                        val radioJob = async {
                            if (radioSeedId != null) {
                                try {
                                    YouTubeSearchEngine.getSongRadio(radioSeedId)
                                } catch (_: Exception) {
                                    emptyList()
                                }
                            } else {
                                emptyList()
                            }
                        }

                        val anchorRadioJob = async {
                            if (anchorSeedId != null && anchorSeedId != radioSeedId) {
                                try {
                                    YouTubeSearchEngine.getSongRadio(anchorSeedId).take(15)
                                } catch (_: Exception) {
                                    emptyList()
                                }
                            } else {
                                emptyList()
                            }
                        }

                        val contextDiscoveryJob = async {
                            val discovered = mutableListOf<VideoItem>()
                            val seedArtistClean = profile.extractArtist(primaryAnchor)
                            val seedGenre = profile.extractGenre(primaryAnchor)
                            val seedMood = primaryAnchor.mood.ifBlank { inferMoodCue(primaryAnchor) }
                            val cleanTitle = QueueManager.cleanSongTitle(primaryAnchor.title)
                            val languageHint = inferRegionalLanguageHint(primaryAnchor)

                            val contextQueries = buildList {
                                if (seedArtistClean.isNotBlank() && seedMood.isNotBlank()) {
                                    add("$seedArtistClean $seedMood songs")
                                }
                                if (seedGenre.isNotBlank() && seedMood.isNotBlank()) {
                                    add("$seedMood $seedGenre ${languageHint.orEmpty()} songs".trim().replace("  ", " "))
                                } else if (languageHint != null && seedMood.isNotBlank()) {
                                    add("$seedMood $languageHint romantic hit songs")
                                }
                                if (cleanTitle.isNotBlank() && seedArtistClean.isNotBlank()) {
                                    add("songs similar to $cleanTitle $seedArtistClean")
                                }
                                val diverseUserArtist = topUserArtists.firstOrNull {
                                    !it.equals(seedArtistClean, ignoreCase = true)
                                }
                                if (!diverseUserArtist.isNullOrBlank()) {
                                    add("$diverseUserArtist popular songs")
                                }
                                val secondaryGenre = topUserGenres.firstOrNull {
                                    !it.equals(seedGenre, ignoreCase = true)
                                }
                                if (!secondaryGenre.isNullOrBlank()) {
                                    add("$secondaryGenre top hits")
                                }
                            }.distinct().take(3)

                            for (q in contextQueries) {
                                try {
                                    val ytmHits = YouTubeSearchEngine.searchYouTubeMusicSongs(q)
                                    if (ytmHits.isNotEmpty()) {
                                        discovered.addAll(ytmHits.take(12))
                                    } else {
                                        discovered.addAll(YouTubeSearchEngine.searchVideos(q, isMusicOnly = true).take(10))
                                    }
                                } catch (_: Exception) {}
                            }
                            discovered
                        }

                        val radio = radioJob.await()
                        radio.forEachIndexed { idx, item ->
                            if (!radioRankMap.containsKey(item.id)) radioRankMap[item.id] = idx
                        }
                        rawCandidates.addAll(radio)

                        val anchorRadio = anchorRadioJob.await()
                        anchorRadio.forEachIndexed { idx, item ->
                            val offsetRank = idx + 12
                            val existing = radioRankMap[item.id]
                            if (existing == null || offsetRank < existing) {
                                radioRankMap[item.id] = offsetRank
                            }
                        }
                        rawCandidates.addAll(anchorRadio)

                        rawCandidates.addAll(contextDiscoveryJob.await())

                        try {
                            val feed = RecommendationEngine.feedState.value
                            val syncFeed = YouTubeSyncEngine.musicFeed.value
                            feed.dailyMixes.flatMap { it.tracks }.forEach { staticMixIds.add(it.id) }
                            val ytPool = if (isGoogleSignedIn || !isSpotifyConnected) {
                                feed.recommendedForYou +
                                    feed.madeForYou +
                                    feed.discoverWeekly +
                                    feed.trendingInFavouriteGenres +
                                    feed.hiddenGems +
                                    (feed.becauseYouListenedTo?.second ?: emptyList()) +
                                    syncFeed.quickPicks +
                                    syncFeed.listenAgain
                            } else {
                                emptyList()
                            }
                            if (isSpotifyConnected && isGoogleSignedIn) {
                                rawCandidates.addAll(RecommendationEngine.mixTracks(ytPool, spotifyTaste))
                            } else if (isSpotifyConnected) {
                                rawCandidates.addAll(spotifyTaste)
                                rawCandidates.addAll(ytPool)
                            } else {
                                rawCandidates.addAll(ytPool)
                            }
                        } catch (_: Exception) {}

                        if (rawCandidates.size < 12) {
                            try {
                                val relatedTarget = effectiveSeed.copy(id = radioSeedId ?: effectiveSeed.id)
                                if (relatedTarget.id.length == 11) {
                                    rawCandidates.addAll(
                                        YouTubeSearchEngine.getRelatedVideos(relatedTarget, isMusicOnly = true)
                                    )
                                }
                            } catch (_: Exception) {}
                        }
                    }

                    if (rawCandidates.size < 6) {
                        rawCandidates.addAll(VideoRepository.getMusicTracks())
                    }
                }

                if (rawCandidates.isEmpty() || isOfflineMode) {
                    val offline = UserDataRepository.offlineTracks.value
                    val unplayedOffline = offline.filter { it.id !in existingIds && it.id != primaryAnchor.id }
                    if (unplayedOffline.isNotEmpty()) {
                        rawCandidates.addAll(unplayedOffline)
                    } else if (offline.size > 1) {
                        rawCandidates.addAll(offline.filter { it.id != primaryAnchor.id }.shuffled())
                    } else if (offline.isNotEmpty()) {
                        rawCandidates.addAll(offline)
                    }
                }

                if (rawCandidates.isEmpty() && !isOfflineMode) {
                    rawCandidates.addAll(VideoRepository.sampleVideos.filter { it.id != primaryAnchor.id })
                }

                val weightedUserTracks = mutableListOf<Pair<VideoItem, Double>>()
                likedTracks.take(25).forEach { weightedUserTracks.add(it to 3.0) }
                userHistory.take(20).forEachIndexed { idx, trk ->
                    val w = (2.0 * (1.0 - idx * 0.04)).coerceAtLeast(0.5)
                    weightedUserTracks.add(trk to w)
                }
                val hasTasteHistory = weightedUserTracks.isNotEmpty() || profile.artistAffinities.isNotEmpty()
                val userCentroid = if (hasTasteHistory) {
                    SongSimilarityEngine.computeProfileCentroid(weightedUserTracks)
                } else {
                    DoubleArray(0)
                }

                val existingTitles = (currentQueue + stateSnapshot.manualQueue + stateSnapshot.autoQueue)
                    .map { QueueManager.cleanSongTitle(it.title) }
                    .filter { it.length >= 3 }
                    .toMutableSet()
                val seedTitleClean = QueueManager.cleanSongTitle(primaryAnchor.title)
                if (seedTitleClean.length >= 3) existingTitles.add(seedTitleClean)

                val existingKeys = (currentQueue + stateSnapshot.manualQueue + stateSnapshot.autoQueue)
                    .mapNotNull { QueueManager.normalizeSongKey(it.title, it.artist).takeIf { k -> k.isNotBlank() } }
                    .toMutableSet()

                val recentlyPlayedSet = queueManager.getRecentlyPlayedIdsSnapshot()
                val nowMs = System.currentTimeMillis()
                val fourHoursMs = 4L * 60 * 60 * 1000L

                val dedupCandidates = rawCandidates.distinctBy { it.id }.filter { cand ->
                    if (cand.id in existingIds || cand.id == effectiveSeed.id || cand.id == primaryAnchor.id) {
                        return@filter false
                    }
                    val artist = profile.extractArtist(cand)
                    if (profile.isTrackHidden(cand.id) || profile.isArtistHidden(artist)) return@filter false
                    if (queueManager.isTrackBlocked(cand)) return@filter false
                    val key = QueueManager.normalizeSongKey(cand.title, cand.artist)
                    if (key.isNotBlank() && key in existingKeys) return@filter false
                    val tLower = cand.title.lowercase(Locale.ROOT)
                    if (tLower.contains("reaction") || tLower.contains("interview") || tLower.contains("podcast")) {
                        return@filter false
                    }
                    MusicContentClassifier.isMusicContent(cand) || isOfflineMode
                }

                val scoredPairs = dedupCandidates.map { cand ->
                    val candArtist = profile.extractArtist(cand)
                    val candGenre = profile.extractGenre(cand)

                    val anchorSim = SongSimilarityEngine.computeSimilarity(primaryAnchor, cand)
                    val tailSim = if (effectiveSeed.id != primaryAnchor.id) {
                        SongSimilarityEngine.computeSimilarity(effectiveSeed, cand)
                    } else {
                        anchorSim
                    }
                    val seedSim = (anchorSim * 0.65) + (tailSim * 0.35)
                    val radioIdx = radioRankMap[cand.id]
                    val radioScore = if (radioIdx != null) (1.0 - (radioIdx * 0.025).coerceAtMost(0.65)) else 0.0
                    val vibeScore = (seedSim * 0.60) + (radioScore * 0.40)

                    val finalScore = if (hasTasteHistory) {
                        val artistScore = (profile.getArtistAffinity(candArtist) / 20.0).coerceIn(0.0, 1.0)
                        val genreScore = (profile.getGenreAffinity(candGenre) / 15.0).coerceIn(0.0, 1.0)
                        val moodScore = ((profile.moodAffinities[cand.mood] ?: 0.0) / 8.0).coerceIn(0.0, 1.0)
                        val candVec = SongSimilarityEngine.extractFeatureVector(cand)
                        val centroidSim = SongSimilarityEngine.cosineSimilarity(candVec, userCentroid)
                        val tasteScore = (artistScore * 0.35) + (genreScore * 0.25) + (moodScore * 0.10) + (centroidSim * 0.30)
                        // Anchor strongly on currently playing song's vibe so recommendations feel contextual
                        (vibeScore * 0.62) + (tasteScore * 0.38)
                    } else {
                        vibeScore
                    }

                    val audioBoost = if (MusicContentClassifier.isPlayableAudioTrack(cand)) 1.12 else 0.78
                    val staticMixPenalty = if (cand.id in staticMixIds && radioIdx == null && seedSim < 0.35) 0.55 else 1.0
                    val lastPlayed = profile.trackAffinities[cand.id]?.lastPlayedMs ?: 0L
                    val isRecent = (cand.id in recentlyPlayedSet) || (lastPlayed > 0L && (nowMs - lastPlayed) < fourHoursMs)
                    Triple(cand, finalScore * audioBoost * staticMixPenalty, isRecent)
                }

                // Prefer non-recent tracks first; fall back to penalized recent pool only if sparse
                val nonRecentPool = scoredPairs.filter { !it.third }.sortedByDescending { it.second }.map { it.first }
                val fallbackRecentPool = if (nonRecentPool.size < 6) {
                    scoredPairs.filter { it.third }.sortedByDescending { it.second }.map { it.first }
                } else {
                    emptyList()
                }
                val combinedScored = nonRecentPool + fallbackRecentPool

                val seedArtist = (primaryAnchor.artist.ifBlank { primaryAnchor.channelName }).lowercase(Locale.ROOT).trim()
                val artistCounts = mutableMapOf<String, Int>()
                val accepted = mutableListOf<VideoItem>()

                val orderedPool = if (stateSnapshot.isShuffled) {
                    combinedScored.take(28).shuffled()
                } else {
                    combinedScored
                }

                for (cand in orderedPool) {
                    val candTitleClean = QueueManager.cleanSongTitle(cand.title)
                    if (candTitleClean.length >= 3) {
                        val isSameSong = existingTitles.any { existing ->
                            existing == candTitleClean ||
                                (candTitleClean.length >= 5 && existing.contains(candTitleClean)) ||
                                (existing.length >= 5 && candTitleClean.contains(existing))
                        }
                        if (isSameSong) continue
                    }

                    val candArtist = (cand.artist.ifBlank { cand.channelName }).lowercase(Locale.ROOT).trim()
                    val isSameAsSeed = seedArtist.isNotBlank() &&
                        (candArtist.contains(seedArtist) || seedArtist.contains(candArtist))
                    // Keep artist variety high: max 2 tracks from the seed artist per batch, max 2 from any artist
                    val maxCap = if (isSameAsSeed) 2 else 2
                    val currentCount = artistCounts.getOrDefault(candArtist, 0)
                    if (currentCount < maxCap) {
                        artistCounts[candArtist] = currentCount + 1
                        accepted.add(cand)
                        existingIds.add(cand.id)
                        if (candTitleClean.length >= 3) existingTitles.add(candTitleClean)
                        val key = QueueManager.normalizeSongKey(cand.title, cand.artist)
                        if (key.isNotBlank()) existingKeys.add(key)
                        if (accepted.size >= 14) break
                    }
                }

                val diversified = SongDeduplicationEngine.ensureNoConsecutiveDuplicates(accepted)
                withContext(Dispatchers.Main) {
                    val updatedQueue = if (diversified.isNotEmpty()) {
                        queueManager.appendReplenishedTracks(diversified)
                    } else {
                        queueManager.currentItems()
                    }
                    onComplete?.invoke(updatedQueue)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                queueManager.setReplenishing(false)
            }
        }
    }

    private suspend fun resolvePlayableYouTubeId(track: VideoItem): String? {
        if (track.matchedYouTubeId.length == 11) return track.matchedYouTubeId
        if (!track.id.startsWith("spotify_") && !track.id.startsWith("pending_") && track.id.length == 11) {
            return track.id
        }
        val sId = track.spotifyTrackId.ifBlank { track.id.removePrefix("spotify_") }
        ManualMatchRepository.getManualMatch(sId, track.title, track.artist)?.let {
            if (it.length == 11) return it
        }
        PlaybackController.getResolvedSpotifyId(track.id)?.let {
            if (it.length == 11) return it
        }
        return try {
            val durSec = YouTubeMatchScorer.parseDurationSec(track.duration)
            val meta = ImportTrackMeta(
                title = track.originalTitle.ifBlank { track.title },
                artist = track.originalArtist.ifBlank { track.artist },
                album = track.album,
                durationSeconds = durSec,
                spotifyId = sId,
                coverUrl = track.originalArtworkUrl.ifBlank { track.thumbnailUrl }
            )
            SongMatchingRepository.resolveTrack(meta)?.id?.takeIf { it.length == 11 }
        } catch (_: Exception) {
            null
        }
    }

    private fun inferMoodCue(track: VideoItem): String {
        val text = "${track.title} ${track.description} ${track.category}".lowercase(Locale.ROOT)
        return when {
            listOf("romantic", "love", "ishq", "pyaar", "dil", "heart", "mohabbat").any { text.contains(it) } -> "romantic"
            listOf("sad", "dard", "broken", "alone", "cry", "tanhai", "judai").any { text.contains(it) } -> "sad"
            listOf("party", "dance", "club", "dj", "remix", "bass", "nach").any { text.contains(it) } -> "party"
            listOf("lofi", "chill", "slowed", "reverb", "acoustic", "unplugged", "sukoon").any { text.contains(it) } -> "chill"
            listOf("workout", "gym", "hype", "rap", "trap", "phonk").any { text.contains(it) } -> "energetic"
            else -> ""
        }
    }

    private fun inferRegionalLanguageHint(track: VideoItem): String? {
        val text = "${track.title} ${track.artist} ${track.description}".lowercase(Locale.ROOT)
        return when {
            Regex("""[\u0900-\u097F]""").containsMatchIn(text) ||
                listOf("arijit", "pritam", "shreya", "atif", "jubin", "vishal", "neha", "badshah", "bollywood", "hindi", "ishq", "pyaar", "dil", "tum", "tera", "mera").any { text.contains(it) } -> "hindi"
            listOf("sidhu", "diljit", "ap dhillon", "karan aujla", "punjabi", "jatt", "yaar", "bhangra", "shubh").any { text.contains(it) } -> "punjabi"
            else -> null
        }
    }
}
