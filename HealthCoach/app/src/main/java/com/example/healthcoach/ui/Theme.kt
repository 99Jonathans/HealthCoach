package com.example.healthcoach.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Calm, premium dark palette: deep ink background, soft charcoal cards with a thin line border,
 * jade as the single primary accent and warm, desaturated cards accents (rose, amber, sky, lilac).
 */
val Bg = Color(0xFF090C10)
val Surf = Color(0xFF11161D)
val SurfTop = Color(0xFF161D26)
val Surf2 = Color(0xFF1C2530)
val Line = Color(0xFF242E3A)
val TextPrimary = Color(0xFFEEF2F6)
val Green = Color(0xFF6FD3AE)
val Blue = Color(0xFF82B8F0)
val Purple = Color(0xFFB49CEB)
val Orange = Color(0xFFE8AE77)
val Pink = Color(0xFFE38FA8)
val Muted = Color(0xFF8C97A8)
val Warn = Color(0xFFE67575)

/** Subtle vertical background gradient used behind every screen. */
val AppGradient = Brush.verticalGradient(
    listOf(Color(0xFF101923), Color(0xFF0C1118), Bg, Bg)
)

/** Card surface gradient (slightly lighter at the top edge). */
val CardGradient = Brush.verticalGradient(listOf(SurfTop, Surf))

/** Design system: spacing scale, corner radii, elevation levels (card styles live in AppCard). */
object Space { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 24.dp }
object Radius { val s = 12.dp; val m = 16.dp; val l = 20.dp; val xl = 28.dp }
object Elevation { val flat = 0.dp; val low = 1.dp; val mid = 3.dp; val high = 8.dp }

val CardShape = RoundedCornerShape(Radius.l)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Green, onPrimary = Color(0xFF06140F),
        primaryContainer = Color(0xFF17342B), onPrimaryContainer = Color(0xFFB8F3DF),
        secondary = Blue, onSecondary = Color(0xFF081420),
        secondaryContainer = Color(0xFF152A3A), onSecondaryContainer = Color(0xFFCDE4FA),
        tertiary = Purple, onTertiary = Color(0xFF120C22),
        background = Bg, onBackground = TextPrimary,
        surface = Surf, onSurface = TextPrimary,
        surfaceVariant = Surf2, onSurfaceVariant = Muted,
        surfaceContainerLowest = Bg, surfaceContainerLow = Surf, surfaceContainer = Surf,
        surfaceContainerHigh = Surf2, surfaceContainerHighest = Color(0xFF232E3B),
        surfaceTint = Green,
        outline = Line, outlineVariant = Color(0xFF1D2732),
        error = Warn, onError = Color(0xFF1A0606)
    ),
    typography = AppTypography,
    content = content
)
