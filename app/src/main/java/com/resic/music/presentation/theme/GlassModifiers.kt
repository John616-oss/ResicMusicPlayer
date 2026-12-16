package com.resic.music.presentation.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

fun Modifier.glassPanel(
    shape: Shape = RoundedCornerShape(24.dp),
    alpha: Float = 0.06f,
    borderAlpha: Float = 0.10f
): Modifier = this
    .clip(shape)
    .background(Color(0xCC09090B))
    .background(
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = (alpha + 0.02f).coerceAtMost(0.20f)),
                Color.White.copy(alpha = alpha.coerceAtLeast(0.02f))
            )
        )
    )
    .border(1.dp, Color.White.copy(alpha = borderAlpha), shape)

@Composable
fun Modifier.adaptiveGlassCard(
    shape: Shape = RoundedCornerShape(24.dp),
    borderColor: Color = Color.White.copy(alpha = 0.10f),
    elevated: Boolean = false
): Modifier {
    val resolvedShape = if (shape == CircleShape) CircleShape else ReSicThemeTokens.shapes.cardShape
    val intensity = ReSicThemeTokens.glassIntensity.coerceIn(0.2f, 1.0f)
    val baseAlpha = if (elevated) {
        0.05f + intensity * 0.06f
    } else {
        0.028f + intensity * 0.055f
    }
    return this.glassPanel(shape = resolvedShape, alpha = baseAlpha, borderAlpha = 0.10f)
        .border(1.dp, borderColor, resolvedShape)
}
