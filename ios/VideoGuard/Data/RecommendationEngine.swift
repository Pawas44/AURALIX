import Foundation
import Combine

struct SongMixShelf: Identifiable, Equatable {
    let id: String
    let title: String
    let subtitle: String
    let tracks: [VideoItem]
}

struct SmartHomeFeed: Equatable {
    var madeForYou: [VideoItem] = []
    var recommendedForYou: [VideoItem] = []
    var discoverWeekly: [VideoItem] = []
    var dailyMixes: [DailyMix] = []
    var songMixShelves: [SongMixShelf] = []
    var becauseYouListenedTo: (artist: String, tracks: [VideoItem])? = nil
    var yourFavouriteGenres: [(genre: String, tracks: [VideoItem])] = []
    var continueListening: [VideoItem] = []
    var yourMostPlayed: [VideoItem] = []
    var recentlyDiscovered: [VideoItem] = []
    var hiddenGems: [VideoItem] = []
    var trendingInFavouriteGenres: [VideoItem] = []
    var similarToPlaylist: [VideoItem] = []
    var moodRecommendations: [VideoItem] = []
    var isLoading: Bool = false
    
    static func == (lhs: SmartHomeFeed, rhs: SmartHomeFeed) -> Bool {
        return lhs.madeForYou == rhs.madeForYou &&
            lhs.recommendedForYou == rhs.recommendedForYou &&
            lhs.discoverWeekly == rhs.discoverWeekly &&
            lhs.dailyMixes == rhs.dailyMixes &&
            lhs.songMixShelves == rhs.songMixShelves &&
            lhs.continueListening == rhs.continueListening &&
            lhs.yourMostPlayed == rhs.yourMostPlayed &&
            lhs.recentlyDiscovered == rhs.recentlyDiscovered &&
            lhs.hiddenGems == rhs.hiddenGems &&
            lhs.isLoading == rhs.isLoading
    }
}

@MainActor
final class RecommendationEngine: ObservableObject {
    static let shared = RecommendationEngine()
    
    @Published var feedState = SmartHomeFeed()
    
    private init() {}
    
    private func mixTracks(_ primary: [VideoItem], _ secondary: [VideoItem]) -> [VideoItem] {
        if primary.isEmpty { return secondary }
        if secondary.isEmpty { return primary }
        var out: [VideoItem] = []
        let maxLen = max(primary.count, secondary.count)
        for i in 0..<maxLen {
            if i < primary.count { out.append(primary[i]) }
            if i < secondary.count { out.append(secondary[i]) }
        }
        return out
    }

