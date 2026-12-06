import SwiftUI

struct YouTubeMusicHomeView: View {
    let onTrackSelected: (VideoItem, [VideoItem]) -> Void
    var onPlaylistClick: ((UserPlaylist) -> Void)? = nil
    let scrollToTopTrigger: Int

    @ObservedObject var syncEngine = YouTubeSyncEngine.shared
    @ObservedObject var userData = UserDataRepository.shared
    @ObservedObject var recEngine = RecommendationEngine.shared
    @ObservedObject var accountRepo = AccountRepository.shared

    @State private var isRefreshing = false

    private var smartFeed: SmartHomeFeed {
        recEngine.feedState
    }

    private var madeForYouList: [VideoItem] {
        if !smartFeed.madeForYou.isEmpty {
            return SongDeduplicationEngine.shared.ensureNoConsecutiveDuplicates(smartFeed.madeForYou)
        }
        return quickPicks
    }

    private var quickPicks: [VideoItem] {
        syncEngine.musicFeed.quickPicks.isEmpty ? VideoRepository.getMusicTracks() : syncEngine.musicFeed.quickPicks
    }

    private var listenAgain: [VideoItem] {
        syncEngine.musicFeed.listenAgain.isEmpty ? VideoRepository.getMusicTracks() : syncEngine.musicFeed.listenAgain
    }

    private var albumsList: [AlbumItem] {
        AlbumDataRepository.shared.getAllAlbums()
    }

    private var allMusicTracks: [VideoItem] {
        SongDeduplicationEngine.shared.deduplicate(madeForYouList + quickPicks + listenAgain + syncEngine.musicFeed.trendingCharts)
    }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    Color.clear.frame(height: 1).id("MUSIC_TOP")

