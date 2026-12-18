package com.example.healthcoach.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0B0F14)
val Surf = Color(0xFF151B23)
val Surf2 = Color(0xFF1F2A36)
val Green = Color(0xFF4ADE80)
val Blue = Color(0xFF60A5FA)
val Purple = Color(0xFFA78BFA)
val Orange = Color(0xFFFB923C)
val Pink = Color(0xFFF472B6)
val Muted = Color(0xFF8B98A9)

/** Design system: spacing scale, corner radii, elevation levels (card styles live in AppCard). */
object Space { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 24.dp }
object Radius { val s = 12.dp; val m = 16.dp; val l = 20.dp; val xl = 28.dp }
object Elevation { val flat = 0.dp; val low = 1.dp; val mid = 3.dp; val high = 8.dp }

val CardShape = RoundedCornerShape(Radius.l)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Green, onPrimary = Color.Black, background = Bg, surface = Surf, surfaceVariant = Surf,
        secondaryContainer = Surf2, onBackground = Color(0xFFE6EDF3), onSurface = Color(0xFFE6EDF3),
        onSurfaceVariant = Muted
    ),
    typography = AppTypography,
    content = content
)
