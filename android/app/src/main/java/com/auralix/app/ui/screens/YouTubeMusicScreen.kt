@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.auralix.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.res.painterResource
import com.auralix.app.R
import com.auralix.app.data.SpotifyConnectEngine
import com.auralix.app.data.AlbumDataRepository
import com.auralix.app.data.AlbumItem
import com.auralix.app.data.UserDataRepository
import com.auralix.app.data.VideoRepository
import com.auralix.app.data.YouTubeSyncEngine
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.recommendation.DailyMix
import com.auralix.app.recommendation.MusicDiscoveryService
import com.auralix.app.recommendation.RecommendationEngine
import com.auralix.app.ui.components.AddToPlaylistSheet
import com.auralix.app.ui.theme.LiquidGlassDefaults
import com.auralix.app.ui.theme.YTMusicRedAccent
import com.auralix.app.ui.theme.liquidGlassPill
import kotlinx.coroutines.launch

@Composable
fun YouTubeMusicScreen(
    onTrackSelected: (VideoItem, List<VideoItem>) -> Unit,
    onPlaylistClick: (UserPlaylist) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val smartFeed by RecommendationEngine.feedState.collectAsState()
    val userHistory by UserDataRepository.history.collectAsState()
    val userPlaylists by UserDataRepository.playlists.collectAsState()
    val isSpotifyConnected by SpotifyConnectEngine.isConnected.collectAsState()
    val spotifyUserName by SpotifyConnectEngine.userDisplayName.collectAsState()
    val spotifyTasteTracks by SpotifyConnectEngine.spotifyTasteTracks.collectAsState()
    val currentAccount by com.auralix.app.data.AccountRepository.currentAccount.collectAsState()
    val haptics = LocalHapticFeedback.current

    var selectedTrackForOptions by remember { mutableStateOf<VideoItem?>(null) }
    var longPressedTrack by remember { mutableStateOf<Pair<VideoItem, List<VideoItem>>?>(null) }
    var selectedVideoForPlaylist by remember { mutableStateOf<VideoItem?>(null) }
    var explanationTrack by remember { mutableStateOf<VideoItem?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    val currentTrack by com.auralix.app.service.PlaybackController.currentTrack.collectAsState()
    val isPlayerPlaying by com.auralix.app.service.PlaybackController.isPlaying.collectAsState()
    val albumsList = remember(userPlaylists.size) { AlbumDataRepository.getAllAlbums() }
    val accountKey = "${currentAccount?.id.orEmpty()}:$isSpotifyConnected"

    // Initial load ONLY on cold app launch or when signed-in Google/Spotify account actually changes.
    // Never reload when switching tabs (Search/Jam/Library -> Home) or when playing/liking a song.
    LaunchedEffect(accountKey) {
        if (!RecommendationEngine.needsInitialHomeLoad(accountKey)) {
            return@LaunchedEffect
        }
        isRefreshing = true
        try {
            if (isSpotifyConnected && spotifyTasteTracks.isEmpty()) {
                coroutineScope.launch { SpotifyConnectEngine.syncAll() }
            }
            val homeJob = coroutineScope.launch { YouTubeSyncEngine.fetchMusicHomeFeed(null) }
            RecommendationEngine.refreshHomeFeed(null, forceRefresh = isSpotifyConnected || currentAccount != null)
            homeJob.join()
            RecommendationEngine.markInitialHomeLoaded(accountKey)
        } finally {
            isRefreshing = false
        }
    }

    val listState = rememberLazyListState()
    val pullToRefreshState = rememberPullToRefreshState()

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            if (listState.firstVisibleItemIndex > 8) {
                listState.scrollToItem(8)
            }
            listState.animateScrollToItem(0)
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            coroutineScope.launch {
                isRefreshing = true
                try {
                    if (currentAccount != null || YouTubeSyncEngine.hasAuthCookies()) {
                        YouTubeSyncEngine.syncAllUserData()
                    }
                    YouTubeSyncEngine.fetchMusicHomeFeed(null)
                    RecommendationEngine.refreshHomeFeed(null, forceRefresh = true)
                } finally {
                    isRefreshing = false
                }
            }
        },
        state = pullToRefreshState,
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullToRefreshState,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = Color(0xFF212121),
                color = Color.White
            )
        }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
        ) {
        // Section 0: SONG MIXES — Horizontally swipeable 4-song vertical mixes (YouTube Music carousel + peek)
        if (smartFeed.songMixShelves.isNotEmpty()) {
            item(key = "song_mixes_carousel") {
                val mixes = smartFeed.songMixShelves.take(5).filter { it.tracks.isNotEmpty() }
                if (mixes.isNotEmpty()) {
                    val mixPagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { mixes.size })
                    val activeMix = mixes.getOrNull(mixPagerState.currentPage) ?: mixes.first()

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeMix.title.uppercase(),
                                    color = Color(0xFF909090),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Song Mixes",
                                    color = Color.White,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                                    .clickable {
                                        onTrackSelected(activeMix.tracks.first(), activeMix.tracks)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Play all",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        androidx.compose.foundation.pager.HorizontalPager(
                            state = mixPagerState,
                            contentPadding = PaddingValues(start = 14.dp, end = 48.dp),
                            pageSpacing = 14.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) { pageIndex ->
                            val shelf = mixes[pageIndex]
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                shelf.tracks.take(4).forEach { song ->
                                    val baseArt = song.artist.ifBlank { song.channelName }
                                    val displayArtist = if (song.featuredArtists.isNotBlank()) "$baseArt (feat. ${song.featuredArtists})" else baseArt
                                    val metaSuffix = if (song.views.isNotBlank() && !song.views.equals("Song", ignoreCase = true) && !song.views.equals("Top Result", ignoreCase = true)) {
                                        " • ${song.views}"
                                    } else if (song.album.isNotBlank() && !song.album.equals("Single", ignoreCase = true)) {
                                        " • ${song.album}"
                                    } else ""
                                    val isActiveSong = isSamePlayingTrack(currentTrack, song)

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isActiveSong) Color.White.copy(alpha = 0.09f) else Color.Transparent)
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        com.auralix.app.ui.components.DoubleTapLikeArtwork(
                                            track = song,
                                            heartSize = 24.dp,
                                            onSingleTap = { onTrackSelected(song, listOf(song)) },
                                            onLongPress = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                longPressedTrack = song to shelf.tracks
                                            },
                                            modifier = Modifier
                                                .size(52.dp)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFF1F202B))
                                        ) {
                                            AsyncImage(
                                                model = com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(song.thumbnailUrl, song.id),
                                                contentDescription = song.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            if (isActiveSong) {
                                                PlayingEqualizerOverlay(
                                                    isPlaying = isPlayerPlaying,
                                                    keyTag = "mix_${pageIndex}_${song.id}",
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(12.dp))

                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onTrackSelected(song, listOf(song)) }
                                        ) {
                                            Text(
                                                text = song.title,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = if (isActiveSong) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "$displayArtist$metaSuffix",
                                                color = if (isActiveSong) Color.White.copy(alpha = 0.82f) else Color(0xFF9E9E9E),
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        IconButton(
                                            onClick = { selectedTrackForOptions = song },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = "Song options",
                                                tint = Color(0xFFAAAAAA),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section: Based on your Spotify Taste
        if (isSpotifyConnected && spotifyTasteTracks.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(20.dp))
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_spotify),
                                    contentDescription = null,
                                    tint = Color(0xFF1DB954),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (!spotifyUserName.isNullOrBlank()) "FROM ${spotifyUserName?.uppercase()}'S SPOTIFY" else "FROM YOUR SPOTIFY",
                                    color = Color(0xFF1DB954),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                            }
                            Text(
                                text = "Based on Your Spotify Taste",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TextButton(
                            onClick = {
                                onTrackSelected(spotifyTasteTracks.first(), spotifyTasteTracks)
                            }
                        ) {
                            Text("Play all", color = Color(0xFF1DB954), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(spotifyTasteTracks.take(20), key = { "sp_taste_${it.id}" }) { track ->
                            SpotifyTasteCard(
                                track = track,
                                isActive = isSamePlayingTrack(currentTrack, track),
                                isPlaying = isPlayerPlaying,
                                onClick = { onTrackSelected(track, listOf(track)) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    longPressedTrack = track to spotifyTasteTracks
                                }
                            )
                        }
                    }
                }
            }
        }

        // Section: Featured Albums & Mixtapes
        if (albumsList.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(20.dp))
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "FEATURED DISCOGRAPHY",
                                color = Color(0xFF909090),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "Albums & Mixtapes",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(albumsList, key = { it.id }) { album ->
                            HomeAlbumCard(
                                album = album,
                                onClick = {
                                    val pl = AlbumDataRepository.toUserPlaylist(album)
                                    onPlaylistClick(pl)
                                },
                                onPlayClick = {
                                    coroutineScope.launch {
                                        val tracks = AlbumDataRepository.getOrFetchAlbumTracks(album)
                                        if (tracks.isNotEmpty()) {
                                            onTrackSelected(tracks.first(), tracks)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Section 2: Discover Weekly (Spotify-Style Banner)
        if (smartFeed.discoverWeekly.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(18.dp))
                DiscoverWeeklyBanner(
                    tracks = smartFeed.discoverWeekly,
                    onPlayClick = {
                        onTrackSelected(smartFeed.discoverWeekly.first(), smartFeed.discoverWeekly)
                    }
                )
            }
        }

        // Section 3: Daily Mixes (Spotify-Style Mix 1 to Mix 5)
        if (smartFeed.dailyMixes.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(22.dp))
                Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text(
                        text = "YOUR DAILY MIXES",
                        color = Color(0xFF909090),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Daily Mixes",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(smartFeed.dailyMixes, key = { it.id }) { mix ->
                        DailyMixCard(
                            mix = mix,
                            onClick = {
                                val pl = UserPlaylist(
                                    id = mix.id,
                                    title = mix.title,
                                    description = "${mix.subtitle} • ${mix.tracks.size} tracks",
                                    videos = mix.tracks,
                                    isSystem = false,
                                    iconType = "playlist",
                                    customCoverUrl = mix.coverUrl
                                )
                                onPlaylistClick(pl)
                            },
                            onPlayClick = {
                                if (mix.tracks.isNotEmpty()) {
                                    onTrackSelected(mix.tracks.first(), mix.tracks)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Section 4: Because You Listened To [Artist / Track]
        smartFeed.becauseYouListenedTo?.let { (seedName, tracks) ->
            if (tracks.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(
                            text = "SIMILAR SONGS & ARTISTS",
                            color = Color(0xFF909090),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = "Because you listened to $seedName",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(tracks, key = { "because_${it.id}" }) { track ->
                            AlbumCard(
                                track = track,
                                isActive = isSamePlayingTrack(currentTrack, track),
                                isPlaying = isPlayerPlaying,
                                onClick = { onTrackSelected(track, listOf(track)) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    longPressedTrack = track to tracks
                                }
                            )
                        }
                    }
                }
            }
        }

        // Section 5: Continue Listening (User Watch / Playback History)
        if (smartFeed.continueListening.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text(
                        text = "Continue listening",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(smartFeed.continueListening, key = { "cont_${it.id}" }) { track ->
                        AlbumCard(
                            track = track,
                            isActive = isSamePlayingTrack(currentTrack, track),
                            isPlaying = isPlayerPlaying,
                            onClick = { onTrackSelected(track, listOf(track)) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                longPressedTrack = track to smartFeed.continueListening
                            }
                        )
                    }
                }
            }
        }

        // Section 6: Your Most Played
        if (smartFeed.yourMostPlayed.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text(
                        text = "ON REPEAT",
                        color = Color(0xFF909090),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Your Most Played",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(smartFeed.yourMostPlayed, key = { "repeat_${it.id}" }) { track ->
                        AlbumCard(
                            track = track,
                            isActive = isSamePlayingTrack(currentTrack, track),
                            isPlaying = isPlayerPlaying,
                            onClick = { onTrackSelected(track, listOf(track)) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                longPressedTrack = track to smartFeed.yourMostPlayed
                            }
                        )
                    }
                }
            }
        }

        // Section 7: Your Favourite Genres
        smartFeed.yourFavouriteGenres.forEach { (genre, genreTracks) ->
            if (genreTracks.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(
                            text = "EXPLORE GENRE",
                            color = Color(0xFF909090),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = "Best of $genre",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(genreTracks, key = { "genre_${genre}_${it.id}" }) { track ->
                            AlbumCard(
                                track = track,
                                isActive = isSamePlayingTrack(currentTrack, track),
                                isPlaying = isPlayerPlaying,
                                onClick = { onTrackSelected(track, listOf(track)) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    longPressedTrack = track to genreTracks
                                }
                            )
                        }
                    }
                }
            }
        }

        // Section 8: Hidden Gems & New Discoveries
        if (smartFeed.hiddenGems.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text(
                        text = "FRESH FINDS",
                        color = Color(0xFF909090),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Hidden Gems",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(smartFeed.hiddenGems, key = { "gem_${it.id}" }) { track ->
                        AlbumCard(
                            track = track,
                            isActive = isSamePlayingTrack(currentTrack, track),
                            isPlaying = isPlayerPlaying,
                            onClick = { onTrackSelected(track, listOf(track)) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                longPressedTrack = track to smartFeed.hiddenGems
                            }
                        )
                    }
                }
            }
        }

        // Section 9: Recommended Music Videos
        val recommendedList = smartFeed.recommendedForYou
        if (recommendedList.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text(
                        text = "Recommended for you",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(recommendedList, key = { "video_${it.id}" }) { track ->
                        VideoMusicCard(
                            track = track,
                            onClick = { onTrackSelected(track, listOf(track)) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                longPressedTrack = track to recommendedList
                            }
                        )
                    }
                }
            }
        }

        // Section 10: Trending community playlists (Horizontal swipeable YT Music + Spotify + Community cards)
        val communityList = smartFeed.communityPlaylists
        if (communityList.isNotEmpty()) {
            item(key = "trending_community_playlists") {
                val communityPagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { communityList.size })
                val cardTints = listOf(
                    Color(0xFF28181A),
                    Color(0xFF1A202E),
                    Color(0xFF221A2E),
                    Color(0xFF192420)
                )

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Trending community playlists",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))

                androidx.compose.foundation.pager.HorizontalPager(
                    state = communityPagerState,
                    contentPadding = PaddingValues(start = 14.dp, end = 34.dp),
                    pageSpacing = 12.dp,
                    modifier = Modifier.fillMaxWidth()
                ) { pageIndex ->
                    val pl = communityList[pageIndex]
                    val cardColor = cardTints[pageIndex % cardTints.size]
                    val previewTracks = pl.videos.take(3)
                    val collageThumbs = pl.videos.mapNotNull { t ->
                        com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(t.thumbnailUrl, t.id)
                            .takeIf { it.isNotBlank() }
                    }.distinct().take(4)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(cardColor)
                            .clickable { onPlaylistClick(pl) }
                            .padding(14.dp)
                    ) {
                        // Centered 2x2 Mosaic Collage Cover (like YT Music community cards)
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .size(112.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF18181E))
                        ) {
                            if (collageThumbs.size >= 4) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Row(modifier = Modifier.weight(1f)) {
                                        AsyncImage(
                                            model = collageThumbs[0],
                                            contentDescription = pl.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.weight(1f).fillMaxHeight()
                                        )
                                        AsyncImage(
                                            model = collageThumbs[1],
                                            contentDescription = pl.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.weight(1f).fillMaxHeight()
                                        )
                                    }
                                    Row(modifier = Modifier.weight(1f)) {
                                        AsyncImage(
                                            model = collageThumbs[2],
                                            contentDescription = pl.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.weight(1f).fillMaxHeight()
                                        )
                                        AsyncImage(
                                            model = collageThumbs[3],
                                            contentDescription = pl.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.weight(1f).fillMaxHeight()
                                        )
                                    }
                                }
                            } else {
                                AsyncImage(
                                    model = pl.coverThumbnailUrl ?: collageThumbs.firstOrNull(),
                                    contentDescription = pl.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Playlist Title + Community Subtitle + White Circular Play Button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.title,
                                    color = Color.White,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = pl.description.ifBlank { "Community Mix • ${pl.videoCount} songs" },
                                    color = Color(0xFFBDBDC7),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable {
                                        pl.videos.firstOrNull()?.let { firstSong ->
                                            onTrackSelected(firstSong, pl.videos)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Play Playlist",
                                    tint = Color.Black,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // 3 Preview Song Rows inside Community Card
                        previewTracks.forEach { song ->
                            val isActiveCommunity = isSamePlayingTrack(currentTrack, song)
                            val songArt = song.artist.ifBlank { song.channelName }
                            val subMeta = if (song.views.isNotBlank() && !song.views.equals("Song", ignoreCase = true)) {
                                "$songArt • ${song.views}"
                            } else {
                                songArt
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isActiveCommunity) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                                    .combinedClickable(
                                        onClick = { onTrackSelected(song, pl.videos) },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            longPressedTrack = song to pl.videos
                                        }
                                    )
                                    .padding(vertical = 5.dp, horizontal = if (isActiveCommunity) 6.dp else 0.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF1F1F24))
                                ) {
                                    AsyncImage(
                                        model = com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(song.thumbnailUrl, song.id),
                                        contentDescription = song.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (isActiveCommunity) {
                                        PlayingEqualizerOverlay(
                                            isPlaying = isPlayerPlaying,
                                            keyTag = "comm_${pl.id}_${song.id}",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = if (isActiveCommunity) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(1.dp))
                                    Text(
                                        text = subMeta,
                                        color = Color(0xFFA8A8B3),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { selectedTrackForOptions = song },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Options",
                                        tint = Color(0xFFB5B5C0),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(90.dp))
        }
    }
    }

    // Modal Sheet 1: Track Options & Music Discovery Interactions
    selectedTrackForOptions?.let { track ->
        TrackOptionsBottomSheet(
            track = track,
            onDismiss = { selectedTrackForOptions = null },
            onPlayNext = {
                com.auralix.app.service.PlaybackController.playNext(track)
                selectedTrackForOptions = null
                Toast.makeText(context, "Playing '${track.title}' next", Toast.LENGTH_SHORT).show()
            },
            onAddToQueue = {
                com.auralix.app.service.PlaybackController.addToQueue(track)
                selectedTrackForOptions = null
                Toast.makeText(context, "Added '${track.title}' to queue", Toast.LENGTH_SHORT).show()
            },
            onWhySeeing = {
                selectedTrackForOptions = null
                explanationTrack = track
            },
            onShowMoreLikeThis = {
                selectedTrackForOptions = null
                coroutineScope.launch {
                    val similar = MusicDiscoveryService.getMoreLikeThis(track)
                    if (similar.isNotEmpty()) {
                        onTrackSelected(similar.first(), similar)
                    } else {
                        Toast.makeText(context, "No similar tracks found", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onAddToPlaylist = {
                selectedVideoForPlaylist = track
                selectedTrackForOptions = null
            },
            onNotInterested = {
                MusicDiscoveryService.markNotInterested(track)
                selectedTrackForOptions = null
                coroutineScope.launch {
                    RecommendationEngine.refreshHomeFeed(null, forceRefresh = true)
                    Toast.makeText(context, "Got it, we will recommend less like this", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Modal Sheet 2: "Why am I seeing this song?" Explanation Dialog
    explanationTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { explanationTrack = null },
            title = {
                Text(
                    text = "Why this recommendation?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = track.title,
                        color = Color(0xFFE2E8F0),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = MusicDiscoveryService.explainRecommendation(track),
                        color = Color(0xFFA0AEC0),
                        fontSize = 13.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { explanationTrack = null }) {
                    Text("OK", color = YTMusicRedAccent, fontWeight = FontWeight.Bold)
                }
            },
            containerColor = Color(0xFF1E202E),
            shape = RoundedCornerShape(20.dp)
        )
    }

    // Modal Sheet 3: Add to Playlist Sheet
    selectedVideoForPlaylist?.let { video ->
        AddToPlaylistSheet(
            video = video,
            onDismiss = { selectedVideoForPlaylist = null }
        )
    }

    if (showSettingsSheet) {
        com.auralix.app.ui.components.PlayerSettingsBottomSheet(
            onDismiss = { showSettingsSheet = false }
        )
    }

    longPressedTrack?.let { (track, queue) ->
        com.auralix.app.ui.components.SongContextMenuSheet(
            track = track,
            contextQueue = queue,
            onPlay = onTrackSelected,
            onAlbumClick = onPlaylistClick,
            onAddToPlaylist = { selectedVideoForPlaylist = it },
            onDismiss = { longPressedTrack = null }
        )
    }
}

@Composable
private fun DiscoverWeeklyBanner(
    tracks: List<VideoItem>,
    onPlayClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF1E3A8A), Color(0xFF0F172A))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .clickable(onClick = onPlayClick)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "SPOTIFY-INSPIRED WEEKLY MIX",
                    color = Color(0xFF93C5FD),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Discover Weekly",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Your weekly mixtape of fresh music. 30 tracks updated every Monday.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp,
                    maxLines = 2
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF38BDF8))
                    .clickable(onClick = onPlayClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color(0xFF0F172A),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun DailyMixCard(
    mix: DailyMix,
    onClick: () -> Unit,
    onPlayClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(148.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF2E1065), Color(0xFF1E1B4B))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
        ) {
            if (!mix.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = mix.coverUrl,
                    contentDescription = mix.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                        )
                    )
            )
            // Play Button
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Color(0xFF1DB954))
                    .clickable(onClick = onPlayClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play Mix",
                    tint = Color.Black,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .padding(end = 36.dp)
            ) {
                Text(
                    text = mix.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = mix.subtitle,
            color = Color(0xFF9E9EAF),
            fontSize = 11.5.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmartTrackRow(
    track: VideoItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onMoreClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.auralix.app.ui.components.DoubleTapLikeArtwork(
            track = track,
            heartSize = 24.dp,
            onSingleTap = onClick,
            onLongPress = onLongClick,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(6.dp))
        ) {
            AsyncImage(
                model = com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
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
                text = "${track.artist.ifEmpty { track.channelName }} • ${track.duration}",
                color = Color(0xFF909090),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Options",
                tint = Color(0xFFAAAAAA),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackOptionsBottomSheet(
    track: VideoItem,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onWhySeeing: () -> Unit,
    onShowMoreLikeThis: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onNotInterested: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141520),
        tonalElevation = 16.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Track Preview Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist.ifEmpty { track.channelName },
                        color = Color(0xFF9E9EAF),
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onPlayNext)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Default.QueuePlayNext, contentDescription = null, tint = Color(0xFF22D3EE))
                Text("Play Next", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onAddToQueue)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Default.AddToQueue, contentDescription = null, tint = Color(0xFFA855F7))
                Text("Add to Queue", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            // Action 1: Why am I seeing this song?
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onWhySeeing)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = Color(0xFF60A5FA))
                Text("Why am I seeing this song?", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            // Action 2: Show more like this (Start Radio)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onShowMoreLikeThis)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Default.Radio, contentDescription = null, tint = Color(0xFF34D399))
                Text("Start radio (More like this)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            // Action 3: Add to playlist
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onAddToPlaylist)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Default.PlaylistAdd, contentDescription = null, tint = Color.White)
                Text("Add to playlist", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            // Action 4: Not interested / Hide this song
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onNotInterested)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Default.NotInterested, contentDescription = null, tint = Color(0xFFF87171))
                Text("Not interested / Hide this song", color = Color(0xFFF87171), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    track: VideoItem,
    isActive: Boolean = false,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        com.auralix.app.ui.components.DoubleTapLikeArtwork(
            track = track,
            heartSize = 36.dp,
            onSingleTap = onClick,
            onLongPress = onLongClick,
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(8.dp))
        ) {
            AsyncImage(
                model = com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
                contentDescription = track.album,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isActive) {
                PlayingEqualizerOverlay(
                    isPlaying = isPlaying,
                    keyTag = "album_${track.id}",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = track.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artist.ifEmpty { track.channelName },
            color = Color(0xFF909090),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoMusicCard(
    track: VideoItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .width(220.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .size(width = 220.dp, height = 124.dp)
                .clip(RoundedCornerShape(8.dp))
        ) {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.8f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(track.duration, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = track.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${track.artist.ifEmpty { track.channelName }} • ${track.views}",
            color = Color(0xFF909090),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HomeAlbumCard(
    album: AlbumItem,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(140.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF22232E))
        ) {
            val resolvedCover = remember(album.id, album.coverUrl) {
                com.auralix.app.data.AlbumArtworkResolver.resolveArtwork(
                    albumId = album.id,
                    title = album.title,
                    artist = album.artist,
                    primaryUrl = album.coverUrl,
                    tracks = album.tracks
                )
            }
            AsyncImage(
                model = coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                    .data(resolvedCover.ifBlank { album.coverUrl })
                    .crossfade(true)
                    .build(),
                contentDescription = album.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Release Type Pill (e.g. ALBUM, MIXTAPE, EP)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = album.releaseType.uppercase(),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }

            // Quick Play Button
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.8f))
                    .clickable { onPlayClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = album.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = "${album.artist} • ${album.year}",
            color = Color(0xFFAAAAAA),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpotifyTasteCard(
    track: VideoItem,
    isActive: Boolean = false,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .width(130.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .size(130.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1C1C1C))
        ) {
            AsyncImage(
                model = track.thumbnailUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isActive) {
                PlayingEqualizerOverlay(
                    isPlaying = isPlaying,
                    keyTag = "sp_${track.id}",
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Spotify badge in bottom-right corner
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.75f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_spotify),
                    contentDescription = null,
                    tint = Color(0xFF1DB954),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = track.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artist.ifBlank { track.channelName },
            color = Color(0xFFAAAAAA),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun isSamePlayingTrack(current: VideoItem?, candidate: VideoItem): Boolean {
    if (current == null) return false
    if (current.id == candidate.id) return true
    if (current.matchedYouTubeId.isNotBlank() && current.matchedYouTubeId == candidate.id) return true
    if (candidate.matchedYouTubeId.isNotBlank() && candidate.matchedYouTubeId == current.id) return true
    if (current.spotifyTrackId.isNotBlank()) {
        val stripped = candidate.id.removePrefix("spotify_")
        if (current.spotifyTrackId == candidate.spotifyTrackId || current.spotifyTrackId == stripped) {
            return true
        }
    }
    val curTitle = com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(current.originalTitle.ifBlank { current.title })
    val candTitle = com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(candidate.originalTitle.ifBlank { candidate.title })
    if (curTitle.isNotBlank() && curTitle == candTitle) {
        val curArt = com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(
            current.originalArtist.ifBlank { current.artist.ifBlank { current.channelName } }
        )
        val candArt = com.auralix.app.data.MusicMetadataEngine.normalizeMatchKey(
            candidate.originalArtist.ifBlank { candidate.artist.ifBlank { candidate.channelName } }
        )
        if (curArt.isBlank() || candArt.isBlank() || curArt == candArt || curArt.contains(candArt) || candArt.contains(curArt)) {
            return true
        }
    }
    return false
}

@Composable
private fun PlayingEqualizerOverlay(
    isPlaying: Boolean,
    keyTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(Color.Black.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center
    ) {
        val eqInf = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq_$keyTag")
        val b1 by eqInf.animateFloat(
            initialValue = 0.35f,
            targetValue = if (isPlaying) 1f else 0.42f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(360),
                androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "b1"
        )
        val b2 by eqInf.animateFloat(
            initialValue = 0.92f,
            targetValue = if (isPlaying) 0.28f else 0.68f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(430),
                androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "b2"
        )
        val b3 by eqInf.animateFloat(
            initialValue = 0.48f,
            targetValue = if (isPlaying) 0.96f else 0.50f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(320),
                androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "b3"
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.height(15.dp)
        ) {
            listOf(b1, b2, b3).forEach { frac ->
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight(frac.coerceIn(0.25f, 1f))
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(if (isPlaying) Color.White else Color.White.copy(alpha = 0.72f))
                )
            }
        }
    }
}
