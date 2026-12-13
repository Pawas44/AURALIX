package com.auralix.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.auralix.app.data.AppSettingsRepository
import com.auralix.app.data.ArtworkUrlHelper
import com.auralix.app.data.UserDataRepository
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.service.PlaybackController
import kotlin.math.roundToInt

/**
 * Amazon Music-inspired full-screen Queue overlay showing Previous tracks,
 * active Queue (currently playing waveform row + reorderable upcoming tracks),
 * floating CLEAR pill with confirmation, and pinned mini playback bar.
 */
@Composable
fun QueueBottomSheet(
    currentTrack: VideoItem,
    isPlaying: Boolean,
    onPlayPauseToggle: () -> Unit = { PlaybackController.togglePlayPause() },
    onTrackSelected: (VideoItem) -> Unit,
    onAlbumClick: ((UserPlaylist) -> Unit)? = null,
    onAddToPlaylist: ((VideoItem) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val liveQueue by PlaybackController.playbackQueue.collectAsState()
    val liveManualQueue by PlaybackController.manualQueue.collectAsState()
    val playlists by UserDataRepository.playlists.collectAsState()
    val streamingQuality by AppSettingsRepository.streamingQuality.collectAsState()

    val queue = remember(liveQueue, currentTrack.id) {
        if (liveQueue.isNotEmpty()) liveQueue else listOf(currentTrack)
    }
    val currentIdx = remember(queue, currentTrack.id) {
        queue.indexOfFirst { it.id == currentTrack.id }.coerceAtLeast(0)
    }
    val previousItems = remember(queue, currentIdx) {
        if (currentIdx > 0) queue.subList(0, currentIdx) else emptyList()
    }
    val nowPlayingItem = queue.getOrNull(currentIdx) ?: currentTrack
    val upcomingItems = remember(queue, currentIdx) {
        if (currentIdx + 1 < queue.size) queue.subList(currentIdx + 1, queue.size) else emptyList()
    }
    val manualIdSet = remember(liveManualQueue) {
        liveManualQueue.map { it.id }.toSet()
    }
    val firstAutoUpcomingIndex = remember(upcomingItems, manualIdSet) {
        upcomingItems.indexOfFirst { it.id !in manualIdSet }.let { if (it < 0) upcomingItems.size else it }
    }

    val qualityBadgeText = remember(streamingQuality) {
        if (streamingQuality.equals("Lossless", ignoreCase = true) ||
            streamingQuality.equals("High", ignoreCase = true)
        ) "ULTRA HD" else "HD"
    }

    val playingFromSubtitle = remember(nowPlayingItem.album, nowPlayingItem.artist, nowPlayingItem.channelName) {
        val cleanAlbum = nowPlayingItem.album.trim()
        when {
            cleanAlbum.isNotBlank() && !cleanAlbum.equals("Single", true) && !cleanAlbum.equals("Unknown", true) ->
                "Playing from: $cleanAlbum"
            else -> "Playing from: ${nowPlayingItem.artist.ifBlank { nowPlayingItem.channelName }}"
        }
    }

    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var contextTarget by remember { mutableStateOf<Pair<VideoItem, Boolean>?>(null) }

    // Drag-and-drop state mapped against upcoming items' backing queue indices
    var draggingQueueIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { 78.dp.toPx() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0B0E))
        ) {
            // Subtle blurred artwork ambient glow matching the screenshot aesthetic
            AsyncImage(
                model = ArtworkUrlHelper.getHighResArtworkUrl(nowPlayingItem.thumbnailUrl, nowPlayingItem.id),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(56.dp)
                    .graphicsLayer { alpha = 0.28f }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xCC121417),
                            0.5f to Color(0xE00C0E12),
                            1.0f to Color(0xF507080A)
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top header bar: Close ('X') on the left, high-contrast 'Clear All' on the right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Queue",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (upcomingItems.isNotEmpty()) {
                        Surface(
                            onClick = { showClearConfirmDialog = true },
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0x2EE53935),
                            border = BorderStroke(1.dp, Color(0x75FF6B6B))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = "Clear All",
                                    tint = Color(0xFFFF8A80),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Clear All",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // PREVIOUS SECTION
                        if (previousItems.isNotEmpty()) {
                            item(key = "header_previous") {
                                Text(
                                    text = "Previous",
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                                )
                            }

                            itemsIndexed(
                                items = previousItems,
                                key = { idx, item -> "prev_${item.id}_$idx" }
                            ) { _, prevTrack ->
                                val isLiked = remember(playlists, prevTrack.id) {
                                    UserDataRepository.isLiked(prevTrack.id, prevTrack.title, prevTrack.artist)
                                }
                                AmazonQueueTrackRow(
                                    track = prevTrack,
                                    qualityBadge = qualityBadgeText,
                                    isCurrent = false,
                                    isPlaying = false,
                                    isLiked = isLiked,
                                    canDrag = false,
                                    isDragging = false,
                                    dragOffsetY = 0f,
                                    onRowClick = {
                                        onTrackSelected(prevTrack)
                                        onDismiss()
                                    },
                                    onLikeClick = { UserDataRepository.toggleLiked(prevTrack) },
                                    onMoreClick = { contextTarget = prevTrack to false },
                                    dragModifier = Modifier
                                )
                            }
                        }

                        // PLAYING NOW SECTION HEADER
                        item(key = "header_queue") {
                            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                                Text(
                                    text = "Playing Now",
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = playingFromSubtitle,
                                    color = Color(0xFFA3A7B3),
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // ACTIVE NOW PLAYING ROW inside Queue
                        item(key = "active_queue_${nowPlayingItem.id}") {
                            val isLiked = remember(playlists, nowPlayingItem.id) {
                                UserDataRepository.isLiked(nowPlayingItem.id, nowPlayingItem.title, nowPlayingItem.artist)
                            }
                            AmazonQueueTrackRow(
                                track = nowPlayingItem,
                                qualityBadge = qualityBadgeText,
                                isCurrent = true,
                                isPlaying = isPlaying,
                                isLiked = isLiked,
                                canDrag = false,
                                isDragging = false,
                                dragOffsetY = 0f,
                                onRowClick = {},
                                onLikeClick = { UserDataRepository.toggleLiked(nowPlayingItem) },
                                onMoreClick = { contextTarget = nowPlayingItem to false },
                                dragModifier = Modifier
                            )
                        }

                        // UPCOMING QUEUE ITEMS
                        if (upcomingItems.isEmpty()) {
                            item(key = "empty_queue_state") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 36.dp, horizontal = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.08f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QueueMusic,
                                            contentDescription = null,
                                            tint = Color(0xFF9EA3B0),
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Your queue is empty",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Long-press any song to Play Next or Add to Queue.",
                                        color = Color(0xFF9EA3B0),
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = upcomingItems,
                                key = { index, item -> "up_${item.id}_$index" }
                            ) { upcomingPos, song ->
                                val backingIdx = currentIdx + 1 + upcomingPos
                                val isDragging = draggingQueueIndex == backingIdx
                                val minUpcomingIdx = currentIdx + 1
                                val maxUpcomingIdx = queue.lastIndex
                                val isLiked = remember(playlists, song.id) {
                                    UserDataRepository.isLiked(song.id, song.title, song.artist)
                                }

                                if (upcomingPos == 0 && firstAutoUpcomingIndex > 0) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Added to Queue",
                                            color = Color(0xFFE2E8F0),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Clear",
                                            color = Color(0xFF22D3EE),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { PlaybackController.clearManualQueue() }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (upcomingPos == firstAutoUpcomingIndex) {
                                    Text(
                                        text = if (firstAutoUpcomingIndex > 0) "Recommended for You" else "Up Next",
                                        color = Color(0xFFA3A7B3),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)
                                    )
                                }

                                AmazonQueueTrackRow(
                                    track = song,
                                    qualityBadge = qualityBadgeText,
                                    isCurrent = false,
                                    isPlaying = false,
                                    isLiked = isLiked,
                                    canDrag = true,
                                    isDragging = isDragging,
                                    dragOffsetY = if (isDragging) dragOffsetY else 0f,
                                    onRowClick = {
                                        onTrackSelected(song)
                                        onDismiss()
                                    },
                                    onLikeClick = { UserDataRepository.toggleLiked(song) },
                                    onMoreClick = { contextTarget = song to true },
                                    dragModifier = Modifier.pointerInput(song.id, minUpcomingIdx, maxUpcomingIdx) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                draggingQueueIndex = backingIdx
                                                dragOffsetY = 0f
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                val activeIdx = draggingQueueIndex ?: return@detectVerticalDragGestures
                                                dragOffsetY += dragAmount
                                                val deltaSteps = (dragOffsetY / rowHeightPx).roundToInt()
                                                if (deltaSteps != 0) {
                                                    val targetIdx = (activeIdx + deltaSteps)
                                                        .coerceIn(minUpcomingIdx, maxUpcomingIdx.coerceAtLeast(minUpcomingIdx))
                                                    if (targetIdx != activeIdx) {
                                                        PlaybackController.moveQueueItem(activeIdx, targetIdx)
                                                        draggingQueueIndex = targetIdx
                                                        dragOffsetY -= (targetIdx - activeIdx) * rowHeightPx
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                draggingQueueIndex = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggingQueueIndex = null
                                                dragOffsetY = 0f
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            containerColor = Color(0xFF1B1C24),
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Clear all upcoming songs?",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This clears upcoming songs from your queue while keeping the current track playing. Downloaded songs and playlists remain untouched.",
                    color = Color(0xFFAEB4C8),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        PlaybackController.clearUpcomingQueue()
                        showClearConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFE53935),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Clear Queue", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel", color = Color(0xFFAEB4C8), fontWeight = FontWeight.Medium)
                }
            }
        )
    }

    contextTarget?.let { (targetTrack, isUpcoming) ->
        SongContextMenuSheet(
            track = targetTrack,
            contextQueue = queue,
            onPlay = { selected, _ ->
                onTrackSelected(selected)
                onDismiss()
            },
            onAlbumClick = { albumPl ->
                onDismiss()
                onAlbumClick?.invoke(albumPl)
            },
            onAddToPlaylist = onAddToPlaylist,
            onRemoveFromQueue = if (isUpcoming) {
                { PlaybackController.removeFromQueue(targetTrack.id) }
            } else null,
            onDismiss = { contextTarget = null }
        )
    }
}

