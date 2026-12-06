package com.auralix.app.ui.components

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.auralix.app.data.UserDataRepository
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val HeartCrimsonStart = Color(0xFFFF1F5A)
private val HeartCrimsonMid = Color(0xFFFF336D)
private val HeartRoseEnd = Color(0xFFFF6B9D)

private val OvershootEasing = CubicBezierEasing(0.18f, 1.38f, 0.36f, 1.0f)
private val ParticleOutEasing = CubicBezierEasing(0.12f, 0.88f, 0.24f, 1.0f)

private data class ParticleSeed(
    val angleRad: Float,
    val distanceFactor: Float,
    val initialRotationDeg: Float,
    val rotationDeltaDeg: Float,
    val delayFraction: Float,
    val isHeartShape: Boolean,
    val sizeScale: Float,
    val color: Color
)

// Asymmetric organic distribution for 10 lightweight particles around the heart
private val LIKE_PARTICLE_SEEDS = listOf(
    ParticleSeed(0.32f, 1.04f, -18f, -24f, 0.00f, true, 0.145f, Color(0xFFFF2E63)),
    ParticleSeed(0.95f, 0.84f, 0f, 18f, 0.04f, false, 0.068f, Color(0xFFFF8FAB)),
    ParticleSeed(1.66f, 1.12f, 12f, 28f, 0.02f, true, 0.125f, Color(0xFFFF5C8A)),
    ParticleSeed(2.34f, 0.78f, 0f, -14f, 0.06f, false, 0.056f, Color(0xFFFFC2D1)),
    ParticleSeed(2.96f, 1.06f, -10f, -32f, 0.01f, true, 0.135f, Color(0xFFFF2E63)),
    ParticleSeed(3.68f, 0.90f, 0f, 22f, 0.05f, false, 0.064f, Color(0xFFFF758F)),
    ParticleSeed(4.24f, 1.10f, 16f, 20f, 0.02f, true, 0.140f, Color(0xFFFF4D79)),
    ParticleSeed(4.92f, 0.80f, 0f, -20f, 0.07f, false, 0.058f, Color(0xFFFFD6E0)),
    ParticleSeed(5.48f, 1.00f, -14f, 26f, 0.03f, true, 0.120f, Color(0xFFFF6B9D)),
    ParticleSeed(6.04f, 0.86f, 0f, -16f, 0.05f, false, 0.062f, Color(0xFFFFA6C1))
)

/**
 * Builds a symmetrical, plump normalized heart path fitting roughly in [-0.5, 0.5].
 */
private fun createNormalizedHeartPath(): Path = Path().apply {
    moveTo(0f, -0.20f)
    cubicTo(0.08f, -0.46f, 0.50f, -0.46f, 0.50f, -0.10f)
    cubicTo(0.50f, 0.14f, 0.22f, 0.30f, 0f, 0.46f)
    cubicTo(-0.22f, 0.30f, -0.50f, 0.14f, -0.50f, -0.10f)
    cubicTo(-0.50f, -0.46f, -0.08f, -0.46f, 0f, -0.20f)
    close()
}

/**
 * Upper-left subtle specular highlight arc giving the heart dimensional depth.
 */
private fun createSpecularArcPath(): Path = Path().apply {
    moveTo(-0.34f, -0.13f)
    cubicTo(-0.35f, -0.27f, -0.21f, -0.35f, -0.12f, -0.31f)
}

internal fun clampBurstCenter(
    tapOffset: Offset,
    containerSize: IntSize,
    heartSizePx: Float,
    followTapPosition: Boolean
): Offset {
    if (containerSize.width <= 0 || containerSize.height <= 0) return Offset.Zero
    val w = containerSize.width.toFloat()
    val h = containerSize.height.toFloat()
    if (!followTapPosition) {
        return Offset(w * 0.5f, h * 0.5f)
    }
    val marginX = (heartSizePx * 0.55f).coerceAtMost(w * 0.45f)
    val marginY = (heartSizePx * 0.55f).coerceAtMost(h * 0.45f)
    return Offset(
        x = tapOffset.x.coerceIn(marginX, (w - marginX).coerceAtLeast(marginX)),
        y = tapOffset.y.coerceIn(marginY, (h - marginY).coerceAtLeast(marginY))
    )
}

