import SwiftUI

struct MainView: View {
    @State private var appMode: AppMode = .youtube
    @State private var selectedYTTab: YouTubeTab = .home
    @State private var selectedMusicTab: MusicTab = .home
    @State private var homeScrollToTopTrigger: Int = 0

    @State private var isFullscreen: Bool = false
    @State private var isPlayerExpanded: Bool = false
    @State private var playerExpandFraction: CGFloat = 0.0
    @State private var isSearchActive: Bool = false
    @State private var isJamActive: Bool = false
    @State private var isSupportActive: Bool = false
    @State private var isLibraryActive: Bool = false
    @State private var showAccountSheet: Bool = false
    @State private var showGoogleAuthSheet: Bool = false
    @State private var showJamSheet: Bool = false

    @State private var activeChannelVideo: VideoItem? = nil
    @State private var activePlaylist: UserPlaylist? = nil
    @State private var reopenPlayerOnAlbumBack: Bool = false

    @ObservedObject var playbackService = MediaPlaybackService.shared

    var body: some View {
        let isMusic = appMode == .youtubeMusic
        let showVideoInYT = isPlayerExpanded && appMode == .youtube

        ZStack(alignment: .top) {
            // Liquid Glass Background
            (isMusic ? LiquidGlassDefaults.liquidMusicCanvas : LiquidGlassDefaults.liquidCanvas)
                .ignoresSafeArea()

            // Main Persistent Shell
            VStack(spacing: 0) {
                if !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && activeChannelVideo == nil && activePlaylist == nil {
                    if (appMode == .youtube && selectedYTTab != .you) ||
                       (appMode == .youtubeMusic && selectedMusicTab != .library) {
                        YouTubeTopBar(
                            appMode: appMode,
                            onModeChanged: { newMode in
                                appMode = newMode
                            },
                            onTitleClick: {
                                let alreadyHome = appMode == .youtube ? (selectedYTTab == .home) : (selectedMusicTab == .home)
                                if alreadyHome {
                                    homeScrollToTopTrigger += 1
                                } else {
                                    if appMode == .youtube { selectedYTTab = .home }
                                    else { selectedMusicTab = .home }
                                }
                            },
                            onSearchClick: { isSearchActive = true },
                            isBackgroundPlay: playbackService.isBackgroundPlayEnabled,
                            onToggleBackgroundPlay: { playbackService.toggleBackgroundPlay() },
                            onProfileClick: {
                                if appMode == .youtube {
                                    selectedYTTab = .you
                                } else {
                                    showAccountSheet = true
                                }
                            }
                        )
                    }
                }

                // Content Area
                ZStack {
                    if isSearchActive {
                        SearchScreenView(
                            appMode: appMode,
                            onBack: { isSearchActive = false },
                            onVideoSelected: { video, queue in
                                playbackService.playTrack(video, queue: queue)
                                isPlayerExpanded = true
                                isSearchActive = false
                            },
                            onChannelClick: { video in
                                activeChannelVideo = video
                                isSearchActive = false
                            },
                            onPlaylistClick: { pl in
                                activePlaylist = pl
                                isSearchActive = false
                            }
                        )
                    } else if isJamActive {
                        ListenTogetherSheet(showDismissButton: false)
                    } else if isSupportActive {
                        SupportView()
                    } else if let pl = activePlaylist {
                        PlaylistDetailView(
                            playlistId: pl.id,
                            initialPlaylist: pl,
                            appMode: appMode,
                            onBack: {
                                activePlaylist = nil
                                if reopenPlayerOnAlbumBack {
                                    reopenPlayerOnAlbumBack = false
                                    isPlayerExpanded = true
                                }
                            },
                            onVideoSelected: { video, queue in
                                reopenPlayerOnAlbumBack = false
                                playbackService.playTrack(video, queue: queue)
                                isPlayerExpanded = true
                            },
                            onAlbumClick: { albumPlaylist in
                                activePlaylist = albumPlaylist
                            }
                        )
                    } else if let chVid = activeChannelVideo {
                        ChannelView(
                            channelName: chVid.channelName,
                            channelAvatarUrl: chVid.channelAvatarUrl,
                            subscriberCount: chVid.subscriberCount.isEmpty ? "10M subscribers" : chVid.subscriberCount,
                            onBack: { activeChannelVideo = nil },
                            onVideoSelected: { video, queue in
                                playbackService.playTrack(video, queue: queue)
                                isPlayerExpanded = true
                            },
                            onPlaylistClick: { pl in
                                activePlaylist = pl
                            }
                        )
                    } else if isLibraryActive {
                        MusicLibraryView(
                            onTrackSelected: { track, queue in
                                playbackService.playTrack(track, queue: queue)
                                isPlayerExpanded = true
                            },
                            onPlaylistClick: { pl in
                                activePlaylist = pl
                            },
                            onOpenSearch: { isSearchActive = true },
                            onOpenAccountSheet: { showAccountSheet = true }
                        )
                    } else {
                        if appMode == .youtube {
                            if selectedYTTab == .you {
                                YouView(
                                    onVideoSelected: { video, queue in
                                        playbackService.playTrack(video, queue: queue)
                                        isPlayerExpanded = true
                                    },
                                    onPlaylistClick: { pl in
                                        activePlaylist = pl
                                    },
                                    onOpenSearch: { isSearchActive = true },
                                    onOpenAccountSheet: { showAccountSheet = true },
                                    onSignInClick: { showGoogleAuthSheet = true }
                                )
                            } else {
                                YouTubeFeedView(
                                    onVideoSelected: { video, queue in
                                        playbackService.playTrack(video, queue: queue)
                                        isPlayerExpanded = true
                                    },
                                    onSwitchToMusic: {
                                        appMode = .youtubeMusic
                                    },
                                    onChannelClick: { video in
                                        activeChannelVideo = video
                                    },
                                    scrollToTopTrigger: homeScrollToTopTrigger
                                )
                            }
                        } else {
                            if selectedMusicTab == .library {
                                MusicLibraryView(
                                    onTrackSelected: { track, queue in
                                        playbackService.playTrack(track, queue: queue)
                                        isPlayerExpanded = true
                                    },
                                    onPlaylistClick: { pl in
                                        activePlaylist = pl
                                    },
                                    onOpenSearch: { isSearchActive = true },
                                    onOpenAccountSheet: { showAccountSheet = true }
                                )
                            } else {
                                YouTubeMusicHomeView(
                                    onTrackSelected: { track, queue in
                                        playbackService.playTrack(track, queue: queue)
                                        isPlayerExpanded = true
                                    },
                                    onPlaylistClick: { pl in
                                        activePlaylist = pl
                                    },
                                    scrollToTopTrigger: homeScrollToTopTrigger
                                )
                            }
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

                // Floating Mini Player Bar & Liquid Glass Bottom Nav Docked at Bottom (continuous 3-phase transition)
                let p = playerExpandFraction
                if p < 0.96 {
                    let miniPhase1 = max(0.0, min(1.0 - (p / 0.35), 1.0))
                    let morphActive = isMusic && p > 0.015
                    let navPhase = max(0.0, min(p / 0.35, 1.0))

                    VStack(spacing: 0) {
                        Spacer()
                        if playbackService.currentTrack != nil {
                            MiniPlayer(
                                appMode: appMode,
                                contentAlpha: miniPhase1,
                                thumbAlpha: morphActive ? 0.0 : miniPhase1
                            ) {
                                withAnimation(.spring(response: 0.36, dampingFraction: 0.88)) {
                                    isPlayerExpanded = true
                                    playerExpandFraction = 1.0
                                }
                            }
                            .offset(y: -p * 80)
                            .opacity(p <= 0.35 ? 1.0 : max(0.0, 1.0 - ((p - 0.35) / 0.25)))
                            .gesture(
                                DragGesture(minimumDistance: 6)
                                    .onChanged { val in
                                        let screenH = max(UIScreen.main.bounds.height * 0.72, 300)
                                        let prog = max(0.0, min(-val.translation.height / screenH, 1.0))
                                        playerExpandFraction = prog
                                    }
                                    .onEnded { val in
                                        let screenH = max(UIScreen.main.bounds.height * 0.72, 300)
                                        let predProg = -val.predictedEndTranslation.height / screenH
                                        let expand = predProg > 0.32 || playerExpandFraction > 0.25
                                        withAnimation(.spring(response: 0.34, dampingFraction: 0.86)) {
                                            isPlayerExpanded = expand
                                            playerExpandFraction = expand ? 1.0 : 0.0
                                        }
                                    }
                            )
                        }

                        let isHomeSelected = !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && activeChannelVideo == nil && activePlaylist == nil && (appMode == .youtube ? selectedYTTab == .home : selectedMusicTab == .home)
                        let isLibrarySelected = !isSearchActive && !isJamActive && !isSupportActive && activeChannelVideo == nil && activePlaylist == nil && (isLibraryActive || (appMode == .youtubeMusic && selectedMusicTab == .library))
                        let isAccountSelected = !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && activeChannelVideo == nil && activePlaylist == nil && (appMode == .youtube && selectedYTTab == .you)

                        LiquidBottomNavBar(
                            isHomeSelected: isHomeSelected,
                            isSearchSelected: isSearchActive,
                            isJamSelected: isJamActive,
                            isLibrarySelected: isLibrarySelected,
                            isAccountSelected: isAccountSelected,
                            isSupportSelected: !isSearchActive && isSupportActive,
                            onHomeClick: {
                                let alreadyOnHome = isHomeSelected
                                activeChannelVideo = nil
                                activePlaylist = nil
                                isSearchActive = false
                                isJamActive = false
                                isSupportActive = false
                                isLibraryActive = false
                                if alreadyOnHome {
                                    homeScrollToTopTrigger += 1
                                }
                                if appMode == .youtube { selectedYTTab = .home }
                                else { selectedMusicTab = .home }
                            },
                            onSearchClick: {
                                activeChannelVideo = nil
                                activePlaylist = nil
                                isJamActive = false
                                isSupportActive = false
                                isLibraryActive = false
                                isSearchActive = true
                            },
                            onJamClick: {
                                activeChannelVideo = nil
                                activePlaylist = nil
                                isSearchActive = false
                                isSupportActive = false
                                isLibraryActive = false
                                isJamActive = true
                            },
                            onLibraryClick: {
                                activeChannelVideo = nil
                                activePlaylist = nil
                                isSearchActive = false
                                isJamActive = false
                                isSupportActive = false
                                isLibraryActive = true
                            },
                            onAccountClick: {
                                activeChannelVideo = nil
                                activePlaylist = nil
                                isSearchActive = false
                                isJamActive = false
                                isSupportActive = false
                                isLibraryActive = false
                                if appMode == .youtube {
                                    if selectedYTTab == .you { showAccountSheet = true }
                                    else { selectedYTTab = .you }
                                } else {
                                    showAccountSheet = true
                                }
                            },
                            onSupportClick: {
                                activeChannelVideo = nil
                                activePlaylist = nil
                                isSearchActive = false
                                isJamActive = false
                                isLibraryActive = false
                                isSupportActive = true
                            }
                        )
                        .offset(y: navPhase * 96)
                        .opacity(1.0 - navPhase)
                    }
                    .zIndex(5)
                }

            // Expanded Detail / Music Player Overlay (Phase 3 continuous transition + velocity collapse)
            if p > 0.015, let video = playbackService.currentTrack {
                let screenH = UIScreen.main.bounds.height
                let phase3Alpha = max(0.0, min((p - 0.14) / 0.45, 1.0))

                Group {
                    if appMode == .youtube {
                        VideoDetailView(
                            video: video,
                            isPlaying: playbackService.isPlaying,
                            onPlayPauseToggle: { playbackService.togglePlayPause() },
                            onCollapse: {
                                withAnimation(.spring(response: 0.34, dampingFraction: 0.86)) {
                                    isPlayerExpanded = false
                                    playerExpandFraction = 0.0
                                }
                            },
                            onSwitchToMusicMode: { appMode = .youtubeMusic },
                            onVideoSelected: { newVideo in
                                let q = playbackService.playbackQueue.isEmpty ? [video] : playbackService.playbackQueue
                                playbackService.playTrack(newVideo, queue: q)
                            },
                            onChannelClick: { chVideo in
                                activeChannelVideo = chVideo
                                isPlayerExpanded = false
                                playerExpandFraction = 0.0
                            },
                            isBackgroundPlay: playbackService.isBackgroundPlayEnabled,
                            onToggleBackgroundPlay: { playbackService.toggleBackgroundPlay() }
                        )
                    } else {
                        MusicPlayerView(
                            track: video,
                            isPlaying: playbackService.isPlaying,
                            onPlayPauseToggle: { playbackService.togglePlayPause() },
                            onCollapse: {
                                withAnimation(.spring(response: 0.34, dampingFraction: 0.86)) {
                                    isPlayerExpanded = false
                                    playerExpandFraction = 0.0
                                }
                            },
                            onNextTrack: { playbackService.nextTrack() },
                            onPrevTrack: { playbackService.prevTrack() },
                            onTrackSelected: { newTrack in
                                let q = playbackService.playbackQueue.isEmpty ? [video] : playbackService.playbackQueue
                                playbackService.playTrack(newTrack, queue: q, preserveQueueMode: true)
                            },
                            isBackgroundPlay: playbackService.isBackgroundPlayEnabled,
                            onToggleBackgroundPlay: { playbackService.toggleBackgroundPlay() },
                            onSwitchToVideoMode: { appMode = .youtube },
                            onAlbumClick: { albumPlaylist in
                                activePlaylist = albumPlaylist
                                reopenPlayerOnAlbumBack = true
                                isPlayerExpanded = false
                                playerExpandFraction = 0.0
                            },
                            onSwipeDownDelta: { transY in
                                let dragRange = max(screenH * 0.72, 300)
                                playerExpandFraction = max(0.0, min(1.0 - (transY / dragRange), 1.0))
                            },
                            onSwipeDownEnd: { transY, predY in
                                let collapse = transY > 80 || predY > 150 || playerExpandFraction < 0.72
                                withAnimation(.spring(response: 0.34, dampingFraction: 0.86)) {
                                    isPlayerExpanded = !collapse
                                    playerExpandFraction = collapse ? 0.0 : 1.0
                                }
                            }
                        )
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .offset(y: (1.0 - p) * screenH)
                .opacity(phase3Alpha)
                .zIndex(10)
            }

            // Phase 2: Shared Cover Art Morph (44x44 mini thumbnail <-> full centered ~300pt cover)
            if isMusic, let video = playbackService.currentTrack, p > 0.015 && p < 0.96 {
                let sw = UIScreen.main.bounds.width
                let sh = UIScreen.main.bounds.height
                let fullSize = min(sw * 0.80, 320.0)
                let curSize = 44.0 + (fullSize - 44.0) * p
                let curX = 20.0 + (((sw - fullSize) / 2.0) - 20.0) * p
                let startY = sh - 142.0
                let endY = sh * 0.16
                let curY = startY + (endY - startY) * p
                let cornerR = 10.0 + (16.0 - 10.0) * p
                let morphOpacity = p > 0.88 ? max(0.0, min((0.96 - p) / 0.08, 1.0)) : 1.0

                CachedArtworkView(
                    url: video.thumbnailUrl,
                    videoId: video.id,
                    cornerRadius: cornerR
                )
                .frame(width: curSize, height: curSize)
                .offset(x: curX, y: curY)
                .opacity(morphOpacity)
                .allowsHitTesting(false)
                .zIndex(25)
            }

            // Persistent YouTube Video Player (Stays alive across all screens & background!)
            if let track = playbackService.currentTrack {
                let isVisualPlayer = (showVideoInYT || isFullscreen)
                let playerWidth: CGFloat? = isVisualPlayer ? nil : 240
                let playerHeight: CGFloat? = isVisualPlayer ? nil : 135

                ZStack {
                    YouTubeVideoPlayer(
                        videoId: track.id,
                        isPlaying: playbackService.isPlaying
                    )
                    .background(Color.black)

                    if isVisualPlayer {
                        PlayerControlsOverlay(
                            isPlaying: playbackService.isPlaying,
                            currentTime: playbackService.currentTimeSeconds,
                            duration: playbackService.durationSeconds,
                            onPlayPauseToggle: { playbackService.togglePlayPause() },
                            onNext: { playbackService.nextTrack() },
                            onPrev: { playbackService.prevTrack() },
                            onSeekBy: { playbackService.seekBy(seconds: $0) },
                            onSeekTo: { playbackService.seekTo(seconds: $0) },
                            onCollapse: {
                                if isFullscreen {
                                    isFullscreen = false
                                } else {
                                    isPlayerExpanded = false
                                }
                            },
                            isFullscreen: isFullscreen,
                            onToggleFullscreen: { isFullscreen.toggle() }
                        )
                    }
                }
                .frame(width: playerWidth, height: playerHeight)
                .frame(
                    maxWidth: isVisualPlayer ? .infinity : nil,
                    maxHeight: isFullscreen ? .infinity : nil
                )
                .aspectRatio(showVideoInYT && !isFullscreen ? 16/9 : nil, contentMode: .fit)
                .opacity(isVisualPlayer ? 1.0 : 0.99)
                .offset(x: isVisualPlayer ? 0 : -5000, y: isVisualPlayer ? 0 : -5000)
                .allowsHitTesting(isVisualPlayer)
                .ignoresSafeArea(edges: isFullscreen ? .all : [])
                .zIndex(isFullscreen ? 50 : (showVideoInYT ? 15 : 1))
            }
        }
        .statusBarHidden(isFullscreen)
        .onAppear {
            AccountRepository.shared.syncIfCookiesExist()
        }
        .onChange(of: isPlayerExpanded) { expanded in
            withAnimation(.spring(response: 0.36, dampingFraction: 0.88)) {
                playerExpandFraction = expanded ? 1.0 : 0.0
            }
            if !expanded && isFullscreen { isFullscreen = false }
        }
        .onChange(of: appMode) { mode in
            if mode != .youtube && isFullscreen { isFullscreen = false }
        }
        .onChange(of: isFullscreen) { full in
            updateOrientation(fullscreen: full)
        }
        .sheet(isPresented: $showAccountSheet) {
            AccountSheet(
                appMode: appMode,
                onDismiss: { showAccountSheet = false },
                onModeSwitch: {
                    appMode = appMode == .youtube ? .youtubeMusic : .youtube
                },
                onSignInClick: {
                    showGoogleAuthSheet = true
                },
                onOpenJam: {
                    showAccountSheet = false
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                        showJamSheet = true
                    }
                }
            )
            .presentationDetents([.fraction(0.60), .large])
        }
        .sheet(isPresented: $showJamSheet) {
            ListenTogetherSheet()
        }
        .fullScreenCover(isPresented: $showGoogleAuthSheet) {
            GoogleAuthSheet(
                onDismiss: { showGoogleAuthSheet = false },
                onLoginSuccess: { showGoogleAuthSheet = false }
            )
        }
    }

    private func updateOrientation(fullscreen: Bool) {
        guard let windowScene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        if #available(iOS 16.0, *) {
            let mask: UIInterfaceOrientationMask = fullscreen ? .landscapeRight : .portrait
            windowScene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { _ in }
        }
    }
}
