import AVFoundation
import AVKit
import SwiftUI

struct MusicPlayerView: View {
    let track: VideoItem
    let isPlaying: Bool
    let onPlayPauseToggle: () -> Void
    let onCollapse: () -> Void
    let onNextTrack: () -> Void
    let onPrevTrack: () -> Void
    let onTrackSelected: (VideoItem) -> Void
    let isBackgroundPlay: Bool
    let onToggleBackgroundPlay: () -> Void
    let onSwitchToVideoMode: () -> Void
    var onAlbumClick: ((UserPlaylist) -> Void)? = nil

    @ObservedObject var playbackService = MediaPlaybackService.shared
    @ObservedObject var userData = UserDataRepository.shared
    @ObservedObject var jamEngine = ListenTogetherEngine.shared

    @State private var showInPlayerLyrics = false
    @State private var isUserScrubbing = false
    @State private var scrubPosition: Double = 0
    enum ActiveMusicPlayerSheet: String, Identifiable {
        case settings
        case addToPlaylist
        case jam
        case fixLyrics
        case moreOptions
        case audioQuality
        case equalizer
        case cast

        var id: String { rawValue }
    }

    @State private var activeSheet: ActiveMusicPlayerSheet? = nil
    @State private var showFullQueueScreen = false
    @State private var isResolvingAlbum = false
    @State private var unavailableAlbumTrack: VideoItem? = nil
    @State private var showUnavailableAlbumAlert = false
    @State private var isDownloaded = false
    @State private var downloadToastText: String? = nil
    @State private var lyricsResult: LyricsResult? = nil
    @State private var isLoadingLyrics = false
    @State private var customLyricsQuery = ""
    @State private var isSearchingCustomLyrics = false
    @State private var customLyricsResults: [LyricsSearchResultItem] = []
    @State private var wavePhase = false
    @State private var dragOffset: CGFloat = 0
    @AppStorage("auralix_eq_profile") private var selectedEqProfile = "Flat (Default)"

    var body: some View {
        GeometryReader { geo in
            let safeTop = geo.safeAreaInsets.top
            let safeBottom = geo.safeAreaInsets.bottom
            let availableHeight = geo.size.height - safeTop - safeBottom
            // Dynamic artwork sizing so cover art remains full, bold, and balanced
            let artSize = min(geo.size.width * 0.80, max(205, (availableHeight - 310) * 0.90))

            ZStack(alignment: .bottom) {
                // Main Full-screen Player Body
                VStack(spacing: 0) {
                    // Pinned Top Bar (Guaranteed visible directly below notch/status bar)
                    VStack(spacing: 4) {
                        // Drag Handle Indicator for smooth swipe down
                        RoundedRectangle(cornerRadius: 2)
                            .fill(Color.white.opacity(0.3))
                            .frame(width: 36, height: 4)
                            .padding(.top, 4)

                        topBar
                    }
                    .padding(.top, max(safeTop, 8))
                    .padding(.bottom, 4)

                    Spacer(minLength: 6)

                    // Square Artwork OR Synced Lyrics View + Audio Visualizer
                    VStack(spacing: 12) {
                        if showInPlayerLyrics {
                            VStack(spacing: 8) {
                                HStack {
                                    Text("LYRICS")
                                        .font(.system(size: 11, weight: .bold))
                                        .tracking(1.0)
                                        .foregroundColor(Color(hex: 0x3EA6FF))
                                    Spacer()
                                    Button(action: {
                                        let cleanT = SongMetadataExtractor.extract(
                                            title: track.title,
                                            rawArtist: track.artist,
                                            channelName: track.channelName
                                        )
                                        customLyricsQuery = [cleanT.songTitle, cleanT.primaryArtist]
                                            .filter { !$0.isEmpty }
                                            .joined(separator: " ")
                                        activeSheet = .fixLyrics
                                        Task {
                                            isSearchingCustomLyrics = true
                                            customLyricsResults = await LyricsEngine.shared.searchAlternativeLyrics(query: customLyricsQuery)
                                            isSearchingCustomLyrics = false
                                        }
                                    }) {
                                        HStack(spacing: 4) {
                                            Image(systemName: "magnifyingglass")
                                                .font(.system(size: 11, weight: .bold))
                                            Text("Fix Lyrics")
                                                .font(.system(size: 11, weight: .bold))
                                        }
                                        .foregroundColor(.white)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(Color.white.opacity(0.12))
                                        .clipShape(Capsule())
                                    }
                                    Button(action: { showInPlayerLyrics = false }) {
                                        Image(systemName: "xmark")
                                            .font(.system(size: 11, weight: .bold))
                                            .foregroundColor(.white)
                                            .frame(width: 26, height: 26)
                                            .background(Color.white.opacity(0.12))
                                            .clipShape(Circle())
                                    }
                                }
                                .padding(.horizontal, 14)
                                .padding(.top, 12)

                                if isLoadingLyrics {
                                    Spacer()
                                    ProgressView()
                                        .tint(AppTheme.ytMusicRedAccent)
                                    Spacer()
                                } else if let lyrics = lyricsResult, !lyrics.lines.isEmpty {
                                    SyncedLyricsView(
                                        lyrics: lyrics,
                                        currentTimeSeconds: playbackService.currentTimeSeconds,
                                        isUserScrubbing: isUserScrubbing,
                                        scrubPosition: scrubPosition,
                                        onSeek: { targetSec in
                                            playbackService.seekTo(seconds: targetSec)
                                        }
                                    )
                                } else {
                                    ScrollView {
                                        Text(track.lyrics.isEmpty ? "Lyrics are not currently available for this track. Tap 'Fix Lyrics' above to search manually." : track.lyrics)
                                            .font(.system(size: 15))
                                            .foregroundColor(Color(hex: 0xEEEEEE))
                                            .lineSpacing(6)
                                            .frame(maxWidth: .infinity, alignment: .leading)
                                            .padding(16)
                                    }
                                }
                            }
                            .frame(width: artSize, height: artSize)
                            .background(Color.white.opacity(0.06))
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .strokeBorder(Color.white.opacity(0.14), lineWidth: 1)
                            )
                        } else {
                            DoubleTapLikeArtwork(
                                track: track,
                                onSingleTap: {
                                    withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                                        showInPlayerLyrics = true
                                    }
                                }
                            ) {
                                CachedArtworkView(
                                    url: track.thumbnailUrl,
                                    videoId: track.id,
                                    cornerRadius: 16
                                )
                                .frame(width: artSize, height: artSize)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                                        .strokeBorder(Color.white.opacity(0.12), lineWidth: 1)
                                )
                                .shadow(color: Color(hex: 0xFF1744, alpha: 0.35), radius: 22, x: 0, y: 10)
                            }
                        }

                        // Animated Visualizer
                        if isPlaying {
                            HStack(spacing: 4) {
                                let activeHeights: [CGFloat] = [14, 7, 16, 9, 13]
                                let restHeights: [CGFloat] = [5, 14, 6, 13, 7]
                                ForEach(0..<5, id: \.self) { idx in
                                    RoundedRectangle(cornerRadius: 2)
                                        .fill(AppTheme.ytMusicRedAccent)
                                        .frame(width: 3, height: wavePhase ? activeHeights[idx] : restHeights[idx])
                                }
                                Text("High Quality Audio")
                                    .font(.system(size: 11, weight: .medium))
                                    .foregroundColor(Color(hex: 0xAAAAAA))
                                    .padding(.leading, 6)
                            }
                            .frame(height: 16)
                            .animation(.easeInOut(duration: 0.45).repeatForever(autoreverses: true), value: wavePhase)
                        } else {
                            Color.clear.frame(height: 16)
                        }
                    }

                    Spacer(minLength: 8)

                    // Title & Action Icons Section (PlaylistAdd, Download, Lyrics, Like)
                    HStack(spacing: 10) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(track.title)
                                .font(.system(size: 19, weight: .bold))
                                .foregroundColor(.white)
                                .lineLimit(1)

                            let primaryDisp = track.artist.isEmpty ? track.channelName : track.artist
                            let featDisp = track.featuredArtists.isEmpty ? "" : " • feat. \(track.featuredArtists)"
                            Text("\(primaryDisp)\(featDisp)")
                                .font(.system(size: 14))
                                .foregroundColor(Color(hex: 0xAAAAAA))
                                .lineLimit(1)
                        }

