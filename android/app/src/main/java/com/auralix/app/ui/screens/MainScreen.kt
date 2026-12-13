package com.auralix.app.ui.screens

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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.auralix.app.model.AppMode
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.model.YouTubeMusicTab
import com.auralix.app.model.YouTubeTab
import com.auralix.app.service.PlaybackController
import com.auralix.app.ui.components.AccountBottomSheet
import com.auralix.app.ui.components.BottomNavBar
import com.auralix.app.ui.components.DynamicIslandDownloadPill
import com.auralix.app.ui.components.GoogleAuthDialog
import com.auralix.app.ui.components.MiniPlayerBar
import com.auralix.app.ui.components.PlayerControlsOverlay
import com.auralix.app.ui.components.TopBar
import com.auralix.app.ui.components.YouTubeVideoPlayer
import com.auralix.app.ui.navigation.AppNavigationController
import com.auralix.app.ui.theme.YouTubeDarkBg
import com.auralix.app.ui.theme.YTMusicBlack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("auralix_prefs", android.content.Context.MODE_PRIVATE) }
    val navController = remember(prefs) {
        val saved = prefs.getString("user_preferred_app_mode", AppMode.YOUTUBE_MUSIC.name)
        val initialMode = try { AppMode.valueOf(saved ?: AppMode.YOUTUBE_MUSIC.name) } catch (_: Exception) { AppMode.YOUTUBE_MUSIC }
        AppNavigationController(initialMode = initialMode)
    }
    val navState by navController.state.collectAsState()
    val appMode = navState.appMode
    val selectedYTTab = navState.selectedYTTab
    val selectedMusicTab = navState.selectedMusicTab
    val homeScrollToTopTrigger = navState.homeScrollToTopTrigger
    val isFullscreen = navState.isFullscreen
    val isPlayerExpanded = navState.isPlayerExpanded
    val isSearchActive = navState.isSearchActive
    val isJamActive = navState.isJamActive
    val isSupportActive = navState.isSupportActive
    val isLibraryActive = navState.isLibraryActive
    val showAccountSheet = navState.showAccountSheet
    val showGoogleAuthDialog = navState.showGoogleAuthDialog
    val showSettingsSheet = navState.showSettingsSheet
    val showCastSheet = navState.showCastSheet
    val activeChannelVideo = navState.activeChannelVideo
    val activePlaylist = navState.activePlaylist

    LaunchedEffect(appMode) {
        prefs.edit().putString("user_preferred_app_mode", appMode.name).apply()
    }

    val currentVideo by PlaybackController.currentTrack.collectAsState()
    val isPlaying by PlaybackController.isPlaying.collectAsState()
    val isBackgroundPlay by PlaybackController.isBackgroundPlayEnabled.collectAsState()
    val currentTime by PlaybackController.currentTimeSeconds.collectAsState()
    val duration by PlaybackController.durationSeconds.collectAsState()

    val activity = context as? Activity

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

    LaunchedEffect(isPlayerExpanded, currentVideo != null) {
        if (currentVideo == null) {
            navController.setPlayerExpanded(false)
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
        navController.setPlayerExpanded(expand)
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
            if (isFullscreen) navController.setFullscreen(false)
        }
    }

    // 1-Click incoming shared playlist handler
    val sharedIncomingPlaylist by com.auralix.app.MainActivity.incomingSharedPlaylist.collectAsState()
    LaunchedEffect(sharedIncomingPlaylist) {
        val pl = sharedIncomingPlaylist
        if (pl != null) {
            navController.openPlaylist(pl)
            com.auralix.app.MainActivity.incomingSharedPlaylist.value = null
        }
    }

    // Auto-detected shared playlist from clipboard (e.g. copied from browser/WhatsApp)
    val clipboardPlaylist by com.auralix.app.MainActivity.clipboardSharedPlaylist.collectAsState()
    LaunchedEffect(clipboardPlaylist) {
        val pl = clipboardPlaylist
        if (pl != null) {
            navController.openPlaylist(pl)
            com.auralix.app.MainActivity.clipboardSharedPlaylist.value = null
        }
    }

    // Mode-aware back button handling
    BackHandler(enabled = navState.canHandleBack) {
        navController.handleBack()
    }

    val isMusic = appMode == AppMode.YOUTUBE_MUSIC
    val bgBrush = if (isMusic) com.auralix.app.ui.theme.LiquidGlassDefaults.LiquidMusicCanvas else com.auralix.app.ui.theme.LiquidGlassDefaults.LiquidCanvas

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        // Floating In-App Update Banner Pill
        val updateInfo by com.auralix.app.data.AppUpdateManager.updateInfo.collectAsState()
        val showUpdateDialog by com.auralix.app.data.AppUpdateManager.showUpdateDialog.collectAsState()
        val isDownloadingUpdate by com.auralix.app.data.AppUpdateManager.isDownloading.collectAsState()
        val batchDownloadState by com.auralix.app.data.UserDataRepository.batchDownload.collectAsState()
        val singleDownloadState by com.auralix.app.data.UserDataRepository.currentDownload.collectAsState()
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
                onClick = { com.auralix.app.data.AppUpdateManager.showDialogAgain() },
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
                                navController.setFullscreen(false)
                            } else {
                                collapsePlayerWithAnimation()
                            }
                        },
                        isFullscreen = isFullscreen,
                        onToggleFullscreen = { navController.toggleFullscreen() },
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
                        navController.openDownloads()
                    }
                )
            }

            // Mode-Aware Top Bar (shown on Feed / Home tabs when no child overlay is active)
            if (navState.shouldShowTopBar) {
                TopBar(
                    currentMode = appMode,
                    onModeChanged = { newMode ->
                        navController.setAppMode(newMode)
                    },
                    onTitleClick = {
                        navController.onTopBarTitleClicked()
                    },
                    onSearchClick = {
                        navController.setSearchActive(true)
                    },
                    isBackgroundPlay = isBackgroundPlay,
                    onToggleBackgroundPlay = {
                        PlaybackController.toggleBackgroundPlay()
                    },
                    onAccountClick = {
                        navController.onAccountTabOrSheetClicked(fromBottomNav = false)
                    },
                    onSettingsClick = {
                        navController.setSettingsSheetVisible(true)
                    },
                    hasTopDownloadBanner = hasActiveDownload && !isPlayerExpanded
                )
            }

            // Main Content Area (Weight 1f) with preserved per-tab state & overlaid translucent MiniPlayer
            val saveableStateHolder = rememberSaveableStateHolder()
            val tabContentKey = when {
                activePlaylist != null -> "playlist_${activePlaylist.id}"
                activeChannelVideo != null -> "channel_${activeChannelVideo.id}"
                isSearchActive -> "search_${appMode.name}"
                isJamActive -> "jam"
                isSupportActive -> "support"
                isLibraryActive -> "library_overlay"
                appMode == AppMode.YOUTUBE && selectedYTTab == YouTubeTab.YOU -> "yt_you"
                appMode == AppMode.YOUTUBE -> "yt_home"
                selectedMusicTab == YouTubeMusicTab.LIBRARY -> "music_library"
                else -> "music_home"
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                saveableStateHolder.SaveableStateProvider(key = tabContentKey) {
                    when {
                        activePlaylist != null -> {
                            PlaylistDetailScreen(
                                playlistId = activePlaylist.id,
                                initialPlaylist = activePlaylist,
                                onBack = {
                                    navController.closePlaylist()
                                },
                                onVideoSelected = { video, queue ->
                                    try {
                                        navController.clearReopenPlayerFlag()
                                        PlaybackController.playTrack(video, queue)
                                        navController.setPlayerExpanded(true)
                                    } catch (e: Exception) {
                                        android.util.Log.e("MainScreen", "Error playing track", e)
                                    }
                                },
                                onAlbumClick = { albumPlaylist ->
                                    navController.openPlaylist(albumPlaylist)
                                }
                            )
                        }
                        activeChannelVideo != null -> {
                            ChannelScreen(
                                channelName = activeChannelVideo.channelName,
                                channelAvatarUrl = activeChannelVideo.channelAvatarUrl,
                                subscriberCount = activeChannelVideo.subscriberCount,
                                onBack = { navController.closeChannel() },
                                onVideoSelected = { video, queue ->
                                    PlaybackController.playTrack(video, queue)
                                    navController.setPlayerExpanded(true)
                                },
                                onPlaylistClick = { playlist ->
                                    navController.openPlaylist(playlist)
                                }
                            )
                        }
                        isSearchActive -> {
                            SearchScreen(
                                currentMode = appMode,
                                onBack = { navController.setSearchActive(false) },
                                onVideoSelected = { video, queue ->
                                    PlaybackController.playTrack(video, queue)
                                    navController.setPlayerExpanded(true)
                                },
                                onPlaylistClick = { pl ->
                                    navController.openPlaylist(pl)
                                },
                                onChannelClick = { video ->
                                    navController.openChannel(video)
                                }
                            )
                        }
                        isJamActive -> {
                            ListenTogetherScreen(
                                onBack = { navController.closeJam() }
                            )
                        }
                        isSupportActive -> {
                            SupportScreen()
                        }
                        isLibraryActive -> {
                            MusicLibraryScreen(
                                onTrackSelected = { track, queue ->
                                    PlaybackController.playTrack(track, queue)
                                    navController.setPlayerExpanded(true)
                                },
                                onPlaylistClick = { playlist ->
                                    navController.openPlaylist(playlist)
                                },
                                onOpenSearch = { navController.setSearchActive(true) },
                                onOpenAccountSheet = { navController.setAccountSheetVisible(true) }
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
                                                    navController.setPlayerExpanded(true)
                                                },
                                                onPlaylistClick = { playlist ->
                                                    navController.openPlaylist(playlist)
                                                },
                                                onOpenSearch = { navController.setSearchActive(true) },
                                                onOpenAccountSheet = { navController.setAccountSheetVisible(true) },
                                                onSignInClick = { navController.setGoogleAuthDialogVisible(true) }
                                            )
                                        }
                                        else -> {
                                            YouTubeFeedScreen(
                                                onVideoSelected = { video, queue ->
                                                    PlaybackController.playTrack(video, queue)
                                                    navController.setPlayerExpanded(true)
                                                },
                                                onSwitchToMusic = {
                                                    navController.setAppMode(AppMode.YOUTUBE_MUSIC)
                                                },
                                                onChannelClick = { video ->
                                                    navController.openChannel(video)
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
                                                    navController.setPlayerExpanded(true)
                                                },
                                                onPlaylistClick = { playlist ->
                                                    navController.openPlaylist(playlist)
                                                },
                                                onOpenSearch = { navController.setSearchActive(true) },
                                                onOpenAccountSheet = { navController.setAccountSheetVisible(true) }
                                            )
                                        }
                                        else -> {
                                            YouTubeMusicScreen(
                                                onTrackSelected = { track, queue ->
                                                    PlaybackController.playTrack(track, queue)
                                                    navController.setPlayerExpanded(true)
                                                },
                                                onPlaylistClick = { playlist ->
                                                    navController.openPlaylist(playlist)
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

                // Mini Player Bar floating transparently over underlying screen content (smooth swipe-to-dismiss)
                if (currentVideo != null && p < 0.95f) {
                    val miniPhase1 = (1f - (p / 0.35f)).coerceIn(0f, 1f)
                    val morphActive = appMode == AppMode.YOUTUBE_MUSIC && p > 0.015f
                    var miniDragDeltaLast by remember { mutableFloatStateOf(0f) }
                    var miniDismissOffsetY by remember { mutableFloatStateOf(0f) }
                    var isDismissDragging by remember { mutableStateOf(false) }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .pointerInput(currentVideo != null) {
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
                                            miniDismissOffsetY = (miniDismissOffsetY + dragAmount).coerceIn(0f, 140f)
                                        } else {
                                            isDraggingPlayer = true
                                            val next = (playerExpandFraction.value - (dragAmount / maxPlayerDragPx)).coerceIn(0f, 1f)
                                            coroutineScope.launch { playerExpandFraction.snapTo(next) }
                                        }
                                    },
                                    onDragEnd = {
                                        if (isDismissDragging) {
                                            val shouldStop = miniDismissOffsetY > 44f || miniDragDeltaLast > 10f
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
                                val dismissAlpha = (1f - (miniDismissOffsetY / 115f)).coerceIn(0f, 1f)
                                alpha = expandAlpha * dismissAlpha
                            }
                    ) {
                        MiniPlayerBar(
                            video = currentVideo,
                            isPlaying = isPlaying,
                            currentMode = appMode,
                            contentAlpha = miniPhase1,
                            thumbAlpha = if (morphActive) 0f else miniPhase1,
                            dismissFraction = (miniDismissOffsetY / 115f).coerceIn(0f, 1f),
                            onExpand = { snapPlayerTo(true, 0f) },
                            onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                            onClose = { PlaybackController.stop() },
                            onCastClick = { navController.setCastSheetVisible(true) }
                        )
                    }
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
                    onHomeClick = { navController.navigateHome() },
                    onSearchClick = { navController.openSearch() },
                    onJamClick = { navController.openJam() },
                    onLibraryClick = { navController.openLibrary() },
                    onAccountClick = { navController.onAccountTabOrSheetClicked(fromBottomNav = true) },
                    onSupportClick = { navController.openSupport() },
                    onYTTabSelected = { tab -> navController.selectYouTubeTab(tab) },
                    onMusicTabSelected = { tab -> navController.selectMusicTab(tab) }
                )
            }
        }

        // Phase 3: Full Screen Player Overlay (opaque at rest, translucent only while dragging down)
        if (p > 0.015f && currentVideo != null) {
            val video = currentVideo!!
            val targetAmbientPrimary = remember(video.id, video.thumbnailUrl) {
                com.auralix.app.ui.theme.ArtworkColorExtractor.getPaletteSync(video).primary
            }
            val ambientPrimary by animateColorAsState(
                targetValue = targetAmbientPrimary,
                animationSpec = tween(durationMillis = 360),
                label = "mainAmbientPrimary"
            )
            val sheetBgAlpha = if (p >= 0.995f && !isDraggingPlayer) 1f else (p * p).coerceIn(0f, 1f)
            val phase3Alpha = ((p - 0.10f) / 0.50f).coerceIn(0f, 1f)
            val sheetCornerDp = ((1f - p) * 28f).coerceIn(0f, 28f).dp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(10f)
                    .graphicsLayer {
                        translationY = (1f - p) * screenHeightPx
                        alpha = phase3Alpha
                    }
                    .clip(RoundedCornerShape(topStart = sheetCornerDp, topEnd = sheetCornerDp))
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(
                                ambientPrimary.copy(alpha = 0.28f * sheetBgAlpha),
                                Color(0xFF0A0A0E).copy(alpha = sheetBgAlpha),
                                Color(0xFF050507).copy(alpha = sheetBgAlpha)
                            )
                        )
                    )
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
            ) {
                when (appMode) {
                    AppMode.YOUTUBE -> {
                        VideoDetailScreen(
                            video = video,
                            isPlaying = isPlaying,
                            onPlayPauseToggle = { PlaybackController.togglePlayPause() },
                            onCollapse = { collapsePlayerWithAnimation() },
                            onSwitchToMusicMode = {
                                navController.setAppMode(AppMode.YOUTUBE_MUSIC)
                            },
                            onVideoSelected = { newVideo ->
                                val activeQueue = PlaybackController.playbackQueue.value.ifEmpty { listOf(video) }
                                PlaybackController.playTrack(newVideo, activeQueue)
                            },
                            onChannelClick = { chVideo ->
                                navController.openChannel(chVideo)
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
                                navController.setAppMode(AppMode.YOUTUBE)
                            },
                            onSwipeDownDelta = onSwipeDownDelta,
                            onSwipeDownRelease = onSwipeDownRelease,
                            onChannelClick = { chVideo ->
                                navController.openChannel(chVideo)
                                snapPlayerTo(false, 0f)
                            },
                            onAlbumClick = { albumPlaylist ->
                                navController.openPlaylist(albumPlaylist, reopenPlayerOnBack = true)
                                snapPlayerTo(false, 0f)
                            },
                            backdropAlpha = sheetBgAlpha,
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

            com.auralix.app.ui.components.SmoothArtworkImage(
                imageUrl = com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(video.thumbnailUrl, video.id),
                contentDescription = video.title,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                crossfadeDurationMs = 200,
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
                onDismiss = { navController.setAccountSheetVisible(false) }
            )
        }

        // Direct Google Sign-In Dialog
        if (showGoogleAuthDialog) {
            GoogleAuthDialog(
                onDismiss = { navController.setGoogleAuthDialogVisible(false) },
                onLoginSuccess = { navController.setGoogleAuthDialogVisible(false) }
            )
        }

        // Settings Bottom Sheet (ByTune Suggestions, Streaming Quality, Volume Leveling, Playback)
        if (showSettingsSheet) {
            com.auralix.app.ui.components.PlayerSettingsBottomSheet(
                onDismiss = { navController.setSettingsSheetVisible(false) }
            )
        }

        // Audio Output / Cast Device Sheet triggered from MiniPlayer Cast Icon
        if (showCastSheet) {
            com.auralix.app.ui.components.CastDeviceBottomSheet(
                onDismiss = { navController.setCastSheetVisible(false) }
            )
        }
    }
}
