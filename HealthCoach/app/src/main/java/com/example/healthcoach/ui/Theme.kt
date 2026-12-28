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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Ink & Jade" design system: deep ink surfaces with jade accents and champagne-gold highlights in the dark
 * palette, warm ivory paper with deep jade in the light palette. The app follows the system light/dark mode.
 * Every screen reads the top-level color getters below, so one palette switch restyles the whole app.
 *
 * Appearance choices (stored in Tokens 'theme_mode', 'theme_color', 'theme_design'):
 *  - Color: accent palettes (Jade, Ocean, Violet, Rose, Sunset, Graphite) that recolor primary/secondary/gold
 *    accents while keeping the neutral ink/ivory surfaces and the error red.
 *  - Design: layout styles that change headings (serif or sans-serif), corner rounding and the background
 *    gradient (Classic / Modern / Soft).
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

/** Accent ids in display order. "jade" is the default (Ink & Jade). */
val AccentIds = listOf("jade", "ocean", "violet", "rose", "sunset", "graphite")

/** Design style ids in display order. "editorial" is the default. */
val DesignIds = listOf("editorial", "modern", "soft")

fun normalizeAccentId(raw: String?): String = raw?.takeIf { it in AccentIds } ?: AccentIds.first()
fun normalizeDesignId(raw: String?): String = raw?.takeIf { it in DesignIds } ?: DesignIds.first()

/** Corner radii (dp) and structural choices of a design style. */
data class AppRadii(val s: Int, val m: Int, val l: Int, val xl: Int)

data class ThemeDesign(
    val id: String,
    val serifHeadings: Boolean,
    val radii: AppRadii,
    val flatBackground: Boolean
)

val ThemeDesigns = listOf(
    ThemeDesign("editorial", serifHeadings = true, radii = AppRadii(12, 16, 22, 30), flatBackground = false),
    ThemeDesign("modern", serifHeadings = false, radii = AppRadii(8, 12, 16, 22), flatBackground = true),
    ThemeDesign("soft", serifHeadings = false, radii = AppRadii(16, 22, 28, 36), flatBackground = false)
)

fun designFor(id: String): ThemeDesign =
    ThemeDesigns.firstOrNull { it.id == normalizeDesignId(id) } ?: ThemeDesigns.first()

private fun AppColors.withAccents(
    green: Long, blue: Long, purple: Long, orange: Long, pink: Long, gold: Long,
    primaryContainer: Long, onPrimaryContainer: Long,
    secondaryContainer: Long, onSecondaryContainer: Long
) = copy(
    green = Color(green), blue = Color(blue), purple = Color(purple), orange = Color(orange),
    pink = Color(pink), gold = Color(gold),
    primaryContainer = Color(primaryContainer), onPrimaryContainer = Color(onPrimaryContainer),
    secondaryContainer = Color(secondaryContainer), onSecondaryContainer = Color(onSecondaryContainer)
)

private val OceanDark = DarkPalette.withAccents(
    0xFF6CB8F0, 0xFF7FD4E8, 0xFF9FA8F0, 0xFFE8B58A, 0xFFE899B5, 0xFFB9D8F2,
    0xFF12324A, 0xFFCBE6FC, 0xFF123347, 0xFFCBE9F5
)
private val OceanLight = LightPalette.withAccents(
    0xFF1C5E96, 0xFF0E7288, 0xFF4C5BA8, 0xFFA2662D, 0xFFA94B6B, 0xFF3D6F8E,
    0xFFD9E9F7, 0xFF0B3150, 0xFFD5ECF0, 0xFF073B47
)

private val VioletDark = DarkPalette.withAccents(
    0xFFB79CF2, 0xFF8FB6F5, 0xFFD3A6F0, 0xFFE5B08E, 0xFFEE9BC8, 0xFFD9C2F5,
    0xFF2C2350, 0xFFE6DCFF, 0xFF1E2B4D, 0xFFD6E3FF
)
private val VioletLight = LightPalette.withAccents(
    0xFF5B43A6, 0xFF315E9E, 0xFF7E4BA6, 0xFFA25E31, 0xFFA63F7A, 0xFF6E58A8,
    0xFFE7DDF7, 0xFF1E1245, 0xFFDCE6F5, 0xFF0F2A4E
)

private val RoseDark = DarkPalette.withAccents(
    0xFFF09BB4, 0xFFE3A5C2, 0xFFC6A6EE, 0xFFE6B08E, 0xFFF2A0B8, 0xFFEFC6C2,
    0xFF44202C, 0xFFFFD9E2, 0xFF3E2433, 0xFFFBD9E8
)
private val RoseLight = LightPalette.withAccents(
    0xFFA63E62, 0xFF8E4A80, 0xFF6A4FA6, 0xFFA2662D, 0xFFB04E6A, 0xFF8E5A68,
    0xFFF7DCE4, 0xFF4A0F28, 0xFFF2DFEA, 0xFF3D1530
)

private val SunsetDark = DarkPalette.withAccents(
    0xFFF0B36E, 0xFFEE9A8A, 0xFFD9A0B8, 0xFFE8A06C, 0xFFEE8E9E, 0xFFF0CE8A,
    0xFF3A2A16, 0xFFFFE2C0, 0xFF3C2320, 0xFFFFDAD3
)
private val SunsetLight = LightPalette.withAccents(
    0xFFA65E16, 0xFFA34A32, 0xFF8A4B63, 0xFFB0621F, 0xFFB0455C, 0xFF8C6D2F,
    0xFFF8E3CC, 0xFF4A2504, 0xFFF7DED8, 0xFF48160B
)

