package com.example.healthcoach.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

/**
 * "Ink & Jade" design system: deep ink surfaces with jade accents and champagne-gold highlights in the dark
 * palette, warm ivory paper with deep jade in the light palette. The app follows the system light/dark mode.
 * Every screen reads the top-level color getters below, so one palette switch restyles the whole app.
 *
 * Appearance choices (stored in Tokens 'theme_mode', 'theme_color', 'theme_design', 'text_scale',
 * 'text_contrast', all device-local):
 *  - Mode: system / light / dark / auto (dark 20:00-07:00) / black (pure black for OLED).
 *  - Color: accent palettes (Jade, Ocean, Violet, Rose, Sunset, Graphite) that recolor primary/secondary/gold
 *    accents while keeping the neutral ink/ivory surfaces and the error red; "system" uses Material You
 *    wallpaper colors on Android 12+ (falls back to Jade on older versions).
 *  - Design: layout styles that change headings (serif or sans-serif), corner rounding and the background
 *    gradient (Classic / Modern / Soft).
 *  - Text size: normal / large / very large scales every text in the app (on top of the system font scale).
 *  - Contrast: normal / high strengthens text, muted text and divider contrast.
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

/** Device accent that follows the Android 12+ wallpaper colors (Material You). */
const val SYSTEM_ACCENT = "system"

/** Design style ids in display order. "editorial" is the default. */
val DesignIds = listOf("editorial", "modern", "soft")

/** Theme modes in display order. "auto" = dark from 20:00 to 07:00, "black" = pure black for OLED screens. */
val ThemeModes = listOf("system", "light", "dark", "auto", "black")

/** Text size steps (multiplier on top of the system font scale). */
val TextScaleIds = listOf("normal", "large", "xlarge")

const val AUTO_DARK_START_MINUTE = 20 * 60
const val AUTO_DARK_END_MINUTE = 7 * 60

fun normalizeThemeMode(raw: String?): String = raw?.takeIf { it in ThemeModes } ?: "system"
fun normalizeAccentId(raw: String?): String =
    raw?.takeIf { it in AccentIds || it == SYSTEM_ACCENT } ?: AccentIds.first()
fun normalizeDesignId(raw: String?): String = raw?.takeIf { it in DesignIds } ?: DesignIds.first()
fun normalizeTextScaleId(raw: String?): String = raw?.takeIf { it in TextScaleIds } ?: TextScaleIds.first()
fun normalizeTextContrastId(raw: String?): String = if (raw == "high") "high" else "normal"

/** True when [mode] asks for dark colors at [minuteOfDay]; "auto" is dark from 20:00 until 07:00. */
fun themeIsDark(mode: String, systemDark: Boolean, minuteOfDay: Int): Boolean {
    val m = Math.floorMod(minuteOfDay, 1440)
    return when (normalizeThemeMode(mode)) {
        "light" -> false
        "dark", "black" -> true
        "auto" -> m >= AUTO_DARK_START_MINUTE || m < AUTO_DARK_END_MINUTE
        else -> systemDark
    }
}

fun themeIsBlack(mode: String): Boolean = normalizeThemeMode(mode) == "black"

/** Font scale multiplier for a text size choice. */
fun textScaleFor(id: String): Float = when (normalizeTextScaleId(id)) {
    "large" -> 1.15f
    "xlarge" -> 1.3f
    else -> 1f
}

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

/** Full palette for an accent choice and light/dark mode. Unknown ids (and "system" outside AppTheme) fall back to Jade. */
fun paletteFor(accentId: String, dark: Boolean): AppColors = when (normalizeAccentId(accentId)) {
    "ocean" -> if (dark) OceanDark else OceanLight
    "violet" -> if (dark) VioletDark else VioletLight
    "rose" -> if (dark) RoseDark else RoseLight
    "sunset" -> if (dark) SunsetDark else SunsetLight
    "graphite" -> if (dark) GraphiteDark else GraphiteLight
    else -> if (dark) DarkPalette else LightPalette
}

/** Builds an app palette from Material You dynamic colors (Android 12+). Surfaces and text stay neutral. */
fun dynamicPalette(scheme: ColorScheme, dark: Boolean): AppColors {
    val base = if (dark) DarkPalette else LightPalette
    return base.copy(
        bg = scheme.background, surf = scheme.surface, surfTop = scheme.surfaceContainerLow,
        surf2 = scheme.surfaceContainerHigh, line = scheme.outlineVariant,
        text = scheme.onBackground, muted = scheme.onSurfaceVariant,
        green = scheme.primary, blue = scheme.secondary, purple = scheme.tertiary,
        orange = lerp(scheme.secondary, scheme.tertiary, 0.5f),
        pink = lerp(scheme.primary, scheme.tertiary, 0.5f),
        gold = scheme.tertiary, warn = scheme.error,
        bgTop = scheme.surfaceContainerLow, bgMid = scheme.background, cardTop = scheme.surfaceContainerLow,
        onAccent = scheme.onPrimary,
        primaryContainer = scheme.primaryContainer, onPrimaryContainer = scheme.onPrimaryContainer,
        secondaryContainer = scheme.secondaryContainer, onSecondaryContainer = scheme.onSecondaryContainer,
        surfaceHighest = scheme.surfaceContainerHighest, outlineVariant = scheme.outlineVariant,
        onError = scheme.onError
    )
}

