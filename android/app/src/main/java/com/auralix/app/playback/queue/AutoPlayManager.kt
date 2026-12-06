package com.auralix.app.playback.queue

import com.auralix.app.data.AccountRepository
import com.auralix.app.data.SpotifyConnectEngine
import com.auralix.app.data.UserDataRepository
import com.auralix.app.data.VideoRepository
import com.auralix.app.data.YouTubeSearchEngine
import com.auralix.app.data.YouTubeSyncEngine
import com.auralix.app.model.VideoItem
import com.auralix.app.recommendation.RecommendationEngine
import com.auralix.app.recommendation.SongDeduplicationEngine
import com.auralix.app.recommendation.SongSimilarityEngine
import com.auralix.app.recommendation.UserTasteProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Handles continuous personalized Up Next / Radio replenishment using
 * YouTube Music radio seeds, user taste profiles, and offline fallback pools.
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
                val currentQueue = queueManager.currentItems().toMutableList()
                val existingIds = currentQueue.map { it.id }.toMutableSet()
                existingIds.addAll(queueManager.getBlockedIdsSnapshot())

                val effectiveSeed = currentQueue.lastOrNull() ?: seedTrack
                val rawCandidates = mutableListOf<VideoItem>()
                val radioRankMap = mutableMapOf<String, Int>()

                val profile = UserTasteProfile.get()
                val userHistory = UserDataRepository.history.value
                val userPlaylists = UserDataRepository.playlists.value
                val likedTracks = userPlaylists.find { it.id == "liked_videos" }?.videos ?: emptyList()
                val isSpotifyConnected = SpotifyConnectEngine.isConnected.value
                val isGoogleSignedIn = AccountRepository.isSignedIn || YouTubeSyncEngine.hasAuthCookies()
                val spotifyTaste = if (isSpotifyConnected) SpotifyConnectEngine.spotifyTasteTracks.value else emptyList()
                val topUserArtists = profile.getTopArtists(limit = 3)
                    .map { it.artistName }
                    .filter { it.isNotBlank() && !profile.isArtistHidden(it) }
                val topUserGenres = profile.getTopGenres(limit = 2)
                    .map { it.genre }
                    .filter { it.isNotBlank() }

                if (!isOfflineMode) {
                    coroutineScope {
                        val radioJob = async {
                            try {
                                YouTubeSearchEngine.getSongRadio(effectiveSeed.id)
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }

                        val tasteSearchJob = async {
                            val tasteList = mutableListOf<VideoItem>()
                            val seedArtistClean = profile.extractArtist(effectiveSeed)
                            val preferredArtist = topUserArtists.firstOrNull { !it.equals(seedArtistClean, ignoreCase = true) }
                                ?: topUserArtists.firstOrNull()
                            if (!preferredArtist.isNullOrBlank()) {
                                try {
                                    tasteList.addAll(
                                        YouTubeSearchEngine.searchVideos("$preferredArtist songs", isMusicOnly = true).take(12)
                                    )
                                } catch (_: Exception) {}
                            }
                            val topGenre = topUserGenres.firstOrNull()
                            if (!topGenre.isNullOrBlank() && tasteList.size < 10) {
                                try {
                                    tasteList.addAll(
                                        YouTubeSearchEngine.searchVideos("$topGenre top songs", isMusicOnly = true).take(10)
                                    )
                                } catch (_: Exception) {}
                            }
                            tasteList
                        }

                        val radio = radioJob.await()
                        radio.forEachIndexed { idx, item ->
                            if (!radioRankMap.containsKey(item.id)) radioRankMap[item.id] = idx
                        }
                        rawCandidates.addAll(radio)

                        try {
                            val feed = RecommendationEngine.feedState.value
                            val syncFeed = YouTubeSyncEngine.musicFeed.value
                            val ytPool = if (isGoogleSignedIn || !isSpotifyConnected) {
                                feed.recommendedForYou +
                                    feed.madeForYou +
                                    feed.discoverWeekly +
                                    feed.trendingInFavouriteGenres +
                                    feed.hiddenGems +
                                    (feed.becauseYouListenedTo?.second ?: emptyList()) +
                                    feed.dailyMixes.flatMap { it.tracks } +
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

                        rawCandidates.addAll(tasteSearchJob.await())

                        if (rawCandidates.size < 10) {
                            try {
                                rawCandidates.addAll(
                                    YouTubeSearchEngine.getRelatedVideos(effectiveSeed, isMusicOnly = true)
                                )
                            } catch (_: Exception) {}
                        }
                    }

                    if (rawCandidates.size < 6) {
                        rawCandidates.addAll(VideoRepository.getMusicTracks())
                    }
                }

                if (rawCandidates.isEmpty() || isOfflineMode) {
                    val offline = UserDataRepository.offlineTracks.value
                    val unplayedOffline = offline.filter { it.id !in existingIds && it.id != effectiveSeed.id }
                    if (unplayedOffline.isNotEmpty()) {
                        rawCandidates.addAll(unplayedOffline)
                    } else if (offline.size > 1) {
                        rawCandidates.addAll(offline.filter { it.id != effectiveSeed.id }.shuffled())
                    } else if (offline.isNotEmpty()) {
                        rawCandidates.addAll(offline)
                    }
                }

                if (rawCandidates.isEmpty() && !isOfflineMode) {
                    rawCandidates.addAll(VideoRepository.sampleVideos.filter { it.id != effectiveSeed.id })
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

                val existingTitles = currentQueue.map { QueueManager.cleanSongTitle(it.title) }
                    .filter { it.length >= 3 }
                    .toMutableSet()
                val seedTitleClean = QueueManager.cleanSongTitle(effectiveSeed.title)
                if (seedTitleClean.length >= 3) existingTitles.add(seedTitleClean)

                val recentlyPlayedSet = queueManager.getRecentlyPlayedIdsSnapshot()
                val nowMs = System.currentTimeMillis()
                val fourHoursMs = 4L * 60 * 60 * 1000L

                val dedupCandidates = rawCandidates.distinctBy { it.id }.filter { cand ->
                    if (cand.id in existingIds || cand.id == effectiveSeed.id) return@filter false
                    val artist = profile.extractArtist(cand)
                    if (profile.isTrackHidden(cand.id) || profile.isArtistHidden(artist)) return@filter false
                    if (queueManager.isTrackBlocked(cand)) return@filter false
                    val tLower = cand.title.lowercase(Locale.ROOT)
                    if (tLower.contains("reaction") || tLower.contains("interview") || tLower.contains("podcast")) return@filter false
                    true
                }

                val scoredCandidates = dedupCandidates.map { cand ->
                    val candArtist = profile.extractArtist(cand)
                    val candGenre = profile.extractGenre(cand)

                    val seedSim = SongSimilarityEngine.computeSimilarity(effectiveSeed, cand)
                    val radioIdx = radioRankMap[cand.id]
                    val radioScore = if (radioIdx != null) (1.0 - (radioIdx * 0.03).coerceAtMost(0.65)) else 0.0
                    val vibeScore = (seedSim * 0.65) + (radioScore * 0.35)

                    val finalScore = if (hasTasteHistory) {
                        val artistScore = (profile.getArtistAffinity(candArtist) / 20.0).coerceIn(0.0, 1.0)
                        val genreScore = (profile.getGenreAffinity(candGenre) / 15.0).coerceIn(0.0, 1.0)
                        val moodScore = ((profile.moodAffinities[cand.mood] ?: 0.0) / 8.0).coerceIn(0.0, 1.0)
                        val candVec = SongSimilarityEngine.extractFeatureVector(cand)
                        val centroidSim = SongSimilarityEngine.cosineSimilarity(candVec, userCentroid)
                        val tasteScore = (artistScore * 0.35) + (genreScore * 0.25) + (moodScore * 0.10) + (centroidSim * 0.30)
                        (tasteScore * 0.52) + (vibeScore * 0.48)
                    } else {
                        vibeScore
                    }

                    val lastPlayed = profile.trackAffinities[cand.id]?.lastPlayedMs ?: 0L
                    val isRecent = (cand.id in recentlyPlayedSet) || (lastPlayed > 0L && (nowMs - lastPlayed) < fourHoursMs)
                    val musicBoost = if (cand.isMusicTrack) 1.0 else 0.65
                    val penalty = if (isRecent) 0.25 else 1.0
                    cand to (finalScore * musicBoost * penalty)
                }.sortedByDescending { it.second }.map { it.first }

                val seedArtist = (effectiveSeed.artist.ifBlank { effectiveSeed.channelName }).lowercase(Locale.ROOT).trim()
                val artistCounts = mutableMapOf<String, Int>()
                val accepted = mutableListOf<VideoItem>()

                val orderedPool = if (queueManager.currentState().isShuffled) {
                    scoredCandidates.take(24).shuffled()
                } else {
                    scoredCandidates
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
                    val isFavOrSeed = (seedArtist.isNotBlank() && (candArtist.contains(seedArtist) || seedArtist.contains(candArtist))) ||
                        topUserArtists.any { candArtist.contains(it.lowercase(Locale.ROOT)) }
                    val maxCap = if (isFavOrSeed) 3 else 2
                    val currentCount = artistCounts.getOrDefault(candArtist, 0)
                    if (currentCount < maxCap) {
                        artistCounts[candArtist] = currentCount + 1
                        accepted.add(cand)
                        existingIds.add(cand.id)
                        if (candTitleClean.length >= 3) existingTitles.add(candTitleClean)
                        if (accepted.size >= 12) break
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
}