                    // Section 0: SONG MIXES — Horizontally swipeable vertical 4-song mixes (YouTube Music layout + right peek)
                    if !smartFeed.songMixShelves.isEmpty {
                        let mixes = Array(smartFeed.songMixShelves.prefix(5).filter { !$0.tracks.isEmpty })
                        let columnWidth = max(UIScreen.main.bounds.width - 56, 260)

                        if !mixes.isEmpty {
                            VStack(alignment: .leading, spacing: 12) {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(mixes[0].title.uppercased())
                                            .font(.system(size: 11, weight: .bold))
                                            .tracking(0.8)
                                            .foregroundColor(Color(hex: 0x909090))
                                        Text("Song Mixes")
                                            .font(.system(size: 22, weight: .bold))
                                            .foregroundColor(.white)
                                    }
                                    Spacer()
                                    if let firstTrack = mixes[0].tracks.first {
                                        Button(action: { onTrackSelected(firstTrack, mixes[0].tracks) }) {
                                            Text("Play all")
                                                .font(.system(size: 12, weight: .semibold))
                                                .foregroundColor(.white)
                                                .padding(.horizontal, 14)
                                                .padding(.vertical, 6)
                                                .background(Color.white.opacity(0.10))
                                                .clipShape(Capsule())
                                                .overlay(
                                                    Capsule()
                                                        .strokeBorder(Color.white.opacity(0.22), lineWidth: 1)
                                                )
                                        }
                                    }
                                }
                                .padding(.horizontal, 14)

                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(alignment: .top, spacing: 14) {
                                        ForEach(mixes) { shelf in
                                            VStack(spacing: 10) {
                                                ForEach(Array(shelf.tracks.prefix(4))) { song in
                                                    let baseArt = song.artist.isEmpty ? song.channelName : song.artist
                                                    let artistDisp = song.featuredArtists.isEmpty ? baseArt : "\(baseArt) (feat. \(song.featuredArtists))"
                                                    let metaSuffix: String = {
                                                        if !song.views.isEmpty && song.views.caseInsensitiveCompare("Song") != .orderedSame && song.views.caseInsensitiveCompare("Top Result") != .orderedSame {
                                                            return " • \(song.views)"
                                                        } else if !song.album.isEmpty && song.album.caseInsensitiveCompare("Single") != .orderedSame {
                                                            return " • \(song.album)"
                                                        }
                                                        return ""
                                                    }()

                                                    HStack(spacing: 12) {
                                                        DoubleTapLikeArtwork(
                                                            track: song,
                                                            onSingleTap: { onTrackSelected(song, shelf.tracks) }
                                                        ) {
                                                            CachedArtworkView(
                                                                url: song.thumbnailUrl,
                                                                videoId: song.id,
                                                                cornerRadius: 6
                                                            )
                                                            .frame(width: 52, height: 52)
                                                        }

                                                        Button(action: { onTrackSelected(song, shelf.tracks) }) {
                                                            HStack {
                                                                VStack(alignment: .leading, spacing: 2) {
                                                                    Text(song.title)
                                                                        .font(.system(size: 14, weight: .medium))
                                                                        .foregroundColor(.white)
                                                                        .lineLimit(1)
                                                                    Text("\(artistDisp)\(metaSuffix)")
                                                                        .font(.system(size: 12))
                                                                        .foregroundColor(Color(hex: 0x9E9E9E))
                                                                        .lineLimit(1)
                                                                }
                                                                Spacer(minLength: 0)
                                                            }
                                                        }

                                                        Menu {
                                                            Button(action: { MediaPlaybackService.shared.playNext(song) }) {
                                                                Label("Play Next", systemImage: "text.insert")
                                                            }
                                                            Button(action: { MediaPlaybackService.shared.addToQueue(song) }) {
                                                                Label("Add to Queue", systemImage: "text.badge.plus")
                                                            }
                                                            Button(action: { MediaPlaybackService.shared.playSimilarMusic(song) }) {
                                                                Label("Play Similar Music", systemImage: "dot.radiowaves.left.and.right")
                                                            }
                                                            Button(action: { userData.toggleLike(song) }) {
                                                                Label(userData.isLiked(song.id) ? "Unlike" : "Like", systemImage: userData.isLiked(song.id) ? "heart.slash" : "heart.fill")
                                                            }
                                                            Button(action: { userData.startDownload(video: song) }) {
                                                                Label(userData.isDownloaded(id: song.id) ? "Downloaded" : "Download", systemImage: "arrow.down.circle")
                                                            }
                                                        } label: {
                                                            Image(systemName: "ellipsis")
                                                                .font(.system(size: 15))
                                                                .foregroundColor(Color(hex: 0xAAAAAA))
                                                                .rotationEffect(.degrees(90))
                                                                .frame(width: 32, height: 32)
                                                        }
                                                    }
                                                    .songContextMenu(
                                                        track: song,
                                                        queue: shelf.tracks,
                                                        onPlay: onTrackSelected,
                                                        onAlbumClick: onPlaylistClick
                                                    )
                                                }
                                            }
                                            .frame(width: columnWidth)
                                        }
                                    }
                                    .padding(.horizontal, 14)
                                }
                            }
                        }
                    }

                    if isRefreshing {
                        HStack {
                            Spacer()
                            ProgressView()
                                .progressViewStyle(CircularProgressViewStyle(tint: AppTheme.ytMusicRedAccent))
                            Spacer()
                        }
                        .padding(.vertical, 4)
                    }

                    // Section 1: Made For You (Personalized Quick Picks - strictly deduplicated)
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("MADE FOR YOU")
                                    .font(.system(size: 11, weight: .bold))
                                    .tracking(0.8)
                                    .foregroundColor(Color(hex: 0x909090))
                                Text("Made For You")
                                    .font(.system(size: 22, weight: .bold))
                                    .foregroundColor(.white)
                            }
                            Spacer()
                            HStack(spacing: 8) {
                                Button(action: {
                                    guard !isRefreshing else { return }
                                    Task {
                                        isRefreshing = true
                                        await recEngine.refreshHomeFeed(selectedMood: nil, forceRefresh: true)
                                        isRefreshing = false
                                    }
                                }) {
                                    HStack(spacing: 5) {
                                        Image(systemName: "arrow.clockwise")
                                            .font(.system(size: 11, weight: .semibold))
                                        Text("Refresh")
                                            .font(.system(size: 12, weight: .semibold))
                                    }
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .background(Color.white.opacity(0.10))
                                    .clipShape(RoundedRectangle(cornerRadius: 16))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 16)
                                            .strokeBorder(LiquidGlassDefaults.borderSpecular, lineWidth: 1)
                                    )
                                }

                                Button(action: {
                                    if let first = madeForYouList.first {
                                        onTrackSelected(first, madeForYouList)
                                    }
                                }) {
                                    Text("Play all")
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundColor(.white)
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 6)
                                        .background(Color.white.opacity(0.10))
                                        .clipShape(RoundedRectangle(cornerRadius: 16))
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 16)
                                                .strokeBorder(LiquidGlassDefaults.borderSpecular, lineWidth: 1)
                                        )
                                }
                            }
                        }
                        .padding(.horizontal, 14)

                        LazyVStack(spacing: 10) {
                            ForEach(madeForYouList.prefix(8)) { track in
                                HStack(spacing: 12) {
                                    DoubleTapLikeArtwork(
                                        track: track,
                                        onSingleTap: { onTrackSelected(track, madeForYouList) }
                                    ) {
                                        CachedArtworkView(
                                            url: track.thumbnailUrl,
                                            videoId: track.id,
                                            cornerRadius: 6
                                        )
                                        .frame(width: 52, height: 52)
                                    }

                                    Button(action: { onTrackSelected(track, madeForYouList) }) {
                                        HStack {
                                            VStack(alignment: .leading, spacing: 3) {
                                                Text(track.title)
                                                    .font(.system(size: 14, weight: .medium))
                                                    .foregroundColor(.white)
                                                    .lineLimit(1)
                                                Text("\(track.artist.isEmpty ? track.channelName : track.artist) • \(track.duration)")
                                                    .font(.system(size: 12))
                                                    .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                    .lineLimit(1)
                                            }
                                            Spacer()
                                            Image(systemName: "play.circle")
                                                .font(.system(size: 20))
                                                .foregroundColor(AppTheme.ytMusicTextSecondary)
                                        }
                                    }
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 4)
                                .songContextMenu(
                                    track: track,
                                    queue: madeForYouList,
                                    onPlay: onTrackSelected,
                                    onAlbumClick: onPlaylistClick
                                )
                            }
                        }
                    }

                    // Section 2: Albums & Mixtapes (Curated + User releases)
                    if !albumsList.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("POPULAR RELEASES")
                                    .font(.system(size: 11, weight: .bold))
                                    .tracking(0.8)
                                    .foregroundColor(Color(hex: 0x909090))
                                Text("Albums & Mixtapes")
                                    .font(.system(size: 20, weight: .bold))
                                    .foregroundColor(.white)
                            }
                            .padding(.horizontal, 14)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 14) {
                                    ForEach(albumsList) { album in
                                        Button(action: {
                                            let playlist = AlbumDataRepository.shared.toUserPlaylist(album: album)
                                            onPlaylistClick?(playlist)
                                        }) {
                                            VStack(alignment: .leading, spacing: 6) {
                                                AsyncImage(url: URL(string: album.artworkUrl)) { image in
                                                    image.resizable().aspectRatio(contentMode: .fill)
                                                } placeholder: {
                                                    Rectangle().fill(Color(hex: 0x1E1E24))
                                                }
                                                .frame(width: 140, height: 140)
                                                .cornerRadius(10)
                                                .clipped()
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 10)
                                                        .stroke(Color.white.opacity(0.08), lineWidth: 1)
                                                )

                                                Text(album.title)
                                                    .font(.system(size: 13, weight: .semibold))
                                                    .foregroundColor(.white)
                                                    .lineLimit(1)
                                                    .frame(width: 140, alignment: .leading)

                                                Text("\(album.artist) • \(album.year)")
                                                    .font(.system(size: 11))
                                                    .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                    .lineLimit(1)
                                                    .frame(width: 140, alignment: .leading)
                                            }
                                        }
                                    }
                                }
                                .padding(.horizontal, 14)
                            }
                        }
                    }

                    // Section 3: Daily Mixes (Mix 1 to Mix 5)
                    if !smartFeed.dailyMixes.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("YOUR PERSONAL SOUNDTRACK")
                                    .font(.system(size: 11, weight: .bold))
                                    .tracking(0.8)
                                    .foregroundColor(Color(hex: 0x909090))
                                Text("Daily Mixes")
                                    .font(.system(size: 20, weight: .bold))
                                    .foregroundColor(.white)
                            }
                            .padding(.horizontal, 14)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 14) {
                                    ForEach(smartFeed.dailyMixes) { mix in
                                        Button(action: {
                                            let pl = UserPlaylist(
                                                id: mix.id,
                                                title: mix.title,
                                                description: mix.description,
                                                videos: mix.tracks,
                                                isSystem: false,
                                                customCoverUrl: mix.coverUrl
                                            )
                                            onPlaylistClick?(pl)
                                        }) {
                                            VStack(alignment: .leading, spacing: 6) {
                                                if let cover = mix.coverUrl, !cover.isEmpty {
                                                    AsyncImage(url: URL(string: cover)) { img in
                                                        img.resizable().aspectRatio(contentMode: .fill)
                                                    } placeholder: {
                                                        Rectangle().fill(Color(hex: 0x1E1E24))
                                                    }
                                                    .frame(width: 140, height: 140)
                                                    .cornerRadius(10)
                                                    .clipped()
                                                } else {
                                                    ZStack {
                                                        RoundedRectangle(cornerRadius: 10)
                                                            .fill(LinearGradient(
                                                                colors: [Color(hex: 0x6D28D9), Color(hex: 0x311042)],
                                                                startPoint: .topLeading,
                                                                endPoint: .bottomTrailing
                                                            ))
                                                        Image(systemName: "music.note.list")
                                                            .font(.system(size: 32))
                                                            .foregroundColor(.white)
                                                    }
                                                    .frame(width: 140, height: 140)
                                                }

                                                Text(mix.title)
                                                    .font(.system(size: 13, weight: .bold))
                                                    .foregroundColor(.white)
                                                    .lineLimit(1)
                                                    .frame(width: 140, alignment: .leading)

                                                Text(mix.subtitle)
                                                    .font(.system(size: 11))
                                                    .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                    .lineLimit(2)
                                                    .frame(width: 140, alignment: .leading)
                                            }
                                        }
                                    }
                                }
                                .padding(.horizontal, 14)
                            }
                        }
                    }

                    // Section 4: Because You Listened To...
                    if let because = smartFeed.becauseYouListenedTo, !because.tracks.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("SIMILAR TO YOUR TASTE")
                                    .font(.system(size: 11, weight: .bold))
                                    .tracking(0.8)
                                    .foregroundColor(Color(hex: 0x909090))
                                Text("Because you listened to \(because.artist)")
                                    .font(.system(size: 20, weight: .bold))
                                    .foregroundColor(.white)
                            }
                            .padding(.horizontal, 14)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 12) {
                                    ForEach(because.tracks) { track in
                                        VStack(alignment: .leading, spacing: 6) {
                                            DoubleTapLikeArtwork(
                                                track: track,
                                                onSingleTap: { onTrackSelected(track, because.tracks) }
                                            ) {
                                                CachedArtworkView(
                                                    url: track.thumbnailUrl,
                                                    videoId: track.id,
                                                    cornerRadius: 10
                                                )
                                                .frame(width: 130, height: 130)
                                            }

                                            Button(action: { onTrackSelected(track, because.tracks) }) {
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(track.title)
                                                        .font(.system(size: 13, weight: .medium))
                                                        .foregroundColor(.white)
                                                        .lineLimit(1)
                                                        .frame(width: 130, alignment: .leading)

                                                    Text(track.artist.isEmpty ? track.channelName : track.artist)
                                                        .font(.system(size: 11))
                                                        .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                        .lineLimit(1)
                                                        .frame(width: 130, alignment: .leading)
                                                }
                                            }
                                        }
                                        .songContextMenu(
                                            track: track,
                                            queue: because.tracks,
                                            onPlay: onTrackSelected,
                                            onAlbumClick: onPlaylistClick
                                        )
                                    }
                                }
                                .padding(.horizontal, 14)
                            }
                        }
                    }

                    // Section 5: Listen Again
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Listen again")
                            .font(.system(size: 20, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 14)

                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 12) {
                                ForEach(listenAgain) { track in
                                    VStack(alignment: .leading, spacing: 6) {
                                        DoubleTapLikeArtwork(
                                            track: track,
                                            onSingleTap: { onTrackSelected(track, listenAgain) }
                                        ) {
                                            CachedArtworkView(
                                                url: track.thumbnailUrl,
                                                videoId: track.id,
                                                cornerRadius: 10
                                            )
                                            .frame(width: 130, height: 130)
                                        }

                                        Button(action: { onTrackSelected(track, listenAgain) }) {
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(track.title)
                                                    .font(.system(size: 13, weight: .medium))
                                                    .foregroundColor(.white)
                                                    .lineLimit(1)
                                                    .frame(width: 130, alignment: .leading)

                                                Text(track.artist.isEmpty ? track.channelName : track.artist)
                                                    .font(.system(size: 11))
                                                    .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                    .lineLimit(1)
                                                    .frame(width: 130, alignment: .leading)
                                            }
                                        }
                                    }
                                    .songContextMenu(
                                        track: track,
                                        queue: listenAgain,
                                        onPlay: onTrackSelected,
                                        onAlbumClick: onPlaylistClick
                                    )
                                }
                            }
                            .padding(.horizontal, 14)
                        }
                    }

                    // Section 6: Hidden Gems
                    if !smartFeed.hiddenGems.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("DEEP CUTS")
                                    .font(.system(size: 11, weight: .bold))
                                    .tracking(0.8)
                                    .foregroundColor(Color(hex: 0x909090))
                                Text("Hidden Gems")
                                    .font(.system(size: 20, weight: .bold))
                                    .foregroundColor(.white)
                            }
                            .padding(.horizontal, 14)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 12) {
                                    ForEach(smartFeed.hiddenGems) { track in
                                        VStack(alignment: .leading, spacing: 6) {
                                            DoubleTapLikeArtwork(
                                                track: track,
                                                onSingleTap: { onTrackSelected(track, smartFeed.hiddenGems) }
                                            ) {
                                                CachedArtworkView(
                                                    url: track.thumbnailUrl,
                                                    videoId: track.id,
                                                    cornerRadius: 10
                                                )
                                                .frame(width: 130, height: 130)
                                            }

                                            Button(action: { onTrackSelected(track, smartFeed.hiddenGems) }) {
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(track.title)
                                                        .font(.system(size: 13, weight: .medium))
                                                        .foregroundColor(.white)
                                                        .lineLimit(1)
                                                        .frame(width: 130, alignment: .leading)

                                                    Text(track.artist.isEmpty ? track.channelName : track.artist)
                                                        .font(.system(size: 11))
                                                        .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                        .lineLimit(1)
                                                        .frame(width: 130, alignment: .leading)
                                                }
                                            }
                                        }
                                        .songContextMenu(
                                            track: track,
                                            queue: smartFeed.hiddenGems,
                                            onPlay: onTrackSelected,
                                            onAlbumClick: onPlaylistClick
                                        )
                                    }
                                }
                                .padding(.horizontal, 14)
                            }
                        }
                    }

                    // Section 7: Trending & Charts
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Trending & Charts")
                            .font(.system(size: 20, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 14)

                        LazyVStack(spacing: 10) {
                            ForEach(Array(syncEngine.musicFeed.trendingCharts.prefix(8).enumerated()), id: \.element.id) { idx, track in
                                HStack(spacing: 12) {
                                    Text("\(idx + 1)")
                                        .font(.system(size: 15, weight: .bold))
                                        .foregroundColor(AppTheme.ytMusicTextSecondary)
                                        .frame(width: 24)

                                    DoubleTapLikeArtwork(
                                        track: track,
                                        onSingleTap: { onTrackSelected(track, syncEngine.musicFeed.trendingCharts) }
                                    ) {
                                        CachedArtworkView(
                                            url: track.thumbnailUrl,
                                            videoId: track.id,
                                            cornerRadius: 6
                                        )
                                        .frame(width: 48, height: 48)
                                    }

                                    Button(action: { onTrackSelected(track, syncEngine.musicFeed.trendingCharts) }) {
                                        HStack {
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(track.title)
                                                    .font(.system(size: 14, weight: .medium))
                                                    .foregroundColor(.white)
                                                    .lineLimit(1)
                                                Text(track.artist.isEmpty ? track.channelName : track.artist)
                                                    .font(.system(size: 12))
                                                    .foregroundColor(AppTheme.ytMusicTextSecondary)
                                                    .lineLimit(1)
                                            }
                                            Spacer()
                                        }
                                    }
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 4)
                                .songContextMenu(
                                    track: track,
                                    queue: syncEngine.musicFeed.trendingCharts,
                                    onPlay: onTrackSelected,
                                    onAlbumClick: onPlaylistClick
                                )
                            }
                        }
                    }
                    .padding(.bottom, 120)
                }
                .padding(.top, 8)
            }
            .refreshable {
                if accountRepo.isSignedIn || syncEngine.hasAuthCookies() {
                    await syncEngine.syncAllUserData()
                }
                _ = await syncEngine.fetchMusicHomeFeed(mood: nil, forceRefresh: true)
                _ = await recEngine.refreshHomeFeed(selectedMood: nil, forceRefresh: true)
            }
            .onChange(of: scrollToTopTrigger) { _ in
                withAnimation {
                    proxy.scrollTo("MUSIC_TOP", anchor: .top)
                }
            }
        }
        .task(id: "\(accountRepo.currentAccount?.id ?? "guest")_\(userData.playlists.count)_\(userData.history.count)") {
            isRefreshing = true
            _ = await syncEngine.fetchMusicHomeFeed(mood: nil)
            _ = await recEngine.refreshHomeFeed(selectedMood: nil)
            isRefreshing = false
        }
    }
}
