package com.auralix.app.ui.components

import android.content.Intent
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.auralix.app.data.AlbumDataRepository
import com.auralix.app.data.ArtworkUrlHelper
import com.auralix.app.data.UserDataRepository
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.service.PlaybackController
import kotlinx.coroutines.launch

/**
 * Reusable Long-Press / Context Action Sheet for any music track.
 * Supports Play, Play Next, Add to Queue, Play Similar Music, Like,
 * Download, Share, and View Album.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongContextMenuSheet(
    track: VideoItem,
    contextQueue: List<VideoItem> = emptyList(),
    onPlay: ((VideoItem, List<VideoItem>) -> Unit)? = null,
    onAlbumClick: ((UserPlaylist) -> Unit)? = null,
    onArtistClick: ((VideoItem) -> Unit)? = null,
    onAddToPlaylist: ((VideoItem) -> Unit)? = null,
    onRemoveFromQueue: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val playlists by UserDataRepository.playlists.collectAsState()
    val offlineTracks by UserDataRepository.offlineTracks.collectAsState()
    val isLiked = remember(playlists, track.id, track.title) {
        UserDataRepository.isLiked(track.id, track.title, track.artist)
    }
    val isDownloaded = remember(offlineTracks, track.id) {
        offlineTracks.any { it.id == track.id }
    }

    var isResolvingAlbum by remember { mutableStateOf(false) }
    var unavailableAlbumTrack by remember { mutableStateOf<VideoItem?>(null) }

    val artistName = track.artist.ifBlank { track.channelName }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xF512131F),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.35f)) },
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Song preview header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(artistName)
                            if (track.album.isNotBlank() && !track.album.equals("Single", true)) {
                                append(" • ")
                                append(track.album)
                            }
                        },
                        color = Color(0xFF9E9EAF),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(bottom = 6.dp))

            ContextActionRow(
                icon = Icons.Default.PlayArrow,
                tint = Color.White,
                title = "Play",
                subtitle = "Play this song now",
                onClick = {
                    val queueToUse = contextQueue.ifEmpty { listOf(track) }
                    if (onPlay != null) {
                        onPlay(track, queueToUse)
                    } else {
                        PlaybackController.playTrack(track, queueToUse)
                    }
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = Icons.Default.PlaylistPlay,
                tint = Color(0xFF38BDF8),
                title = "Play Next",
                subtitle = "Queue right after the current song",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    PlaybackController.playNext(track)
                    Toast.makeText(context, "Playing '${track.title}' next", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = Icons.Default.QueueMusic,
                tint = Color(0xFFA78BFA),
                title = "Add to Queue",
                subtitle = "Append to the end of your queue",
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    PlaybackController.addToQueue(track)
                    Toast.makeText(context, "Added '${track.title}' to queue", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = Icons.Default.Radio,
                tint = Color(0xFF34D399),
                title = "Play Similar Music",
                subtitle = "Start radio based on this song",
                onClick = {
                    PlaybackController.playSimilarMusic(track)
                    Toast.makeText(context, "Starting radio for '${track.title}'", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                tint = if (isLiked) Color(0xFFFF4B4B) else Color.White,
                title = if (isLiked) "Liked (Remove Like)" else "Like",
                subtitle = if (isLiked) "Remove from Liked Songs" else "Save to Liked Songs",
                onClick = {
                    UserDataRepository.toggleLiked(track)
                    Toast.makeText(
                        context,
                        if (isLiked) "Removed from Liked Songs" else "Added to Liked Songs",
                        Toast.LENGTH_SHORT
                    ).show()
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = if (isDownloaded) Icons.Filled.CheckCircle else Icons.Default.Download,
                tint = if (isDownloaded) Color(0xFF1DB954) else Color.White,
                title = if (isDownloaded) "Downloaded" else "Download",
                subtitle = if (isDownloaded) "Saved for offline playback" else "Download for offline listening",
                onClick = {
                    if (!isDownloaded) {
                        UserDataRepository.startDownload(context, track)
                        Toast.makeText(context, "Downloading '${track.title}'...", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Already downloaded", Toast.LENGTH_SHORT).show()
                    }
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = Icons.Default.Share,
                tint = Color.White,
                title = "Share",
                subtitle = "Share song link",
                onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, track.title)
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Listen to ${track.title} by $artistName on AURALIX: https://youtu.be/${track.id}"
                        )
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share Song"))
                    onDismiss()
                }
            )

            ContextActionRow(
                icon = Icons.Default.Album,
                tint = Color(0xFFFBBF24),
                title = "View Album",
                subtitle = when {
                    track.album.equals("Single", ignoreCase = true) -> "Look up album or single info"
                    track.album.isNotBlank() && !track.album.equals("Unknown", true) -> track.album
                    else -> "Open album & tracklist"
                },
                onClick = {
                    isResolvingAlbum = true
                    scope.launch {
                        val resolved = AlbumDataRepository.resolveAlbumForTrack(track)
                        isResolvingAlbum = false
                        if (resolved != null && onAlbumClick != null) {
                            onDismiss()
                            onAlbumClick(AlbumDataRepository.toUserPlaylist(resolved))
                        } else if (resolved != null) {
                            Toast.makeText(context, "Album: ${resolved.title} (${resolved.artist})", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        } else {
                            unavailableAlbumTrack = track
                        }
                    }
                }
            )

            ContextActionRow(
                icon = Icons.Default.Person,
                tint = Color(0xFF38BDF8),
                title = "View Artist",
                subtitle = artistName.ifBlank { "Explore artist tracks" },
                onClick = {
                    if (onArtistClick != null) {
                        onDismiss()
                        onArtistClick(track)
                    } else {
                        PlaybackController.playSimilarMusic(track)
                        Toast.makeText(context, "Playing tracks from $artistName", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
            )

            if (onRemoveFromQueue != null) {
                ContextActionRow(
                    icon = Icons.Default.Close,
                    tint = Color(0xFFFF8A80),
                    title = "Remove from Queue",
                    subtitle = "Remove this song from upcoming queue",
                    onClick = {
                        onRemoveFromQueue()
                        Toast.makeText(context, "Removed '${track.title}' from queue", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                )
            }

            if (onAddToPlaylist != null) {
                ContextActionRow(
                    icon = Icons.Default.PlaylistAdd,
                    tint = Color.White,
                    title = "Add to Playlist",
                    subtitle = "Save to one of your playlists",
                    onClick = {
                        onDismiss()
                        onAddToPlaylist(track)
                    }
                )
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
                            model = ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id),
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
        val relArtist = relTrack.originalArtist.ifBlank { relTrack.artist }.ifBlank { relTrack.channelName }
        val isSingle = relTrack.album.trim().equals("Single", ignoreCase = true)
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Track: ${relTrack.title}",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (relArtist.isNotBlank()) {
                        Text(
                            text = "Artist: $relArtist",
                            color = Color(0xFFAEB4C8),
                            fontSize = 13.sp
                        )
                    }
                    Text(
                        text = if (isSingle) {
                            "Listed as a standalone single without a separate multi-track album."
                        } else {
                            "Album information is unavailable for this track."
                        },
                        color = Color(0xFF9E9EAF),
                        fontSize = 13.sp
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        unavailableAlbumTrack = null
                        onDismiss()
                    }
                ) {
                    Text("Close", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun ContextActionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = Color(0xFF8E90A2),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
