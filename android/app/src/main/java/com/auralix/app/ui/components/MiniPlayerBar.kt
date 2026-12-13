package com.auralix.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralix.app.cast.CastManager
import com.auralix.app.model.AppMode
import com.auralix.app.model.VideoItem

@Composable
fun MiniPlayerBar(
    video: VideoItem?,
    isPlaying: Boolean,
    currentMode: AppMode,
    onExpand: () -> Unit,
    onPlayPauseToggle: () -> Unit,
    onClose: () -> Unit,
    onNext: () -> Unit = { com.auralix.app.service.PlaybackController.nextTrack() },
    onCastClick: () -> Unit = {},
    contentAlpha: Float = 1f,
    thumbAlpha: Float = 1f,
    dismissFraction: Float = 0f,
    modifier: Modifier = Modifier
) {
    if (video == null) return

    val currentTime by com.auralix.app.service.PlaybackController.currentTimeSeconds.collectAsState()
    val duration by com.auralix.app.service.PlaybackController.durationSeconds.collectAsState()
    val sleepTimerRemaining by com.auralix.app.service.PlaybackController.sleepTimerRemainingSeconds.collectAsState()
    val isCastConnected by CastManager.isConnected.collectAsState()
    val progressFraction = remember(currentTime, duration) {
        if (duration > 0f) (currentTime / duration).coerceIn(0f, 1f) else 0f
    }

    val isMusic = currentMode == AppMode.YOUTUBE_MUSIC
    val surfaceAlpha = if (dismissFraction <= 0.01f) 1f else (1f - dismissFraction * 0.65f).coerceIn(0.35f, 1f)
    val charcoalSurface = Color(0xFF212121).copy(alpha = surfaceAlpha)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            .background(charcoalSurface)
            .clickable(onClick = onExpand)
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = Color.White.copy(alpha = 0.08f)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Album / Video Artwork on the left with rounded corners and double-tap like animation
            DoubleTapLikeArtwork(
                track = video,
                heartSize = 24.dp,
                followTapPosition = false,
                onSingleTap = onExpand,
                modifier = Modifier
                    .size(if (isMusic) 44.dp else 52.dp, if (isMusic) 44.dp else 34.dp)
                    .graphicsLayer { alpha = thumbAlpha }
                    .clip(RoundedCornerShape(6.dp))
            ) {
                SmoothArtworkImage(
                    imageUrl = com.auralix.app.data.ArtworkUrlHelper.getHighResArtworkUrl(video.thumbnailUrl, video.id),
                    contentDescription = video.title,
                    crossfadeDurationMs = 240,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Title & Artist
            val miniSubtitle = if (isMusic && video.artist.isNotEmpty()) video.artist else video.channelName
            AnimatedContent(
                targetState = Triple(video.id, video.title, miniSubtitle),
                transitionSpec = {
                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(140))
                },
                contentKey = { it.first },
                label = "miniPlayerMetadata",
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = contentAlpha }
            ) { (_, titleText, subtitleText) ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = titleText,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = subtitleText,
                            color = Color(0xFFAAAAAA),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (sleepTimerRemaining != null && sleepTimerRemaining!! > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bedtime,
                                    contentDescription = null,
                                    tint = Color(0xFFD1D5DB),
                                    modifier = Modifier.size(10.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = com.auralix.app.service.PlaybackController.formatSleepTimerRemaining(sleepTimerRemaining),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.graphicsLayer { alpha = contentAlpha },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Cast / Audio Output button
                IconButton(
                    onClick = onCastClick,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (isCastConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                        contentDescription = "Cast or Audio Output",
                        tint = if (isCastConnected) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(21.dp)
                    )
                }

                // Large Play / Pause button on the far right
                IconButton(
                    onClick = onPlayPauseToggle,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        // Thin progress indicator along the bottom edge
        LinearProgressIndicator(
            progress = { progressFraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.16f)
        )
    }
}
