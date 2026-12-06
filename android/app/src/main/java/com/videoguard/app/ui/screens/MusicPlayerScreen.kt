@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.videoguard.app.ui.screens

import androidx.compose.foundation.BorderStroke

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collect
import kotlin.math.abs
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.absoluteValue
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.videoguard.app.data.VideoRepository
import com.videoguard.app.model.VideoItem
import com.videoguard.app.ui.components.AddToPlaylistSheet
import com.videoguard.app.ui.components.DynamicIslandDownloadPill
import com.videoguard.app.ui.components.YouTubeVideoPlayer
import androidx.compose.ui.draw.drawBehind
import com.videoguard.app.ui.theme.AmbientPalette
import com.videoguard.app.ui.theme.ArtworkColorExtractor
import com.videoguard.app.ui.theme.LiquidGlassDefaults
import com.videoguard.app.ui.theme.YouTubeRed
import com.videoguard.app.ui.theme.YTMusicBlack
import com.videoguard.app.ui.theme.YTMusicRedAccent

fun getTrackPalette(track: VideoItem): AmbientPalette {
    return ArtworkColorExtractor.getPaletteSync(track)
}

@Composable
fun MusicPlayerScreen(
    track: VideoItem,
    isPlaying: Boolean,
    onPlayPauseToggle: () -> Unit,
    onCollapse: () -> Unit,
    onNextTrack: () -> Unit,
    onPrevTrack: () -> Unit,
    onTrackSelected: (VideoItem) -> Unit,
    isBackgroundPlay: Boolean = true,
    onToggleBackgroundPlay: () -> Unit = {},
    onSwitchToVideoMode: () -> Unit = {},
    onSwipeDownDelta: (Float) -> Unit = {},
    onSwipeDownRelease: (Float) -> Unit = {},
    onChannelClick: ((VideoItem) -> Unit)? = null,
    onAlbumClick: ((com.videoguard.app.model.UserPlaylist) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val userPlaylists by com.videoguard.app.data.UserDataRepository.playlists.collectAsState()
    val isLiked = remember(userPlaylists, track.id, track.title) {
        com.videoguard.app.data.UserDataRepository.isLiked(track.id, track.title, track.artist)
    }
    var isDisliked by remember { mutableStateOf(false) }
    val isShuffle by com.videoguard.app.service.PlaybackController.isShuffleEnabled.collectAsState()
    val isRepeat by com.videoguard.app.service.PlaybackController.isLoopEnabled.collectAsState()
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showAudioQualitySheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showCastSheet by remember { mutableStateOf(false) }
    var showMoreOptionsSheet by remember { mutableStateOf(false) }
    var isResolvingAlbum by remember { mutableStateOf(false) }
    var unavailableAlbumTrack by remember { mutableStateOf<VideoItem?>(null) }
    var showAddToPlaylistSheet by remember { mutableStateOf(false) }
    var showListenTogetherSheet by remember { mutableStateOf(false) }
    val isJamActive by com.videoguard.app.data.ListenTogetherEngine.isInRoom.collectAsState()
    val jamRoomCode by com.videoguard.app.data.ListenTogetherEngine.roomCode.collectAsState()
    val jamParticipants by com.videoguard.app.data.ListenTogetherEngine.participants.collectAsState()
    val offlineTracks by com.videoguard.app.data.UserDataRepository.offlineTracks.collectAsState()
    val isTrackDownloaded = offlineTracks.any { it.id == track.id }
    val sleepTimerRemaining by com.videoguard.app.service.PlaybackController.sleepTimerRemainingSeconds.collectAsState()
    val streamingQuality by com.videoguard.app.data.AppSettingsRepository.streamingQuality.collectAsState()
    val currentStreamQuality by com.videoguard.app.service.PlaybackController.playbackQuality.collectAsState()
    val isEqActive by com.videoguard.app.audio.EqualizerEngine.isEnabled.collectAsState()
    val activeEqPreset by com.videoguard.app.audio.EqualizerEngine.currentPreset.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var showLyricsCardDialog by remember { mutableStateOf(false) }
    var selectedLyricsLinesForCard by remember { mutableStateOf<List<String>>(emptyList()) }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val liveQueue by com.videoguard.app.service.PlaybackController.playbackQueue.collectAsState()

    var extractedPalette by remember(track.id, track.thumbnailUrl) {
        mutableStateOf(ArtworkColorExtractor.getPaletteSync(track))
    }

    LaunchedEffect(track.id, track.thumbnailUrl) {
        val p = ArtworkColorExtractor.extractPalette(context, track)
        extractedPalette = p
    }

    LaunchedEffect(track.id) {
        val isOffline = com.videoguard.app.service.PlaybackController.isOfflineModeActive
        if (!isOffline) {
            com.videoguard.app.service.PlaybackController.replenishQueueIfNeeded(track)
        }
    }

    // Audio Visualizer waveform animation
    val infiniteTransition = rememberInfiniteTransition(label = "audioWave")
    val wave1 by infiniteTransition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450, easing = LinearEasing), RepeatMode.Reverse),
        label = "w1"
    )
    val wave2 by infiniteTransition.animateFloat(
        initialValue = 0.8f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(550, easing = LinearEasing), RepeatMode.Reverse),
        label = "w2"
    )
    val wave3 by infiniteTransition.animateFloat(
        initialValue = 0.4f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(400, easing = LinearEasing), RepeatMode.Reverse),
        label = "w3"
    )

    val currentTime by com.videoguard.app.service.PlaybackController.currentTimeSeconds.collectAsState()
    val duration by com.videoguard.app.service.PlaybackController.durationSeconds.collectAsState()
    var isUserScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    var optimisticScrubTarget by remember { mutableStateOf<Float?>(null) }
    var optimisticScrubTimeMs by remember { mutableLongStateOf(0L) }

    val currentSeconds = when {
        isUserScrubbing -> scrubPosition
        optimisticScrubTarget != null -> {
            val target = optimisticScrubTarget!!
            val elapsed = System.currentTimeMillis() - optimisticScrubTimeMs
            if (elapsed < 1600L && kotlin.math.abs(currentTime - target) > 1.5f) {
                target
            } else {
                optimisticScrubTarget = null
                currentTime
            }
        }
        else -> currentTime
    }
    val maxSeconds = if (duration > 0f) duration else 100f
    val sliderProgress = (currentSeconds / maxSeconds).coerceIn(0f, 1f)

    var lyricsResult by remember(track.id) { mutableStateOf<com.videoguard.app.data.LyricsResult?>(null) }
    var isLoadingLyrics by remember(track.id) { mutableStateOf(false) }
    var showInPlayerLyrics by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        com.videoguard.app.data.LyricsOffsetManager.init(context)
    }

    var romanizeMode by remember {
        mutableStateOf(com.videoguard.app.data.LyricsOffsetManager.getRomanizeMode())
    }
    val onCycleRomanizeMode = {
        val nextMode = when (romanizeMode) {
            com.videoguard.app.data.LyricsRomanizeMode.BOTH -> com.videoguard.app.data.LyricsRomanizeMode.ROMANIZED
            com.videoguard.app.data.LyricsRomanizeMode.ROMANIZED -> com.videoguard.app.data.LyricsRomanizeMode.NATIVE
            com.videoguard.app.data.LyricsRomanizeMode.NATIVE -> com.videoguard.app.data.LyricsRomanizeMode.BOTH
        }
        romanizeMode = nextMode
        com.videoguard.app.data.LyricsOffsetManager.setRomanizeMode(nextMode)
        val toastMsg = when (nextMode) {
            com.videoguard.app.data.LyricsRomanizeMode.BOTH -> "Lyrics: Original + Romanized"
            com.videoguard.app.data.LyricsRomanizeMode.ROMANIZED -> "Lyrics: Romanized only"
            com.videoguard.app.data.LyricsRomanizeMode.NATIVE -> "Lyrics: Original script only"
        }
        android.widget.Toast.makeText(context, toastMsg, android.widget.Toast.LENGTH_SHORT).show()
    }
    var lyricsOffsetMs by remember(track.id) {
        mutableLongStateOf(com.videoguard.app.data.LyricsOffsetManager.getOffsetMs(track.id))
    }
    var showSyncTuner by remember { mutableStateOf(false) }
    var showWrongLyricsDialog by remember { mutableStateOf(false) }
    var customLyricsQuery by remember { mutableStateOf("") }
    var isSearchingCustomLyrics by remember { mutableStateOf(false) }
    var customLyricsResults by remember { mutableStateOf<List<com.videoguard.app.data.LyricsSearchResultItem>>(emptyList()) }
    var lyricsRetryTrigger by remember(track.id) { mutableStateOf(0) }
    var showMatchSourceSheet by remember { mutableStateOf(false) }

    LaunchedEffect(track.id, lyricsRetryTrigger) {
        lyricsOffsetMs = com.videoguard.app.data.LyricsOffsetManager.getOffsetMs(track.id)
        isLoadingLyrics = true
        lyricsResult = null
        try {
            lyricsResult = com.videoguard.app.data.LyricsEngine.getLyrics(
                trackTitle = track.originalTitle.ifBlank { track.title },
                artistName = track.originalArtist.ifBlank { track.artist },
                durationSeconds = duration.toInt(),
                videoId = track.id,
                context = context,
                description = track.description,
                channelName = track.channelName,
                album = track.album
            )
        } catch (e: Exception) {
            lyricsResult = null
        }
        isLoadingLyrics = false
    }

    // If initial fetch had no duration and found no lyrics, retry once actual player duration loads
    LaunchedEffect(track.id, duration > 15f) {
        if (duration > 15f && !isLoadingLyrics && lyricsResult == null) {
            isLoadingLyrics = true
            try {
                lyricsResult = com.videoguard.app.data.LyricsEngine.getLyrics(
                    trackTitle = track.originalTitle.ifBlank { track.title },
                    artistName = track.originalArtist.ifBlank { track.artist },
                    durationSeconds = duration.toInt(),
                    videoId = track.id,
                    context = context,
                    description = track.description,
                    channelName = track.channelName,
                    album = track.album
                )
            } catch (e: Exception) {}
            isLoadingLyrics = false
        }
    }

    val activeQueue = remember(liveQueue, track.id) {
        if (liveQueue.isNotEmpty() && liveQueue.any { it.id == track.id }) {
            liveQueue
        } else {
            listOf(track)
        }
    }
    val safeActiveQueue = remember(activeQueue) {
        if (activeQueue.isNotEmpty()) activeQueue else listOf(track)
    }
    val initialIndex = remember(track.id) {
        val idx = safeActiveQueue.indexOfFirst { it.id == track.id }
        if (idx >= 0) idx else 0
    }
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (safeActiveQueue.size - 1).coerceAtLeast(0))
    ) {
        maxOf(safeActiveQueue.size, 1)
    }

    // Only allow track changes from authentic, deliberate user drag gestures on the carousel
    var userSwipedByDrag by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.interactionSource) {
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is androidx.compose.foundation.interaction.DragInteraction.Start -> {
                    userSwipedByDrag = true
                }
            }
        }
    }

    // Sync pager when track changes externally (Next/Prev buttons, playlist clicks, auto-play)
    LaunchedEffect(track.id, safeActiveQueue) {
        val targetIdx = safeActiveQueue.indexOfFirst { it.id == track.id }
        if (targetIdx >= 0 && targetIdx != pagerState.currentPage && targetIdx < safeActiveQueue.size) {
            userSwipedByDrag = false
            try {
                pagerState.scrollToPage(targetIdx)
            } catch (e: Exception) {
                // Ignore transient pager scroll race
            }
        }
    }

    // When pager settles from an authentic user swipe gesture, trigger track playback
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { settledPage ->
            if (userSwipedByDrag && !pagerState.isScrollInProgress) {
                userSwipedByDrag = false
                if (settledPage in safeActiveQueue.indices) {
                    val settledTrack = safeActiveQueue[settledPage]
                    if (settledTrack.id != track.id) {
                        try {
                            com.videoguard.app.service.PlaybackController.playTrack(settledTrack, safeActiveQueue, preserveQueueMode = true)
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        }
    }

    // Dynamic Ambient Background Interpolation (YouTube Music — Swipe Bg Transition)
    val page = pagerState.currentPage.coerceIn(0, (safeActiveQueue.size - 1).coerceAtLeast(0))
    val offsetFraction = pagerState.currentPageOffsetFraction

    val (fromIdx, toIdx, blend) = if (offsetFraction >= 0f) {
        val next = (page + 1).coerceAtMost(safeActiveQueue.lastIndex.coerceAtLeast(0))
        Triple(page, next, offsetFraction)
    } else {
        val prev = (page - 1).coerceAtLeast(0)
        Triple(page, prev, -offsetFraction)
    }

    val fromPalette = remember(fromIdx, safeActiveQueue, extractedPalette) {
        if (fromIdx in safeActiveQueue.indices && safeActiveQueue[fromIdx].id == track.id) {
            extractedPalette
        } else if (fromIdx in safeActiveQueue.indices) {
            getTrackPalette(safeActiveQueue[fromIdx])
        } else {
            extractedPalette
        }
    }
    val toPalette = remember(toIdx, safeActiveQueue, extractedPalette) {
        if (toIdx in safeActiveQueue.indices && safeActiveQueue[toIdx].id == track.id) {
            extractedPalette
        } else if (toIdx in safeActiveQueue.indices) {
            getTrackPalette(safeActiveQueue[toIdx])
        } else {
            extractedPalette
        }
    }

    val safeBlend = if (blend.isNaN()) 0f else blend.coerceIn(0f, 1f)
    val dynamicPrimary = androidx.compose.ui.graphics.lerp(fromPalette.primary, toPalette.primary, safeBlend)
    val dynamicSecondary = androidx.compose.ui.graphics.lerp(fromPalette.secondary, toPalette.secondary, safeBlend)
    val dynamicDeep = androidx.compose.ui.graphics.lerp(fromPalette.deep, toPalette.deep, safeBlend)

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {}
            .background(Color(0xFF050608))
            .drawBehind {
                // 1. Base deep ambient gradient
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to dynamicDeep.copy(alpha = 0.85f),
                        0.55f to Color(0xFF07080B),
                        1.0f to Color(0xFF040507)
                    )
                )

                // 2. High-end radiant ambient radial aura centered behind album artwork
                val auraCenter = Offset(size.width * 0.5f, size.height * 0.35f)
                val auraRadius = size.width * 1.05f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            dynamicPrimary.copy(alpha = 0.72f),
                            dynamicSecondary.copy(alpha = 0.40f),
                            Color.Transparent
                        ),
                        center = auraCenter,
                        radius = auraRadius
                    ),
                    center = auraCenter,
                    radius = auraRadius
                )

                // 3. Secondary warm lower ambient glow behind transport controls
                val bottomCenter = Offset(size.width * 0.5f, size.height * 0.85f)
                val bottomRadius = size.width * 0.80f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            dynamicSecondary.copy(alpha = 0.30f),
                            Color.Transparent
                        ),
                        center = bottomCenter,
                        radius = bottomRadius
                    ),
                    center = bottomCenter,
                    radius = bottomRadius
                )

                // 4. Smooth filmic vignette overlay for crisp contrast and glass readability
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.30f),
                        0.40f to Color.Transparent,
                        0.78f to Color.Black.copy(alpha = 0.55f),
                        1.0f to Color(0xFF040507).copy(alpha = 0.98f)
                    )
                )
            }
            .statusBarsPadding()
    ) {
        // Blurred Song Poster Artwork Background (Apple Music / ByTune style)
        val posterBgUrl = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id)
        AsyncImage(
            model = posterBgUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(radius = 36.dp)
                .graphicsLayer { alpha = 0.36f }
        )
        // Deep overlay to ensure maximum readability of foreground controls and text
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.60f),
                        0.40f to Color.Black.copy(alpha = 0.35f),
                        0.75f to Color.Black.copy(alpha = 0.65f),
                        1.0f to Color(0xFF040507).copy(alpha = 0.96f)
                    )
                )
        )

        // Dynamic Island Download Progress Pill overlay
        DynamicIslandDownloadPill(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 4.dp)
                .zIndex(100f)
        )

        // Main Player UI (Amazon Music-inspired clean layout respecting navigation bar insets)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = navBarBottom + 10.dp)
        ) {
        // Top Drag Handle & Bar Area with Vertical Drag Gesture
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var dismissDragArmed = false
                    detectVerticalDragGestures(
                        onDragStart = { dismissDragArmed = false },
                        onVerticalDrag = { change, dragAmount ->
                            if (!dismissDragArmed && dragAmount > 0f) dismissDragArmed = true
                            if (dismissDragArmed) {
                                change.consume()
                                onSwipeDownDelta(dragAmount)
                            }
                        },
                        onDragEnd = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        },
                        onDragCancel = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        }
                    )
                }
        ) {
            // Top Drag Handle Indicator with generous touch target
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.White.copy(alpha = 0.4f))
                )
            }
        }

        // Dynamic Island Sleep Timer Pill (Live countdown pill)
        AnimatedVisibility(
            visible = sleepTimerRemaining != null,
            enter = slideInVertically() + fadeIn(),
            exit = slideOutVertically() + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    onClick = { showSleepTimerDialog = true },
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xF21C1E30),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFB39DDB).copy(alpha = 0.6f)),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bedtime,
                            contentDescription = "Sleep Timer",
                            tint = Color(0xFFB39DDB),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Sleep Timer: ${com.videoguard.app.service.PlaybackController.formatSleepTimerRemaining(sleepTimerRemaining)}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.15f))
                                .clickable { com.videoguard.app.service.PlaybackController.setSleepTimer(null) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cancel Timer",
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = isJamActive,
            enter = slideInVertically() + fadeIn(),
            exit = slideOutVertically() + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    onClick = { showListenTogetherSheet = true },
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xF2161226),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.8f)),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF06B6D4))
                        )
                        Text(
                            text = "Jam: ${jamRoomCode ?: ""} • ${jamParticipants.size} Friends",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Default.Podcasts,
                            contentDescription = "Jam",
                            tint = Color(0xFF8B5CF6),
                            modifier = Modifier.size(15.dp)
                        )
                        // Quick floating reaction buttons directly on music player
                        Spacer(modifier = Modifier.width(4.dp))
                        listOf("🔥", "❤️", "🎵", "🚀").forEach { emoji ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.15f))
                                    .clickable {
                                        com.videoguard.app.data.ListenTogetherEngine.sendReaction(emoji)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(text = emoji, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Top Bar: Collapse Icon | [ Song | Video ] Toggle (Top Center) | Background Play & More
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var dismissDragArmed = false
                    detectVerticalDragGestures(
                        onDragStart = { dismissDragArmed = false },
                        onVerticalDrag = { change, dragAmount ->
                            if (!dismissDragArmed && dragAmount > 0f) dismissDragArmed = true
                            if (dismissDragArmed) {
                                change.consume()
                                onSwipeDownDelta(dragAmount)
                            }
                        },
                        onDragEnd = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        },
                        onDragCancel = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        }
                    )
                }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            IconButton(
                onClick = onCollapse,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(38.dp)
                    .shadow(elevation = 6.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(1.dp, LiquidGlassDefaults.BorderSpecular, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Collapse",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }

            // Dual Switcher Pill: [ Song | Video ] in Top Centre (YouTube Music style)
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .shadow(elevation = 6.dp, shape = RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = 0.5f))
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xE012141F))
                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Song tab (active in MusicPlayerScreen)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.20f))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = "Song",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Song",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Video tab (switches to video playback mode)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSwitchToVideoMode() }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Switch to Video",
                            tint = YouTubeRed,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Video",
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { showSettingsSheet = true },
                    modifier = Modifier
                        .size(38.dp)
                        .shadow(elevation = 6.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(1.dp, LiquidGlassDefaults.BorderSpecular, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Playback Settings",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Center Area: YouTube Music Artwork Carousel OR Centered Synchronized Karaoke Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(Unit) {
                    var dismissDragArmed = false
                    detectVerticalDragGestures(
                        onDragStart = { dismissDragArmed = false },
                        onVerticalDrag = { change, dragAmount ->
                            if (!dismissDragArmed && dragAmount > 0f) dismissDragArmed = true
                            if (dismissDragArmed) {
                                change.consume()
                                onSwipeDownDelta(dragAmount)
                            }
                        },
                        onDragEnd = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        },
                        onDragCancel = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        }
                    )
                }
        ) {
            if (showInPlayerLyrics) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val artSize = minOf(maxWidth - 76.dp, (maxHeight - 36.dp).coerceAtLeast(180.dp))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Poster Area with Floating Synchronized Lyrics (Bound cleanly to available height)
                        Box(
                            modifier = Modifier
                                .size(artSize)
                                .shadow(
                                    elevation = 22.dp,
                                    shape = RoundedCornerShape(18.dp),
                                    spotColor = extractedPalette.primary.copy(alpha = 0.65f)
                                )
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF161616))
                                .clickable {
                                    showInPlayerLyrics = false
                                }
                        ) {
                            // 1. Song's Album Poster in background
                            AsyncImage(
                                model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )

                            // 2. Gentle dark scrim so lyrics are sharp, high-contrast and crystal-clear
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.52f))
                            )

                            // 3. 100% Transparent Synchronized Karaoke Lyrics (No inner square card, edge-to-edge over poster)
                            com.videoguard.app.ui.components.KaraokeLyricsView(
                                lyrics = lyricsResult,
                                isLoading = isLoadingLyrics,
                                track = track,
                                currentSeconds = currentSeconds,
                                lyricsOffsetMs = lyricsOffsetMs,
                                romanizeMode = romanizeMode,
                                onSeekTo = { posSec ->
                                    com.videoguard.app.service.PlaybackController.seekTo(posSec)
                                },
                                onRetry = {
                                    lyricsRetryTrigger++
                                },
                                onSearchManually = {
                                    customLyricsQuery = track.title
                                    showWrongLyricsDialog = true
                                },
                                onCreateLyricsCard = { lines ->
                                    selectedLyricsLinesForCard = lines
                                    showLyricsCardDialog = true
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            // 4. Top Floating Controls Row: ABC Romanize, ⏱️ Sync Tuner, 🔍 Search/Fix
                            val (modeLabel, isHighlighted) = when (romanizeMode) {
                                com.videoguard.app.data.LyricsRomanizeMode.BOTH -> "ABC: Both" to true
                                com.videoguard.app.data.LyricsRomanizeMode.ROMANIZED -> "ABC: Roman" to true
                                com.videoguard.app.data.LyricsRomanizeMode.NATIVE -> "ABC: Off" to false
                            }
                            val hasOffset = lyricsOffsetMs != 0L
                            val offsetFormatted = if (lyricsOffsetMs != 0L) {
                                String.format(java.util.Locale.US, "%+.1fs", lyricsOffsetMs / 1000.0)
                            } else {
                                "Sync"
                            }

                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = 12.dp, top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // ABC Romanize Pill
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isHighlighted) Color(0xFF1E3A5F).copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.55f))
                                        .border(1.dp, if (isHighlighted) Color(0xFF3EA6FF).copy(alpha = 0.70f) else Color.White.copy(alpha = 0.20f), RoundedCornerShape(12.dp))
                                        .clickable { onCycleRomanizeMode() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = modeLabel,
                                        color = if (isHighlighted) Color(0xFF3EA6FF) else Color.White.copy(alpha = 0.85f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                // ⏱️ Sync Timing Tuner Toggle
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (showSyncTuner || hasOffset) Color(0xFF2C2416).copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.55f))
                                        .border(1.dp, if (showSyncTuner || hasOffset) Color(0xFFFFB300).copy(alpha = 0.75f) else Color.White.copy(alpha = 0.20f), RoundedCornerShape(12.dp))
                                        .clickable { showSyncTuner = !showSyncTuner }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "⏱️ $offsetFormatted",
                                        color = if (showSyncTuner || hasOffset) Color(0xFFFFC107) else Color.White.copy(alpha = 0.85f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                // 🔍 Search / Fix Lyrics Button
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(12.dp))
                                        .clickable {
                                            val bestArtist = com.videoguard.app.data.LyricsEngine.extractBestArtist(
                                                title = track.title,
                                                artist = track.artist.ifBlank { track.channelName },
                                                description = track.description
                                            )
                                            val cleanTitle = com.videoguard.app.data.LyricsEngine.cleanTrackNameRaw(track.title).ifBlank { track.title }
                                            customLyricsQuery = if (bestArtist.isNotBlank()) "$cleanTitle $bestArtist".trim() else cleanTitle
                                            showWrongLyricsDialog = true
                                            scope.launch {
                                                isSearchingCustomLyrics = true
                                                customLyricsResults = com.videoguard.app.data.LyricsOffsetManager.searchAlternativeLyrics(customLyricsQuery)
                                                isSearchingCustomLyrics = false
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "🔍 Fix",
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // 5. Floating Sync Timing Tuner Bar (When opened)
                            if (showSyncTuner) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 48.dp, start = 12.dp, end = 12.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0xFF13141F).copy(alpha = 0.94f))
                                        .border(1.dp, Color(0xFFFFB300).copy(alpha = 0.40f), RoundedCornerShape(16.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // -0.5s
                                    TunerButton("-0.5s") {
                                        lyricsOffsetMs = com.videoguard.app.data.LyricsOffsetManager.adjustOffsetMs(track.id, -500L)
                                    }
                                    // -0.1s
                                    TunerButton("-0.1s") {
                                        lyricsOffsetMs = com.videoguard.app.data.LyricsOffsetManager.adjustOffsetMs(track.id, -100L)
                                    }

                                    // Offset Display Badge
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (lyricsOffsetMs == 0L) "0.0s (Sync)" else String.format(java.util.Locale.US, "%+.1fs", lyricsOffsetMs / 1000.0),
                                            color = if (lyricsOffsetMs == 0L) Color(0xFF66BB6A) else Color(0xFFFFC107),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    // +0.1s
                                    TunerButton("+0.1s") {
                                        lyricsOffsetMs = com.videoguard.app.data.LyricsOffsetManager.adjustOffsetMs(track.id, 100L)
                                    }
                                    // +0.5s
                                    TunerButton("+0.5s") {
                                        lyricsOffsetMs = com.videoguard.app.data.LyricsOffsetManager.adjustOffsetMs(track.id, 500L)
                                    }

                                    if (lyricsOffsetMs != 0L) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.Red.copy(alpha = 0.20f))
                                                .clickable {
                                                    com.videoguard.app.data.LyricsOffsetManager.resetOffset(track.id)
                                                    lyricsOffsetMs = 0L
                                                }
                                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "Reset",
                                                color = Color(0xFFFF8A80),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    // Close button
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close Tuner",
                                        tint = Color.Gray,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { showSyncTuner = false }
                                    )
                                }
                            }
                        }

                        // Maintain vertical alignment balance with the artwork carousel's bottom spacing
                        Spacer(modifier = Modifier.height(32.dp))
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 38.dp),
                    pageSpacing = 16.dp,
                    modifier = Modifier.fillMaxSize()
                ) { pageIndex ->
                    val itemTrack = safeActiveQueue.getOrNull(pageIndex) ?: track
                    val rawOffset = abs((pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction)
                    val pageOffset = if (rawOffset.isNaN()) 0f else rawOffset.coerceIn(0f, 1f)
                    val scale = (0.88f + (1f - 0.88f) * (1f - pageOffset)).coerceIn(0.5f, 1.5f)
                    val alpha = (0.45f + (1f - 0.45f) * (1f - pageOffset)).coerceIn(0f, 1f)
                    val itemPalette = remember(itemTrack.id) { getTrackPalette(itemTrack) }
                    LaunchedEffect(itemTrack.id, itemTrack.thumbnailUrl) {
                        ArtworkColorExtractor.extractPalette(context, itemTrack)
                    }

                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        val artSize = minOf(maxWidth, (maxHeight - 36.dp).coerceAtLeast(180.dp))
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            com.videoguard.app.ui.components.DoubleTapLikeArtwork(
                                track = itemTrack,
                                heartSize = 46.dp,
                                onSingleTap = { showInPlayerLyrics = true },
                                modifier = Modifier
                                    .size(artSize)
                                    .graphicsLayer {
                                        val scale = androidx.compose.ui.util.lerp(0.88f, 1f, 1f - pageOffset.coerceIn(0f, 1f))
                                        val alpha = androidx.compose.ui.util.lerp(0.45f, 1f, 1f - pageOffset.coerceIn(0f, 1f))
                                        scaleX = scale
                                        scaleY = scale
                                        this.alpha = alpha
                                    }
                                    .shadow(
                                        elevation = ((22 * (1f - pageOffset)).coerceAtLeast(0f)).dp,
                                        shape = RoundedCornerShape(18.dp),
                                        spotColor = itemPalette.primary.copy(alpha = 0.65f)
                                    )
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF161616))
                            ) {
                                AsyncImage(
                                    model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(itemTrack.thumbnailUrl, itemTrack.id),
                                    contentDescription = itemTrack.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Audio visualizer bar when playing on the active page
                            if (pageIndex == pagerState.currentPage && isPlaying) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.height(18.dp)
                                ) {
                                    listOf(wave1, wave2, wave3, wave1 * 0.7f, wave2 * 0.9f).forEach { h ->
                                        Box(
                                            modifier = Modifier
                                                .width(3.5.dp)
                                                .fillMaxHeight(h)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(YTMusicRedAccent)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "High Quality Audio",
                                        color = Color(0xFFAAAAAA),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(28.dp))
                            }
                        }
                    }
                }
            }
        }

        // Action Icons Row (Placed ABOVE Song Title, between poster and song name)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {}
                .padding(horizontal = 28.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = { showAddToPlaylistSheet = true },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlaylistAdd,
                    contentDescription = "Add to playlist",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = {
                    com.videoguard.app.data.UserDataRepository.startDownload(context, track)
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (isTrackDownloaded) Icons.Filled.CheckCircle else Icons.Default.Download,
                    contentDescription = "Download Song",
                    tint = if (isTrackDownloaded) YTMusicRedAccent else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Music / Lyrics Toggle Button
            IconButton(
                onClick = {
                    showInPlayerLyrics = !showInPlayerLyrics
                },
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (showInPlayerLyrics) Color(0xFF1E3A5F) else Color.Transparent)
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = "Lyrics view",
                    tint = if (showInPlayerLyrics) Color(0xFF3EA6FF) else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Like Button (New Heart icon preserved!)
            IconButton(
                onClick = {
                    com.videoguard.app.data.UserDataRepository.toggleLiked(track)
                    if (isDisliked) isDisliked = false
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFF22D3EE) else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Track Info Row (Song Title & Artist below the action icons)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {}
                .pointerInput(Unit) {
                    var dismissDragArmed = false
                    detectVerticalDragGestures(
                        onDragStart = { dismissDragArmed = false },
                        onVerticalDrag = { change, dragAmount ->
                            if (!dismissDragArmed && dragAmount > 0f) dismissDragArmed = true
                            if (dismissDragArmed) {
                                change.consume()
                                onSwipeDownDelta(dragAmount)
                            }
                        },
                        onDragEnd = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        },
                        onDragCancel = {
                            dismissDragArmed = false
                            onSwipeDownRelease(0f)
                        }
                    )
                }
                .padding(horizontal = 24.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val primaryDisplay = track.artist.ifEmpty { track.channelName }
                    val featuredList = track.featuredArtists.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    val artistSubtitle = if (featuredList.isNotEmpty()) {
                        "$primaryDisplay • feat. ${featuredList.joinToString(", ")}"
                    } else {
                        primaryDisplay
                    }
                    Text(
                        text = artistSubtitle,
                        color = Color(0xFFAAAAAA),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable {
                                val chVideo = if (track.channelName.isNotBlank()) track else track.copy(channelName = track.artist)
                                onChannelClick?.invoke(chVideo)
                            }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (streamingQuality.equals("Lossless", true)) "HD" else "AAC",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // YouTube Music-Style Interactive Seekbar / Scrubber (46dp hitbox, animated expansion, crisp solid thumb)
        val scrubberHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        val displayTimeSeconds = if (isUserScrubbing) scrubPosition else currentSeconds
        val scrubberFraction = (displayTimeSeconds / maxSeconds).coerceIn(0f, 1f)
        val animatedTrackHeight by animateDpAsState(
            targetValue = if (isUserScrubbing) 7.dp else 3.5.dp,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f),
            label = "seekbar_track_height"
        )
        val animatedThumbDiameter by animateDpAsState(
            targetValue = if (isUserScrubbing) 16.dp else 11.dp,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f),
            label = "seekbar_thumb_size"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 2.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .pointerInput(maxSeconds) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            scrubberHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            isUserScrubbing = true
                            scrubPosition = ((down.position.x / w).coerceIn(0f, 1f)) * maxSeconds
                            var committed = scrubPosition
                            while (true) {
                                val event = awaitPointerEvent()
                                val active = event.changes.firstOrNull()
                                if (active == null || !active.pressed) {
                                    break
                                }
                                committed = ((active.position.x / w).coerceIn(0f, 1f)) * maxSeconds
                                scrubPosition = committed
                                active.consume()
                            }
                            isUserScrubbing = false
                            optimisticScrubTarget = committed
                            optimisticScrubTimeMs = System.currentTimeMillis()
                            com.videoguard.app.service.PlaybackController.seekTo(committed)
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                val trackWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
                val thumbSizePx = with(androidx.compose.ui.platform.LocalDensity.current) { animatedThumbDiameter.toPx() }
                val thumbCenterX = (scrubberFraction * trackWidthPx).coerceIn(thumbSizePx / 2f, (trackWidthPx - thumbSizePx / 2f).coerceAtLeast(thumbSizePx / 2f))

                // Background Track
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(animatedTrackHeight)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.24f))
                )

                // Active Progress Track
                Box(
                    modifier = Modifier
                        .fillMaxWidth(scrubberFraction.coerceAtLeast(0.001f))
                        .height(animatedTrackHeight)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                )

                // Crisp YouTube Music-style Circular Thumb
                Box(
                    modifier = Modifier
                        .offset { IntOffset((thumbCenterX - thumbSizePx / 2f).roundToInt(), 0) }
                        .size(animatedThumbDiameter)
                        .shadow(elevation = if (isUserScrubbing) 6.dp else 2.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatMusicTime(displayTimeSeconds), color = Color(0xFFAAAAAA), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(if (duration > 0f) formatMusicTime(duration) else track.duration, color = Color(0xFFAAAAAA), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Playback Controls: Shuffle | Prev | Play/Pause | Next | Repeat
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {}
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Sleek Shuffle Toggle (circular frosted accent badge)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (isShuffle) Color(0xFF22D3EE).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                    .border(
                        width = if (isShuffle) 1.dp else 0.7.dp,
                        color = if (isShuffle) Color(0xFF22D3EE).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
                        shape = CircleShape
                    )
                    .clickable { com.videoguard.app.service.PlaybackController.toggleShuffle() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (isShuffle) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.76f),
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(onClick = onPrevTrack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }

            // Big Modern Play/Pause Button with subtle ring
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(onClick = onPlayPauseToggle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.Black,
                    modifier = Modifier.size(38.dp)
                )
            }

            IconButton(onClick = onNextTrack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }

            // Sleek Loop Toggle (circular frosted accent badge with RepeatOne indicator)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (isRepeat) Color(0xFF22D3EE).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                    .border(
                        width = if (isRepeat) 1.dp else 0.7.dp,
                        color = if (isRepeat) Color(0xFF22D3EE).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
                        shape = CircleShape
                    )
                    .clickable { com.videoguard.app.service.PlaybackController.toggleLoop() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isRepeat) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Loop",
                    tint = if (isRepeat) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.76f),
                    modifier = Modifier.size(20.dp)
                )
            }
        } // End of Playback Controls Row

        Spacer(modifier = Modifier.height(14.dp))

        // Amazon Music-Inspired Standalone Frosted Circular Action Buttons (NO outer box container)
        val isCasting by com.videoguard.app.cast.CastManager.isConnected.collectAsState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            AmazonCircleIconButton(
                icon = Icons.Default.Share,
                contentDescription = "Share",
                onClick = {
                    val artistLabel = track.artist.ifBlank { track.channelName }
                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, track.title)
                        putExtra(
                            android.content.Intent.EXTRA_TEXT,
                            "Listen to ${track.title} by $artistLabel on AURALIX: https://youtu.be/${track.id}"
                        )
                    }
                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Share Song"))
                }
            )

            AmazonCircleIconButton(
                icon = if (isCasting) Icons.Default.CastConnected else Icons.Default.Cast,
                contentDescription = "Cast",
                isActive = isCasting,
                onClick = { showCastSheet = true }
            )

            AmazonCircleIconButton(
                icon = Icons.Default.QueueMusic,
                contentDescription = "Queue",
                onClick = { showQueueSheet = true }
            )

            AmazonCircleIconButton(
                icon = Icons.Default.MoreHoriz,
                contentDescription = "More",
                onClick = { showMoreOptionsSheet = true }
            )
        }

        } // End of Main Player Column
    }

    if (showSettingsSheet) {
        com.videoguard.app.ui.components.PlayerSettingsBottomSheet(
            onDismiss = { showSettingsSheet = false },
            onOpenJam = {
                showSettingsSheet = false
                showListenTogetherSheet = true
            },
            onOpenMatchSource = {
                showSettingsSheet = false
                showMatchSourceSheet = true
            }
        )
    }

    if (showMatchSourceSheet) {
        com.videoguard.app.ui.components.MatchSourceBottomSheet(
            track = track,
            onDismiss = { showMatchSourceSheet = false }
        )
    }

    if (showAddToPlaylistSheet) {
        AddToPlaylistSheet(
            video = track,
            onDismiss = { showAddToPlaylistSheet = false }
        )
    }

    if (showListenTogetherSheet) {
        com.videoguard.app.ui.components.ListenTogetherSheet(onDismiss = { showListenTogetherSheet = false })
    }

    if (showEqualizerSheet) {
        com.videoguard.app.ui.components.EqualizerBottomSheet(onDismiss = { showEqualizerSheet = false })
    }

    if (showAudioQualitySheet) {
        com.videoguard.app.ui.components.AudioQualityBottomSheet(onDismiss = { showAudioQualitySheet = false })
    }

    if (showSleepTimerDialog) {
        com.videoguard.app.ui.components.SleepTimerDialog(onDismiss = { showSleepTimerDialog = false })
    }

    if (showQueueSheet) {
        com.videoguard.app.ui.components.QueueBottomSheet(
            currentTrack = track,
            isPlaying = isPlaying,
            onPlayPauseToggle = onPlayPauseToggle,
            onTrackSelected = onTrackSelected,
            onAlbumClick = onAlbumClick,
            onAddToPlaylist = { showAddToPlaylistSheet = true },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showCastSheet) {
        com.videoguard.app.ui.components.CastDeviceBottomSheet(
            onDismiss = { showCastSheet = false }
        )
    }

    if (showMoreOptionsSheet) {
        val cleanAlbumLabel = track.album.trim()
        val albumSubtitle = when {
            cleanAlbumLabel.equals("Single", ignoreCase = true) -> "Release • Single"
            cleanAlbumLabel.isNotBlank() && !cleanAlbumLabel.equals("Unknown", ignoreCase = true) -> cleanAlbumLabel
            else -> "Open release & tracklist"
        }
        ModalBottomSheet(
            onDismissRequest = { showMoreOptionsSheet = false },
            containerColor = Color(0xF5191A20),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 18.dp)
            ) {
                Text(
                    text = "Playing from: ${track.artist.ifBlank { track.channelName }}",
                    color = Color(0xFFA2A6B2),
                    fontSize = 12.5.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                Spacer(modifier = Modifier.height(16.dp))

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                MoreOptionSheetRow(
                    icon = Icons.Default.Album,
                    title = "View Album",
                    subtitle = albumSubtitle,
                    onClick = {
                        showMoreOptionsSheet = false
                        isResolvingAlbum = true
                        scope.launch {
                            val resolved = com.videoguard.app.data.AlbumDataRepository.resolveAlbumForTrack(track)
                            isResolvingAlbum = false
                            if (resolved != null) {
                                val playlist = com.videoguard.app.data.AlbumDataRepository.toUserPlaylist(resolved)
                                if (onAlbumClick != null) {
                                    onAlbumClick(playlist)
                                } else {
                                    unavailableAlbumTrack = track
                                }
                            } else {
                                unavailableAlbumTrack = track
                            }
                        }
                    }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                MoreOptionSheetRow(
                    icon = Icons.Default.GraphicEq,
                    title = "Equalizer",
                    subtitle = if (isEqActive) "Active: $activeEqPreset" else "Presets, 10-band EQ & Reverb",
                    onClick = {
                        showMoreOptionsSheet = false
                        showEqualizerSheet = true
                    }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                MoreOptionSheetRow(
                    icon = Icons.Default.HighQuality,
                    title = "Audio Quality",
                    subtitle = "$streamingQuality streaming • $currentStreamQuality source",
                    onClick = {
                        showMoreOptionsSheet = false
                        showAudioQualitySheet = true
                    }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                MoreOptionSheetRow(
                    icon = Icons.Default.Bedtime,
                    title = "Sleep Timer",
                    subtitle = if (sleepTimerRemaining != null) {
                        "Active: ${com.videoguard.app.service.PlaybackController.formatSleepTimerRemaining(sleepTimerRemaining)} remaining"
                    } else {
                        "Pause playback after a set time"
                    },
                    onClick = {
                        showMoreOptionsSheet = false
                        showSleepTimerDialog = true
                    }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                Spacer(modifier = Modifier.height(14.dp))

                TextButton(
                    onClick = { showMoreOptionsSheet = false },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = "Dismiss",
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    if (isResolvingAlbum) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { isResolvingAlbum = false }) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xF514151E),
                border = BorderStroke(1.dp, Color(0xFF22D3EE).copy(alpha = 0.28f)),
                shadowElevation = 18.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AsyncImage(
                            model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF22D3EE),
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.4.dp
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Opening Album",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Fetching release & tracklist...",
                            color = Color(0xFF9EA4B8),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    unavailableAlbumTrack?.let { relTrack ->
        val artistName = relTrack.originalArtist.ifBlank { relTrack.artist }.ifBlank { relTrack.channelName }
        val rawAlbum = relTrack.album.trim()
        val isSingle = rawAlbum.equals("Single", ignoreCase = true)
        AlertDialog(
            onDismissRequest = { unavailableAlbumTrack = null },
            containerColor = Color(0xFF1B1C28),
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = if (isSingle) "Single Release Info" else "Album information unavailable",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(relTrack.thumbnailUrl, relTrack.id),
                            contentDescription = relTrack.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Release: ${if (isSingle) "Single" else "Unavailable"}",
                                color = Color(0xFF38BDF8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Track: ${relTrack.title}",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (artistName.isNotBlank()) {
                                Text(
                                    text = "Artist: $artistName",
                                    color = Color(0xFFAEB4C8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(
                        text = if (isSingle) {
                            "This song is listed as a standalone single without a separate multi-track album."
                        } else {
                            "Album information is unavailable for this track."
                        },
                        color = Color(0xFF9E9EAF),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { unavailableAlbumTrack = null }) {
                    Text("Close", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showWrongLyricsDialog) {
        ModalBottomSheet(
            onDismissRequest = {
                showWrongLyricsDialog = false
                customLyricsResults = emptyList()
            },
            containerColor = Color(0xFF161722)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "Search Lyrics (Fix Sync)",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = customLyricsQuery,
                    onValueChange = { customLyricsQuery = it },
                    placeholder = { Text("Search song or artist name...", color = Color.Gray, fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (customLyricsQuery.isNotBlank()) {
                                    scope.launch {
                                        isSearchingCustomLyrics = true
                                        customLyricsResults = com.videoguard.app.data.LyricsOffsetManager.searchAlternativeLyrics(customLyricsQuery)
                                        isSearchingCustomLyrics = false
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Search", tint = Color(0xFF3EA6FF))
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF3EA6FF),
                        unfocusedBorderColor = Color(0xFF444444)
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (isSearchingCustomLyrics) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFF3EA6FF), modifier = Modifier.size(28.dp))
                    }
                } else if (customLyricsResults.isNotEmpty()) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp)) {
                        items(customLyricsResults) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        val parsed = com.videoguard.app.data.LyricsEngine.parseCustomLrc(item.syncedLyrics, item.plainLyrics)
                                        lyricsResult = parsed
                                        com.videoguard.app.data.LyricsEngine.saveLyricsToDisk(context, track.id, parsed, isUserSelected = true)
                                        showWrongLyricsDialog = false
                                        android.widget.Toast.makeText(context, "Lyrics updated!", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.trackName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text("${item.artistName} • ${item.durationSeconds / 60}:${String.format(java.util.Locale.US, "%02d", item.durationSeconds % 60)}", color = Color(0xFFAAAAAA), fontSize = 12.sp)
                                }
                                if (item.isSynced) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF1E3A5F))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("SYNCED", color = Color(0xFF3EA6FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            HorizontalDivider(color = Color(0xFF222222), thickness = 0.5.dp)
                        }
                    }
                }
            }
        }
    }

    // Floating Reactions Overlay: flies up over the album art and full music player!
    com.videoguard.app.ui.components.FloatingReactionsOverlay(modifier = Modifier.fillMaxSize())

    // Editorial Lyrics Sharing Card Dialog
    if (showLyricsCardDialog) {
        com.videoguard.app.ui.components.lyrics.LyricsCardEditorDialog(
            track = track,
            selectedLines = selectedLyricsLinesForCard,
            onDismiss = { showLyricsCardDialog = false }
        )
    }
}


@Composable
private fun AmazonCircleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(
                if (isActive) Color(0xFF22D3EE).copy(alpha = 0.24f)
                else Color.White.copy(alpha = 0.14f)
            )
            .border(
                width = 0.8.dp,
                color = if (isActive) Color(0xFF22D3EE).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f),
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isActive) Color(0xFF67E8F9) else Color.White,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun MoreOptionSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    color = Color(0xFF9EA3B0),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun TunerButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun formatMusicTime(seconds: Float): String {
    val totalSec = seconds.toInt().coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format("%d:%02d:%02d", h, m, s)
    } else {
        String.format("%d:%02d", m, s)
    }
}
