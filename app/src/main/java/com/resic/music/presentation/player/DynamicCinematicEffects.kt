package com.resic.music.presentation.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.resic.music.domain.model.NowPlayingLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class SakuraSeed(
    val xFraction: Float,
    val phase: Float,
    val speed: Float,
    val sizeDp: Float,
    val driftFraction: Float
)

private val SAKURA_SEEDS = listOf(
    SakuraSeed(0.10f, 0.05f, 1.0f, 9f, 0.08f),
    SakuraSeed(0.24f, 0.38f, 0.82f, 7f, 0.06f),
    SakuraSeed(0.41f, 0.68f, 1.12f, 10f, 0.09f),
    SakuraSeed(0.57f, 0.21f, 0.78f, 7.5f, 0.05f),
    SakuraSeed(0.73f, 0.54f, 0.96f, 9.5f, 0.08f),
    SakuraSeed(0.88f, 0.83f, 0.88f, 8f, 0.07f),
    SakuraSeed(0.95f, 0.14f, 1.05f, 7f, 0.06f)
)

private val CITY_SILHOUETTE = listOf(
    Triple(0.00f, 0.08f, 0.28f),
    Triple(0.07f, 0.07f, 0.44f),
    Triple(0.13f, 0.09f, 0.34f),
    Triple(0.21f, 0.07f, 0.54f),
    Triple(0.27f, 0.10f, 0.39f),
    Triple(0.36f, 0.08f, 0.49f),
    Triple(0.43f, 0.11f, 0.32f),
    Triple(0.53f, 0.07f, 0.58f),
    Triple(0.59f, 0.10f, 0.41f),
    Triple(0.68f, 0.09f, 0.50f),
    Triple(0.76f, 0.10f, 0.36f),
    Triple(0.85f, 0.08f, 0.46f),
    Triple(0.92f, 0.09f, 0.30f)
)