    /**
     * Asynchronously re-generates all personalized smart home sections.
     * - Google signed in only: YT Music recommendations only
     * - Spotify connected/imported only: Spotify recommendations mixed with song radio seeds
     * - Both connected: blends YT Music and Spotify recommendations evenly
     */
    @discardableResult
    func refreshHomeFeed(selectedMood: String? = nil, forceRefresh: Bool = false) async -> SmartHomeFeed {
        feedState.isLoading = true
        
        if forceRefresh {
            RecommendationCache.shared.invalidate()
        }
        
        let profile = UserTasteProfile.shared
        let userHistory = MusicContentClassifier.shared.filterMusicOnly(UserDataRepository.shared.history)
        let userPlaylists = UserDataRepository.shared.playlists
        let isGoogleSignedIn = AccountRepository.shared.isSignedIn || YouTubeSyncEngine.shared.hasAuthCookies()
        let spotifyPlaylists = userPlaylists.filter { $0.id.hasPrefix("spotify_") || $0.iconType == "spotify" }
        let isSpotifyConnected = SpotifyImportEngine.shared.isConnected || !spotifyPlaylists.isEmpty
        let spotifyPlaylistTracks = isSpotifyConnected ? MusicContentClassifier.shared.filterMusicOnly(spotifyPlaylists.flatMap { $0.videos }) : []

        let ytPlaylists = userPlaylists.filter {
            !$0.id.hasPrefix("spotify_") && $0.iconType != "spotify" && MusicContentClassifier.shared.isMusicPlaylist($0)
        }
        let rawLikedPlaylist = userPlaylists.first(where: { $0.id == "liked_videos" })?.videos ?? []
        let likedPlaylist = MusicContentClassifier.shared.filterMusicOnly(rawLikedPlaylist)
        let ytPlaylistTracks = MusicContentClassifier.shared.filterMusicOnly(ytPlaylists.flatMap { $0.videos })
        
        // 1. Dynamic taste discovery from YouTube Music
        var dynamicDiscoveryTracks: [VideoItem] = []
        let topArtists: [String]
        if isSpotifyConnected && !isGoogleSignedIn {
            topArtists = Array(Set(spotifyPlaylistTracks.compactMap {
                $0.artist.split(separator: ",").first.map { String($0).trimmingCharacters(in: .whitespaces) }
            }.filter { !$0.isEmpty })).prefix(4).map { $0 }
        } else {
            topArtists = profile.getTopArtists(limit: 4).map { $0.artistName }.filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        }
        let seedSource = (isSpotifyConnected && !isGoogleSignedIn) ? (spotifyPlaylistTracks + userHistory) : (likedPlaylist + userHistory)
        let seedTracks = seedSource.filter { $0.id.count == 11 }.prefix(3)

        // 0ms Instant Seeded Mix Shelves: render Song Mixes right away before network radio calls complete
        if self.feedState.songMixShelves.isEmpty {
            let syncSnapshot = YouTubeSyncEngine.shared.musicFeed
            var seenInstantIds = Set<String>()
            let instantPool = MusicContentClassifier.shared.filterMusicOnly(
                seedSource + spotifyPlaylistTracks + ytPlaylistTracks + syncSnapshot.trendingCharts + VideoRepository.getMusicTracks()
            ).filter { seenInstantIds.insert($0.id).inserted }
            var usedInstant = Set<String>()
            func instantPick(_ src: [VideoItem]) -> [VideoItem] {
                var out: [VideoItem] = []
                for t in (src + instantPool) {
                    if out.count >= 4 { break }
                    let art = t.artist.isEmpty ? t.channelName : t.artist
                    let k = "\(MusicMetadataEngine.shared.normalizeMatchKey(t.title)):::\(MusicMetadataEngine.shared.normalizeMatchKey(art))"
                    if k.count > 3 && usedInstant.insert(k).inserted { out.append(t) }
                }
                return out
            }
            let instantShelves = [
                SongMixShelf(id: "mix_recommended", title: "Recommended for You", subtitle: "Tailored to your taste", tracks: instantPick(likedPlaylist + userHistory)),
                SongMixShelf(id: "mix_listening", title: "Based on Your Listening", subtitle: "Inspired by your recent plays", tracks: instantPick(userHistory)),
                SongMixShelf(id: "mix_popular", title: "Popular Right Now", subtitle: "Top charts & trending tracks", tracks: instantPick(syncSnapshot.trendingCharts + VideoRepository.getMusicTracks())),
                SongMixShelf(id: "mix_discover", title: "Discover New Music", subtitle: "Fresh releases & similar artists", tracks: instantPick(VideoRepository.getMusicTracks().shuffled())),
                SongMixShelf(id: "mix_daily", title: "Your Daily Mix", subtitle: "Mixed for non-stop listening", tracks: instantPick(spotifyPlaylistTracks + ytPlaylistTracks + VideoRepository.getMusicTracks()))
            ].filter { !$0.tracks.isEmpty }
            if !instantShelves.isEmpty {
                self.feedState.songMixShelves = instantShelves
                self.feedState.isLoading = false
            }
        }

        // Parallelize Song Radio + Top Artist queries via TaskGroup for fast startup refresh
        await withTaskGroup(of: [VideoItem].self) { group in
            for st in seedTracks {
                group.addTask {
                    return (try? await YouTubeSearchEngine.shared.getSongRadio(videoId: st.id)) ?? []
                }
            }
            for artist in topArtists {
                group.addTask {
                    return Array((await YouTubeSyncEngine.shared.searchMusicVideosInnerTube(query: "\(artist) songs")).prefix(8))
                }
            }
            for await batch in group where !batch.isEmpty {
                dynamicDiscoveryTracks.append(contentsOf: batch)
            }
        }
        
        // C. Fetch mood songs if selected
        if let mood = selectedMood, !mood.trimmingCharacters(in: .whitespaces).isEmpty {
            let moodTracks = await YouTubeSyncEngine.shared.searchMusicVideosInnerTube(query: "\(mood) music")
            if !moodTracks.isEmpty {
                dynamicDiscoveryTracks.append(contentsOf: moodTracks.prefix(12))
            }
        }
        
        // Candidate pool filtered & mixed based on connected account providers + Music Content Classifier isolation
        let syncFeed = YouTubeSyncEngine.shared.musicFeed
        let verifiedDiscovery = MusicContentClassifier.shared.filterMusicOnly(dynamicDiscoveryTracks)
        var ytMusicPool: [VideoItem] = []
        ytMusicPool.append(contentsOf: verifiedDiscovery)
        ytMusicPool.append(contentsOf: syncFeed.quickPicks)
        ytMusicPool.append(contentsOf: syncFeed.listenAgain)
        ytMusicPool.append(contentsOf: syncFeed.recommendedVideos)
        ytMusicPool.append(contentsOf: syncFeed.trendingCharts)
        ytMusicPool.append(contentsOf: ytPlaylistTracks)
        ytMusicPool.append(contentsOf: userHistory)
        ytMusicPool.append(contentsOf: likedPlaylist)
        ytMusicPool.append(contentsOf: VideoRepository.getMusicTracks())
        ytMusicPool = MusicContentClassifier.shared.filterMusicOnly(ytMusicPool).filter {
            $0.album.caseInsensitiveCompare("Spotify") != .orderedSame &&
            $0.views.caseInsensitiveCompare("Spotify") != .orderedSame
        }

        let rawCandidatePool: [VideoItem]
        if isGoogleSignedIn && !isSpotifyConnected {
            rawCandidatePool = ytMusicPool
        } else if isSpotifyConnected && !isGoogleSignedIn {
            rawCandidatePool = MusicContentClassifier.shared.filterMusicOnly(mixTracks(spotifyPlaylistTracks, verifiedDiscovery) + userHistory + VideoRepository.getMusicTracks())
        } else if isGoogleSignedIn && isSpotifyConnected {
            rawCandidatePool = MusicContentClassifier.shared.filterMusicOnly(mixTracks(ytMusicPool, spotifyPlaylistTracks))
        } else {
            rawCandidatePool = ytMusicPool
        }

        let candidatePool = SongDeduplicationEngine.shared.deduplicate(rawCandidatePool)
        
        var placedTrackIds = Set<String>()
        var placedCanonicalKeys = Set<String>()
        
        // 1. Made For You / Selected Mood Mix
        let scoredMadeForYou: [VideoItem]
        if let mood = selectedMood, !mood.trimmingCharacters(in: .whitespaces).isEmpty {
            let moodCandidates = candidatePool.filter {
                $0.mood.caseInsensitiveCompare(mood) == .orderedSame ||
                $0.category.caseInsensitiveCompare(mood) == .orderedSame
            }
            let pool = !moodCandidates.isEmpty ? moodCandidates : candidatePool
            let candidatesToUse = forceRefresh ? pool.shuffled() : pool
            scoredMadeForYou = SongDeduplicationEngine.shared.deduplicateAndFill(
                primaryTracks: candidatesToUse.filter { !placedTrackIds.contains($0.id) },
                candidatePool: candidatePool,
                targetCount: 16,
                excludedKeys: placedCanonicalKeys
            )
        } else {
            let pool = forceRefresh ? candidatePool.shuffled() : candidatePool
            let ranked = RecommendationRanker.shared.rank(
                candidates: pool,
                recentHistory: Array(userHistory.prefix(15)),
                likedTracks: likedPlaylist,
                discoveryFactor: forceRefresh ? 0.55 : 0.40,
                maxPerArtist: 2
            ).map { $0.track }.filter { !placedTrackIds.contains($0.id) }
            
            scoredMadeForYou = SongDeduplicationEngine.shared.deduplicateAndFill(
                primaryTracks: ranked,
                candidatePool: candidatePool,
                targetCount: 16,
                excludedKeys: placedCanonicalKeys
            )
        }
        
        for t in scoredMadeForYou {
            placedTrackIds.insert(t.id)
            placedCanonicalKeys.insert(SongDeduplicationEngine.shared.getCanonicalIdentity(t).canonicalKey)
        }
        
        // 2. Discover Weekly (~30 tracks, ~40% familiar / ~60% discovery, 7-day cache)
        let discoverWeeklyTracks = DiscoverWeeklyGenerator.shared.getOrGenerateDiscoverWeekly(
            candidatePool: candidatePool,
            forceRefresh: forceRefresh
        )
        
        // 3. Daily Mixes (Mix 1 to Mix 5)
        let dailyMixes = DailyMixGenerator.shared.generateDailyMixes(candidatePool: candidatePool)
        
        // 4. Because You Listened To...
        let seedTrack = userHistory.first(where: { $0.isMusicTrack }) ?? userHistory.first
        var becauseYouListenedPair: (artist: String, tracks: [VideoItem])? = nil
        if let st = seedTrack {
            let seedArtist = profile.extractArtist(st).isEmpty ? st.title : profile.extractArtist(st)
            let similar = candidatePool.filter { track in
                track.id != st.id &&
                !placedTrackIds.contains(track.id) &&
                SongSimilarityEngine.shared.computeSimilarity(st, track) > 0.40
            }.prefix(10)
            if !similar.isEmpty {
                let list = Array(similar)
                becauseYouListenedPair = (artist: seedArtist, tracks: list)
                for t in list { placedTrackIds.insert(t.id) }
            }
        }
        
        // 5. Your Favourite Genres
        let topGenres = profile.getTopGenres(limit: 3)
        var genreSections: [(genre: String, tracks: [VideoItem])] = []
        for ga in topGenres {
            let genreTracks = Array(candidatePool.filter { track in
                !placedTrackIds.contains(track.id) &&
                profile.extractGenre(track).localizedCaseInsensitiveContains(ga.genre)
            }.prefix(8))
            if !genreTracks.isEmpty {
                genreSections.append((genre: ga.genre, tracks: genreTracks))
                for t in genreTracks { placedTrackIds.insert(t.id) }
            }
        }
        
        // 6. Continue Listening (Recently played tracks)
        let continueListening = Array(userHistory.filter { !placedTrackIds.contains($0.id) }.prefix(10))
        for t in continueListening { placedTrackIds.insert(t.id) }
        
        // 7. Your Most Played
        var counts: [String: Int] = [:]
        for h in userHistory { counts[h.id, default: 0] += 1 }
        let sortedIds = counts.sorted { $0.value > $1.value }.map { $0.key }
        var mostPlayed: [VideoItem] = []
        for sid in sortedIds {
            if let track = userHistory.first(where: { $0.id == sid }), !placedTrackIds.contains(track.id) {
                mostPlayed.append(track)
                if mostPlayed.count >= 10 { break }
            }
        }
        for t in mostPlayed { placedTrackIds.insert(t.id) }
        
        // 8. Recently Discovered (New artists)
        let familiarArtists = Set(profile.getTopArtists(limit: 5).map { $0.artistName.lowercased() })
        let recentlyDiscovered = Array(candidatePool.filter { track in
            let art = profile.extractArtist(track).lowercased()
            return !art.isEmpty && !familiarArtists.contains(art) && !placedTrackIds.contains(track.id)
        }.prefix(10))
        for t in recentlyDiscovered { placedTrackIds.insert(t.id) }
        
        // 9. Hidden Gems
        let hiddenGems = Array(candidatePool.filter { track in
            !placedTrackIds.contains(track.id) &&
            !profile.isTrackHidden(track.id) &&
            (track.views.localizedCaseInsensitiveContains("K") || !track.views.localizedCaseInsensitiveContains("M"))
        }.shuffled().prefix(10))
        for t in hiddenGems { placedTrackIds.insert(t.id) }
        
        // 10. Trending In Your Favourite Genres
        let primaryGenre = topGenres.first?.genre ?? "Pop"
        let trendingInGenre = Array(candidatePool.filter { track in
            !placedTrackIds.contains(track.id) &&
            profile.extractGenre(track).localizedCaseInsensitiveContains(primaryGenre)
        }.prefix(10))
        for t in trendingInGenre { placedTrackIds.insert(t.id) }
        
        // 11. Similar To Your Playlist
        let playlistSeed = likedPlaylist.first
        var similarToPlaylist: [VideoItem] = []
        if let plSeed = playlistSeed {
            similarToPlaylist = Array(candidatePool.filter { track in
                !placedTrackIds.contains(track.id) &&
                track.id != plSeed.id &&
                SongSimilarityEngine.shared.computeSimilarity(plSeed, track) > 0.35
            }.prefix(10))
            for t in similarToPlaylist { placedTrackIds.insert(t.id) }
        }
        
        // 12. Mood-based recommendations
        let targetMood = (selectedMood?.isEmpty == false ? selectedMood : nil) ?? "Energize"
        let rawMoodTracks = candidatePool.filter { track in
            !placedTrackIds.contains(track.id) &&
            (track.mood.caseInsensitiveCompare(targetMood) == .orderedSame ||
             track.category.caseInsensitiveCompare(targetMood) == .orderedSame)
        }
        let moodTracks = Array((forceRefresh ? rawMoodTracks.shuffled() : rawMoodTracks).prefix(10))
        
        // Recommended for you (Fall-through general ranking)
        let remaining = candidatePool.filter { !placedTrackIds.contains($0.id) }
        let poolToRank = forceRefresh ? remaining.shuffled() : remaining
        let recommendedForYou = RecommendationRanker.shared.rank(
            candidates: poolToRank,
            recentHistory: userHistory,
            likedTracks: likedPlaylist,
            discoveryFactor: forceRefresh ? 0.45 : 0.30,
            maxPerArtist: 2
        ).map { $0.track }.prefix(12)
        
        let cleanMadeForYou = SongDeduplicationEngine.shared.ensureNoConsecutiveDuplicates(
            !scoredMadeForYou.isEmpty ? scoredMadeForYou :
            SongDeduplicationEngine.shared.deduplicateAndFill(
                primaryTracks: candidatePool,
                candidatePool: candidatePool,
                targetCount: 10,
                excludedKeys: placedCanonicalKeys
            )
        )
        
        let cleanRecommended = SongDeduplicationEngine.shared.ensureNoConsecutiveDuplicates(
            !recommendedForYou.isEmpty ? Array(recommendedForYou) :
            SongDeduplicationEngine.shared.deduplicateAndFill(
                primaryTracks: candidatePool.shuffled(),
                candidatePool: candidatePool,
                targetCount: 10,
                excludedKeys: placedCanonicalKeys
            )
        )

        var shelfUsedKeys = Set<String>()
        func buildMixRow(_ sources: [VideoItem], minTarget: Int = 4, maxItems: Int = 4) -> [VideoItem] {
            var picked: [VideoItem] = []
            var seenIds = Set<String>()
            let fallbackTracks = VideoRepository.getMusicTracks()
            let combinedPool = (sources + candidatePool + fallbackTracks).filter { seenIds.insert($0.id).inserted }
            for item in combinedPool {
                if picked.count >= maxItems { break }
                if profile.isTrackHidden(item.id) || item.id.hasPrefix("channel_") { continue }
                let artistVal = item.artist.isEmpty ? item.channelName : item.artist
                let k = "\(MusicMetadataEngine.shared.normalizeMatchKey(item.title)):::\(MusicMetadataEngine.shared.normalizeMatchKey(artistVal))"
                if k.count > 3 && shelfUsedKeys.insert(k).inserted {
                    picked.append(item)
                }
            }
            if picked.count < minTarget {
                for fb in fallbackTracks {
                    if picked.count >= minTarget { break }
                    if !picked.contains(where: { $0.id == fb.id }) { picked.append(fb) }
                }
            }
            return picked
        }

        let listeningSources = (becauseYouListenedPair?.tracks ?? []) + mostPlayed + continueListening + Array(dynamicDiscoveryTracks.dropFirst(min(4, dynamicDiscoveryTracks.count)))
        let popularSources = YouTubeSyncEngine.shared.musicFeed.trendingCharts + trendingInGenre + VideoRepository.getMusicTracks().shuffled()
        let discoverSources = discoverWeeklyTracks + hiddenGems + recentlyDiscovered
        let dailyMixSources = dailyMixes.flatMap { $0.tracks } + likedPlaylist + spotifyPlaylistTracks + genreSections.flatMap { $0.tracks }

        let songMixShelves: [SongMixShelf] = [
            SongMixShelf(
                id: "mix_recommended",
                title: "Recommended for You",
                subtitle: "Tailored to your taste",
                tracks: buildMixRow(cleanRecommended + cleanMadeForYou)
            ),
            SongMixShelf(
                id: "mix_listening",
                title: "Based on Your Listening",
                subtitle: becauseYouListenedPair != nil ? "Inspired by \(becauseYouListenedPair!.artist)" : "Inspired by your recent plays",
                tracks: buildMixRow(listeningSources)
            ),
            SongMixShelf(
                id: "mix_popular",
                title: "Popular Right Now",
                subtitle: "Top charts & trending tracks",
                tracks: buildMixRow(popularSources)
            ),
            SongMixShelf(
                id: "mix_discover",
                title: "Discover New Music",
                subtitle: "Fresh releases & similar artists",
                tracks: buildMixRow(discoverSources)
            ),
            SongMixShelf(
                id: "mix_daily",
                title: "Your Daily Mix",
                subtitle: "Mixed for non-stop listening",
                tracks: buildMixRow(dailyMixSources)
            )
        ]

        let finalFeed = SmartHomeFeed(
            madeForYou: cleanMadeForYou,
            recommendedForYou: cleanRecommended,
            discoverWeekly: discoverWeeklyTracks,
            dailyMixes: dailyMixes,
            songMixShelves: songMixShelves,
            becauseYouListenedTo: becauseYouListenedPair,
            yourFavouriteGenres: genreSections,
            continueListening: continueListening,
            yourMostPlayed: mostPlayed,
            recentlyDiscovered: recentlyDiscovered,
            hiddenGems: hiddenGems,
            trendingInFavouriteGenres: trendingInGenre,
            similarToPlaylist: similarToPlaylist,
            moodRecommendations: moodTracks,
            isLoading: false
        )
        
        self.feedState = finalFeed
        return finalFeed
    }

