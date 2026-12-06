package com.videoguard.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.videoguard.app.data.AlbumDataRepository
import com.videoguard.app.data.AlbumItem
import coil.compose.AsyncImage
import com.videoguard.app.data.UserDataRepository
import com.videoguard.app.data.YouTubeSearchEngine
import com.videoguard.app.model.AppMode
import com.videoguard.app.model.VideoItem
import com.videoguard.app.ui.components.AddToPlaylistSheet
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import com.videoguard.app.ui.theme.LiquidGlassDefaults
import com.videoguard.app.ui.theme.YouTubeDarkBg
import com.videoguard.app.ui.theme.YouTubeRed
import com.videoguard.app.ui.theme.YTMusicBlack
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    currentMode: AppMode,
    onBack: () -> Unit,
    onVideoSelected: (VideoItem, List<VideoItem>) -> Unit,
    onPlaylistClick: (com.videoguard.app.model.UserPlaylist) -> Unit = {},
    onChannelClick: (VideoItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    val isMusic = currentMode == AppMode.YOUTUBE_MUSIC
    val haptics = LocalHapticFeedback.current
    var longPressedTrack by remember { mutableStateOf<Pair<VideoItem, List<VideoItem>>?>(null) }
    val bgBrush = if (isMusic) LiquidGlassDefaults.LiquidMusicCanvas else LiquidGlassDefaults.LiquidCanvas
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()

    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var suggestionsList by remember { mutableStateOf<List<String>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }
    var selectedVideoForPlaylist by remember { mutableStateOf<VideoItem?>(null) }
    val searchHistory by UserDataRepository.searchHistory.collectAsState()

    // Infinite scroll state
    val searchListState = rememberLazyListState()
    var isLoadingMoreSearch by remember { mutableStateOf(false) }
    var seenSearchIds by remember { mutableStateOf(setOf<String>()) }
    var searchPage by remember { mutableStateOf(0) }

    // Use snapshotFlow to detect EVERY time user reaches near the bottom — not just first time
    LaunchedEffect(searchListState, hasSearched) {
        snapshotFlow {
            val layoutInfo = searchListState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = layoutInfo.totalItemsCount
            hasSearched && total > 0 && lastVisible >= total - 3
        }
            .collect { nearBottom ->
                if (nearBottom && !isLoadingMoreSearch && searchQuery.isNotBlank()) {
                    isLoadingMoreSearch = true
                    try {
                        searchPage++
                        val more = YouTubeSearchEngine.searchVideos(
                            searchQuery,
                            isMusicOnly = isMusic,
                            page = searchPage
                        )
                        val tunedMore = com.videoguard.app.recommendation.RecommendationEngine
                            .tuneSearchResultsForUser(searchQuery, more, isMusic)
                        val newItems = tunedMore.filter { it.id !in seenSearchIds }
                        if (newItems.isNotEmpty()) {
                            seenSearchIds = seenSearchIds + newItems.map { it.id }
                            searchResults = searchResults + newItems
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    } finally {
                        isLoadingMoreSearch = false
                    }
                }
            }
    }

    val searchCategories = listOf("All", "Songs", "Albums", "Mixtapes", "Videos", "Artists")
    var selectedCategory by remember { mutableStateOf("All") }

    val presetChips = remember(isMusic) {
        com.videoguard.app.recommendation.RecommendationEngine.getPersonalizedPresetChips(isMusic)
    }

    fun performSearch(query: String, category: String = selectedCategory) {
        if (query.isBlank()) return
        val trimmed = query.trim()
        searchQuery = trimmed
        suggestionsList = emptyList()
        isSearching = true
        hasSearched = true
        seenSearchIds = emptySet()
        searchPage = 0
        keyboardController?.hide()
        UserDataRepository.addSearchQuery(trimmed)

        val targetQuery = when (category) {
            "Albums" -> if (!trimmed.contains("album", ignoreCase = true)) "$trimmed album" else trimmed
            "Mixtapes" -> if (!trimmed.contains("mixtape", ignoreCase = true)) "$trimmed mixtape" else trimmed
            "Songs" -> if (!trimmed.contains("song", ignoreCase = true)) "$trimmed song" else trimmed
            "Artists" -> if (!trimmed.contains("artist", ignoreCase = true)) "$trimmed artist" else trimmed
            else -> trimmed
        }

        coroutineScope.launch {
            try {
                if (category == "Albums" || category == "Mixtapes") {
                    val albumResults = com.videoguard.app.data.AlbumDataRepository.searchAlbums(trimmed)
                    if (albumResults.isNotEmpty()) {
                        val albumVideos = albumResults.map { album ->
                            VideoItem(
                                id = album.id,
                                title = album.title,
                                channelName = "${album.releaseType.uppercase()} • ${album.artist} (${album.year})",
                                channelAvatarUrl = album.coverUrl,
                                thumbnailUrl = album.coverUrl,
                                views = "Album",
                                uploadTime = album.year,
                                duration = if (album.trackCount > 0) "${album.trackCount} tracks" else "Full Album",
                                description = "${album.releaseType} by ${album.artist}",
                                isMusicTrack = true,
                                artist = album.artist,
                                album = album.title,
                                category = "Album"
                            )
                        }
                        searchResults = albumVideos
                        seenSearchIds = albumVideos.map { it.id }.toSet()
                        return@launch
                    }
                }
                val primaryJob = coroutineScope.async {
                    if (isMusic && category == "Videos") {
                        YouTubeSearchEngine.searchYouTubeMusicSongs(trimmed, filterParams = "EgWKAQIQAWoKEAMQBBAJEAoQBQ==")
                    } else {
                        YouTubeSearchEngine.searchVideos(targetQuery, isMusicOnly = isMusic, page = 0)
                    }
                }
                val rawPrimary = primaryJob.await()
                val rawTaste = if ((category == "All" || category == "Songs") && rawPrimary.size < 4) {
                    com.videoguard.app.recommendation.RecommendationEngine.getPersonalizedSearchExpansionQuery(trimmed, isMusic)?.let { eq ->
                        YouTubeSearchEngine.searchVideos(eq, isMusicOnly = isMusic, page = 0).take(4)
                    }.orEmpty()
                } else emptyList()
                val combined = (rawPrimary + rawTaste).distinctBy { it.id }
                val tuned = if (category == "Videos") {
                    combined
                } else {
                    com.videoguard.app.recommendation.RecommendationEngine.tuneSearchResultsForUser(
                        query = trimmed,
                        rawResults = combined,
                        isMusicOnly = isMusic
                    )
                }
                searchResults = tuned
                seenSearchIds = tuned.map { it.id }.toSet()
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                isSearching = false
            }
        }
    }

    // Real-time YT Music-style live search + suggestions while typing
    var debounceJob by remember { mutableStateOf<Job?>(null) }
    var isLiveSearching by remember { mutableStateOf(false) }
    LaunchedEffect(searchQuery, selectedCategory) {
        val raw = searchQuery.trim()
        if (raw.length >= 2 && !hasSearched) {
            debounceJob?.cancel()
            debounceJob = coroutineScope.launch {
                delay(200)
                val sugDeferred = async {
                    try { YouTubeSearchEngine.getSuggestions(raw) } catch (_: Exception) { emptyList() }
                }
                delay(120)
                isLiveSearching = true
                val liveTarget = when (selectedCategory) {
                    "Albums" -> if (!raw.contains("album", ignoreCase = true)) "$raw album" else raw
                    "Mixtapes" -> if (!raw.contains("mixtape", ignoreCase = true)) "$raw mixtape" else raw
                    "Songs" -> if (!raw.contains("song", ignoreCase = true)) "$raw song" else raw
                    "Artists" -> if (!raw.contains("artist", ignoreCase = true)) "$raw artist" else raw
                    else -> raw
                }
                val liveDeferred = async {
                    try {
                        if (isMusic && selectedCategory == "Videos") {
                            YouTubeSearchEngine.searchYouTubeMusicSongs(raw, filterParams = "EgWKAQIQAWoKEAMQBBAJEAoQBQ==")
                        } else {
                            YouTubeSearchEngine.searchVideos(liveTarget, isMusicOnly = isMusic, page = 0)
                        }
                    } catch (_: Exception) { emptyList() }
                }
                suggestionsList = sugDeferred.await()
                val liveRaw = liveDeferred.await()
                if (searchQuery.trim() == raw && !hasSearched && liveRaw.isNotEmpty()) {
                    val tunedLive = com.videoguard.app.recommendation.RecommendationEngine.tuneSearchResultsForUser(
                        query = raw,
                        rawResults = liveRaw,
                        isMusicOnly = isMusic
                    )
                    searchResults = tunedLive
                    seenSearchIds = tunedLive.map { it.id }.toSet()
                }
                isLiveSearching = false
            }
        } else if (raw.isEmpty()) {
            debounceJob?.cancel()
            suggestionsList = emptyList()
            searchResults = emptyList()
            hasSearched = false
            isLiveSearching = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
            .statusBarsPadding()
    ) {
        // Top Search Bar (Liquid Glass Search Input)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .shadow(elevation = 6.dp, shape = RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(1.dp, LiquidGlassDefaults.BorderSpecular, RoundedCornerShape(24.dp))
                    .padding(horizontal = 14.dp, vertical = 2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = Color(0xFFAAAAAA),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    TextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            hasSearched = false
                        },
                        placeholder = {
                            Text(
                                if (isMusic) "Search songs, artists, albums..." else "Search YouTube...",
                                color = Color(0xFFAAAAAA),
                                fontSize = 15.sp
                            )
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            performSearch(searchQuery)
                        }),
                        modifier = Modifier.weight(1f)
                    )

                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                searchResults = emptyList()
                                suggestionsList = emptyList()
                                hasSearched = false
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            IconButton(onClick = { /* Voice Search */ }) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "Voice Search",
                    tint = Color.White
                )
            }
        }

        // Category Filter Chips (All, Songs, Albums, Mixtapes, Artists)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            searchCategories.forEach { cat ->
                val isSelected = selectedCategory == cat
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        selectedCategory = cat
                        if (searchQuery.isNotBlank()) {
                            performSearch(searchQuery, cat)
                        }
                    },
                    label = {
                        Text(
                            text = cat,
                            color = if (isSelected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color(0xFF1E1E24),
                        labelColor = Color.White,
                        selectedContainerColor = Color.White,
                        selectedLabelColor = Color.Black
                    ),
                    border = null,
                    shape = RoundedCornerShape(16.dp)
                )
            }
        }

        // Suggestions Horizontal Chips Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presetChips.forEach { chipText ->
                val isSelected = searchQuery.equals(chipText, ignoreCase = true)
                AssistChip(
                    onClick = {
                        performSearch(chipText)
                    },
                    label = {
                        Text(
                            text = chipText,
                            color = if (isSelected) Color.Black else Color(0xFFF1F1F1),
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = if (isSelected) Color.White else Color(0xFF272727)
                    ),
                    border = null,
                    shape = RoundedCornerShape(16.dp)
                )
            }
        }

        HorizontalDivider(color = Color(0xFF2E2E2E), thickness = 1.dp)

        if (isLiveSearching && !isSearching) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = if (isMusic) Color.White else YouTubeRed,
                trackColor = Color.Transparent
            )
        }

        // Loading Indicator
        if (isSearching) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = if (isMusic) Color.White else YouTubeRed,
                        modifier = Modifier.size(36.dp),
                        strokeWidth = 3.dp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Searching YouTube...",
                        color = Color.LightGray,
                        fontSize = 13.sp
                    )
                }
            }
        } else if (hasSearched || (searchQuery.trim().length >= 2 && searchResults.isNotEmpty())) {
            if (searchResults.isEmpty()) {
                // No Results State
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 60.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "No Results",
                        tint = Color(0xFF666666),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No results found for \"$searchQuery\"",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Try different keywords or check out suggestions above",
                        color = Color(0xFFAAAAAA),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            } else {
                // Results Section
                LazyColumn(
                    state = searchListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 8.dp)
                ) {
                    // Show compact live query suggestions above results while still typing
                    if (!hasSearched && suggestionsList.isNotEmpty()) {
                        items(suggestionsList.take(3), key = { "live_sug_$it" }) { sug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { performSearch(sug) }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Suggestion",
                                    tint = Color(0xFF9E9E9E),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = sug,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        item(key = "live_sug_div") {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                    if (isMusic) {
                        val isVideoResult: (VideoItem) -> Boolean = { trk ->
                            trk.musicVideoType == "MUSIC_VIDEO_TYPE_OMV" ||
                                trk.musicVideoType == "MUSIC_VIDEO_TYPE_UGC" ||
                                trk.views.equals("Video", ignoreCase = true) ||
                                trk.category.equals("Music Video", ignoreCase = true)
                        }
                        val audioTracks = searchResults.filter { !isVideoResult(it) }
                        val musicVideoTracks = searchResults.filter { isVideoResult(it) }
                        val displayedPrimary = when (selectedCategory) {
                            "Videos" -> musicVideoTracks
                            "Songs" -> audioTracks
                            else -> audioTracks.ifEmpty { searchResults }
                        }

                        // YouTube Music search results
                        // 1. Top Result Card (if on All or Songs)
                        if (displayedPrimary.isNotEmpty() && (selectedCategory == "All" || selectedCategory == "Songs")) {
                            val topTrack = displayedPrimary.first()
                            val primaryArtist = topTrack.artist.ifBlank { topTrack.channelName }
                            val topArtist = if (topTrack.featuredArtists.isNotBlank()) {
                                "$primaryArtist (feat. ${topTrack.featuredArtists})"
                            } else primaryArtist
                            item(key = "music_top_result_header") {
                                Text(
                                    text = "TOP RESULT",
                                    color = Color(0xFFAAAAAA),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                            item(key = "music_top_result_card") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .combinedClickable(
                                            onClick = {
                                                if (topTrack.category == "Album" || topTrack.id.startsWith("OLAK5uy_") || topTrack.id.startsWith("album_") || topTrack.id.startsWith("MPREb_") || topTrack.id.startsWith("itunes_") || topTrack.views.equals("Album", ignoreCase = true)) {
                                                    val resolvedCover = com.videoguard.app.data.AlbumArtworkResolver.resolveArtwork(
                                                        albumId = topTrack.id,
                                                        title = topTrack.title,
                                                        artist = primaryArtist,
                                                        primaryUrl = topTrack.thumbnailUrl
                                                    )
                                                    val album = com.videoguard.app.data.AlbumItem(
                                                        id = topTrack.id,
                                                        title = topTrack.title,
                                                        artist = primaryArtist,
                                                        coverUrl = resolvedCover.ifBlank { topTrack.thumbnailUrl },
                                                        releaseType = topTrack.releaseType.ifBlank { "Album" }
                                                    )
                                                    onPlaylistClick(com.videoguard.app.data.AlbumDataRepository.toUserPlaylist(album))
                                                } else {
                                                    onVideoSelected(topTrack, listOf(topTrack))
                                                }
                                            },
                                            onLongClick = {
                                                if (topTrack.category != "Album" && !topTrack.id.startsWith("OLAK5uy_") && !topTrack.id.startsWith("MPREb_")) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    longPressedTrack = topTrack to listOf(topTrack)
                                                }
                                            }
                                        )
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    com.videoguard.app.ui.components.DoubleTapLikeArtwork(
                                        track = topTrack,
                                        heartSize = 28.dp,
                                        onSingleTap = {
                                            if (topTrack.category == "Album" || topTrack.id.startsWith("OLAK5uy_") || topTrack.id.startsWith("album_") || topTrack.id.startsWith("MPREb_") || topTrack.id.startsWith("itunes_") || topTrack.views.equals("Album", ignoreCase = true)) {
                                                val album = com.videoguard.app.data.AlbumItem(
                                                    id = topTrack.id,
                                                    title = topTrack.title,
                                                    artist = primaryArtist,
                                                    coverUrl = topTrack.thumbnailUrl,
                                                    releaseType = topTrack.releaseType.ifBlank { "Album" }
                                                )
                                                onPlaylistClick(com.videoguard.app.data.AlbumDataRepository.toUserPlaylist(album))
                                            } else {
                                                onVideoSelected(topTrack, listOf(topTrack))
                                            }
                                        },
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    ) {
                                        AsyncImage(
                                            model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(topTrack.thumbnailUrl, topTrack.id),
                                            contentDescription = topTrack.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = topTrack.title,
                                            color = Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        val albumPart = if (topTrack.album.isNotBlank() && !topTrack.album.equals("Single", ignoreCase = true)) " • ${topTrack.album}" else ""
                                        Text(
                                            text = "Song • $topArtist$albumPart • ${topTrack.duration}",
                                            color = Color(0xFFAAAAAA),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onVideoSelected(topTrack, listOf(topTrack)) },
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Play",
                                            tint = Color.Black,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                            if (displayedPrimary.size > 1) {
                                item(key = "music_songs_header") {
                                    Text(
                                        text = "SONGS",
                                        color = Color(0xFFAAAAAA),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        val remainingTracks = if (displayedPrimary.size > 1 && (selectedCategory == "All" || selectedCategory == "Songs")) displayedPrimary.drop(1) else displayedPrimary

                        items(remainingTracks, key = { "music_${it.id}" }) { track ->
                            val baseArtist = track.artist.ifBlank { track.channelName }
                            val artistDisplay = if (track.featuredArtists.isNotBlank()) "$baseArtist (feat. ${track.featuredArtists})" else baseArtist
                            val albumTag = if (track.album.isNotBlank() && !track.album.equals("Single", true) && track.category != "Album") " • ${track.album}" else ""
                            val typeTag = if (selectedCategory == "Videos") "Video" else if (track.category == "Album") track.releaseType.ifBlank { "Album" } else "Song"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (track.category == "Album" || track.id.startsWith("OLAK5uy_") || track.id.startsWith("album_") || track.id.startsWith("MPREb_") || track.id.startsWith("itunes_") || track.views.equals("Album", ignoreCase = true)) {
                                                val resolvedCover = com.videoguard.app.data.AlbumArtworkResolver.resolveArtwork(
                                                    albumId = track.id,
                                                    title = track.title,
                                                    artist = baseArtist,
                                                    primaryUrl = track.thumbnailUrl
                                                )
                                                val album = com.videoguard.app.data.AlbumItem(
                                                    id = track.id,
                                                    title = track.title,
                                                    artist = baseArtist,
                                                    coverUrl = resolvedCover.ifBlank { track.thumbnailUrl },
                                                    releaseType = track.releaseType.ifBlank { "Album" }
                                                )
                                                onPlaylistClick(com.videoguard.app.data.AlbumDataRepository.toUserPlaylist(album))
                                            } else {
                                                onVideoSelected(track, listOf(track))
                                            }
                                        },
                                        onLongClick = {
                                            if (track.category != "Album" && !track.id.startsWith("OLAK5uy_") && !track.id.startsWith("MPREb_")) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                longPressedTrack = track to remainingTracks
                                            }
                                        }
                                    )
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                com.videoguard.app.ui.components.DoubleTapLikeArtwork(
                                    track = track,
                                    heartSize = 24.dp,
                                    onSingleTap = {
                                        if (track.category == "Album" || track.id.startsWith("OLAK5uy_") || track.id.startsWith("album_") || track.id.startsWith("MPREb_") || track.id.startsWith("itunes_") || track.views.equals("Album", ignoreCase = true)) {
                                            val album = com.videoguard.app.data.AlbumItem(
                                                id = track.id,
                                                title = track.title,
                                                artist = baseArtist,
                                                coverUrl = track.thumbnailUrl,
                                                releaseType = track.releaseType.ifBlank { "Album" }
                                            )
                                            onPlaylistClick(com.videoguard.app.data.AlbumDataRepository.toUserPlaylist(album))
                                        } else {
                                            onVideoSelected(track, listOf(track))
                                        }
                                    },
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                ) {
                                    AsyncImage(
                                        model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "$typeTag • $artistDisplay$albumTag • ${track.duration}",
                                        color = Color(0xFFAAAAAA),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (isMusic) {
                                            longPressedTrack = track to remainingTracks
                                        } else {
                                            selectedVideoForPlaylist = track
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Options",
                                        tint = Color(0xFFAAAAAA),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (selectedCategory == "All" && musicVideoTracks.isNotEmpty() && displayedPrimary !== musicVideoTracks) {
                            item(key = "music_videos_section_header") {
                                Text(
                                    text = "MUSIC VIDEOS",
                                    color = Color(0xFFAAAAAA),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            items(musicVideoTracks, key = { "mv_${it.id}" }) { vid ->
                                val mvArtist = vid.artist.ifBlank { vid.channelName }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { onVideoSelected(vid, musicVideoTracks) },
                                            onLongClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                longPressedTrack = vid to musicVideoTracks
                                            }
                                        )
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    com.videoguard.app.ui.components.DoubleTapLikeArtwork(
                                        track = vid,
                                        heartSize = 24.dp,
                                        onSingleTap = { onVideoSelected(vid, musicVideoTracks) },
                                        modifier = Modifier
                                            .size(width = 76.dp, height = 48.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    ) {
                                        AsyncImage(
                                            model = com.videoguard.app.data.ArtworkUrlHelper.getHighResArtworkUrl(vid.thumbnailUrl, vid.id),
                                            contentDescription = vid.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = vid.title,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Video • $mvArtist • ${vid.duration}",
                                            color = Color(0xFFAAAAAA),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { longPressedTrack = vid to musicVideoTracks },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "Options",
                                            tint = Color(0xFFAAAAAA),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // YouTube Video & Channel search results
                        items(searchResults, key = { "yt_${it.id}" }) { video ->
                            if (video.category == "Channel" || video.id.startsWith("channel_")) {
                                SearchChannelCard(
                                    channelItem = video,
                                    onClick = { onChannelClick(video) }
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            } else {
                                YouTubeVideoCard(
                                    video = video,
                                    onClick = {
                                        onVideoSelected(video, listOf(video))
                                    },
                                    onChannelClick = { onChannelClick(video) },
                                    onMoreClick = { selectedVideoForPlaylist = video }
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }

                    // Loading more spinner at the bottom
                    if (isLoadingMoreSearch) {
                        item(key = "load_more_spinner") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = if (isMusic) Color.White else YouTubeRed,
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.5.dp
                                )
                            }
                        }
                    }
                }
            }
        } else if (suggestionsList.isNotEmpty()) {
            // Live Autocomplete Suggestions List
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 4.dp)
            ) {
                // Matching search history items at the top
                val matchingHistory = searchHistory.filter {
                    it.contains(searchQuery.trim(), ignoreCase = true)
                }.take(3)

                if (matchingHistory.isNotEmpty()) {
                    items(matchingHistory) { historyItem ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { performSearch(historyItem) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = "Search history",
                                tint = Color(0xFFBB86FC),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = historyItem,
                                color = Color.White,
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    searchQuery = historyItem
                                    hasSearched = false
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Insert",
                                    tint = Color(0xFF888888),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .rotate(45f)
                                )
                            }
                            IconButton(
                                onClick = { UserDataRepository.removeSearchQuery(historyItem) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove",
                                    tint = Color(0xFF888888),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Autocomplete suggestions
                val suggestionsFiltered = suggestionsList.filter { sug ->
                    matchingHistory.none { it.equals(sug, ignoreCase = true) }
                }
                items(suggestionsFiltered) { suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { performSearch(suggestion) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search suggestion",
                            tint = Color(0xFFAAAAAA),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = suggestion,
                            color = Color.White,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                searchQuery = suggestion
                                hasSearched = false
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Insert into search bar",
                                tint = Color(0xFF888888),
                                modifier = Modifier
                                    .size(16.dp)
                                    .rotate(45f)
                            )
                        }
                    }
                }
            }
        } else {
            // RECENT SEARCH HISTORY SECTION
            if (searchHistory.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 4.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent searches",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Clear all",
                                color = Color(0xFF3EA6FF),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clickable { UserDataRepository.clearSearchHistory() }
                                    .padding(vertical = 4.dp, horizontal = 8.dp)
                            )
                        }
                    }

                    items(searchHistory) { historyItem ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { performSearch(historyItem) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = "Search history",
                                tint = Color(0xFFAAAAAA),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = historyItem,
                                color = Color.White,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            // Insert arrow button (North-West)
                            IconButton(
                                onClick = {
                                    searchQuery = historyItem
                                    hasSearched = false
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Insert into search bar",
                                    tint = Color(0xFF888888),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .rotate(45f)
                                )
                            }
                            // Delete button (X)
                            IconButton(
                                onClick = { UserDataRepository.removeSearchQuery(historyItem) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove from history",
                                    tint = Color(0xFF888888),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                // Empty State
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 80.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = "No search history",
                        tint = Color(0xFF555555),
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No recent searches",
                        color = Color.LightGray,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Searches you make will appear here",
                        color = Color(0xFF777777),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }

    if (selectedVideoForPlaylist != null) {
        AddToPlaylistSheet(
            video = selectedVideoForPlaylist!!,
            onDismiss = { selectedVideoForPlaylist = null }
        )
    }

    longPressedTrack?.let { (track, queue) ->
        com.videoguard.app.ui.components.SongContextMenuSheet(
            track = track,
            contextQueue = queue,
            onPlay = onVideoSelected,
            onAlbumClick = onPlaylistClick,
            onAddToPlaylist = { selectedVideoForPlaylist = it },
            onDismiss = { longPressedTrack = null }
        )
    }
}

@Composable
fun SearchChannelCard(
    channelItem: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val subscribedChannels by UserDataRepository.subscribedChannels.collectAsState()
    val isSubscribed = subscribedChannels.contains(channelItem.channelName)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val safeAvatar = if (channelItem.channelAvatarUrl.startsWith("//")) {
                "https:${channelItem.channelAvatarUrl}"
            } else {
                channelItem.channelAvatarUrl
            }

            AsyncImage(
                model = safeAvatar.ifBlank { channelItem.thumbnailUrl.ifBlank { "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=150" } },
                contentDescription = channelItem.channelName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = channelItem.channelName,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (channelItem.subscriberCount.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = channelItem.subscriberCount,
                        color = Color(0xFFAAAAAA),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        UserDataRepository.toggleSubscribe(channelItem.channelName)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSubscribed) Color(0xFF333333) else Color.White,
                        contentColor = if (isSubscribed) Color.White else Color.Black
                    ),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = if (isSubscribed) "Subscribed" else "Subscribe",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