                        Spacer()

                        Button(action: { activeSheet = .addToPlaylist }) {
                            Image(systemName: "plus.circle")
                                .font(.system(size: 20))
                                .foregroundColor(.white)
                                .frame(width: 34, height: 34)
                        }

                        Button(action: {
                            userData.startDownload(video: track)
                        }) {
                            Image(systemName: userData.isDownloaded(id: track.id) ? "checkmark.circle.fill" : "arrow.down.circle")
                                .font(.system(size: 20))
                                .foregroundColor(userData.isDownloaded(id: track.id) ? AppTheme.ytMusicRedAccent : .white)
                                .frame(width: 34, height: 34)
                        }

                        Button(action: {
                            withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                                showInPlayerLyrics.toggle()
                            }
                        }) {
                            Image(systemName: "music.note")
                                .font(.system(size: 19, weight: .semibold))
                                .foregroundColor(showInPlayerLyrics ? Color(hex: 0x3EA6FF) : .white)
                                .frame(width: 34, height: 34)
                                .background(showInPlayerLyrics ? Color(hex: 0x1E3A5F) : Color.clear)
                                .clipShape(Circle())
                        }

                        Button(action: { userData.toggleLike(track) }) {
                            Image(systemName: userData.isLiked(track.id) ? "heart.fill" : "heart")
                                .font(.system(size: 20, weight: .medium))
                                .foregroundColor(userData.isLiked(track.id) ? Color(hex: 0x22D3EE) : .white)
                                .frame(width: 34, height: 34)
                        }
                    }
                    .padding(.horizontal, 22)

                    // Sleek YouTube Red Liquid Scrubber Bar
                    scrubberSection
                        .padding(.horizontal, 22)
                        .padding(.top, 10)

                    // Transport Controls
                    transportControlsSection
                        .padding(.horizontal, 20)
                        .padding(.top, 10)

                    // Amazon Music-Inspired Horizontal Action Row: [ Share ] [ Cast ] [ Queue ] [ More ⋮ ]
                    amazonActionRow
                        .padding(.horizontal, 20)
                        .padding(.top, 12)
                        .padding(.bottom, max(safeBottom, 14) + 6)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(
                LinearGradient(
                    colors: [Color(hex: 0x240A13), Color(hex: 0x12050A), Color(hex: 0x060606)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            )
            .offset(y: max(0, dragOffset))
            .gesture(
                DragGesture(minimumDistance: 10)
                    .onChanged { value in
                        if value.translation.height > 0 {
                            dragOffset = value.translation.height
                        }
                    }
                    .onEnded { value in
                        if value.translation.height > 80 || value.predictedEndTranslation.height > 150 {
                            withAnimation(.spring(response: 0.32, dampingFraction: 0.86)) {
                                onCollapse()
                            }
                        } else {
                            withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) {
                                dragOffset = 0
                            }
                        }
                    }
            )
        }
        .ignoresSafeArea()
        .onAppear { wavePhase = true }
        .onDisappear { dragOffset = 0 }
        .task(id: track.id) {
            isLoadingLyrics = true
            lyricsResult = await LyricsEngine.shared.getLyrics(
                trackTitle: track.originalTitle.isEmpty ? track.title : track.originalTitle,
                artistName: track.originalArtist.isEmpty ? (track.artist.isEmpty ? track.channelName : track.artist) : track.originalArtist,
                durationSeconds: Int(playbackService.durationSeconds),
                videoId: track.id,
                description: track.description,
                channelName: track.channelName,
                album: track.album
            )
            isLoadingLyrics = false
        }
        .onChange(of: playbackService.durationSeconds) { newDur in
            if newDur > 15 && !isLoadingLyrics && lyricsResult == nil {
                Task {
                    isLoadingLyrics = true
                    lyricsResult = await LyricsEngine.shared.getLyrics(
                        trackTitle: track.originalTitle.isEmpty ? track.title : track.originalTitle,
                        artistName: track.originalArtist.isEmpty ? (track.artist.isEmpty ? track.channelName : track.artist) : track.originalArtist,
                        durationSeconds: Int(newDur),
                        videoId: track.id,
                        description: track.description,
                        channelName: track.channelName,
                        album: track.album
                    )
                    isLoadingLyrics = false
                }
            }
        }
        .sheet(item: $activeSheet) { sheet in
            switch sheet {
            case .settings:
                PlayerBottomSheet(
                    appMode: .youtubeMusic,
                    onDismiss: { activeSheet = nil },
                    onOpenJam: { activeSheet = .jam }
                )
                .presentationDetents([.medium, .large])
            case .addToPlaylist:
                AddToPlaylistSheet(video: track) {
                    activeSheet = nil
                }
            case .jam:
                ListenTogetherSheet()
            case .fixLyrics:
                FixLyricsSearchSheet(
                    track: track,
                    query: $customLyricsQuery,
                    isSearching: $isSearchingCustomLyrics,
                    results: $customLyricsResults,
                    onSelect: { item in
                        let parsed = LyricsEngine.shared.parseCustomLrc(synced: item.syncedLyrics, plain: item.plainLyrics)
                        lyricsResult = parsed
                        LyricsEngine.shared.saveLyricsToDisk(videoId: track.id, result: parsed, isUserSelected: true)
                        activeSheet = nil
                    },
                    onDismiss: { activeSheet = nil }
                )
                .presentationDetents([.medium, .large])
            case .moreOptions:
                MoreOptionsSheetView(
                    track: track,
                    playingFromText: playingFromLabel,
                    eqSubtitle: selectedEqProfile,
                    qualitySubtitle: playbackService.playbackQuality,
                    onViewAlbum: {
                        activeSheet = nil
                        isResolvingAlbum = true
                        Task {
                            let resolved = await AlbumDataRepository.shared.resolveAlbumForTrack(track)
                            await MainActor.run {
                                isResolvingAlbum = false
                                if let alb = resolved {
                                    let playlist = AlbumDataRepository.shared.toUserPlaylist(album: alb)
                                    if let onAlbumClick = onAlbumClick {
                                        onAlbumClick(playlist)
                                    } else {
                                        unavailableAlbumTrack = track
                                        showUnavailableAlbumAlert = true
                                    }
                                } else {
                                    unavailableAlbumTrack = track
                                    showUnavailableAlbumAlert = true
                                }
                            }
                        }
                    },
                    onEqualizer: {
                        activeSheet = .equalizer
                    },
                    onAudioQuality: {
                        activeSheet = .audioQuality
                    },
                    onDismiss: { activeSheet = nil }
                )
                .presentationDetents([.height(340)])
            case .audioQuality:
                AudioQualitySheetView(onDismiss: { activeSheet = nil })
                    .presentationDetents([.height(360)])
            case .equalizer:
                EqualizerSheetView(onDismiss: { activeSheet = nil })
                    .presentationDetents([.height(520)])
            case .cast:
                CastDeviceSheetView(onDismiss: { activeSheet = nil })
                    .presentationDetents([.height(380)])
            }
        }
        .fullScreenCover(isPresented: $showFullQueueScreen) {
            MusicQueueSheetView(
                currentTrack: track,
                isPlaying: isPlaying,
                playingFromText: playingFromLabel,
                onPlayPauseToggle: onPlayPauseToggle,
                onTrackSelected: { selected in
                    onTrackSelected(selected)
                },
                onAlbumClick: { playlist in
                    showFullQueueScreen = false
                    onAlbumClick?(playlist)
                },
                onDismiss: { showFullQueueScreen = false }
            )
        }
        .alert(
            (unavailableAlbumTrack?.album.trimmingCharacters(in: .whitespacesAndNewlines).caseInsensitiveCompare("Single") == .orderedSame)
                ? "Single Release Info"
                : "Album information unavailable",
            isPresented: $showUnavailableAlbumAlert
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            let t = unavailableAlbumTrack ?? track
            let art = t.originalArtist.isEmpty ? (t.artist.isEmpty ? t.channelName : t.artist) : t.originalArtist
            if t.album.trimmingCharacters(in: .whitespacesAndNewlines).caseInsensitiveCompare("Single") == .orderedSame {
                Text("Track: \(t.title)\nArtist: \(art)\nRelease: Single (no separate multi-track album).")
            } else {
                Text("Album information is unavailable for \"\(t.title)\" by \(art).")
            }
        }
        .overlay {
            if isResolvingAlbum {
                ZStack {
                    Color.black.opacity(0.55).ignoresSafeArea()
                    HStack(spacing: 14) {
                        ZStack {
                            AsyncImage(url: URL(string: track.thumbnailUrl)) { img in
                                img.resizable().aspectRatio(contentMode: .fill)
                            } placeholder: {
                                Rectangle().fill(Color.white.opacity(0.08))
                            }
                            .frame(width: 48, height: 48)
                            .clipShape(RoundedRectangle(cornerRadius: 12))

                            RoundedRectangle(cornerRadius: 12)
                                .fill(Color.black.opacity(0.45))
                                .frame(width: 48, height: 48)

                            ProgressView()
                                .tint(Color(hex: 0x22D3EE))
                        }

                        VStack(alignment: .leading, spacing: 2) {
                            Text("Opening Album")
                                .font(.system(size: 15, weight: .bold))
                                .foregroundColor(.white)
                            Text("Fetching release & tracklist...")
                                .font(.system(size: 12))
                                .foregroundColor(Color(hex: 0x9EA4B8))
                        }
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 14)
                    .background(Color(hex: 0x14151E).opacity(0.96))
                    .clipShape(RoundedRectangle(cornerRadius: 20))
                    .overlay(
                        RoundedRectangle(cornerRadius: 20)
                            .strokeBorder(Color(hex: 0x22D3EE).opacity(0.32), lineWidth: 1)
                    )
                    .shadow(color: Color.black.opacity(0.45), radius: 18, x: 0, y: 8)
                }
            }
        }
        .overlay(alignment: .top) {
            VStack(spacing: 8) {
                if jamEngine.isInRoom {
                    HStack(spacing: 6) {
                        Button(action: { activeSheet = .jam }) {
                            HStack(spacing: 8) {
                                Circle()
                                    .fill(Color(red: 6/255, green: 182/255, blue: 212/255))
                                    .frame(width: 8, height: 8)
                                Text("Jam: \(jamEngine.roomCode ?? "") • \(jamEngine.participants.count) Friends")
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundColor(.white)
                                Image(systemName: "dot.radiowaves.left.and.right")
                                    .font(.system(size: 13, weight: .bold))
                                    .foregroundColor(Color(red: 139/255, green: 92/255, blue: 246/255))
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(Color(red: 22/255, green: 18/255, blue: 38/255).opacity(0.95))
                            .cornerRadius(20)
                            .overlay(
                                RoundedRectangle(cornerRadius: 20)
                                    .stroke(Color(red: 139/255, green: 92/255, blue: 246/255).opacity(0.8), lineWidth: 1)
                            )
                            .shadow(color: Color.black.opacity(0.4), radius: 8, y: 4)
                        }

                        // Quick reaction buttons right on music player screen!
                        ForEach(["🔥", "❤️", "🎵", "🚀"], id: \.self) { emoji in
                            Button(action: {
                                jamEngine.sendReaction(emoji)
                            }) {
                                Text(emoji)
                                    .font(.system(size: 13))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 4)
                                    .background(Color.white.opacity(0.12))
                                    .clipShape(Capsule())
                            }
                        }
                    }
                    .transition(.move(edge: .top).combined(with: .opacity))
                }

                if let dl = userData.currentDownload {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(dl.isComplete ? "✓ Download Complete" : "Downloading: \(dl.title)")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(.white)
                                .lineLimit(1)
                            Spacer()
                            Text(dl.isComplete ? "Ready" : "\(dl.progress)%")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(AppTheme.ytMusicRedAccent)
                        }
                        ProgressView(value: Double(dl.progress), total: 100.0)
                            .tint(AppTheme.ytMusicRedAccent)
                        Text(dl.bytesText)
                            .font(.system(size: 10))
                            .foregroundColor(Color.gray)
                    }
                    .padding(12)
                    .background(Color(hex: 0x161824))
                    .cornerRadius(12)
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(AppTheme.ytMusicRedAccent.opacity(0.4), lineWidth: 1))
                    .padding(.horizontal, 16)
                    .transition(.move(edge: .top).combined(with: .opacity))
                }

                if let msg = downloadToastText {
                    Text(msg)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(Color.black.opacity(0.85))
                        .cornerRadius(20)
                        .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color.white.opacity(0.2), lineWidth: 1))
                        .transition(.move(edge: .top).combined(with: .opacity))
                        .task {
                            try? await Task.sleep(nanoseconds: 2_500_000_000)
                            withAnimation { downloadToastText = nil }
                        }
                }
            }
            .padding(.top, 50)
        }
        .overlay {
            FloatingReactionsOverlay()
        }
    }

    // MARK: - Subviews

    private var topBar: some View {
        ZStack {
            HStack {
                Button(action: onCollapse) {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)
                        .frame(width: 38, height: 38)
                        .background(Color.white.opacity(0.12))
                        .clipShape(Circle())
                        .overlay(Circle().strokeBorder(LiquidGlassDefaults.borderSpecular, lineWidth: 1))
                        .shadow(color: Color.black.opacity(0.35), radius: 6, x: 0, y: 3)
                }

                Spacer()

                Button(action: { activeSheet = .settings }) {
                    Image(systemName: "slider.horizontal.3")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                        .frame(width: 38, height: 38)
                        .background(Color.white.opacity(0.12))
                        .clipShape(Circle())
                        .overlay(Circle().strokeBorder(LiquidGlassDefaults.borderSpecular, lineWidth: 1))
                        .shadow(color: Color.black.opacity(0.35), radius: 6, x: 0, y: 3)
                }
            }

            // Center Video Mode Switcher Pill
            Button(action: onSwitchToVideoMode) {
                HStack(spacing: 6) {
                    Image(systemName: "play.fill")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundColor(AppTheme.youTubeRed)
                    Text("Video")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(.white)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(
                    LinearGradient(
                        colors: [Color.white.opacity(0.18), Color.white.opacity(0.06)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
                .clipShape(Capsule())
                .overlay(Capsule().strokeBorder(LiquidGlassDefaults.borderSpecular, lineWidth: 1))
                .shadow(color: Color.black.opacity(0.35), radius: 6, x: 0, y: 3)
            }
        }
        .padding(.horizontal, 16)
    }

    private var scrubberSection: some View {
        let maxDur = max(playbackService.durationSeconds, 1.0)
        let displayTime = isUserScrubbing ? scrubPosition : playbackService.currentTimeSeconds
        let barHeight: CGFloat = isUserScrubbing ? 7.5 : 3.5
        let thumbDiameter: CGFloat = isUserScrubbing ? 19 : 12

        return VStack(spacing: 4) {
            GeometryReader { trackGeo in
                let totalWidth = max(trackGeo.size.width, 1)
                let progressFraction = max(0.0, min(displayTime / maxDur, 1.0))
                let playedWidth = totalWidth * progressFraction
                let thumbCenterX = min(max(playedWidth, thumbDiameter / 2), totalWidth - thumbDiameter / 2)

                ZStack(alignment: .leading) {
                    if isUserScrubbing {
                        Text(formatTime(scrubPosition))
                            .font(.system(size: 11, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(Color(hex: 0x1C1D24).opacity(0.94))
                            .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 6, style: .continuous)
                                    .strokeBorder(Color.white.opacity(0.16), lineWidth: 1)
                            )
                            .offset(x: min(max(thumbCenterX - 22, 0), max(totalWidth - 44, 0)), y: -26)
                    }

                    // Base Track
                    Capsule()
                        .fill(Color.white.opacity(0.22))
                        .frame(height: barHeight)

                    // Played Progress Track (YouTube Red)
                    Capsule()
                        .fill(
                            LinearGradient(
                                colors: [Color(hex: 0xFF1744), Color(hex: 0xFF4B4B)],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                        )
                        .frame(width: max(0, playedWidth), height: barHeight)

                    // Red Glowing Liquid Thumb
                    Circle()
                        .fill(Color(hex: 0xFF1744))
                        .frame(width: thumbDiameter, height: thumbDiameter)
                        .overlay(Circle().fill(Color.white).frame(width: isUserScrubbing ? 5 : 3.5, height: isUserScrubbing ? 5 : 3.5))
                        .shadow(color: Color(hex: 0xFF1744, alpha: 0.65), radius: isUserScrubbing ? 9 : 4)
                        .offset(x: thumbCenterX - thumbDiameter / 2)
                }
                .animation(.spring(response: 0.16, dampingFraction: 0.78), value: isUserScrubbing)
                .frame(height: 46)
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { gesture in
                            if !isUserScrubbing {
                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                isUserScrubbing = true
                            }
                            let boundedX = min(max(gesture.location.x, 0), totalWidth)
                            scrubPosition = (boundedX / totalWidth) * maxDur
                        }
                        .onEnded { gesture in
                            let boundedX = min(max(gesture.location.x, 0), totalWidth)
                            let target = (boundedX / totalWidth) * maxDur
                            scrubPosition = target
                            playbackService.seekTo(seconds: target)
                            isUserScrubbing = false
                        }
                )
            }
            .frame(height: 46)

            HStack {
                Text(formatTime(displayTime))
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(Color(hex: 0xAAAAAA))
                Spacer()
                Text(playbackService.durationSeconds > 0 ? formatTime(maxDur) : track.duration)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(Color(hex: 0xAAAAAA))
            }
        }
    }

    private var transportControlsSection: some View {
        HStack {
            Button(action: { playbackService.toggleShuffle() }) {
                Image(systemName: "shuffle")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundColor(playbackService.isShuffled ? Color(hex: 0x22D3EE) : Color.white.opacity(0.76))
                    .frame(width: 42, height: 42)
                    .background(playbackService.isShuffled ? Color(hex: 0x22D3EE).opacity(0.16) : Color.white.opacity(0.06))
                    .clipShape(Circle())
                    .overlay(
                        Circle()
                            .strokeBorder(playbackService.isShuffled ? Color(hex: 0x22D3EE).opacity(0.55) : Color.white.opacity(0.08), lineWidth: 1)
                    )
            }

            Spacer()

            Button(action: onPrevTrack) {
                Image(systemName: "backward.end.fill")
                    .font(.system(size: 26))
                    .foregroundColor(.white)
                    .frame(width: 46, height: 46)
            }

            Spacer()

            Button(action: onPlayPauseToggle) {
                ZStack {
                    Circle()
                        .fill(Color.white)
                        .frame(width: 64, height: 64)
                        .shadow(color: Color.black.opacity(0.35), radius: 8, x: 0, y: 4)
                    Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 28))
                        .foregroundColor(.black)
                }
            }

            Spacer()

            Button(action: onNextTrack) {
                Image(systemName: "forward.end.fill")
                    .font(.system(size: 26))
                    .foregroundColor(.white)
                    .frame(width: 46, height: 46)
            }

            Spacer()

            Button(action: { playbackService.toggleRepeat() }) {
                Image(systemName: playbackService.repeatMode == .one ? "repeat.1" : "repeat")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundColor(playbackService.repeatMode != .off ? Color(hex: 0x22D3EE) : Color.white.opacity(0.76))
                    .frame(width: 42, height: 42)
                    .background(playbackService.repeatMode != .off ? Color(hex: 0x22D3EE).opacity(0.16) : Color.white.opacity(0.06))
                    .clipShape(Circle())
                    .overlay(
                        Circle()
                            .strokeBorder(playbackService.repeatMode != .off ? Color(hex: 0x22D3EE).opacity(0.55) : Color.white.opacity(0.08), lineWidth: 1)
                    )
            }
        }
    }

    private var playingFromLabel: String {
        let alb = track.album.trimmingCharacters(in: .whitespacesAndNewlines)
        if !alb.isEmpty && alb.caseInsensitiveCompare("Unknown") != .orderedSame && alb.caseInsensitiveCompare("Single") != .orderedSame {
            return alb
        }
        return track.artist.isEmpty ? track.channelName : track.artist
    }

    private var amazonActionRow: some View {
        HStack {
            amazonCircleButton(icon: "square.and.arrow.up", action: shareCurrentTrack)
            Spacer()
            amazonCircleButton(icon: "airplayaudio", action: { activeSheet = .cast })
            Spacer()
            amazonCircleButton(icon: "text.line.first.and.arrowtriangle.forward", action: { showFullQueueScreen = true })
            Spacer()
            amazonCircleButton(icon: "ellipsis", action: { activeSheet = .moreOptions })
        }
        .padding(.horizontal, 12)
    }

    private func amazonCircleButton(icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 18, weight: .medium))
                .foregroundColor(.white)
                .frame(width: 46, height: 46)
                .background(Color.white.opacity(0.13))
                .clipShape(Circle())
                .overlay(
                    Circle()
                        .strokeBorder(Color.white.opacity(0.08), lineWidth: 1)
                )
        }
    }

    private func shareCurrentTrack() {
        let artistLabel = track.artist.isEmpty ? track.channelName : track.artist
        let shareText = "Listen to \(track.title) by \(artistLabel) on AURALIX: https://youtu.be/\(track.id)"
        let av = UIActivityViewController(activityItems: [shareText], applicationActivities: nil)
        if let root = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .flatMap({ $0.windows })
            .first(where: { $0.isKeyWindow })?.rootViewController {
            root.present(av, animated: true)
        }
    }

    private func formatTime(_ seconds: Double) -> String {
        let total = max(0, Int(seconds))
        let m = total / 60
        let s = total % 60
        return String(format: "%d:%02d", m, s)
    }
}