@Composable
fun CinematicDynamicBackdrop(
    artworkUri: String?,
    primaryColor: Color,
    secondaryColor: Color,
    layout: NowPlayingLayout,
    dynamicArtworkBackground: Boolean,
    animationsEnabled: Boolean
) {
    val hasArtwork = !artworkUri.isNullOrBlank()
    val isFullDynamic = layout == NowPlayingLayout.FULLSCREEN
    val isMinimal = layout == NowPlayingLayout.MINIMAL
    val showCinematicAtmosphere = !isMinimal && (isFullDynamic || !hasArtwork)

    val transition = rememberInfiniteTransition(label = "cinematicAtmosphere")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sakuraProgress"
    )
    val moonPulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "moonPulse"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Deep Midnight / Matte Gradient depending on active Now Playing mode
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = when (layout) {
                            NowPlayingLayout.MINIMAL -> listOf(
                                Color(0xFF0A0A0D),
                                Color(0xFF060608),
                                Color(0xFF020203)
                            )
                            NowPlayingLayout.CASSETTE -> listOf(
                                primaryColor.copy(alpha = 0.45f),
                                Color(0xFF140D12),
                                Color(0xFF060407)
                            )
                            NowPlayingLayout.VINYL -> listOf(
                                primaryColor.copy(alpha = 0.55f),
                                Color(0xFF10061B),
                                Color(0xFF040208)
                            )
                            else -> listOf(
                                primaryColor,
                                Color(0xFF1A082A),
                                secondaryColor,
                                Color(0xFF05020A)
                            )
                        }
                    )
                )
        )

        // Dynamic Blurred Album Artwork Inspiration Layer
        if (!isMinimal && (dynamicArtworkBackground || isFullDynamic) && hasArtwork) {
            AsyncImage(
                model = artworkUri,
                contentDescription = "",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(if (isFullDynamic) 38.dp else 54.dp)
                    .alpha(
                        when (layout) {
                            NowPlayingLayout.FULLSCREEN -> 0.42f
                            NowPlayingLayout.VINYL -> 0.16f
                            NowPlayingLayout.CASSETTE -> 0.18f
                            NowPlayingLayout.CLASSIC -> 0.26f
                            NowPlayingLayout.MINIMAL -> 0f
                        }
                    )
            )
        }

        // Atmospheric Glowing Pink Moon, Nighttime Cityscape, Horizon Reflections & Floating Sakura
        if (showCinematicAtmosphere) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val pulse = if (animationsEnabled) moonPulse else 1f

                // Glowing Pink Moon
                val moonCenter = Offset(w * 0.76f, h * 0.19f)
                val moonRadius = w * 0.25f * pulse
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFD6EC).copy(alpha = if (hasArtwork) 0.42f else 0.78f),
                            Color(0xFFFF4FA3).copy(alpha = if (hasArtwork) 0.28f else 0.46f),
                            Color(0xFFD9268C).copy(alpha = 0.12f),
                            Color.Transparent
                        ),
                        center = moonCenter,
                        radius = moonRadius * 1.45f
                    ),
                    radius = moonRadius * 1.45f,
                    center = moonCenter
                )

                // Twinkling Night Particles
                val starPoints = listOf(
                    Offset(w * 0.14f, h * 0.10f),
                    Offset(w * 0.34f, h * 0.14f),
                    Offset(w * 0.56f, h * 0.08f),
                    Offset(w * 0.22f, h * 0.26f),
                    Offset(w * 0.87f, h * 0.29f),
                    Offset(w * 0.46f, h * 0.23f)
                )
                starPoints.forEachIndexed { idx, pt ->
                    val twinkle = if (animationsEnabled) {
                        0.35f + 0.45f * ((sin((progress * 2f * PI + idx).toDouble()).toFloat() + 1f) * 0.5f)
                    } else 0.55f
                    drawCircle(
                        color = Color(0xFFFFD6EC).copy(alpha = twinkle),
                        radius = if (idx % 2 == 0) 2.6f else 1.8f,
                        center = pt
                    )
                }

                // Nighttime Cityscape Silhouettes + Horizon Glow
                val skylineBaseY = h * 0.72f
                val maxBuildingH = h * 0.24f
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFFFF2E93).copy(alpha = 0.18f),
                            Color(0xFF08020E).copy(alpha = 0.90f)
                        ),
                        startY = skylineBaseY - maxBuildingH,
                        endY = h
                    ),
                    topLeft = Offset(0f, skylineBaseY - maxBuildingH),
                    size = Size(w, h - (skylineBaseY - maxBuildingH))
                )

                CITY_SILHOUETTE.forEachIndexed { idx, (xFrac, wFrac, hFrac) ->
                    val bx = w * xFrac
                    val bw = w * wFrac
                    val bh = maxBuildingH * hFrac
                    val by = skylineBaseY - bh
                    drawRect(
                        color = Color(0xFF0E051B).copy(alpha = 0.82f),
                        topLeft = Offset(bx, by),
                        size = Size(bw + 2f, bh + h * 0.08f)
                    )
                    if (idx % 2 == 0) {
                        drawRect(
                            color = Color(0xFFFF79C6).copy(alpha = 0.32f),
                            topLeft = Offset(bx + bw * 0.25f, by + bh * 0.20f),
                            size = Size(4f, 6f)
                        )
                        drawRect(
                            color = Color(0xFFE879F9).copy(alpha = 0.26f),
                            topLeft = Offset(bx + bw * 0.62f, by + bh * 0.42f),
                            size = Size(4f, 6f)
                        )
                    }
                }

                // Subtle Neon Horizon Line Reflection
                drawRect(
                    color = Color(0xFFFF4FA3).copy(alpha = 0.28f),
                    topLeft = Offset(0f, skylineBaseY),
                    size = Size(w, 2f)
                )

                // Floating Sakura Petals
                if (animationsEnabled) {
                    SAKURA_SEEDS.forEach { seed ->
                        val t = (progress * seed.speed + seed.phase) % 1f
                        val py = -30f + t * (h + 60f)
                        val sway = sin((t * 4f * PI).toDouble()).toFloat() * w * seed.driftFraction
                        val px = (w * seed.xFraction + sway).coerceIn(0f, w)
                        val alpha = when {
                            t < 0.1f -> t * 7f
                            t > 0.85f -> (1f - t) * 4.5f
                            else -> 0.72f
                        }.coerceIn(0f, 0.8f)

                        val petalW = seed.sizeDp.dp.toPx()
                        val petalH = petalW * 0.68f
                        rotate(degrees = t * 300f, pivot = Offset(px, py)) {
                            val petalPath = Path().apply {
                                moveTo(px, py - petalH * 0.5f)
                                cubicTo(
                                    px + petalW * 0.6f, py - petalH * 0.4f,
                                    px + petalW * 0.5f, py + petalH * 0.5f,
                                    px, py + petalH * 0.5f
                                )
                                cubicTo(
                                    px - petalW * 0.5f, py + petalH * 0.4f,
                                    px - petalW * 0.6f, py - petalH * 0.4f,
                                    px, py - petalH * 0.5f
                                )
                                close()
                            }
                            drawPath(
                                path = petalPath,
                                color = Color(0xFFFF9AD5).copy(alpha = alpha)
                            )
                        }
                    }
                }
            }
        }

        // Readability Gradient Overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF06020C).copy(alpha = 0.48f),
                            Color(0xFF080310).copy(alpha = 0.58f),
                            Color(0xFF030107).copy(alpha = 0.94f)
                        )
                    )
                )
        )
    }
}

@Composable
fun AudioReactiveVisualizer(
    isPlaying: Boolean,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val barCount = 14
    val transition = rememberInfiniteTransition(label = "audioVisualizer")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "visualizerPhase"
    )

    Row(
        modifier = modifier.height(20.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        for (idx in 0 until barCount) {
            val fraction = if (isPlaying && animationsEnabled) {
                val wave = 0.46f +
                    0.34f * sin((phase + idx * 0.68f).toDouble()).toFloat() +
                    0.18f * cos((phase * 1.7f - idx * 0.45f).toDouble()).toFloat()
                wave.coerceIn(0.18f, 1f)
            } else if (isPlaying) {
                0.55f
            } else {
                0.18f
            }

            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height((18f * fraction).dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.verticalGradient(
                            if (idx % 2 == 0) {
                                listOf(Color(0xFFFF79C6), Color(0xFFFF2E93))
                            } else {
                                listOf(Color(0xFFF5D0FE), Color(0xFFE879F9))
                            }
                        )
                    )
            )
        }
    }
}
