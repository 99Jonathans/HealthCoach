package com.example.healthcoach.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.Daily
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

fun hm(min: Long) = "${min / 60}h ${min % 60}m"

/**
 * Wall-clock timestamp that refreshes every [intervalMs] only while the screen is at least STARTED
 * (no wakeups in the background). With [enabled] = false the ticker does not run at all.
 */
@Composable
fun rememberStartedClock(intervalMs: Long = 1000L, enabled: Boolean = true): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, intervalMs, enabled) {
        if (!enabled) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(intervalMs)
            }
        }
    }
    return now
}

// ---- Locale-aware date and time formatting (no hard-coded dd.MM. / HH:mm patterns) ----

/** Formats [date] with a localized pattern for the given [skeleton] (e.g. "yMMMd", "MMMd", "EEEEdMMMM"). */
fun formatLocalDate(date: LocalDate, skeleton: String = "yMMMd", locale: Locale = Locale.getDefault()): String {
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
    return runCatching { date.format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale)) }.getOrDefault(date.toString())
}

/** Formats an ISO date (yyyy-MM-dd) for the current locale; returns the raw text when it cannot be parsed. */
fun formatIsoDate(iso: String, skeleton: String = "yMMMd", locale: Locale = Locale.getDefault()): String =
    runCatching { LocalDate.parse(iso) }.map { formatLocalDate(it, skeleton, locale) }.getOrDefault(iso)

/** Medium date of an epoch timestamp (e.g. "28.12.2026" in Germany, "Dec 28, 2026" in the US). */
fun formatLocalDateMillis(ms: Long, locale: Locale = Locale.getDefault()): String =
    runCatching { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale).format(java.util.Date(ms)) }.getOrDefault("")

/** Localized date and time of an epoch timestamp. */
fun formatLocalDateTime(ms: Long, locale: Locale = Locale.getDefault()): String =
    runCatching { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, locale).format(java.util.Date(ms)) }.getOrDefault("")

/** Localized time of an epoch timestamp (24 h or 12 h, depending on the locale). */
fun formatLocalTime(ms: Long, locale: Locale = Locale.getDefault()): String =
    runCatching { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, locale).format(java.util.Date(ms)) }.getOrDefault("")

/**
 * App-computed sleep score (0-100), NOT a medical value:
 * 55 pts duration ([sleepGoalMin] = full, default 8 h), 30 pts restorative share (deep + REM >= 40% = full), 15 pts efficiency (>= 90% = full).
 */
fun sleepScore(d: Daily, sleepGoalMin: Long = 480): Int = sleepPoints(d, sleepGoalMin)

fun scoreLabel(ctx: Context, s: Int): String = ctx.getString(
    when {
        s >= 85 -> R.string.comp_score_excellent
        s >= 70 -> R.string.comp_score_good
        s >= 50 -> R.string.comp_score_fair
        else -> R.string.comp_score_poor
    }
)

fun scoreColor(s: Int): Color = when {
    s >= 85 -> Green
    s >= 70 -> Blue
    s >= 50 -> Orange
    else -> Warn
}

@Composable
fun Stat(label: String, value: String, sub: String = "") {
    Column {
        Text(label, color = Muted, fontSize = 12.sp)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (sub.isNotEmpty()) Text(sub, color = Muted, fontSize = 11.sp)
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 13.sp)
        }
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(Locale.ROOT), modifier = modifier, color = Muted, style = MaterialTheme.typography.labelSmall)
}

enum class CardStyle { Flat, Outlined, Elevated }

/**
 * Standard card: 18 dp padding, soft 1 dp border (Outlined, default), optional haptic click and trailing action.
 * [enterIndex] >= 0 fades/slides the card in with a 40 ms stagger per index.
 */
@Composable
fun AppCard(
    title: String? = null, accent: Color = Muted, onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, style: CardStyle = CardStyle.Outlined, enterIndex: Int = -1,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val enter = remember { Animatable(if (enterIndex >= 0) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (enterIndex >= 0) { delay(enterIndex * 40L); enter.animateTo(1f, tween(320)) }
    }
    val elevated = style == CardStyle.Elevated
    CompositionLocalProvider(LocalContentColor provides TextPrimary) {
        Card(
            modifier.fillMaxWidth()
                .graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 24f }
                .clip(CardShape)
                .then(
                    if (onClick != null) Modifier.clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    } else Modifier
                ),
            shape = CardShape,
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            border = if (style == CardStyle.Outlined) BorderStroke(1.dp, Line.copy(alpha = if (currentColors.dark) 0.9f else 1f)) else null,
            elevation = CardDefaults.cardElevation(defaultElevation = if (elevated) Elevation.mid else Elevation.flat)
        ) {
            // Draw the gradient inside the card so it covers the full card including the 20 dp padding
            // (on top of the transparent Card surface with elevation).
            Box(
                Modifier.background(
                    if (elevated) Brush.verticalGradient(listOf(Surf2, SurfTop, Surf)) else CardGradient,
                    CardShape
                )
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (title != null || trailing != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(3.dp).height(12.dp).background(accent, RoundedCornerShape(2.dp)))
                            Spacer(Modifier.width(8.dp))
                            Text(title.orEmpty().uppercase(Locale.ROOT), Modifier.weight(1f), color = accent, style = MaterialTheme.typography.labelSmall)
                            trailing?.invoke()
                        }
                    }
                    content()
                }
            }
        }
    }
}

/** Tappable card that shows or hides a group of secondary cards (declutter without deleting anything). */
@Composable
fun SectionToggle(title: String, expanded: Boolean, subtitle: String? = null, accent: Color = Muted, modifier: Modifier = Modifier, onClick: () -> Unit) {
    AppCard(title = title, accent = accent, onClick = onClick, modifier = modifier, trailing = {
        Icon(
            Icons.Filled.KeyboardArrowDown, null, tint = accent,
            modifier = Modifier.size(20.dp).rotate(if (expanded) 180f else 0f)
        )
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                subtitle ?: stringResource(if (expanded) R.string.dash_more_hide else R.string.dash_more_show),
                color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Number that counts up/down smoothly when [value] changes (e.g. on tab load). */
@Composable
fun AnimatedNumber(value: Int, size: TextUnit, color: Color = Color.Unspecified, format: (Int) -> String = { "%,d".format(it) }) {
    val v by animateIntAsState(value, tween(800, easing = FastOutSlowInEasing), label = "num")
    Text(format(v), fontSize = size, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Serif, color = color)
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(68.dp).background(Brush.verticalGradient(listOf(Green.copy(alpha = 0.24f), Surf2)), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Green, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(text, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(4.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun NumField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.filter(Char::isDigit).take(5)) }, modifier,
        label = { Text(label, maxLines = 1) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}