private struct MusicQueueSheetView: View {
    let currentTrack: VideoItem
    let isPlaying: Bool
    let playingFromText: String
    let onPlayPauseToggle: () -> Void
    let onTrackSelected: (VideoItem) -> Void
    let onAlbumClick: (UserPlaylist) -> Void
    let onDismiss: () -> Void

    @ObservedObject var playbackService = MediaPlaybackService.shared
    @ObservedObject var userData = UserDataRepository.shared
    @State private var showClearConfirm = false
    @State private var unavailableAlbumTrack: VideoItem? = nil
    @State private var showUnavailableAlbumAlert = false
    @State private var waveActive = false

    private var queue: [VideoItem] {
        playbackService.playbackQueue.isEmpty ? [currentTrack] : playbackService.playbackQueue
    }

    private var currentIdx: Int {
        queue.firstIndex(where: { $0.id == currentTrack.id }) ?? 0
    }

    private var previousItems: [VideoItem] {
        currentIdx > 0 ? Array(queue[0..<currentIdx]) : []
    }

    private var nowPlayingItem: VideoItem {
        queue.indices.contains(currentIdx) ? queue[currentIdx] : currentTrack
    }

    private var upcomingItems: [VideoItem] {
        currentIdx + 1 < queue.count ? Array(queue[(currentIdx + 1)...]) : []
    }