internal fun computeParticleAlpha(localProgress: Float): Float {
    if (localProgress <= 0f || localProgress >= 1f) return 0f
    return when {
        localProgress < 0.16f -> (localProgress / 0.16f).coerceIn(0f, 1f)
        localProgress < 0.52f -> 1f
        else -> (1f - (localProgress - 0.52f) / 0.48f).coerceIn(0f, 1f)
    }
}

private fun triggerLikeHaptic(view: View, haptics: HapticFeedback) {
    val performed = try {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    } catch (_: Exception) {
        false
    }
    if (!performed) {
        try {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } catch (_: Exception) {}
    }
}

/**
 * Wraps any square, circular, or rectangular artwork cover with Instagram Reels-quality double-tap like:
 * - Single tap -> executes existing playback/navigation callback cleanly without double firing
 * - Double tap -> idempotent like-only action (never unlikes an already-liked song) + 4-phase spring heart
 *   + glowing halo + asymmetric particle burst + one-shot light haptic on newly liked songs
 * - Optional long press -> opens track context menu
 */
@Composable
fun DoubleTapLikeArtwork(
    track: VideoItem,
    modifier: Modifier = Modifier,
    heartSize: Dp = 64.dp,
    followTapPosition: Boolean = false,
    onSingleTap: () -> Unit = {},
    onLongPress: (() -> Unit)? = null,
    onLikeAction: (VideoItem) -> Boolean = { UserDataRepository.likeTrack(it) },
    content: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val density = LocalDensity.current

    val latestTrack by rememberUpdatedState(track)
    val latestOnSingleTap by rememberUpdatedState(onSingleTap)
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    val latestOnLikeAction by rememberUpdatedState(onLikeAction)

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var burstCenter by remember { mutableStateOf(Offset.Zero) }
    var showOverlay by remember { mutableStateOf(false) }
    var tapParity by remember { mutableIntStateOf(0) }
    var activeBurstJob by remember { mutableStateOf<Job?>(null) }

    val heartScale = remember { Animatable(0f) }
    val heartAlpha = remember { Animatable(0f) }
    val heartTilt = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }
    val particleProgress = remember { Animatable(0f) }
    val ringProgress = remember { Animatable(0f) }

    // Pre-allocated drawing resources (zero per-frame allocations during 60/120fps rendering)
    val unitHeartPath = remember { createNormalizedHeartPath() }
    val specularArcPath = remember { createSpecularArcPath() }
    val heartFillBrush = remember {
        Brush.linearGradient(
            colors = listOf(HeartCrimsonStart, HeartCrimsonMid, HeartRoseEnd),
            start = Offset(-0.45f, -0.45f),
            end = Offset(0.45f, 0.45f)
        )
    }
    val softGlowBrush = remember {
        Brush.radialGradient(
            colors = listOf(
                Color(0x88FF2E63),
                Color(0x33FF5C8A),
                Color.Transparent
            ),
            center = Offset.Zero,
            radius = 0.85f
        )
    }

    // Cancel running burst cleanly if song switches or composable exits composition
    DisposableEffect(track.id) {
        onDispose {
            activeBurstJob?.cancel()
            activeBurstJob = null
            showOverlay = false
        }
    }

    val targetHeartPx = with(density) { heartSize.toPx() }

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val currentTrack = latestTrack
                        val newlyLiked = latestOnLikeAction(currentTrack)
                        if (newlyLiked) {
                            triggerLikeHaptic(view, haptics)
                        }

                        val minDim = minOf(containerSize.width, containerSize.height).toFloat()
                        val effectiveHeartPx = if (minDim > 0f) {
                            targetHeartPx.coerceIn(minDim * 0.24f, minDim * 0.56f)
                        } else {
                            targetHeartPx
                        }
                        burstCenter = clampBurstCenter(
                            tapOffset = tapOffset,
                            containerSize = containerSize,
                            heartSizePx = effectiveHeartPx,
                            followTapPosition = followTapPosition
                        )
                        val startTilt = if (tapParity % 2 == 0) -7.5f else 6.5f
                        tapParity++

                        activeBurstJob?.cancel()
                        activeBurstJob = scope.launch {
                            showOverlay = true
                            heartScale.snapTo(0.18f)
                            heartAlpha.snapTo(0f)
                            heartTilt.snapTo(startTilt)
                            glowAlpha.snapTo(0f)
                            particleProgress.snapTo(0f)
                            ringProgress.snapTo(0f)

                            // Coordinated Phase 1–3 launch (~770ms total duration)
                            coroutineScope {
                                launch {
                                    heartAlpha.animateTo(1f, tween(85, easing = FastOutLinearInEasing))
                                }
                                launch {
                                    glowAlpha.animateTo(0.95f, tween(130, easing = FastOutSlowInEasing))
                                }
                                launch {
                                    heartTilt.animateTo(
                                        0f,
                                        spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                                launch {
                                    ringProgress.animateTo(1f, tween(390, easing = ParticleOutEasing))
                                }
                                launch {
                                    particleProgress.animateTo(1f, tween(600, easing = ParticleOutEasing))
                                }
                                launch {
                                    // Phase 1: Instant small pop -> overshoot peak (~1.26x)
                                    heartScale.animateTo(
                                        targetValue = 1.26f,
                                        animationSpec = tween(165, easing = OvershootEasing)
                                    )
                                    // Phase 2: Bounce back slightly (~0.94x) -> organic spring settle (~1.0x)
                                    heartScale.animateTo(
                                        targetValue = 0.94f,
                                        animationSpec = tween(95, easing = FastOutSlowInEasing)
                                    )
                                    heartScale.animateTo(
                                        targetValue = 1.0f,
                                        animationSpec = spring(
                                            dampingRatio = 0.58f,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                    // Phase 3: Brief visual hold
                                    delay(180L)
                                    // Phase 4: Gentle scale-up while fading away smoothly
                                    coroutineScope {
                                        launch {
                                            heartScale.animateTo(1.16f, tween(210, easing = FastOutSlowInEasing))
                                        }
                                        launch {
                                            heartAlpha.animateTo(0f, tween(200, easing = FastOutLinearInEasing))
                                        }
                                        launch {
                                            glowAlpha.animateTo(0f, tween(180, easing = FastOutLinearInEasing))
                                        }
                                    }
                                }
                            }
                            showOverlay = false
                        }
                    },
                    onTap = {
                        latestOnSingleTap()
                    },
                    onLongPress = {
                        latestOnLongPress?.invoke()
                    }
                )
            }
    ) {
        content()

        if (showOverlay) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) {
                val minDim = minOf(size.width, size.height)
                if (minDim <= 0f) return@Canvas
                val baseHeartPx = targetHeartPx.coerceIn(minDim * 0.24f, minDim * 0.56f)
                val center = if (burstCenter == Offset.Zero) {
                    Offset(size.width * 0.5f, size.height * 0.5f)
                } else {
                    burstCenter
                }

                // 1. Expanding subtle shockwave ring
                val ringT = ringProgress.value
                if (ringT in 0.01f..0.99f) {
                    val ringScale = baseHeartPx * (0.48f + ringT * 0.62f)
                    val ringAlpha = (1f - ringT) * 0.45f
                    drawCircle(
                        color = Color(0xFFFF5C8A).copy(alpha = ringAlpha),
                        radius = ringScale,
                        center = center,
                        style = Stroke(width = (baseHeartPx * 0.032f).coerceAtLeast(1.5f))
                    )
                }

                // 2. Asymmetric outward particle burst (mini hearts + glowing sparks)
                val pT = particleProgress.value
                if (pT > 0.005f && pT < 0.995f) {
                    val maxTravel = baseHeartPx * 0.96f
                    for (i in LIKE_PARTICLE_SEEDS.indices) {
                        val seed = LIKE_PARTICLE_SEEDS[i]
                        val localT = ((pT - seed.delayFraction) / (1f - seed.delayFraction)).coerceIn(0f, 1f)
                        val pAlpha = computeParticleAlpha(localT)
                        if (pAlpha <= 0.01f) continue

                        val radius = maxTravel * seed.distanceFactor * (0.28f + 0.72f * localT)
                        val px = center.x + cos(seed.angleRad) * radius
                        val py = center.y + sin(seed.angleRad) * radius
                        val shrinkScale = (1f - localT * 0.35f).coerceAtLeast(0.55f)
                        val pSize = baseHeartPx * seed.sizeScale * shrinkScale

                        if (seed.isHeartShape) {
                            val rot = seed.initialRotationDeg + seed.rotationDeltaDeg * localT
                            withTransform({
                                translate(left = px, top = py)
                                rotate(degrees = rot, pivot = Offset.Zero)
                                scale(scaleX = pSize, scaleY = pSize, pivot = Offset.Zero)
                            }) {
                                drawPath(
                                    path = unitHeartPath,
                                    color = seed.color.copy(alpha = pAlpha * 0.92f)
                                )
                            }
                        } else {
                            drawCircle(
                                color = seed.color.copy(alpha = pAlpha * 0.85f),
                                radius = pSize,
                                center = Offset(px, py)
                            )
                        }
                    }
                }

                // 3. Soft ambient radial halo + drop shadow + gradient hero heart + specular sheen
                val hAlpha = heartAlpha.value.coerceIn(0f, 1f)
                val hScale = heartScale.value.coerceAtLeast(0.01f)
                if (hAlpha > 0.005f) {
                    val drawnSize = baseHeartPx * hScale
                    val gAlpha = glowAlpha.value.coerceIn(0f, 1f)
                    if (gAlpha > 0.01f) {
                        withTransform({
                            translate(left = center.x, top = center.y)
                            scale(scaleX = drawnSize * 1.15f, scaleY = drawnSize * 1.15f, pivot = Offset.Zero)
                        }) {
                            drawCircle(
                                brush = softGlowBrush,
                                radius = 0.85f,
                                center = Offset.Zero,
                                alpha = gAlpha * 0.75f
                            )
                        }
                    }

                    withTransform({
                        translate(left = center.x, top = center.y)
                        rotate(degrees = heartTilt.value, pivot = Offset.Zero)
                        scale(scaleX = drawnSize, scaleY = drawnSize, pivot = Offset.Zero)
                    }) {
                        // Soft subtle depth shadow
                        withTransform({
                            translate(left = 0f, top = 0.03f)
                            scale(scaleX = 1.03f, scaleY = 1.03f, pivot = Offset.Zero)
                        }) {
                            drawPath(
                                path = unitHeartPath,
                                color = Color.Black.copy(alpha = 0.28f * hAlpha)
                            )
                        }

                        // Vibrant gradient heart body
                        drawPath(
                            path = unitHeartPath,
                            brush = heartFillBrush,
                            alpha = hAlpha
                        )

                        // Delicate upper-left gloss highlight for depth
                        drawPath(
                            path = specularArcPath,
                            color = Color.White.copy(alpha = 0.34f * hAlpha),
                            style = Stroke(width = 0.055f, cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Synchronized heart icon button for player controls with smooth color transition and spring pop when liked.
 */
@Composable
fun AnimatedLikeButton(
    isLiked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 22.dp,
    likedTint: Color = Color(0xFFFF2E63),
    unlikedTint: Color = Color.White
) {
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val tint by animateColorAsState(
        targetValue = if (isLiked) likedTint else unlikedTint,
        animationSpec = tween(220),
        label = "like_button_tint"
    )
    val scale = remember { Animatable(1f) }
    var previousLiked by remember { mutableStateOf(isLiked) }

    LaunchedEffect(isLiked) {
        if (isLiked && !previousLiked) {
            scale.snapTo(0.74f)
            scale.animateTo(
                targetValue = 1.32f,
                animationSpec = tween(130, easing = OvershootEasing)
            )
            scale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        } else if (!isLiked && previousLiked) {
            scale.snapTo(0.86f)
            scale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)
            )
        }
        previousLiked = isLiked
    }

    IconButton(
        onClick = {
            if (!isLiked) {
                triggerLikeHaptic(view, haptics)
            }
            onClick()
        },
        modifier = modifier
    ) {
        Icon(
            imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isLiked) "Liked" else "Like",
            tint = tint,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
        )
    }
}