/** Dynamic palette for preview tiles; null before Android 12. */
@Composable
fun dynamicPreviewPalette(dark: Boolean): AppColors? {
    if (Build.VERSION.SDK_INT < 31) return null
    val ctx = LocalContext.current
    val scheme = runCatching { if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx) }.getOrNull()
        ?: return null
    return dynamicPalette(scheme, dark)
}

/**
 * System accent colors have no public resource IDs; resolving android:color/system_accent* by name is the
 * documented way to read the wallpaper palette on Android 12+ (only used by [widgetPalette]).
 */
@android.annotation.SuppressLint("DiscouragedApi")
private fun systemAccentColor(context: Context, name: String, fallback: Color): Color = runCatching {
    val resId = context.resources.getIdentifier(name, "color", "android")
    if (resId != 0) Color(ContextCompat.getColor(context, resId)) else fallback
}.getOrDefault(fallback)

/**
 * Palette for the home-screen widget (Glance cannot use Compose Material colors). On Android 12+ the
 * "system" accent reads the wallpaper-based system accent colors; older versions fall back to Jade.
 */
fun widgetPalette(context: Context, accentId: String, dark: Boolean): AppColors {
    val id = normalizeAccentId(accentId)
    if (id != SYSTEM_ACCENT || Build.VERSION.SDK_INT < 31) return paletteFor(if (id == SYSTEM_ACCENT) "jade" else id, dark)
    val base = paletteFor("jade", dark)
    fun sys(name: String, fallback: Color): Color = systemAccentColor(context, name, fallback)
    val tone = if (dark) "200" else "600"
    val primary = sys("system_accent1_$tone", base.green)
    val secondary = sys("system_accent2_$tone", base.blue)
    val tertiary = sys("system_accent3_$tone", base.purple)
    val containerTone = if (dark) "900" else "100"
    val onContainerTone = if (dark) "100" else "900"
    return base.copy(
        green = primary, blue = secondary, purple = tertiary, gold = tertiary,
        orange = lerp(secondary, tertiary, 0.5f), pink = lerp(primary, tertiary, 0.5f),
        primaryContainer = sys("system_accent1_$containerTone", base.primaryContainer),
        onPrimaryContainer = sys("system_accent1_$onContainerTone", base.onPrimaryContainer),
        secondaryContainer = sys("system_accent2_$containerTone", base.secondaryContainer),
        onSecondaryContainer = sys("system_accent2_$onContainerTone", base.onSecondaryContainer)
    )
}

/** Pure black surfaces for OLED screens; accents and text keep their colors. */
fun AppColors.oledBlack(): AppColors = if (!dark) this else copy(
    bg = Color.Black, surf = Color.Black, surfTop = Color(0xFF050505), surf2 = Color(0xFF141414),
    line = Color(0xFF2A2A2A), bgTop = Color.Black, bgMid = Color.Black, cardTop = Color(0xFF080808),
    surfaceHighest = Color(0xFF1C1C1C), outlineVariant = Color(0xFF1E1E1E)
)

/** Stronger text, muted text and divider contrast (keeps surfaces untouched). */
fun AppColors.highContrast(): AppColors = if (dark) copy(
    text = Color.White, muted = Color(0xFFD3DAE4), line = Color(0xFF63738A),
    outlineVariant = Color(0xFF44546A), surf2 = Color(0xFF202A3A)
) else copy(
    text = Color.Black, muted = Color(0xFF3C454E), line = Color(0xFF857C6C),
    outlineVariant = Color(0xFFB9AF9C), surf2 = Color(0xFFDDD6C8)
)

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
    mode: String = "system",
    textScale: String = "normal",
    highContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    val ctx = LocalContext.current
    val dynamicScheme: ColorScheme? = if (normalizeAccentId(accentId) == SYSTEM_ACCENT && Build.VERSION.SDK_INT >= 31) {
        runCatching { if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx) }.getOrNull()
    } else null
    var pal = if (dynamicScheme != null) dynamicPalette(dynamicScheme, darkTheme) else paletteFor(accentId, darkTheme)
    if (themeIsBlack(mode)) pal = pal.oledBlack()
    if (highContrast) pal = pal.highContrast()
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
    // Scale every hardcoded sp text in the app on top of the system font scale (accessibility).
    val density = LocalDensity.current
    val scale = textScaleFor(textScale)
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale)) {
        MaterialTheme(colorScheme = scheme, typography = typographyFor(design), shapes = shapesFor(design), content = content)
    }
}