    private var isUltraHd: Bool {
        playbackService.playbackQuality.localizedCaseInsensitiveContains("1080")
            || playbackService.playbackQuality.localizedCaseInsensitiveContains("Auto")
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            Color(hex: 0x0B0C10).ignoresSafeArea()

            AsyncImage(url: URL(string: nowPlayingItem.thumbnailUrl)) { img in
                img.resizable().aspectRatio(contentMode: .fill)
            } placeholder: {
                EmptyView()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .blur(radius: 56)
            .opacity(0.45)
            .ignoresSafeArea()

            LinearGradient(
                colors: [Color.black.opacity(0.45), Color.black.opacity(0.68), Color.black.opacity(0.92)],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 0) {
                HStack {
                    Button(action: onDismiss) {
                        Image(systemName: "xmark")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .background(Color.white.opacity(0.14))
                            .clipShape(Circle())
                    }
                    Spacer()
                }
                .padding(.horizontal, 18)
                .padding(.top, 10)
                .padding(.bottom, 6)

                List {
                    if !previousItems.isEmpty {
                        Section(
                            header: Text("Previous")
                                .font(.system(size: 20, weight: .bold))
                                .foregroundColor(.white)
                                .textCase(nil)
                                .padding(.bottom, 4)
                        ) {
                            ForEach(Array(previousItems.enumerated()), id: \.offset) { _, song in
                                queueTrackRow(song: song, isCurrent: false, isUpcoming: false)
                                    .moveDisabled(true)
                                    .listRowBackground(Color.clear)
                                    .listRowSeparator(.hidden)
                                    .listRowInsets(EdgeInsets(top: 6, leading: 18, bottom: 6, trailing: 18))
                            }
                        }
                    }

                    Section(
                        header: VStack(alignment: .leading, spacing: 2) {
                            Text("Queue")
                                .font(.system(size: 20, weight: .bold))
                                .foregroundColor(.white)
                            Text("Playing from: \(playingFromText)")
                                .font(.system(size: 13))
                                .foregroundColor(Color.white.opacity(0.62))
                        }
                        .textCase(nil)
                        .padding(.bottom, 6)
                    ) {
                        queueTrackRow(song: nowPlayingItem, isCurrent: true, isUpcoming: false)
                            .moveDisabled(true)
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                            .listRowInsets(EdgeInsets(top: 6, leading: 18, bottom: 6, trailing: 18))

                        if upcomingItems.isEmpty {
                            VStack(spacing: 8) {
                                Image(systemName: "text.line.first.and.arrowtriangle.forward")
                                    .font(.system(size: 26))
                                    .foregroundColor(Color.white.opacity(0.55))
                                Text("Your queue is empty")
                                    .font(.system(size: 16, weight: .semibold))
                                    .foregroundColor(.white)
                                Text("Upcoming songs have been cleared. Your current song keeps playing.")
                                    .font(.system(size: 12))
                                    .foregroundColor(Color.white.opacity(0.6))
                                    .multilineTextAlignment(.center)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 28)
                            .moveDisabled(true)
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                        } else {
                            ForEach(Array(upcomingItems.enumerated()), id: \.offset) { _, song in
                                queueTrackRow(song: song, isCurrent: false, isUpcoming: true)
                                    .listRowBackground(Color.clear)
                                    .listRowSeparator(.hidden)
                                    .listRowInsets(EdgeInsets(top: 6, leading: 18, bottom: 6, trailing: 18))
                            }
                            .onMove { source, destination in
                                for srcIdx in source {
                                    let fromBacking = currentIdx + 1 + srcIdx
                                    let toBacking = min(queue.count - 1, currentIdx + 1 + (destination > srcIdx ? destination - 1 : destination))
                                    playbackService.moveQueueItem(fromIndex: fromBacking, toIndex: toBacking)
                                }
                            }
                        }
                    }

                    Color.clear
                        .frame(height: 118)
                        .moveDisabled(true)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
                .environment(\.editMode, .constant(upcomingItems.count > 1 ? .active : .inactive))
            }

            if !upcomingItems.isEmpty {
                Button(action: { showClearConfirm = true }) {
                    Text("CLEAR")
                        .font(.system(size: 12, weight: .bold))
                        .tracking(0.8)
                        .foregroundColor(.white)
                        .padding(.horizontal, 26)
                        .padding(.vertical, 10)
                        .background(Color.white.opacity(0.16))
                        .clipShape(Capsule())
                        .overlay(
                            Capsule()
                                .strokeBorder(Color.white.opacity(0.18), lineWidth: 1)
                        )
                }
                .padding(.bottom, 26)
            }
        }
        .preferredColorScheme(.dark)
        .onAppear { waveActive = true }
        .alert("Clear all upcoming songs?", isPresented: $showClearConfirm) {
            Button("Cancel", role: .cancel) {}
            Button("Clear Queue", role: .destructive) {
                playbackService.clearUpcomingQueue()
            }
        } message: {
            Text("This clears upcoming queued songs without stopping your current song or affecting downloads and playlists.")
        }
        .alert(
            (unavailableAlbumTrack?.album.trimmingCharacters(in: .whitespacesAndNewlines).caseInsensitiveCompare("Single") == .orderedSame)
                ? "Single Release Info"
                : "Album information unavailable",
            isPresented: $showUnavailableAlbumAlert
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            let t = unavailableAlbumTrack ?? currentTrack
            let art = t.originalArtist.isEmpty ? (t.artist.isEmpty ? t.channelName : t.artist) : t.originalArtist
            if t.album.trimmingCharacters(in: .whitespacesAndNewlines).caseInsensitiveCompare("Single") == .orderedSame {
                Text("Track: \(t.title)\nArtist: \(art)\nRelease: Single (no separate multi-track album).")
            } else {
                Text("Album information is unavailable for \"\(t.title)\" by \(art).")
            }
        }
    }

    @ViewBuilder
    private func queueTrackRow(song: VideoItem, isCurrent: Bool, isUpcoming: Bool) -> some View {
        let artistName = song.artist.isEmpty ? song.channelName : song.artist
        let subtitle = (!song.album.isEmpty && song.album.caseInsensitiveCompare("Unknown") != .orderedSame && song.album.caseInsensitiveCompare("Single") != .orderedSame)
            ? "\(artistName) • \(song.album)"
            : artistName
        let isLiked = userData.isLiked(song.id)

        HStack(spacing: 12) {
            ZStack {
                AsyncImage(url: URL(string: song.thumbnailUrl)) { img in
                    img.resizable().aspectRatio(contentMode: .fill)
                } placeholder: {
                    Rectangle().fill(Color.white.opacity(0.08))
                }
                .frame(width: 50, height: 50)
                .clipShape(RoundedRectangle(cornerRadius: 6))

                if isCurrent {
                    RoundedRectangle(cornerRadius: 6)
                        .fill(Color.black.opacity(0.42))
                        .frame(width: 50, height: 50)
                    HStack(alignment: .bottom, spacing: 3) {
                        Capsule()
                            .fill(Color.white)
                            .frame(width: 3, height: isPlaying && waveActive ? 14 : 6)
                        Capsule()
                            .fill(Color.white)
                            .frame(width: 3, height: isPlaying && waveActive ? 20 : 10)
                        Capsule()
                            .fill(Color.white)
                            .frame(width: 3, height: isPlaying && waveActive ? 11 : 7)
                    }
                    .animation(
                        isPlaying ? .easeInOut(duration: 0.45).repeatForever(autoreverses: true) : .default,
                        value: waveActive
                    )
                }
            }

            VStack(alignment: .leading, spacing: 3) {
                Text(song.title)
                    .font(.system(size: 15, weight: isCurrent ? .bold : .semibold))
                    .foregroundColor(.white)
                    .lineLimit(1)

                Text(subtitle)
                    .font(.system(size: 12))
                    .foregroundColor(Color.white.opacity(0.65))
                    .lineLimit(1)

                Text(isUltraHd ? "ULTRA HD" : "HD")
                    .font(.system(size: 9, weight: .bold))
                    .tracking(0.6)
                    .foregroundColor(Color.white.opacity(0.75))
                    .padding(.horizontal, 5)
                    .padding(.vertical, 1.5)
                    .overlay(
                        RoundedRectangle(cornerRadius: 3)
                            .strokeBorder(Color.white.opacity(0.35), lineWidth: 1)
                    )
                    .padding(.top, 1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .onTapGesture {
                onTrackSelected(song)
                onDismiss()
            }

            Button(action: { userData.toggleLike(song) }) {
                Image(systemName: isLiked ? "heart.fill" : "heart")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundColor(isLiked ? Color(hex: 0x22D3EE) : Color.white.opacity(0.78))
                    .frame(width: 34, height: 34)
            }
            .buttonStyle(.plain)

            Menu {
                Button(action: {
                    onTrackSelected(song)
                    onDismiss()
                }) {
                    Label("Play", systemImage: "play.fill")
                }

                Button(action: {
                    playbackService.playNext(song)
                }) {
                    Label("Play Next", systemImage: "text.insert")
                }

                Button(action: {
                    playbackService.playSimilarMusic(song)
                }) {
                    Label("Play Similar Music", systemImage: "dot.radiowaves.left.and.right")
                }

                Button(action: {
                    userData.toggleLike(song)
                }) {
                    Label(isLiked ? "Unlike" : "Like", systemImage: isLiked ? "heart.fill" : "heart")
                }

                Button(action: {
                    if !userData.isDownloaded(id: song.id) {
                        userData.startDownload(video: song)
                    }
                }) {
                    Label(userData.isDownloaded(id: song.id) ? "Downloaded" : "Download", systemImage: userData.isDownloaded(id: song.id) ? "checkmark.circle.fill" : "arrow.down.circle")
                }

                Button(action: {
                    let artistLabel = song.artist.isEmpty ? song.channelName : song.artist
                    let shareText = "Listen to \(song.title) by \(artistLabel) on AURALIX: https://youtu.be/\(song.id)"
                    let av = UIActivityViewController(activityItems: [shareText], applicationActivities: nil)
                    if let root = UIApplication.shared.connectedScenes
                        .compactMap({ $0 as? UIWindowScene })
                        .flatMap({ $0.windows })
                        .first(where: { $0.isKeyWindow })?.rootViewController {
                        root.present(av, animated: true)
                    }
                }) {
                    Label("Share", systemImage: "square.and.arrow.up")
                }

                Button(action: {
                    Task {
                        let resolved = await AlbumDataRepository.shared.resolveAlbumForTrack(song)
                        await MainActor.run {
                            if let alb = resolved {
                                onAlbumClick(AlbumDataRepository.shared.toUserPlaylist(album: alb))
                            } else {
                                unavailableAlbumTrack = song
                                showUnavailableAlbumAlert = true
                            }
                        }
                    }
                }) {
                    Label("View Album", systemImage: "square.stack")
                }

                if isUpcoming {
                    Button(role: .destructive, action: {
                        playbackService.removeFromQueue(id: song.id)
                    }) {
                        Label("Remove from Queue", systemImage: "minus.circle")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(Color.white.opacity(0.75))
                    .frame(width: 30, height: 34)
            }
            .buttonStyle(.plain)
        }
        .songContextMenu(
            track: song,
            queue: queue,
            onPlay: { picked, _ in
                onTrackSelected(picked)
                onDismiss()
            },
            onAlbumClick: { playlist in
                onAlbumClick(playlist)
            }
        )
    }
}

private struct MoreOptionsSheetView: View {
    let track: VideoItem
    let playingFromText: String
    let eqSubtitle: String
    let qualitySubtitle: String
    let onViewAlbum: () -> Void
    let onEqualizer: () -> Void
    let onAudioQuality: () -> Void
    let onDismiss: () -> Void

    private var albumSubtitle: String {
        let trimmed = track.album.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.caseInsensitiveCompare("Single") == .orderedSame {
            return "Single"
        }
        if !trimmed.isEmpty && trimmed.caseInsensitiveCompare("Unknown") != .orderedSame {
            return trimmed
        }
        return ""
    }

    var body: some View {
        VStack(spacing: 0) {
            Text("Playing from: \(playingFromText)")
                .font(.system(size: 13))
                .foregroundColor(Color.white.opacity(0.62))
                .lineLimit(1)
                .padding(.top, 14)
                .padding(.bottom, 14)
                .padding(.horizontal, 20)

            Divider().background(Color.white.opacity(0.10))

            moreRow(icon: "opticaldisc", title: "View Album", subtitle: albumSubtitle, action: onViewAlbum)
            Divider().background(Color.white.opacity(0.10)).padding(.horizontal, 20)

            moreRow(icon: "slider.vertical.3", title: "Equalizer", subtitle: eqSubtitle, action: onEqualizer)
            Divider().background(Color.white.opacity(0.10)).padding(.horizontal, 20)

            moreRow(icon: "waveform", title: "Audio Quality", subtitle: qualitySubtitle, action: onAudioQuality)

            Spacer(minLength: 12)

            Button(action: onDismiss) {
                Text("Dismiss")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.white)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
            }
            .padding(.bottom, 10)
        }
        .background(Color(hex: 0x16161C).ignoresSafeArea())
        .preferredColorScheme(.dark)
    }

    private func moreRow(icon: String, title: String, subtitle: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Image(systemName: icon)
                    .font(.system(size: 18, weight: .medium))
                    .foregroundColor(.white)
                    .frame(width: 24, height: 24)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.system(size: 16, weight: .regular))
                        .foregroundColor(.white)
                    if !subtitle.isEmpty {
                        Text(subtitle)
                            .font(.system(size: 12))
                            .foregroundColor(Color.white.opacity(0.55))
                            .lineLimit(1)
                    }
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundColor(Color.white.opacity(0.75))
            }
            .padding(.horizontal, 22)
            .padding(.vertical, 16)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct AudioQualitySheetView: View {
    let onDismiss: () -> Void
    @ObservedObject var playbackService = MediaPlaybackService.shared
    private let qualities = ["Auto (1080p)", "1080p HD", "720p HD", "480p", "360p"]

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Audio Quality")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(.white)
                Spacer()
                Button("Close", action: onDismiss)
                    .foregroundColor(Color(hex: 0x38BDF8))
            }

            Divider().background(Color.white.opacity(0.1))

            ForEach(qualities, id: \.self) { q in
                let isSelected = playbackService.playbackQuality == q
                Button(action: {
                    playbackService.setPlaybackQuality(q)
                    onDismiss()
                }) {
                    HStack {
                        Text(q)
                            .font(.system(size: 15, weight: isSelected ? .bold : .regular))
                            .foregroundColor(isSelected ? Color(hex: 0x38BDF8) : .white)
                        Spacer()
                        if isSelected {
                            Image(systemName: "checkmark")
                                .foregroundColor(Color(hex: 0x38BDF8))
                        }
                    }
                    .padding(.vertical, 10)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(20)
        .background(Color(hex: 0x12131F).ignoresSafeArea())
    }
}

private struct EqualizerSheetView: View {
    let onDismiss: () -> Void
    @AppStorage("auralix_eq_profile") private var selectedProfile = "Flat (Default)"
    @AppStorage("auralix_reverb_preset") private var selectedReverb = "None"
    private let profiles = ["Flat (Default)", "Bass Boost", "Vocal Clarity", "Acoustic", "Electronic / Dance", "Rock / Punchy"]
    private let reverbPresets = ["None", "Small Room", "Medium Room", "Large Room", "Medium Hall", "Large Hall", "Cathedral", "Plate"]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("Equalizer & Reverb")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    Button("Done", action: onDismiss)
                        .foregroundColor(Color(hex: 0x38BDF8))
                }

                Divider().background(Color.white.opacity(0.1))

                Text("SOUND PROFILE")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(Color(hex: 0x9E9EAF))
                    .tracking(0.8)

                ForEach(profiles, id: \.self) { profile in
                    let isSelected = selectedProfile == profile
                    Button(action: { selectedProfile = profile }) {
                        HStack {
                            Text(profile)
                                .font(.system(size: 15, weight: isSelected ? .bold : .regular))
                                .foregroundColor(isSelected ? Color(hex: 0xC084FC) : .white)
                            Spacer()
                            if isSelected {
                                Image(systemName: "checkmark")
                                    .foregroundColor(Color(hex: 0xC084FC))
                            }
                        }
                        .padding(.vertical, 8)
                    }
                }

                Divider().background(Color.white.opacity(0.1)).padding(.vertical, 4)

                HStack {
                    Text("REVERB ACOUSTICS")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundColor(Color(hex: 0x9E9EAF))
                        .tracking(0.8)
                    Spacer()
                    Text(selectedReverb)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(selectedReverb == "None" ? Color(hex: 0x8E90A2) : Color(hex: 0x34D399))
                }

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(reverbPresets, id: \.self) { rev in
                            let isSelected = selectedReverb == rev
                            Button(action: { selectedReverb = rev }) {
                                Text(rev)
                                    .font(.system(size: 12, weight: isSelected ? .bold : .medium))
                                    .foregroundColor(isSelected ? .black : .white)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 7)
                                    .background(isSelected ? Color(hex: 0x34D399) : Color.white.opacity(0.09))
                                    .clipShape(Capsule())
                            }
                        }
                    }
                }
            }
            .padding(20)
        }
        .background(Color(hex: 0x12131F).ignoresSafeArea())
    }
}

