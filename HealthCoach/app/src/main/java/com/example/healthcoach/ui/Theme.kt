package com.example.healthcoach.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Ink & Jade" design system: deep ink surfaces with jade accents and champagne-gold highlights in the dark
 * palette, warm ivory paper with deep jade in the light palette. The app follows the system light/dark mode.
 * Every screen reads the top-level color getters below, so one palette switch restyles the whole app.
 */
data class AppColors(
    val dark: Boolean,
    val bg: Color, val surf: Color, val surfTop: Color, val surf2: Color, val line: Color,
    val text: Color, val muted: Color, val green: Color, val blue: Color, val purple: Color,
    val orange: Color, val pink: Color, val warn: Color, val gold: Color,
    val bgTop: Color, val bgMid: Color, val cardTop: Color,
    val onAccent: Color, val primaryContainer: Color, val onPrimaryContainer: Color,
    val secondaryContainer: Color, val onSecondaryContainer: Color,
    val surfaceHighest: Color, val outlineVariant: Color, val onError: Color
)

val DarkPalette = AppColors(
    dark = true,
    bg = Color(0xFF090C11), surf = Color(0xFF11161E), surfTop = Color(0xFF171E28), surf2 = Color(0xFF1C2532),
    line = Color(0xFF263140), text = Color(0xFFF2EFE8), muted = Color(0xFF98A2B1),
    green = Color(0xFF6FD6B2), blue = Color(0xFF8AB8EF), purple = Color(0xFFB7A0EA), orange = Color(0xFFE6B27C),
    pink = Color(0xFFE395AC), warn = Color(0xFFE57A7A), gold = Color(0xFFD8BE86),
    bgTop = Color(0xFF111A24), bgMid = Color(0xFF0C1219), cardTop = Color(0xFF18202B),
    onAccent = Color(0xFF05130F), primaryContainer = Color(0xFF16352C), onPrimaryContainer = Color(0xFFBDF3E2),
    secondaryContainer = Color(0xFF15293A), onSecondaryContainer = Color(0xFFD0E4FA),
    surfaceHighest = Color(0xFF243042), outlineVariant = Color(0xFF1E2834), onError = Color(0xFF1A0606)
)

val LightPalette = AppColors(
    dark = false,
    bg = Color(0xFFF4F1EA), surf = Color(0xFFFFFFFF), surfTop = Color(0xFFFFFFFF), surf2 = Color(0xFFEAE5DA),
    line = Color(0xFFDDD5C6), text = Color(0xFF1A211F), muted = Color(0xFF66707A),
    green = Color(0xFF1B7A61), blue = Color(0xFF2E6CA4), purple = Color(0xFF6A56A6), orange = Color(0xFFA9682B),
    pink = Color(0xFFB04E6A), warn = Color(0xFFB23A3A), gold = Color(0xFF8C6D2F),
    bgTop = Color(0xFFFAF8F3), bgMid = Color(0xFFF2EEE4), cardTop = Color(0xFFFFFFFF),
    onAccent = Color(0xFFFFFFFF), primaryContainer = Color(0xFFDCEEE6), onPrimaryContainer = Color(0xFF0B3A2E),
    secondaryContainer = Color(0xFFDCE8F5), onSecondaryContainer = Color(0xFF10314E),
    surfaceHighest = Color(0xFFE4DED1), outlineVariant = Color(0xFFE8E2D6), onError = Color(0xFFFFFFFF)
)

private val colorsState = mutableStateOf(DarkPalette)
internal val currentColors: AppColors get() = colorsState.value

val Bg: Color get() = currentColors.bg
val Surf: Color get() = currentColors.surf
val SurfTop: Color get() = currentColors.surfTop
val Surf2: Color get() = currentColors.surf2
val Line: Color get() = currentColors.line
val TextPrimary: Color get() = currentColors.text
val Green: Color get() = currentColors.green
val Blue: Color get() = currentColors.blue
val Purple: Color get() = currentColors.purple
val Orange: Color get() = currentColors.orange
val Pink: Color get() = currentColors.pink
val Muted: Color get() = currentColors.muted
val Warn: Color get() = currentColors.warn
/** Champagne-gold accent for premium highlights (badges, streak chips, section rules). */
val Gold: Color get() = currentColors.gold

/** Subtle vertical background gradient used behind every screen. */
val AppGradient: Brush
    get() = Brush.verticalGradient(listOf(currentColors.bgTop, currentColors.bgMid, currentColors.bg, currentColors.bg))

/** Card surface gradient (slightly lighter at the top edge in dark mode, clean white in light mode). */
val CardGradient: Brush
    get() = Brush.verticalGradient(listOf(currentColors.cardTop, currentColors.surf))

/** Hairline gold-tinted accent divider. */
val AccentRule: Brush
    get() = Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.65f), Gold.copy(alpha = 0.08f), Color.Transparent))

/** Design system: spacing scale, corner radii, elevation levels (card styles live in AppCard). */
object Space { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 24.dp }
object Radius { val s = 12.dp; val m = 16.dp; val l = 22.dp; val xl = 30.dp }
object Elevation { val flat = 0.dp; val low = 1.dp; val mid = 3.dp; val high = 8.dp }

val CardShape = RoundedCornerShape(Radius.l)

private val Serif = FontFamily.Serif

/** Editorial typography: serif display and headings, clean sans-serif body and tracked small-caps labels. */
private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = Serif, fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Serif, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = Serif, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(Radius.l), extraLarge = RoundedCornerShape(Radius.xl)
)

@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val pal = if (darkTheme) DarkPalette else LightPalette
    if (colorsState.value != pal) colorsState.value = pal
    val scheme = if (pal.dark) darkColorScheme(
        primary = pal.green, onPrimary = pal.onAccent,
        primaryContainer = pal.primaryContainer, onPrimaryContainer = pal.onPrimaryContainer,
        secondary = pal.blue, onSecondary = pal.onAccent,
        secondaryContainer = pal.secondaryContainer, onSecondaryContainer = pal.onSecondaryContainer,
        tertiary = pal.gold, onTertiary = pal.onAccent,
        background = pal.bg, onBackground = pal.text,
        surface = pal.surf, onSurface = pal.text,
        surfaceVariant = pal.surf2, onSurfaceVariant = pal.muted,
        surfaceContainerLowest = pal.bg, surfaceContainerLow = pal.surf, surfaceContainer = pal.surf,
        surfaceContainerHigh = pal.surf2, surfaceContainerHighest = pal.surfaceHighest,
        surfaceTint = pal.green,
        outline = pal.line, outlineVariant = pal.outlineVariant,
        error = pal.warn, onError = pal.onError
    ) else lightColorScheme(
        primary = pal.green, onPrimary = pal.onAccent,
        primaryContainer = pal.primaryContainer, onPrimaryContainer = pal.onPrimaryContainer,
        secondary = pal.blue, onSecondary = pal.onAccent,
        secondaryContainer = pal.secondaryContainer, onSecondaryContainer = pal.onSecondaryContainer,
        tertiary = pal.gold, onTertiary = pal.onAccent,
        background = pal.bg, onBackground = pal.text,
        surface = pal.surf, onSurface = pal.text,
        surfaceVariant = pal.surf2, onSurfaceVariant = pal.muted,
        surfaceContainerLowest = pal.bg, surfaceContainerLow = pal.surf, surfaceContainer = pal.surf,
        surfaceContainerHigh = pal.surf2, surfaceContainerHighest = pal.surfaceHighest,
        surfaceTint = pal.green,
        outline = pal.line, outlineVariant = pal.outlineVariant,
        error = pal.warn, onError = pal.onError
    )
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}
