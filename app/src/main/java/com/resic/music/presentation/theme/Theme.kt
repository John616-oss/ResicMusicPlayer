package com.resic.music.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resic.music.domain.model.AccentTheme
import com.resic.music.domain.model.AppFontStyle
import com.resic.music.domain.model.AppSettings
import com.resic.music.domain.model.CornerShapeStyle
import com.resic.music.utils.ArtworkPalette

val PureBlack = Color(0xFF000000)
val CharcoalSurface = Color(0xFF09090B)
val ZincCardSurface = Color(0xD909090B)
val SoftGrayText = Color(0xFFA1A1AA)
val MutedText = Color(0xFF71717A)
val VioletAccent = Color(0xFFA78BFA)
val BlueAccent = Color(0xFF38BDF8)
val SilverAccent = Color(0xFFE4E4E7)

@Immutable
data class AccentTokens(
    val solidBg: Color,
    val solidOnBg: Color,
    val highlight: Color,
    val softBg: Color,
    val softBorder: Color
)

@Immutable
data class ReSicShapeTokens(
    val cardCornerDp: Dp,
    val artworkCornerDp: Dp,
    val controlCornerDp: Dp
) {
    val cardShape: Shape get() = RoundedCornerShape(cardCornerDp)
    val artworkShape: Shape get() = RoundedCornerShape(artworkCornerDp)
    val controlShape: Shape get() = RoundedCornerShape(controlCornerDp)
}

fun shapeTokensFor(style: CornerShapeStyle): ReSicShapeTokens = when (style) {
    CornerShapeStyle.SHARP -> ReSicShapeTokens(cardCornerDp = 6.dp, artworkCornerDp = 4.dp, controlCornerDp = 6.dp)
    CornerShapeStyle.BALANCED -> ReSicShapeTokens(cardCornerDp = 14.dp, artworkCornerDp = 10.dp, controlCornerDp = 10.dp)
    CornerShapeStyle.ROUNDED -> ReSicShapeTokens(cardCornerDp = 20.dp, artworkCornerDp = 14.dp, controlCornerDp = 12.dp)
    CornerShapeStyle.ULTRA -> ReSicShapeTokens(cardCornerDp = 28.dp, artworkCornerDp = 20.dp, controlCornerDp = 20.dp)
}

fun accentTokensFor(theme: AccentTheme, adaptivePalette: ArtworkPalette? = null): AccentTokens = when (theme) {
    AccentTheme.ADAPTIVE -> {
        val solid = adaptivePalette?.vibrantAccent ?: Color(0xFF8B5CF6)
        val highlight = adaptivePalette?.vibrantHighlight ?: Color(0xFFA78BFA)
        val onBg = adaptivePalette?.onAccent ?: Color.White
        AccentTokens(
            solidBg = solid,
            solidOnBg = onBg,
            highlight = highlight,
            softBg = solid.copy(alpha = 0.16f),
            softBorder = highlight.copy(alpha = 0.42f)
        )
    }
    AccentTheme.BLUE -> AccentTokens(
        solidBg = Color(0xFF0EA5E9),
        solidOnBg = Color(0xFF020617),
        highlight = Color(0xFF38BDF8),
        softBg = Color(0x260EA5E9),
        softBorder = Color(0x6638BDF8)
    )
    AccentTheme.SILVER -> AccentTokens(
        solidBg = Color(0xFFF4F4F5),
        solidOnBg = Color(0xFF09090B),
        highlight = Color(0xFFE4E4E7),
        softBg = Color(0x26E4E4E7),
        softBorder = Color(0x66D4D4D8)
    )
    AccentTheme.VIOLET -> AccentTokens(
        solidBg = Color(0xFF8B5CF6),
        solidOnBg = Color.White,
        highlight = Color(0xFFA78BFA),
        softBg = Color(0x268B5CF6),
        softBorder = Color(0x66A78BFA)
    )
}

val LocalAccentTokens = staticCompositionLocalOf { accentTokensFor(AccentTheme.VIOLET) }
val LocalGlassIntensity = staticCompositionLocalOf { 0.68f }
val LocalAccentTheme = staticCompositionLocalOf { AccentTheme.VIOLET }
val LocalShapeTokens = staticCompositionLocalOf { shapeTokensFor(CornerShapeStyle.ROUNDED) }
val LocalFontStyle = staticCompositionLocalOf { AppFontStyle.MODERN }

object ReSicThemeTokens {
    val accent: AccentTokens
        @Composable get() = LocalAccentTokens.current

    val glassIntensity: Float
        @Composable get() = LocalGlassIntensity.current

    val accentTheme: AccentTheme
        @Composable get() = LocalAccentTheme.current

    val shapes: ReSicShapeTokens
        @Composable get() = LocalShapeTokens.current

    val fontStyle: AppFontStyle
        @Composable get() = LocalFontStyle.current
}

fun typographyFor(style: AppFontStyle): Typography {
    val displayFamily = when (style) {
        AppFontStyle.MODERN -> FontFamily.SansSerif
        AppFontStyle.EDITORIAL -> FontFamily.Serif
        AppFontStyle.GEOMETRIC -> FontFamily.SansSerif
        AppFontStyle.MONO -> FontFamily.Monospace
    }
    val bodyFamily = when (style) {
        AppFontStyle.MONO -> FontFamily.SansSerif
        AppFontStyle.EDITORIAL -> FontFamily.SansSerif
        AppFontStyle.GEOMETRIC -> FontFamily.SansSerif
        AppFontStyle.MODERN -> FontFamily.SansSerif
    }
    val displayTracking = when (style) {
        AppFontStyle.GEOMETRIC -> (-0.8).sp
        AppFontStyle.MONO -> (-0.5).sp
        else -> (-0.6).sp
    }

    return Typography(
        headlineLarge = TextStyle(
            fontFamily = displayFamily,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = displayTracking
        ),
        headlineMedium = TextStyle(
            fontFamily = displayFamily,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp
        ),
        titleMedium = TextStyle(
            fontFamily = displayFamily,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        ),
        titleSmall = TextStyle(
            fontFamily = displayFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal
        ),
        bodySmall = TextStyle(
            fontFamily = bodyFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal,
            lineHeight = 17.sp
        ),
        labelMedium = TextStyle(
            fontFamily = bodyFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        ),
        labelSmall = TextStyle(
            fontFamily = bodyFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    )
}

val MonoTextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum"
)

@Composable
fun ReSicTheme(
    settings: AppSettings,
    adaptivePalette: ArtworkPalette? = null,
    content: @Composable () -> Unit
) {
    val tokens = accentTokensFor(settings.accentTheme, adaptivePalette)
    val shapes = shapeTokensFor(settings.cornerStyle)
    val typography = typographyFor(settings.fontStyle)
    val bg = if (settings.pureBlackAmoled) PureBlack else Color(0xFF0A0A0E)

    val scheme = darkColorScheme(
        primary = tokens.solidBg,
        onPrimary = tokens.solidOnBg,
        secondary = tokens.highlight,
        onSecondary = tokens.solidOnBg,
        background = bg,
        onBackground = Color.White,
        surface = CharcoalSurface,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF141418),
        onSurfaceVariant = SoftGrayText,
        outline = Color.White.copy(alpha = 0.12f)
    )

    CompositionLocalProvider(
        LocalAccentTokens provides tokens,
        LocalGlassIntensity provides settings.glassIntensity,
        LocalAccentTheme provides settings.accentTheme,
        LocalShapeTokens provides shapes,
        LocalFontStyle provides settings.fontStyle
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            content = content
        )
    }
}