private struct CastDeviceSheetView: View {
    let onDismiss: () -> Void

    private var externalOutputs: [AVAudioSessionPortDescription] {
        AVAudioSession.sharedInstance().currentRoute.outputs.filter {
            $0.portType != .builtInSpeaker && $0.portType != .builtInReceiver
        }
    }

    private var activeDeviceLabel: String {
        externalOutputs.first?.portName ?? "iPhone Speaker"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(Color(hex: 0x22D3EE).opacity(0.18))
                        .frame(width: 40, height: 40)
                        .overlay(
                            Circle()
                                .strokeBorder(Color(hex: 0x22D3EE).opacity(0.35), lineWidth: 1)
                        )
                    Image(systemName: "airplayaudio")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundColor(Color(hex: 0x22D3EE))
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text("Connect to a device")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)
                    Text("AirPlay, Bluetooth & local speaker")
                        .font(.system(size: 12))
                        .foregroundColor(Color(hex: 0x9EA4B8))
                }

                Spacer()

                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(.white)
                        .frame(width: 32, height: 32)
                        .background(Color.white.opacity(0.10))
                        .clipShape(Circle())
                }
            }

            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(Color(hex: 0x22D3EE).opacity(0.16))
                        .frame(width: 42, height: 42)
                    Image(systemName: externalOutputs.isEmpty ? "iphone" : "hifispeaker.fill")
                        .font(.system(size: 18))
                        .foregroundColor(Color(hex: 0x22D3EE))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(activeDeviceLabel)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                    Text("Listening on this output")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundColor(Color(hex: 0x22D3EE))
                }
                Spacer()
                Text("ACTIVE")
                    .font(.system(size: 10, weight: .bold))
                    .tracking(0.8)
                    .foregroundColor(Color(hex: 0x22D3EE))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(Color(hex: 0x22D3EE).opacity(0.16))
                    .clipShape(Capsule())
            }
            .padding(14)
            .background(Color(hex: 0x171A24))
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(
                RoundedRectangle(cornerRadius: 16)
                    .strokeBorder(Color(hex: 0x22D3EE).opacity(0.35), lineWidth: 1)
            )

            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10)
                        .fill(Color.white.opacity(0.08))
                        .frame(width: 38, height: 38)
                    Image(systemName: "dot.radiowaves.left.and.right")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundColor(.white)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("AirPlay & Wireless Speakers")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(.white)
                    Text("Tap the AirPlay icon to choose a speaker or TV")
                        .font(.system(size: 11.5))
                        .foregroundColor(Color(hex: 0x9EA4B8))
                }
                Spacer()
                AirPlayRoutePickerRepresentable(tintColor: .white)
                    .frame(width: 40, height: 40)
                    .background(Color.white.opacity(0.12))
                    .clipShape(Circle())
            }
            .padding(14)
            .background(Color.white.opacity(0.05))
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(
                RoundedRectangle(cornerRadius: 16)
                    .strokeBorder(Color.white.opacity(0.10), lineWidth: 1)
            )

            if !externalOutputs.isEmpty {
                ForEach(externalOutputs, id: \.uid) { output in
                    HStack(spacing: 12) {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundColor(Color(hex: 0x22D3EE))
                        Text(output.portName)
                            .foregroundColor(.white)
                            .font(.system(size: 13.5, weight: .semibold))
                        Spacer()
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(Color.white.opacity(0.04))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                }
            }

            Spacer(minLength: 0)
        }
        .padding(20)
        .background(Color(hex: 0x101219).ignoresSafeArea())
        .preferredColorScheme(.dark)
    }
}