@Composable
private fun AmazonQueueTrackRow(
    track: VideoItem,
    qualityBadge: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean,
    canDrag: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    onRowClick: () -> Unit,
    onLikeClick: () -> Unit,
    onMoreClick: () -> Unit,
    dragModifier: Modifier
) {
    val elevation by animateDpAsState(
        targetValue = if (isDragging) 10.dp else 0.dp,
        label = "queueRowDragElevation"
    )
    val artistText = track.artist.ifBlank { track.channelName }
    val subtitle = remember(artistText, track.album) {
        val cleanAlbum = track.album.trim()
        if (cleanAlbum.isNotBlank() && !cleanAlbum.equals("Single", true) && !cleanAlbum.equals("Unknown", true)) {
            "$artistText • $cleanAlbum"
        } else {
            artistText
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = dragOffsetY }
            .shadow(elevation, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(if (isDragging) Color(0xFF262A36) else Color.Transparent)
            .clickable(onClick = onRowClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 6-dot Drag Handle (Screenshot 1)
        Icon(
            imageVector = Icons.Default.DragIndicator,
            contentDescription = if (canDrag) "Reorder" else null,
            tint = if (canDrag) {
                if (isDragging) Color(0xFF22D3EE) else Color(0xFFD0D4DF)
            } else Color.White.copy(alpha = 0.25f),
            modifier = dragModifier.size(22.dp)
        )

        Spacer(modifier = Modifier.width(8.dp))

        // Square Artwork with live animated bars on active playing song
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF1D1F27))
        ) {
            AsyncImage(
                model = ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    QueueWaveBars(isPlaying = isPlaying)
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = Color.White,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = Color(0xFFA2A6B2),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .border(0.8.dp, Color(0xFF7B808E), RoundedCornerShape(3.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = qualityBadge,
                    color = Color(0xFFB5BAC7),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp
                )
            }
        }

        // Teal Heart / Outline Heart toggle (Screenshot 1)
        IconButton(
            onClick = onLikeClick,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = if (isLiked) "Unlike" else "Like",
                tint = if (isLiked) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(20.dp)
            )
        }

        // 3 horizontal dots (···) context trigger
        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreHoriz,
                contentDescription = "Track options",
                tint = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun QueueWaveBars(isPlaying: Boolean) {
    val transition = rememberInfiniteTransition(label = "queueWave")
    val b1 by transition.animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val b2 by transition.animateFloat(
        initialValue = 0.9f, targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val b3 by transition.animateFloat(
        initialValue = 0.45f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(380, easing = LinearEasing), RepeatMode.Reverse),
        label = "b3"
    )
    val heights = if (isPlaying) listOf(b1, b2, b3, b2 * 0.8f) else listOf(0.45f, 0.45f, 0.45f, 0.45f)
    Row(
        modifier = Modifier.height(18.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        heights.forEach { h ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(h)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color.White)
            )
        }
    }
}
