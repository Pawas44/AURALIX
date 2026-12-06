package com.videoguard.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
    var showCastSheet by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp.dp
    val screenHeightDp = configuration.screenHeightDp.dp
    val screenHeightPx = with(density) { screenHeightDp.toPx() }.coerceAtLeast(1f)
    val maxPlayerDragPx = (screenHeightPx * 0.72f).coerceAtLeast(300f)

    // Continuous 0f (docked mini-player) -> 1f (expanded full player) shared-transition driver
    val playerExpandFraction = remember { Animatable(0f) }
    var isDraggingPlayer by remember { mutableStateOf(false) }

    LaunchedEffect(isPlayerExpanded, currentVideo?.id) {
        if (currentVideo == null) {
            isPlayerExpanded = false
            playerExpandFraction.snapTo(0f)
        } else if (!isDraggingPlayer) {
            playerExpandFraction.animateTo(
                targetValue = if (isPlayerExpanded) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val snapPlayerTo: (Boolean, Float) -> Unit = { expand, velocityY ->
        isDraggingPlayer = false
        isPlayerExpanded = expand
        coroutineScope.launch {
            playerExpandFraction.animateTo(
                targetValue = if (expand) 1f else 0f,
                initialVelocity = if (expand) (-velocityY / maxPlayerDragPx) else (-velocityY / maxPlayerDragPx),
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val onSwipeDownDelta: (Float) -> Unit = { delta ->
        isDraggingPlayer = true
        val next = (playerExpandFraction.value - (delta / maxPlayerDragPx)).coerceIn(0f, 1f)
        coroutineScope.launch { playerExpandFraction.snapTo(next) }
    }

    val onSwipeDownRelease: (Float) -> Unit = { velocityY ->
        val shouldDismiss = velocityY > 550f || playerExpandFraction.value < 0.74f
        snapPlayerTo(!shouldDismiss, velocityY)
    }

    val collapsePlayerWithAnimation: () -> Unit = {
        snapPlayerTo(false, 0f)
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

        val p = playerExpandFraction.value
        val showVideoInYT = isPlayerExpanded && appMode == AppMode.YOUTUBE && p > 0.35f

        // Persistent Pre-Warmed Audio & Video Player Engine (always stays alive across offline/online & screen state!)
        run {
            val activePlayerId = currentVideo?.id?.takeIf { it.length == 11 && !it.startsWith("spotify_") }.orEmpty()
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
                    .graphicsLayer {
                        translationY = (1f - p) * screenHeightPx
                        alpha = ((p - 0.15f) / 0.45f).coerceIn(0f, 1f)
                    }
                else -> Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .offset(x = (-5000).dp, y = (-5000).dp)
                    .alpha(0f)
                    .zIndex(-100f)
            }

            Box(modifier = playerModifier) {
                YouTubeVideoPlayer(
                    videoId = activePlayerId,
                    isPlaying = isPlaying && !PlaybackController.isOfflineModeActive,
                    isVisible = isFullscreen || showVideoInYT,
                    modifier = Modifier.fillMaxSize()
                )
                if (showVideoInYT && currentVideo != null) {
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

            // Mini Player Bar with upward drag-to-expand AND downward swipe-to-dismiss/stop
            if (currentVideo != null && p < 0.95f) {
                val miniPhase1 = (1f - (p / 0.35f)).coerceIn(0f, 1f)
                val morphActive = appMode == AppMode.YOUTUBE_MUSIC && p > 0.015f
                var miniDragDeltaLast by remember { mutableFloatStateOf(0f) }
                var miniDismissOffsetY by remember(currentVideo?.id) { mutableFloatStateOf(0f) }
                var isDismissDragging by remember(currentVideo?.id) { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(currentVideo?.id) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    miniDragDeltaLast = 0f
                                    isDismissDragging = false
                                    isDraggingPlayer = false
                                },
                                onVerticalDrag = { _, dragAmount: Float ->
                                    miniDragDeltaLast = dragAmount
                                    if (!isDismissDragging && !isDraggingPlayer && playerExpandFraction.value <= 0.02f && dragAmount > 0f) {
                                        isDismissDragging = true
                                    }
                                    if (isDismissDragging) {
                                        miniDismissOffsetY = (miniDismissOffsetY + dragAmount).coerceIn(0f, 180f)
                                    } else {
                                        isDraggingPlayer = true
                                        val next = (playerExpandFraction.value - (dragAmount / maxPlayerDragPx)).coerceIn(0f, 1f)
                                        coroutineScope.launch { playerExpandFraction.snapTo(next) }
                                    }
                                },
                                onDragEnd = {
                                    if (isDismissDragging) {
                                        val shouldStop = miniDismissOffsetY > 48f || miniDragDeltaLast > 12f
                                        miniDismissOffsetY = 0f
                                        isDismissDragging = false
                                        if (shouldStop) {
                                            PlaybackController.stop()
                                        }
                                    } else {
                                        val shouldExpand = miniDragDeltaLast < -8f || playerExpandFraction.value > 0.25f
                                        snapPlayerTo(shouldExpand, if (miniDragDeltaLast < -8f) -1200f else 400f)
                                    }
                                },
                                onDragCancel = {
                                    if (isDismissDragging) {
                                        miniDismissOffsetY = 0f
                                        isDismissDragging = false
                                    } else {
                                        snapPlayerTo(playerExpandFraction.value > 0.35f, 0f)
                                    }
                                }
                            )
                        }
                        .graphicsLayer {
                            translationY = (-p * 90f) + miniDismissOffsetY
                            val expandAlpha = if (p <= 0.35f) 1f else (1f - ((p - 0.35f) / 0.25f)).coerceIn(0f, 1f)
                            val dismissAlpha = (1f - (miniDismissOffsetY / 160f)).coerceIn(0.15f, 1f)
                            alpha = expandAlpha * dismissAlpha
                        }
                ) {
                    MiniPlayerBar(
                        video = currentVideo,
                        isPlaying = isPlaying,
                        currentMode = appMode,
                        contentAlpha = miniPhase1,
                        thumbAlpha = if (morphActive) 0f else miniPhase1,
                        onExpand = { snapPlayerTo(true, 0f) },
                        onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                        onClose = { PlaybackController.stop() },
                        onCastClick = { showCastSheet = true }
                    )
                }
            }

            // Bottom Navigation Bar (Phase 1 GPU slide-down + fade during drag expansion; intact when docked)
            val navPhase = (p / 0.35f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = navPhase * with(density) { 96.dp.toPx() }
                        alpha = 1f - navPhase
                    }
            ) {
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
        }

        // Phase 3: Full Screen Player Overlay (continuous GPU interpolation + dynamic artwork ambient gradient)
        if (p > 0.015f && currentVideo != null) {
            val video = currentVideo!!
            val ambientPrimary = remember(video.id) {
                com.videoguard.app.ui.theme.ArtworkColorExtractor.getPaletteSync(video).primary
            }
            val phase3Alpha = ((p - 0.14f) / 0.45f).coerceIn(0f, 1f)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(10f)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(
                                ambientPrimary.copy(alpha = 0.28f * phase3Alpha),
                                Color(0xFF0A0A0E).copy(alpha = phase3Alpha),
                                Color(0xFF050507).copy(alpha = phase3Alpha)
                            )
                        )
                    )
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .graphicsLayer {
                        translationY = (1f - p) * screenHeightPx
                        alpha = phase3Alpha
                    }
            ) {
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
                                snapPlayerTo(false, 0f)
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
                                snapPlayerTo(false, 0f)
                            },
                            onAlbumClick = { albumPlaylist ->
                                activePlaylist = albumPlaylist
                                reopenPlayerOnAlbumBack = true
                                snapPlayerTo(false, 0f)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Phase 2: Shared Cover Art Morph (smooth 44dp mini thumbnail <-> centered ~300dp player cover)
        if (currentVideo != null && appMode == AppMode.YOUTUBE_MUSIC && p > 0.015f && p < 0.96f) {
            val video = currentVideo!!
            val miniSizePx = with(density) { 44.dp.toPx() }
            val fullSizePx = with(density) { (screenWidthDp - 76.dp).coerceIn(220.dp, 360.dp).toPx() }
            val curSizePx = androidx.compose.ui.util.lerp(miniSizePx, fullSizePx, p)
            val startX = with(density) { 16.dp.toPx() }
            val endX = with(density) { ((screenWidthDp.toPx() - fullSizePx) / 2f) }
            val curX = androidx.compose.ui.util.lerp(startX, endX, p)
            val startY = with(density) { (screenHeightDp - 134.dp).toPx() }
            val endY = with(density) { (screenHeightDp * 0.16f).toPx() }
            val curY = androidx.compose.ui.util.lerp(startY, endY, p)
            val cornerDp = androidx.compose.ui.util.lerp(6f, 18f, p).dp
            val morphAlpha = if (p > 0.88f) ((0.96f - p) / 0.08f).coerceIn(0f, 1f) else 1f

            coil.compose.AsyncImage(
                model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(video.thumbnailUrl, video.id),
                contentDescription = video.title,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .zIndex(25f)
                    .graphicsLayer {
                        translationX = curX
                        translationY = curY
                        alpha = morphAlpha
                    }
                    .size(with(density) { curSizePx.toDp() })
                    .clip(RoundedCornerShape(cornerDp))
            )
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

        // Audio Output / Cast Device Sheet triggered from MiniPlayer Cast Icon
        if (showCastSheet) {
            com.videoguard.app.ui.components.CastDeviceBottomSheet(
                onDismiss = { showCastSheet = false }
            )
        }
    }
}