private extension View {
    func cornerRadius(_ radius: CGFloat, corners: UIRectCorner) -> some View {
        clipShape(RoundedCornerShape(radius: radius, corners: corners))
    }
}

private struct RoundedCornerShape: Shape {
    var radius: CGFloat = .infinity
    var corners: UIRectCorner = .allCorners

    func path(in rect: CGRect) -> Path {
        let path = UIBezierPath(
            roundedRect: rect,
            byRoundingCorners: corners,
            cornerRadii: CGSize(width: radius, height: radius)
        )
        return Path(path.cgPath)
    }
}

private struct SyncedLyricsView: View {
    let lyrics: LyricsResult
    let currentTimeSeconds: Double
    let isUserScrubbing: Bool
    let scrubPosition: Double
    let onSeek: (Double) -> Void

    @State private var showRomanized: Bool = false

    private var hasRomanizableLines: Bool {
        lyrics.lines.contains { $0.romanizedText != nil }
    }

    var body: some View {
        let currentMs = (isUserScrubbing ? scrubPosition : currentTimeSeconds) * 1000.0
        let activeIdx = lyrics.isSynced ? (lyrics.lines.lastIndex(where: { $0.timestampMs <= currentMs }) ?? 0) : -1

        VStack(spacing: 0) {
            // Romanization Toggle bar if applicable
            if hasRomanizableLines {
                HStack {
                    Spacer()
                    Button(action: { showRomanized.toggle() }) {
                        HStack(spacing: 5) {
                            Image(systemName: "character.book.closed")
                                .font(.system(size: 11))
                            Text(showRomanized ? "Show Original" : "Romanize / English")
                                .font(.system(size: 11, weight: .bold))
                        }
                        .foregroundColor(showRomanized ? .black : .white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(showRomanized ? Color.white : Color.white.opacity(0.12))
                        .clipShape(Capsule())
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 6)
                }
            }

            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 14) {
                        ForEach(0..<lyrics.lines.count, id: \.self) { idx in
                            let line = lyrics.lines[idx]
                            LyricsLineRow(
                                line: line,
                                showRomanized: showRomanized,
                                isActive: idx == activeIdx && lyrics.isSynced,
                                isSynced: lyrics.isSynced,
                                onTap: { onSeek(line.timestampMs / 1000.0) }
                            )
                            .id(idx)
                        }
                    }
                    .padding(16)
                }
                .onChange(of: activeIdx) { newIdx in
                    if newIdx >= 0 && lyrics.isSynced {
                        withAnimation(.spring(response: 0.35, dampingFraction: 0.82)) {
                            proxy.scrollTo(max(0, newIdx - 1), anchor: .top)
                        }
                    }
                }
            }
        }
    }
}