private val GraphiteDark = DarkPalette.withAccents(
    0xFFC7D0DB, 0xFF9FB8D4, 0xFFB5AEC7, 0xFFD2B8A0, 0xFFCDA9B4, 0xFFD8C9A8,
    0xFF272F39, 0xFFE2E8F0, 0xFF1C2836, 0xFFD3E2F4
)
private val GraphiteLight = LightPalette.withAccents(
    0xFF3D4B5A, 0xFF37577A, 0xFF575070, 0xFF755C42, 0xFF7A4E5B, 0xFF6A5F47,
    0xFFDDE3EA, 0xFF131D28, 0xFFDBE4EF, 0xFF16293D
)

/** Full palette for an accent choice and light/dark mode. Unknown ids fall back to Jade. */
fun paletteFor(accentId: String, dark: Boolean): AppColors = when (normalizeAccentId(accentId)) {
    "ocean" -> if (dark) OceanDark else OceanLight
    "violet" -> if (dark) VioletDark else VioletLight
    "rose" -> if (dark) RoseDark else RoseLight
    "sunset" -> if (dark) SunsetDark else SunsetLight
    "graphite" -> if (dark) GraphiteDark else GraphiteLight
    else -> if (dark) DarkPalette else LightPalette
}

private val colorsState = mutableStateOf(DarkPalette)
private val designState = mutableStateOf(ThemeDesigns.first())
internal val currentColors: AppColors get() = colorsState.value
internal val currentDesign: ThemeDesign get() = designState.value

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

/** Subtle vertical background gradient used behind every screen (flat in the Modern design). */
val AppGradient: Brush
    get() = if (currentDesign.flatBackground) Brush.verticalGradient(listOf(currentColors.bg, currentColors.bg))
    else Brush.verticalGradient(listOf(currentColors.bgTop, currentColors.bgMid, currentColors.bg, currentColors.bg))

/** Card surface gradient (slightly lighter at the top edge in dark mode, clean white in light mode). */
val CardGradient: Brush
    get() = if (currentDesign.flatBackground) Brush.verticalGradient(listOf(currentColors.surf, currentColors.surf))
    else Brush.verticalGradient(listOf(currentColors.cardTop, currentColors.surf))

/** Hairline gold-tinted accent divider. */
val AccentRule: Brush
    get() = Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.65f), Gold.copy(alpha = 0.08f), Color.Transparent))

/** Design system: spacing scale, corner radii, elevation levels (card styles live in AppCard). Radii follow the design style. */
object Space { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 24.dp }
object Radius {
    val s: Dp get() = currentDesign.radii.s.dp
    val m: Dp get() = currentDesign.radii.m.dp
    val l: Dp get() = currentDesign.radii.l.dp
    val xl: Dp get() = currentDesign.radii.xl.dp
}
object Elevation { val flat = 0.dp; val low = 1.dp; val mid = 3.dp; val high = 8.dp }

val CardShape: Shape get() = RoundedCornerShape(Radius.l)

/** Editorial typography: serif display and headings in the Classic design, clean sans-serif in Modern/Soft. */
private fun typographyFor(design: ThemeDesign): Typography {
    val family = if (design.serifHeadings) FontFamily.Serif else FontFamily.SansSerif
    val weight = if (design.id == "soft") FontWeight.Medium else if (design.serifHeadings) FontWeight.Medium else FontWeight.SemiBold
    val display = when (design.id) { "modern" -> 34; "soft" -> 38; else -> 36 }
    val headline = when (design.id) { "modern" -> 26; "soft" -> 30; else -> 28 }
    val title = when (design.id) { "modern" -> 20; "soft" -> 22; else -> 21 }
    return Typography(
        displaySmall = TextStyle(fontFamily = family, fontSize = display.sp, lineHeight = (display + 6).sp, fontWeight = weight, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontFamily = family, fontSize = headline.sp, lineHeight = (headline + 6).sp, fontWeight = weight, letterSpacing = (-0.3).sp),
        titleLarge = TextStyle(fontFamily = family, fontSize = title.sp, lineHeight = (title + 6).sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
        titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
        bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
        labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = if (design.flatBackground) 1.4.sp else 1.8.sp)
    )
}

private fun shapesFor(design: ThemeDesign): Shapes {
    val r = design.radii
    return Shapes(
        extraSmall = RoundedCornerShape((r.s - 4).dp), small = RoundedCornerShape(r.s.dp),
        medium = RoundedCornerShape(r.m.dp), large = RoundedCornerShape(r.l.dp), extraLarge = RoundedCornerShape(r.xl.dp)
    )
}

@Composable
fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accentId: String = "jade",
    designId: String = "editorial",
    content: @Composable () -> Unit
) {
    val pal = paletteFor(accentId, darkTheme)
    val design = designFor(designId)
    if (colorsState.value != pal) colorsState.value = pal
    if (designState.value != design) designState.value = design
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
    MaterialTheme(colorScheme = scheme, typography = typographyFor(design), shapes = shapesFor(design), content = content)
}