    func tuneSearchResultsForUser(
        query: String,
        rawResults: [VideoItem],
        isMusicOnly: Bool
    ) -> [VideoItem] {
        guard rawResults.count > 1 else { return rawResults }

        let profile = UserTasteProfile.shared
        let topArtists = profile.getTopArtists(limit: 10)
        let topArtistWeights: [(String, Float)] = topArtists.enumerated().map { idx, a in
            (a.artistName.lowercased().trimmingCharacters(in: .whitespacesAndNewlines), max(0.25, 1.0 - Float(idx) * 0.08))
        }
        let topGenres = profile.getTopGenres(limit: 5)
            .map { $0.genre.lowercased().trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        let userPlaylists = UserDataRepository.shared.playlists
        let rawHistory = UserDataRepository.shared.history
        let rawLiked = userPlaylists.first(where: { $0.id == "liked_videos" })?.videos ?? []
        let likedPlaylist = isMusicOnly ? MusicContentClassifier.shared.filterMusicOnly(rawLiked) : rawLiked
        let relevantHistory = isMusicOnly ? MusicContentClassifier.shared.filterMusicOnly(rawHistory) : rawHistory
        let likedIds = Set(likedPlaylist.map { $0.id })
        let historyIds = Set(relevantHistory.map { $0.id })
        let libraryArtists = Set(
            (likedPlaylist + Array(relevantHistory.prefix(30)))
                .map { profile.extractArtist($0).lowercased().trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && $0 != "youtube music" && $0 != "youtube creator" }
        )

        let qLower = query.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        let qTokens = qLower.split(separator: " ").map { String($0) }.filter { $0.count >= 2 }

        let channels = rawResults.filter { $0.category == "Channel" || $0.id.hasPrefix("channel_") }
        let nonChannels = rawResults.filter { $0.category != "Channel" && !$0.id.hasPrefix("channel_") }
            .filter { item in
                let art = profile.extractArtist(item)
                return art.isEmpty || !profile.isArtistHidden(art)
            }

        let scored: [(VideoItem, Float)] = nonChannels.enumerated().map { idx, item in
            let titleLower = item.title.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
            let artistClean = profile.extractArtist(item).lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
            let channelLower = item.channelName.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
            let albumLower = item.album.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
            let combinedText = "\(titleLower) \(artistClean) \(channelLower) \(item.mood.lowercased()) \(item.category.lowercased())"

            var score: Float = max(0.10, 1.0 - Float(idx) * 0.025)

            let combinedMeta = "\(titleLower) \(artistClean) \(channelLower)"
            if titleLower == qLower || titleLower.hasPrefix(qLower) {
                score += 2.60
            } else if !qTokens.isEmpty {
                let matchedCount = qTokens.filter { combinedMeta.contains($0) }.count
                let ratio = Float(matchedCount) / Float(qTokens.count)
                if matchedCount == qTokens.count {
                    score += 1.65
                } else {
                    score += (ratio * 0.70) - (1.0 - ratio) * 0.85
                }
            }

            if let (_, weight) = topArtistWeights.first(where: { fav, _ in
                !fav.isEmpty && (artistClean.contains(fav) || (!artistClean.isEmpty && fav.contains(artistClean)) || channelLower.contains(fav))
            }) {
                score += 0.16 * weight
            }

            if !artistClean.isEmpty && libraryArtists.contains(where: { artistClean.contains($0) || $0.contains(artistClean) }) {
                score += 0.10
            }
            if likedIds.contains(item.id) { score += 0.10 }
            if historyIds.contains(item.id) { score += 0.06 }

            if topGenres.contains(where: { combinedText.contains($0) }) {
                score += 0.06
            }

            if isMusicOnly {
                let asksVideo = qLower.contains("video") || qLower.contains(" mv") || qLower.contains("visual")
                let isAtvAudio = item.musicVideoType == "MUSIC_VIDEO_TYPE_ATV" ||
                    (item.views.caseInsensitiveCompare("Song") == .orderedSame && item.musicVideoType != "MUSIC_VIDEO_TYPE_OMV" && item.musicVideoType != "MUSIC_VIDEO_TYPE_UGC")
                let isOmvVideo = item.musicVideoType == "MUSIC_VIDEO_TYPE_OMV" ||
                    item.musicVideoType == "MUSIC_VIDEO_TYPE_UGC" ||
                    item.views.caseInsensitiveCompare("Video") == .orderedSame ||
                    item.category.caseInsensitiveCompare("Music Video") == .orderedSame
                if !asksVideo {
                    if isAtvAudio { score += 0.95 }
                    if isOmvVideo { score -= 0.70 }
                }
                if item.isMusicTrack || (!albumLower.isEmpty && albumLower != "single") {
                    score += 0.14
                }
            }

            return (item, score)
        }.sorted { $0.1 > $1.1 }

        var seen = Set<String>()
        return (channels + scored.map { $0.0 }).filter { seen.insert($0.id).inserted }
    }

    func getPersonalizedSearchExpansionQuery(query: String, isMusicOnly: Bool) -> String? {
        guard isMusicOnly else { return nil }
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let words = trimmed.split(separator: " ")
        guard !words.isEmpty && words.count <= 3 else { return nil }
        let lower = trimmed.lowercased()
        guard let topArtist = UserTasteProfile.shared.getTopArtists(limit: 3)
            .map({ $0.artistName.trimmingCharacters(in: .whitespacesAndNewlines) })
            .first(where: { !$0.isEmpty && !lower.contains($0.lowercased()) }) else {
            return nil
        }
        return "\(trimmed) \(topArtist)"
    }

    func getPersonalizedPresetChips(isMusic: Bool) -> [String] {
        if !isMusic {
            return ["Trending News", "Tech Review", "Coding", "Podcasts", "Documentaries", "Live Music"]
        }
        let favArtists = UserTasteProfile.shared.getTopArtists(limit: 4)
            .map { $0.artistName.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        let favGenres = UserTasteProfile.shared.getTopGenres(limit: 2)
            .map { "\($0.genre.trimmingCharacters(in: .whitespacesAndNewlines)) songs" }
            .filter { $0.count > 6 }
        let historyArtists = MusicContentClassifier.shared.filterMusicOnly(UserDataRepository.shared.history)
            .map { UserTasteProfile.shared.extractArtist($0).trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && $0 != "YouTube Music" && $0 != "YouTube Creator" }

        var seen = Set<String>()
        let raw = favArtists + Array(historyArtists.prefix(3)) + favGenres + ["Lofi Beats", "The Weeknd", "Late Night Mix", "Workout Mix"]
        return Array(raw.filter { seen.insert($0).inserted }.prefix(8))
    }
}