private struct LyricsLineRow: View {
    let line: LyricLine
    let showRomanized: Bool
    let isActive: Bool
    let isSynced: Bool
    let onTap: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            let primaryText = showRomanized && line.romanizedText != nil ? line.romanizedText! : line.text
            Text(primaryText)
                .font(.system(size: isActive ? 18 : 15, weight: isActive ? .heavy : .regular))
                .foregroundColor(isActive ? .white : Color(hex: 0x777777))
                .lineSpacing(4)
                .frame(maxWidth: .infinity, alignment: .leading)

            if showRomanized && line.romanizedText != nil {
                Text(line.text)
                    .font(.system(size: 11))
                    .foregroundColor(isActive ? Color.white.opacity(0.6) : Color(hex: 0x555555))
                    .lineLimit(1)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            if isSynced {
                onTap()
            }
        }
    }
}

private struct FixLyricsSearchSheet: View {
    let track: VideoItem
    @Binding var query: String
    @Binding var isSearching: Bool
    @Binding var results: [LyricsSearchResultItem]
    let onSelect: (LyricsSearchResultItem) -> Void
    let onDismiss: () -> Void

    var body: some View {
        NavigationView {
            VStack(spacing: 12) {
                HStack(spacing: 8) {
                    TextField("Search song or artist name...", text: $query)
                        .textFieldStyle(.plain)
                        .padding(10)
                        .background(Color.white.opacity(0.08))
                        .cornerRadius(10)
                        .foregroundColor(.white)
                        .submitLabel(.search)
                        .onSubmit { triggerSearch() }

                    Button(action: triggerSearch) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 16, weight: .bold))
                            .foregroundColor(.black)
                            .padding(10)
                            .background(Color.white)
                            .cornerRadius(10)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)

                if isSearching {
                    Spacer()
                    ProgressView()
                        .tint(AppTheme.ytMusicRedAccent)
                    Spacer()
                } else if results.isEmpty {
                    Spacer()
                    Text("Search LRCLIB for alternative synced or plain lyrics")
                        .font(.system(size: 13))
                        .foregroundColor(Color(hex: 0xAAAAAA))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                    Spacer()
                } else {
                    List(results) { item in
                        Button(action: { onSelect(item) }) {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(item.trackName)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(.white)
                                        .lineLimit(1)
                                    let mins = item.durationSeconds / 60
                                    let secs = item.durationSeconds % 60
                                    Text("\(item.artistName) • \(String(format: "%d:%02d", mins, secs))")
                                        .font(.system(size: 12))
                                        .foregroundColor(Color(hex: 0xAAAAAA))
                                        .lineLimit(1)
                                }
                                Spacer()
                                if item.isSynced {
                                    Text("SYNCED")
                                        .font(.system(size: 10, weight: .bold))
                                        .foregroundColor(Color(hex: 0x3EA6FF))
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 3)
                                        .background(Color(hex: 0x1E3A5F))
                                        .cornerRadius(4)
                                }
                            }
                        }
                        .listRowBackground(Color(hex: 0x161722))
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                }
            }
            .background(Color(hex: 0x11121A).ignoresSafeArea())
            .navigationTitle("Fix Lyrics")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", action: onDismiss)
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private func triggerSearch() {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        Task {
            isSearching = true
            results = await LyricsEngine.shared.searchAlternativeLyrics(query: trimmed)
            isSearching = false
        }
    }
}
