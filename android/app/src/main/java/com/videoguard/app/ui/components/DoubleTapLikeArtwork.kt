package com.videoguard.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.videoguard.app.data.UserDataRepository
import com.videoguard.app.model.VideoItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Wraps any square or rectangular song artwork cover with:
 * - Double-tap gesture -> toggles Liked Songs state immediately + shows subtle heart burst animation
 * - Single-tap gesture -> executes normal playback/navigation once (never fires twice on double-tap)
 * - Optional long-press gesture -> opens track context menu
 */
@Composable
fun DoubleTapLikeArtwork(
    track: VideoItem,
    modifier: Modifier = Modifier,
    heartSize: Dp = 36.dp,
    onSingleTap: () -> Unit = {},
    onLongPress: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var showHeart by remember { mutableStateOf(false) }
    var burstLiked by remember { mutableStateOf(true) }
    val scale = remember { Animatable(0.4f) }

    Box(
        modifier = modifier.pointerInput(track.id) {
            detectTapGestures(
                onDoubleTap = {
                    val wasLiked = UserDataRepository.isLiked(track.id, track.title, track.artist)
                    UserDataRepository.toggleLiked(track)
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    burstLiked = !wasLiked
                    scope.launch {
                        showHeart = true
                        scale.snapTo(0.45f)
                        scale.animateTo(
                            targetValue = 1.15f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                        delay(420L)
                        showHeart = false
                    }
                },
                onTap = {
                    onSingleTap()
                },
                onLongPress = {
                    onLongPress?.invoke()
                }
            )
        }
    ) {
        content()

        AnimatedVisibility(
            visible = showHeart,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Icon(
                imageVector = if (burstLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = if (burstLiked) "Liked" else "Removed like",
                tint = if (burstLiked) Color(0xFF3EA6FF) else Color.White.copy(alpha = 0.88f),
                modifier = Modifier
                    .size(heartSize)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
            )
        }
    }
}
