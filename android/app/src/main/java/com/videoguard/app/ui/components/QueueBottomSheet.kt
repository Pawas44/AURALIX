package com.videoguard.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.videoguard.app.data.ArtworkUrlHelper
import com.videoguard.app.model.VideoItem
import com.videoguard.app.service.PlaybackController
import kotlin.math.roundToInt

/**
 * Modal bottom sheet displaying the active playback queue.
 * Supports jumping to tracks, individual removal, drag-and-drop reordering
 * of upcoming items, and confirmed clearing of all upcoming songs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    currentTrack: VideoItem,
    isPlaying: Boolean,
    onTrackSelected: (VideoItem) -> Unit,
    onDismiss: () -> Unit
) {
    val liveQueue by PlaybackController.playbackQueue.collectAsState()
    val queue = remember(liveQueue, currentTrack.id) {
        if (liveQueue.isNotEmpty()) liveQueue else listOf(currentTrack)
    }

    val currentIdx = remember(queue, currentTrack.id) {
        queue.indexOfFirst { it.id == currentTrack.id }.coerceAtLeast(0)
    }
    val nowPlayingItem = queue.getOrNull(currentIdx) ?: currentTrack
    val upcomingItems = remember(queue, currentIdx) {
        if (currentIdx + 1 < queue.size) queue.subList(currentIdx + 1, queue.size) else emptyList()
    }

    var showClearConfirmDialog by remember { mutableStateOf(false) }

    // Drag-and-drop state mapped against upcoming items' indices in the backing queue
    var draggingQueueIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { 70.dp.toPx() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xF512131F),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.35f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .navigationBarsPadding()
        ) {
            // Header with Queue title + Clear Queue action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.QueueMusic,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Playback Queue",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (upcomingItems.isEmpty()) "No upcoming songs"
                            else "${upcomingItems.size} upcoming ${if (upcomingItems.size == 1) "song" else "songs"}",
                            color = Color(0xFF9E9EAF),
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (upcomingItems.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showClearConfirmDialog = true },
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color(0xFFFF5252).copy(alpha = 0.12f),
                                contentColor = Color(0xFFFF8A80)
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Clear Queue",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Clear Queue",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Queue",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(top = 6.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Now Playing section (clearly distinguished)
                item(key = "header_now_playing") {
                    Text(
                        text = "NOW PLAYING",
                        color = Color(0xFF38BDF8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }

                item(key = "now_playing_${nowPlayingItem.id}") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF1F2335),
                        border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF12131C))
                            ) {
                                AsyncImage(
                                    model = ArtworkUrlHelper.getHighResArtworkUrl(
                                        nowPlayingItem.thumbnailUrl,
                                        nowPlayingItem.id
                                    ),
                                    contentDescription = nowPlayingItem.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = nowPlayingItem.title,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = nowPlayingItem.artist.ifBlank { nowPlayingItem.channelName },
                                    color = Color(0xFFAEB4C8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF38BDF8).copy(alpha = 0.16f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (isPlaying) "Playing" else "Paused",
                                        color = Color(0xFF38BDF8),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Upcoming section header
                item(key = "header_upcoming") {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "NEXT IN QUEUE",
                            color = Color(0xFF9E9EAF),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        if (upcomingItems.size > 1) {
                            Text(
                                text = "Hold drag handle to reorder",
                                color = Color(0xFF7B7D92),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                if (upcomingItems.isEmpty()) {
                    item(key = "empty_queue_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp, horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.06f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QueueMusic,
                                    contentDescription = null,
                                    tint = Color(0xFF8E90A2),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Your queue is empty",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Upcoming songs have been cleared. Select another song, album, or playlist whenever you're ready.",
                                color = Color(0xFF8E90A2),
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = upcomingItems,
                        key = { index, item -> "${item.id}_$index" }
                    ) { upcomingPos, song ->
                        val backingIdx = currentIdx + 1 + upcomingPos
                        val isDragging = draggingQueueIndex == backingIdx
                        val elevation by animateDpAsState(
                            targetValue = if (isDragging) 10.dp else 0.dp,
                            label = "queueDragElevation"
                        )
                        val minUpcomingIdx = currentIdx + 1
                        val maxUpcomingIdx = queue.lastIndex

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isDragging) Color(0xFF282B42) else Color.White.copy(alpha = 0.04f),
                            border = if (isDragging) BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.5f)) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                }
                                .shadow(elevation, RoundedCornerShape(12.dp))
                                .clickable {
                                    onTrackSelected(song)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Queue order number
                                Text(
                                    text = "${upcomingPos + 1}",
                                    color = Color(0xFF8E90A2),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(24.dp)
                                )

                                // Drag handle for vertical reordering within upcoming items
                                Icon(
                                    imageVector = Icons.Default.DragHandle,
                                    contentDescription = "Reorder track",
                                    tint = if (isDragging) Color(0xFF38BDF8) else Color(0xFF7B7D92),
                                    modifier = Modifier
                                        .size(22.dp)
                                        .pointerInput(song.id, minUpcomingIdx, maxUpcomingIdx) {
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

                                Spacer(modifier = Modifier.width(8.dp))

                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF1A1B26))
                                ) {
                                    AsyncImage(
                                        model = ArtworkUrlHelper.getHighResArtworkUrl(song.thumbnailUrl, song.id),
                                        contentDescription = song.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = buildString {
                                            append(song.artist.ifBlank { song.channelName })
                                            if (song.duration.isNotBlank() && song.duration != "0:00") {
                                                append(" • ")
                                                append(song.duration)
                                            }
                                        },
                                        color = Color(0xFF8E90A2),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { PlaybackController.removeFromQueue(song.id) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove from queue",
                                        tint = Color(0xFF9E9EAF),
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

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            containerColor = Color(0xFF1B1C28),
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
                    text = "This removes upcoming songs from your queue while keeping the current song playing. Downloaded songs and playlists will remain untouched.",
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
}
