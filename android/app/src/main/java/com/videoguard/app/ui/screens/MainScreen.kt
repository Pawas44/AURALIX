package com.videoguard.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.ui.zIndex
import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.videoguard.app.model.AppMode
import com.videoguard.app.model.UserPlaylist
import com.videoguard.app.model.VideoItem
import com.videoguard.app.model.YouTubeMusicTab
import com.videoguard.app.model.YouTubeTab
import com.videoguard.app.service.PlaybackController
import com.videoguard.app.ui.components.AccountBottomSheet
import com.videoguard.app.ui.components.BottomNavBar
import com.videoguard.app.ui.components.DynamicIslandDownloadPill
import com.videoguard.app.ui.components.GoogleAuthDialog
import com.videoguard.app.ui.components.MiniPlayerBar
import com.videoguard.app.ui.components.PlayerControlsOverlay
import com.videoguard.app.ui.components.TopBar
import com.videoguard.app.ui.components.YouTubeVideoPlayer
import com.videoguard.app.ui.theme.YouTubeDarkBg
import com.videoguard.app.ui.theme.YTMusicBlack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("videoguard_prefs", android.content.Context.MODE_PRIVATE) }
    var appMode by remember {
        val saved = prefs.getString("user_preferred_app_mode", AppMode.YOUTUBE_MUSIC.name)
        mutableStateOf(try { AppMode.valueOf(saved ?: AppMode.YOUTUBE_MUSIC.name) } catch (e: Exception) { AppMode.YOUTUBE_MUSIC })
    }

    LaunchedEffect(appMode) {
        prefs.edit().putString("user_preferred_app_mode", appMode.name).apply()
    }

    var selectedYTTab by remember { mutableStateOf(YouTubeTab.HOME) }
    var selectedMusicTab by remember { mutableStateOf(YouTubeMusicTab.HOME) }
    var homeScrollToTopTrigger by remember { mutableStateOf(0) }

    val currentVideo by PlaybackController.currentTrack.collectAsState()
    val isPlaying by PlaybackController.isPlaying.collectAsState()
    val isBackgroundPlay by PlaybackController.isBackgroundPlayEnabled.collectAsState()
    val currentTime by PlaybackController.currentTimeSeconds.collectAsState()
    val duration by PlaybackController.durationSeconds.collectAsState()

    val activity = context as? Activity
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var isPlayerExpanded by remember { mutableStateOf(false) }
    var isSearchActive by remember { mutableStateOf(false) }
    var isJamActive by remember { mutableStateOf(false) }
    var isSupportActive by remember { mutableStateOf(false) }
    var isLibraryActive by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showGoogleAuthDialog by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    var playerDragOffsetY by remember { mutableFloatStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current

    val onSwipeDownDelta: (Float) -> Unit = { delta ->
        playerDragOffsetY = (playerDragOffsetY + delta).coerceAtLeast(0f)
    }

    val onSwipeDownRelease: (Float) -> Unit = { velocityY ->
        val threshold = with(density) { 80.dp.toPx() }
        val currentVal = playerDragOffsetY
        val shouldDismiss = currentVal > threshold || velocityY > 600f
        coroutineScope.launch {
            if (shouldDismiss) {
                isPlayerExpanded = false
                val anim = Animatable(currentVal)
                anim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                ) {
                    playerDragOffsetY = value
                }
            } else {
                val anim = Animatable(currentVal)
                anim.animateTo(
                    targetValue = 0f,
                    initialVelocity = velocityY,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) {
                    playerDragOffsetY = value
                }
            }
        }
    }

    val collapsePlayerWithAnimation: () -> Unit = {
        playerDragOffsetY = 0f
        isPlayerExpanded = false
    }

    // Synchronize window system bars & screen orientation with isFullscreen
    DisposableEffect(isFullscreen) {
        val window = activity?.window
        if (window != null && activity != null) {
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen && activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                val window = activity.window
                if (window != null) {
                    val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    // Automatically exit fullscreen if player is collapsed or mode is changed
    LaunchedEffect(isPlayerExpanded, appMode) {
        if (!isPlayerExpanded || appMode != AppMode.YOUTUBE) {
            if (isFullscreen) isFullscreen = false
        }
    }

    // Channel page & Playlist page navigation states
    var activeChannelVideo by remember { mutableStateOf<VideoItem?>(null) }
    var activePlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var reopenPlayerOnAlbumBack by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    // 1-Click incoming shared playlist handler
    val sharedIncomingPlaylist by com.videoguard.app.MainActivity.incomingSharedPlaylist.collectAsState()
    LaunchedEffect(sharedIncomingPlaylist) {
        val pl = sharedIncomingPlaylist
        if (pl != null) {
            activePlaylist = pl
            com.videoguard.app.MainActivity.incomingSharedPlaylist.value = null
        }
    }

    // Auto-detected shared playlist from clipboard (e.g. copied from browser/WhatsApp)
    val clipboardPlaylist by com.videoguard.app.MainActivity.clipboardSharedPlaylist.collectAsState()
    LaunchedEffect(clipboardPlaylist) {
        val pl = clipboardPlaylist
        if (pl != null) {
            activePlaylist = pl
            com.videoguard.app.MainActivity.clipboardSharedPlaylist.value = null
        }
    }

    // Mode-aware back button handling
    BackHandler(
        enabled = isFullscreen || isPlayerExpanded || isSearchActive || isJamActive || isSupportActive || isLibraryActive || showAccountSheet ||
                showGoogleAuthDialog || activeChannelVideo != null || activePlaylist != null ||
                (appMode == AppMode.YOUTUBE && selectedYTTab != YouTubeTab.HOME) ||
                (appMode == AppMode.YOUTUBE_MUSIC && selectedMusicTab != YouTubeMusicTab.HOME)
    ) {
        if (showGoogleAuthDialog) {
            showGoogleAuthDialog = false
        } else if (showAccountSheet) {
            showAccountSheet = false
        } else if (isFullscreen) {
            isFullscreen = false
        } else if (isPlayerExpanded) {
            isPlayerExpanded = false
        } else if (activePlaylist != null) {
            activePlaylist = null
            if (reopenPlayerOnAlbumBack) {
                reopenPlayerOnAlbumBack = false
                isPlayerExpanded = true
            }
        } else if (activeChannelVideo != null) {
            activeChannelVideo = null
        } else if (isSearchActive) {
            isSearchActive = false
        } else if (isJamActive) {
            isJamActive = false
        } else if (isSupportActive) {
            isSupportActive = false
        } else if (isLibraryActive) {
            isLibraryActive = false
        } else if (appMode == AppMode.YOUTUBE && selectedYTTab != YouTubeTab.HOME) {
            selectedYTTab = YouTubeTab.HOME
        } else if (appMode == AppMode.YOUTUBE_MUSIC && selectedMusicTab != YouTubeMusicTab.HOME) {
            selectedMusicTab = YouTubeMusicTab.HOME
        }
    }

    val isMusic = appMode == AppMode.YOUTUBE_MUSIC
    val bgBrush = if (isMusic) com.videoguard.app.ui.theme.LiquidGlassDefaults.LiquidMusicCanvas else com.videoguard.app.ui.theme.LiquidGlassDefaults.LiquidCanvas

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        // Floating In-App Update Banner Pill
        val updateInfo by com.videoguard.app.data.AppUpdateManager.updateInfo.collectAsState()
        val showUpdateDialog by com.videoguard.app.data.AppUpdateManager.showUpdateDialog.collectAsState()
        val isDownloadingUpdate by com.videoguard.app.data.AppUpdateManager.isDownloading.collectAsState()
        val batchDownloadState by com.videoguard.app.data.UserDataRepository.batchDownload.collectAsState()
        val singleDownloadState by com.videoguard.app.data.UserDataRepository.currentDownload.collectAsState()
        val hasActiveDownload = batchDownloadState != null || (singleDownloadState != null && !singleDownloadState!!.isComplete)

        AnimatedVisibility(
            visible = updateInfo != null && !showUpdateDialog && !isPlayerExpanded && !hasActiveDownload,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 10.dp, start = 16.dp, end = 16.dp)
                .zIndex(99f)
        ) {
            Surface(
                onClick = { com.videoguard.app.data.AppUpdateManager.showDialogAgain() },
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF191B1F),
                border = androidx.compose.foundation.BorderStroke(
                    1.2.dp,
                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFFF5733), Color(0xFFFF8A65)))
                ),
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "🚀",
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (isDownloadingUpdate) "Downloading update..." else "Update Available (${updateInfo?.tagName}) • Tap to upgrade",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        val showVideoInYT = isPlayerExpanded && appMode == AppMode.YOUTUBE

        // Persistent Audio & Video Player Engine (Stays alive across all navigations & backgrounding!)
        if (currentVideo != null && currentVideo!!.id.length == 11 && !currentVideo!!.id.startsWith("spotify_")) {
            val playerModifier = when {
                isFullscreen -> Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .zIndex(50f)
                showVideoInYT -> Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .aspectRatio(16f / 9f)
                    .zIndex(15f)
                    .offset { IntOffset(0, playerDragOffsetY.roundToInt().coerceAtLeast(0)) }
                    .graphicsLayer {
                        val progress = (playerDragOffsetY / 1000f).coerceIn(0f, 1f)
                        scaleX = 1f - (progress * 0.12f)
                        scaleY = 1f - (progress * 0.12f)
                        shape = RoundedCornerShape((progress * 18).dp)
                        clip = true
                    }
                else -> Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .offset(x = (-5000).dp, y = (-5000).dp)
                    .alpha(0f)
                    .zIndex(-100f)
            }

            if (!PlaybackController.isOfflineModeActive) {
                Box(modifier = playerModifier) {
                    YouTubeVideoPlayer(
                        videoId = currentVideo!!.id,
                        isPlaying = isPlaying,
                        isVisible = isFullscreen || showVideoInYT,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (showVideoInYT) {
                        PlayerControlsOverlay(
                            isPlaying = isPlaying,
                            currentTime = currentTime,
                            duration = duration,
                            onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                            onNext = { PlaybackController.nextTrack() },
                            onPrev = { PlaybackController.prevTrack() },
                            onSeekBy = { PlaybackController.seekBy(it) },
                            onSeekTo = { PlaybackController.seekTo(it) },
                            onCollapse = {
                                if (isFullscreen) {
                                    isFullscreen = false
                                } else {
                                    collapsePlayerWithAnimation()
                                }
                            },
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                            onSwipeDownDelta = onSwipeDownDelta,
                            onSwipeDownRelease = onSwipeDownRelease,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Persistent Shell Structure
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // Sticky Download Progress Indicator (Pinned directly below status bar, above TopBar & content)
            if (!isPlayerExpanded) {
                DynamicIslandDownloadPill(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 8.dp, bottom = 4.dp),
                    onOpenDownloads = {
                        activePlaylist = com.videoguard.app.model.UserPlaylist(
                            id = "downloads",
                            title = "Downloads",
                            description = "Offline downloaded tracks",
                            videos = emptyList(),
                            iconType = "download"
                        )
                    }
                )
            }

            // Mode-Aware Top Bar (shown on Feed / Home tabs when no child overlay is active)
            if (!isSearchActive && !isSupportActive && !isLibraryActive && activeChannelVideo == null && activePlaylist == null) {
                if ((appMode == AppMode.YOUTUBE && selectedYTTab != YouTubeTab.YOU) ||
                    (appMode == AppMode.YOUTUBE_MUSIC && selectedMusicTab != YouTubeMusicTab.LIBRARY)
                ) {
                    TopBar(
                        currentMode = appMode,
                        onModeChanged = { newMode ->
                            appMode = newMode
                        },
                        onTitleClick = {
                            val wasAlreadyOnHome = if (appMode == AppMode.YOUTUBE) {
                                selectedYTTab == YouTubeTab.HOME
                            } else {
                                selectedMusicTab == YouTubeMusicTab.HOME
                            }
                            if (wasAlreadyOnHome) {
                                homeScrollToTopTrigger++
                            } else {
                                if (appMode == AppMode.YOUTUBE) {
                                    selectedYTTab = YouTubeTab.HOME
                                } else {
                                    selectedMusicTab = YouTubeMusicTab.HOME
                                }
                            }
                        },
                        onSearchClick = {
                            isSearchActive = true
                        },
                        isBackgroundPlay = isBackgroundPlay,
                        onToggleBackgroundPlay = {
                            PlaybackController.toggleBackgroundPlay()
                        },
                        onAccountClick = {
                            if (appMode == AppMode.YOUTUBE) {
                                selectedYTTab = YouTubeTab.YOU
                            } else {
                                showAccountSheet = true
                            }
                        },
                        onSettingsClick = {
                            showSettingsSheet = true
                        },
                        hasTopDownloadBanner = hasActiveDownload && !isPlayerExpanded
                    )
                }
            }

            // Main Content Area (Weight 1f)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    activePlaylist != null -> {
                        PlaylistDetailScreen(
                            playlistId = activePlaylist!!.id,
                            initialPlaylist = activePlaylist,
                            onBack = {
                                activePlaylist = null
                                if (reopenPlayerOnAlbumBack) {
                                    reopenPlayerOnAlbumBack = false
                                    isPlayerExpanded = true
                                }
                            },
                            onVideoSelected = { video, queue ->
                                try {
                                    reopenPlayerOnAlbumBack = false
                                    PlaybackController.playTrack(video, queue)
                                    isPlayerExpanded = true
                                } catch (e: Exception) {
                                    android.util.Log.e("MainScreen", "Error playing track", e)
                                }
                            },
                            onAlbumClick = { albumPlaylist ->
                                activePlaylist = albumPlaylist
                            }
                        )
                    }
                    activeChannelVideo != null -> {
                        ChannelScreen(
                            channelName = activeChannelVideo!!.channelName,
                            channelAvatarUrl = activeChannelVideo!!.channelAvatarUrl,
                            subscriberCount = activeChannelVideo!!.subscriberCount,
                            onBack = { activeChannelVideo = null },
                            onVideoSelected = { video, queue ->
                                PlaybackController.playTrack(video, queue)
                                isPlayerExpanded = true
                            },
                            onPlaylistClick = { playlist ->
                                activePlaylist = playlist
                            }
                        )
                    }
                    isSearchActive -> {
                        SearchScreen(
                            currentMode = appMode,
                            onBack = { isSearchActive = false },
                            onVideoSelected = { video, queue ->
                                PlaybackController.playTrack(video, queue)
                                isPlayerExpanded = true
                            },
                            onPlaylistClick = { pl ->
                                activePlaylist = pl
                            },
                            onChannelClick = { video ->
                                activeChannelVideo = video
                            }
                        )
                    }
                    isJamActive -> {
                        ListenTogetherScreen(
                            onBack = { isJamActive = false }
                        )
                    }
                    isSupportActive -> {
                        SupportScreen()
                    }
                    isLibraryActive -> {
                        MusicLibraryScreen(
                            onTrackSelected = { track, queue ->
                                PlaybackController.playTrack(track, queue)
                                isPlayerExpanded = true
                            },
                            onPlaylistClick = { playlist ->
                                activePlaylist = playlist
                            },
                            onOpenSearch = { isSearchActive = true },
                            onOpenAccountSheet = { showAccountSheet = true }
                        )
                    }
                    else -> {
                        when (appMode) {
                            AppMode.YOUTUBE -> {
                                when (selectedYTTab) {
                                    YouTubeTab.YOU -> {
                                        YouScreen(
                                            onVideoSelected = { video, queue ->
                                                PlaybackController.playTrack(video, queue)
                                                isPlayerExpanded = true
                                            },
                                            onPlaylistClick = { playlist ->
                                                activePlaylist = playlist
                                            },
                                            onOpenSearch = { isSearchActive = true },
                                            onOpenAccountSheet = { showAccountSheet = true },
                                            onSignInClick = { showGoogleAuthDialog = true }
                                        )
                                    }
                                    else -> {
                                        YouTubeFeedScreen(
                                            onVideoSelected = { video, queue ->
                                                PlaybackController.playTrack(video, queue)
                                                isPlayerExpanded = true
                                            },
                                            onSwitchToMusic = {
                                                appMode = AppMode.YOUTUBE_MUSIC
                                            },
                                            onChannelClick = { video ->
                                                activeChannelVideo = video
                                            },
                                            scrollToTopTrigger = homeScrollToTopTrigger
                                        )
                                    }
                                }
                            }
                            AppMode.YOUTUBE_MUSIC -> {
                                when (selectedMusicTab) {
                                    YouTubeMusicTab.LIBRARY -> {
                                        MusicLibraryScreen(
                                            onTrackSelected = { track, queue ->
                                                PlaybackController.playTrack(track, queue)
                                                isPlayerExpanded = true
                                            },
                                            onPlaylistClick = { playlist ->
                                                activePlaylist = playlist
                                            },
                                            onOpenSearch = { isSearchActive = true },
                                            onOpenAccountSheet = { showAccountSheet = true }
                                        )
                                    }
                                    else -> {
                                        YouTubeMusicScreen(
                                            onTrackSelected = { track, queue ->
                                                PlaybackController.playTrack(track, queue)
                                                isPlayerExpanded = true
                                            },
                                            onPlaylistClick = { playlist ->
                                                activePlaylist = playlist
                                            },
                                            scrollToTopTrigger = homeScrollToTopTrigger
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Mini Player Bar (docked directly above Bottom Nav when video is loaded)
            if (currentVideo != null && (!isPlayerExpanded || playerDragOffsetY > 0f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = if (isPlayerExpanded) {
                                (playerDragOffsetY / 250f).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                        }
                ) {
                    MiniPlayerBar(
                        video = currentVideo,
                        isPlaying = isPlaying,
                        currentMode = appMode,
                        onExpand = {
                            playerDragOffsetY = 0f
                            isPlayerExpanded = true
                        },
                        onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                        onClose = { PlaybackController.stop() }
                    )
                }
            }

            // Bottom Navigation Bar (Persistent at bottom for stable measurement)
            BottomNavBar(
                    currentMode = appMode,
                    selectedYTTab = selectedYTTab,
                    selectedMusicTab = selectedMusicTab,
                    isSearchActive = isSearchActive,
                    isJamActive = isJamActive,
                    isSupportActive = isSupportActive,
                    isLibraryActive = isLibraryActive,
                    onHomeClick = {
                        val wasAlreadyOnHome = if (appMode == AppMode.YOUTUBE) {
                            !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && activeChannelVideo == null && activePlaylist == null && selectedYTTab == YouTubeTab.HOME
                        } else {
                            !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && activeChannelVideo == null && activePlaylist == null && selectedMusicTab == YouTubeMusicTab.HOME
                        }
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isJamActive = false
                        isSupportActive = false
                        isLibraryActive = false
                        if (wasAlreadyOnHome) {
                            homeScrollToTopTrigger++
                        }
                        if (appMode == AppMode.YOUTUBE) {
                            selectedYTTab = YouTubeTab.HOME
                        } else {
                            selectedMusicTab = YouTubeMusicTab.HOME
                        }
                    },
                    onSearchClick = {
                        activeChannelVideo = null
                        activePlaylist = null
                        isJamActive = false
                        isSupportActive = false
                        isLibraryActive = false
                        isSearchActive = true
                    },
                    onJamClick = {
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isSupportActive = false
                        isLibraryActive = false
                        isJamActive = true
                    },
                    onLibraryClick = {
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isJamActive = false
                        isSupportActive = false
                        isLibraryActive = true
                    },
                    onAccountClick = {
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isJamActive = false
                        isSupportActive = false
                        isLibraryActive = false
                        if (appMode == AppMode.YOUTUBE) {
                            if (selectedYTTab == YouTubeTab.YOU) {
                                showAccountSheet = true
                            } else {
                                selectedYTTab = YouTubeTab.YOU
                            }
                        } else {
                            showAccountSheet = true
                        }
                    },
                    onSupportClick = {
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isJamActive = false
                        isLibraryActive = false
                        isSupportActive = true
                    },
                    onYTTabSelected = { tab ->
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isJamActive = false
                        isSupportActive = false
                        isLibraryActive = false
                        selectedYTTab = tab
                    },
                    onMusicTabSelected = { tab ->
                        activeChannelVideo = null
                        activePlaylist = null
                        isSearchActive = false
                        isJamActive = false
                        isSupportActive = false
                        if (tab == YouTubeMusicTab.LIBRARY) {
                            isLibraryActive = true
                        } else {
                            isLibraryActive = false
                        }
                        selectedMusicTab = tab
                    }
                )
            }

        // Full Screen Player Overlay (Animated Slide/Fade with Fluid Gesture Settle)
        AnimatedVisibility(
            visible = isPlayerExpanded && currentVideo != null,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(animationSpec = tween(220)),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(220, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(180)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10f)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {}
                .offset { IntOffset(0, playerDragOffsetY.roundToInt().coerceAtLeast(0)) }
                .graphicsLayer {
                    val progress = (playerDragOffsetY / 700f).coerceIn(0f, 1f)
                    scaleX = 1f - (progress * 0.12f)
                    scaleY = 1f - (progress * 0.12f)
                    shape = RoundedCornerShape((progress * 28).dp)
                    clip = true
                    alpha = 1f - (progress * 0.35f)
                }
        ) {
            currentVideo?.let { video ->
                when (appMode) {
                    AppMode.YOUTUBE -> {
                        VideoDetailScreen(
                            video = video,
                            isPlaying = isPlaying,
                            onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                            onCollapse = { collapsePlayerWithAnimation() },
                            onSwitchToMusicMode = {
                                appMode = AppMode.YOUTUBE_MUSIC
                            },
                            onVideoSelected = { newVideo ->
                                val activeQueue = PlaybackController.playbackQueue.value.ifEmpty { listOf(video) }
                                PlaybackController.playTrack(newVideo, activeQueue)
                            },
                            onChannelClick = { chVideo ->
                                activeChannelVideo = chVideo
                                isPlayerExpanded = false
                            },
                            onNextTrack = { PlaybackController.nextTrack() },
                            onPrevTrack = { PlaybackController.prevTrack() },
                            isBackgroundPlay = isBackgroundPlay,
                            onToggleBackgroundPlay = {
                                PlaybackController.toggleBackgroundPlay()
                            },
                            onSwipeDownDelta = onSwipeDownDelta,
                            onSwipeDownRelease = onSwipeDownRelease,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    AppMode.YOUTUBE_MUSIC -> {
                        MusicPlayerScreen(
                            track = video,
                            isPlaying = isPlaying,
                            onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                            onCollapse = { collapsePlayerWithAnimation() },
                            onNextTrack = { PlaybackController.nextTrack() },
                            onPrevTrack = { PlaybackController.prevTrack() },
                            onTrackSelected = { newTrack ->
                                val activeQueue = PlaybackController.playbackQueue.value.ifEmpty { listOf(video) }
                                PlaybackController.playTrack(newTrack, activeQueue)
                            },
                            isBackgroundPlay = isBackgroundPlay,
                            onToggleBackgroundPlay = {
                                PlaybackController.toggleBackgroundPlay()
                            },
                            onSwitchToVideoMode = {
                                appMode = AppMode.YOUTUBE
                            },
                            onSwipeDownDelta = onSwipeDownDelta,
                            onSwipeDownRelease = onSwipeDownRelease,
                            onChannelClick = { chVideo ->
                                activeChannelVideo = chVideo
                                isPlayerExpanded = false
                            },
                            onAlbumClick = { albumPlaylist ->
                                activePlaylist = albumPlaylist
                                reopenPlayerOnAlbumBack = true
                                isPlayerExpanded = false
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Account Switcher Bottom Sheet
        if (showAccountSheet) {
            AccountBottomSheet(
                currentMode = appMode,
                onDismiss = { showAccountSheet = false }
            )
        }

        // Direct Google Sign-In Dialog
        if (showGoogleAuthDialog) {
            GoogleAuthDialog(
                onDismiss = { showGoogleAuthDialog = false },
                onLoginSuccess = { showGoogleAuthDialog = false }
            )
        }

        // Settings Bottom Sheet (ByTune Suggestions, Streaming Quality, Volume Leveling, Playback)
        if (showSettingsSheet) {
            com.videoguard.app.ui.components.PlayerSettingsBottomSheet(
                onDismiss = { showSettingsSheet = false }
            )
        }
    }
}
