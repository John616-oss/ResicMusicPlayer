package com.resic.music.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ArtworkPalette(
    val primary: Color,
    val secondary: Color,
    val vibrantAccent: Color = Color(0xFF8B5CF6),
    val vibrantHighlight: Color = Color(0xFFA78BFA),
    val onAccent: Color = Color.White
)

object ArtworkColorExtractor {
    private val fallbackPalettes = listOf(
        ArtworkPalette(Color(0xFF3E1C2A), Color(0xFF1B1120), Color(0xFFE11D74), Color(0xFFFB71A8), Color.White),
        ArtworkPalette(Color(0xFF2F1D32), Color(0xFF131122), Color(0xFF8B5CF6), Color(0xFFC4B5FD), Color.White),
        ArtworkPalette(Color(0xFF442029), Color(0xFF1D1418), Color(0xFFF97316), Color(0xFFFDBA74), Color(0xFF09090B)),
        ArtworkPalette(Color(0xFF2A2139), Color(0xFF11131E), Color(0xFF0EA5E9), Color(0xFF7DD3FC), Color(0xFF09090B)),
        ArtworkPalette(Color(0xFF3A1E24), Color(0xFF1A1116), Color(0xFF10B981), Color(0xFF6EE7B7), Color(0xFF09090B))
    )

    fun fallbackFor(seed: String): ArtworkPalette {
        val idx = abs(seed.hashCode()) % fallbackPalettes.size
        return fallbackPalettes[idx]
    }

    suspend fun extract(
        context: Context,
        artworkUri: String?,
        seed: String
    ): ArtworkPalette = withContext(Dispatchers.IO) {
        val fallback = fallbackFor(seed)
        if (artworkUri.isNullOrBlank()) return@withContext fallback

        val bitmap = runCatching {
            val request = ImageRequest.Builder(context)
                .data(artworkUri)
                .size(32)
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(request)
            ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
        }.getOrNull() ?: return@withContext fallback

        extractFromBitmap(bitmap) ?: fallback
    }

    private fun extractFromBitmap(bitmap: Bitmap): ArtworkPalette? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null

        var bestScore = -1f
        var domR = 62f
        var domG = 28f
        var domB = 42f
        var sumR = 0f
        var sumG = 0f
        var sumB = 0f
        var count = 0

        val stepX = (w / 12).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = (pixel ushr 24) and 0xFF
                if (alpha >= 128) {
                    val r = ((pixel ushr 16) and 0xFF).toFloat()
                    val g = ((pixel ushr 8) and 0xFF).toFloat()
                    val b = (pixel and 0xFF).toFloat()
                    sumR += r
                    sumG += g
                    sumB += b
                    count++

                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val chroma = maxC - minC
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val lumWeight = if (lum in 28f..225f) 1.0f else 0.25f
                    val score = (chroma + 24f) * lumWeight
                    if (score > bestScore) {
                        bestScore = score
                        domR = r
                        domG = g
                        domB = b
                    }
                }
                x += stepX
            }
            y += stepY
        }

        if (count == 0) return null
        val avgR = sumR / count
        val avgG = sumG / count
        val avgB = sumB / count

        val (vibrantAccent, vibrantHighlight, onAccent) = computeContrastSafeAccent(domR, domG, domB)

        return ArtworkPalette(
            primary = darkenForAmoled(domR, domG, domB, 0.44f),
            secondary = darkenForAmoled(avgR, avgG, avgB, 0.22f),
            vibrantAccent = vibrantAccent,
            vibrantHighlight = vibrantHighlight,
            onAccent = onAccent
        )
    }

    private fun computeContrastSafeAccent(r: Float, g: Float, b: Float): Triple<Color, Color, Color> {
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV(
            r.toInt().coerceIn(0, 255),
            g.toInt().coerceIn(0, 255),
            b.toInt().coerceIn(0, 255),
            hsv
        )
        val hue = hsv[0]
        val sat = if (hsv[1] < 0.14f) 0.25f else hsv[1].coerceIn(0.58f, 0.90f)
        val valAccent = hsv[2].coerceIn(0.62f, 0.92f)
        val valHighlight = (valAccent + 0.14f).coerceAtMost(1.0f)

        val accentInt = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, valAccent))
        val hiInt = android.graphics.Color.HSVToColor(floatArrayOf(hue, (sat * 0.85f).coerceIn(0.2f, 0.9f), valHighlight))

        val accentColor = Color(accentInt)
        val hiColor = Color(hiInt)

        val lum = relativeLuminance(accentColor.red, accentColor.green, accentColor.blue)
        val onAccent = if (lum > 0.34) Color(0xFF09090B) else Color.White
        return Triple(accentColor, hiColor, onAccent)
    }

    private fun relativeLuminance(r: Float, g: Float, b: Float): Double {
        fun lin(c: Float): Double {
            val d = c.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    private fun darkenForAmoled(r: Float, g: Float, b: Float, factor: Float): Color {
        val mr = ((r * factor + 28f * (1f - factor)) / 255f).coerceIn(0f, 1f)
        val mg = ((g * factor + 14f * (1f - factor)) / 255f).coerceIn(0f, 1f)
        val mb = ((b * factor + 22f * (1f - factor)) / 255f).coerceIn(0f, 1f)
        return Color(red = mr, green = mg, blue = mb, alpha = 1f)
    }
}
