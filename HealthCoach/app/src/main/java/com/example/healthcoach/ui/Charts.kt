package com.example.healthcoach.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.Daily
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

// Theme-aware sleep stage colors (follow light/dark mode and accent palettes).
val DeepColor: Color get() = Purple
val RemColor: Color get() = Blue
val LightColor: Color get() = Purple.copy(alpha = 0.45f)
val AwakeColor: Color get() = Orange

class Slice(val label: String, val minutes: Long, val color: Color)
class RingSpec(val progress: Float, val color: Color)

fun stageSlices(ctx: Context, d: Daily): List<Slice> {
    // A session without stage details still has sleep time: show one full "Asleep" slice instead of an empty ring.
    if (d.deepMin + d.remMin + d.lightMin + d.awakeMin <= 0) {
        return if (d.sleepMin > 0) listOf(Slice(ctx.getString(R.string.chart_stage_asleep), d.sleepMin, DeepColor)) else emptyList()
    }
    return listOf(
        Slice(ctx.getString(R.string.chart_stage_deep), d.deepMin, DeepColor), Slice(ctx.getString(R.string.chart_stage_rem), d.remMin, RemColor),
        Slice(ctx.getString(R.string.chart_stage_light), d.lightMin, LightColor), Slice(ctx.getString(R.string.chart_stage_awake), d.awakeMin, AwakeColor)
    )
}

@Composable
private fun EmptyChart(height: Dp) {
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.chart_no_data), color = Muted, fontSize = 13.sp)
    }
}

/**
 * Lets the user tap or drag horizontally across a chart. [key] restarts the handler when the data changes,
 * [onPick] receives the index under the finger (only called when the index changes, so haptics stay subtle).
 */
private fun Modifier.scrubX(key: Any?, n: Int, onPick: (Int) -> Unit): Modifier = pointerInput(key, n) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var last = -1
        fun pick(x: Float) {
            if (n <= 0 || size.width <= 0) return
            val idx = (x / (size.width.toFloat() / n)).toInt().coerceIn(0, n - 1)
            if (idx != last) { last = idx; onPick(idx) }
        }
        var dragging = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                // A plain tap selects the tapped bar/point; a vertical swipe never selects anything.
                if (!dragging) pick(down.position.x)
                break
            }
            if (change.isConsumed) break // the parent list took the gesture (vertical scroll)
            val dx = change.position.x - down.position.x
            val dy = change.position.y - down.position.y
            if (!dragging) {
                if (abs(dx) >= slop || abs(dy) >= slop) {
                    if (abs(dx) >= abs(dy)) { dragging = true; pick(change.position.x); change.consume() }
                    else break // vertical swipe: let the page scroll
                }
            } else {
                pick(change.position.x)
                change.consume()
            }
        }
    }
}

/** Small line-only trend graphic without labels or touch handling (e.g. in a vitals cell). */
@Composable
fun Sparkline(
    values: List<Float?>, color: Color, modifier: Modifier = Modifier, height: Dp = 34.dp,
    contentDescription: String? = null
) {
    val nn = values.filterNotNull()
    if (nn.size < 2) return
    val hi = nn.maxOrNull() ?: 0f
    val lo = nn.minOrNull() ?: 0f
    val span = (hi - lo).takeIf { it > 0.0001f } ?: 1f
    val reveal = remember(values) { Animatable(0f) }
    LaunchedEffect(values) { reveal.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) }
    val chartModifier = if (contentDescription.isNullOrBlank()) modifier
    else modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
    Canvas(chartModifier.fillMaxWidth().height(height)) {
        val pad = 4.dp.toPx()
        val n = values.size.coerceAtLeast(1)
        fun px(i: Int) = size.width * (i + 0.5f) / n
        fun py(v: Float) = pad + (size.height - 2 * pad) * (1f - (v - lo) / span)
        clipRect(right = size.width * reveal.value) {
            var last: Offset? = null
            var lastI = -1
            values.forEachIndexed { i, v ->
                if (v == null) { last = null; return@forEachIndexed }
                val p = Offset(px(i), py(v))
                last?.let { drawLine(color, it, p, 1.8.dp.toPx(), cap = StrokeCap.Round) }
                last = p; lastI = i
            }
            if (last != null) drawCircle(color, 2.6.dp.toPx(), Offset(px(lastI), py(values[lastI]!!)))
        }
    }
}

/** Single animated progress ring (Apple Fitness style). */
@Composable
fun Ring(
    progress: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 12.dp,
    contentDescription: String? = null,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "ring")
    val ringModifier = if (contentDescription.isNullOrBlank()) modifier else modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
    Box(
        ringModifier.background(Brush.radialGradient(listOf(color.copy(alpha = 0.14f), Color.Transparent)), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val d = size.minDimension - s
            val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            drawArc(color.copy(alpha = 0.16f), 0f, 360f, false, tl, Size(d, d), style = Stroke(s))
            if (p > 0.004f) rotate(-90f) {
                drawArc(Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color)), 0f, 360f * p, false, tl, Size(d, d), style = Stroke(s, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

/** Concentric rings, first = outermost. */
@Composable
fun ConcentricRings(
    rings: List<RingSpec>, modifier: Modifier = Modifier, stroke: Dp = 13.dp, gap: Dp = 5.dp,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val anims = rings.map { animateFloatAsState(it.progress.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "ring").value }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val g = gap.toPx()
            rings.forEachIndexed { i, r ->
                val d = size.minDimension - s - 2f * i * (s + g)
                if (d > 0f) {
                    val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                    drawArc(r.color.copy(alpha = 0.16f), 0f, 360f, false, tl, Size(d, d), style = Stroke(s))
                    if (anims[i] > 0.004f) rotate(-90f) {
                        drawArc(Brush.sweepGradient(listOf(r.color.copy(alpha = 0.55f), r.color)), 0f, 360f * anims[i], false, tl, Size(d, d), style = Stroke(s, cap = StrokeCap.Round))
                    }
                }
            }
        }
        content()
    }
}

@Composable
private fun AxisLabels(labels: List<String>) {
    val n = labels.size
    if (n > 14) { // long ranges: five evenly spaced labels
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(0, n / 4, n / 2, 3 * n / 4, n - 1).distinct().forEach { Text(labels[it], color = Muted, fontSize = 10.sp, maxLines = 1) }
        }
        return
    }
    Row(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, l ->
            Text(
                if (n <= 8 || (n - 1 - i) % 2 == 0) l else "", Modifier.weight(1f),
                color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 1
            )
        }
    }
}

/**
 * Smooth animated line chart. Null values are gaps. Tap or drag horizontally to scrub through the values;
 * a read-out above the chart shows the selected day and value. [labels] are used for the read-out,
 * [axisLabels] for the x axis (same size). Empty data shows a placeholder.
 */
@Composable
fun LineChart(
    values: List<Float?>, labels: List<String>, axisLabels: List<String>, color: Color,
    format: (Float) -> String, modifier: Modifier = Modifier, goal: Float? = null,
    zeroBased: Boolean = true, height: Dp = 140.dp, contentDescription: String? = null,
    secondValues: List<Float?>? = null, secondColor: Color = Muted,
    secondFormat: ((Float) -> String)? = null, name: String? = null, secondName: String? = null
) {
    val haptic = LocalHapticFeedback.current
    // Selection marker: a ring in the card background stays visible on light and dark themes.
    val markerColor = Surf
    var sel by remember(values, secondValues) { mutableStateOf<Int?>(null) }
    val reveal = remember(values, secondValues) { Animatable(0f) }
    LaunchedEffect(values, secondValues) { reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val hasSecond = secondValues != null && secondValues.any { it != null }
    val n = maxOf(values.size, secondValues?.size ?: 0).coerceAtLeast(1)
    val allNn = values.filterNotNull() + (if (hasSecond) secondValues!!.filterNotNull() else emptyList())
    if (allNn.isEmpty()) { EmptyChart(height); return }
    val hi0 = max(allNn.maxOrNull() ?: 0f, goal ?: 0f)
    val lo: Float
    val hi: Float
    if (zeroBased) {
        lo = 0f; hi = hi0.coerceAtLeast(1f) * 1.12f
    } else {
        val mn = allNn.minOrNull() ?: 0f
        val span = (hi0 - mn).coerceAtLeast(0.5f)
        lo = mn - span * 0.25f; hi = hi0 + span * 0.25f
    }
    val fmt2 = secondFormat ?: format

    Column(if (contentDescription.isNullOrBlank()) modifier else modifier.clearAndSetSemantics { this.contentDescription = contentDescription }) {
        val s = sel
        val v1 = s?.let { values.getOrNull(it) }
        val v2 = if (hasSecond && s != null) secondValues?.getOrNull(s) else null
        Surface(shape = RoundedCornerShape(10.dp), color = Surf2) {
            Text(
                if (s != null && (v1 != null || v2 != null)) buildString {
                    append(labels.getOrElse(s) { "" })
                    if (v1 != null) {
                        append(" \u00B7 ")
                        if (hasSecond && name != null) append(name).append(" ")
                        append(format(v1))
                    }
                    if (v2 != null) {
                        append(" \u00B7 ")
                        if (secondName != null) append(secondName).append(" ")
                        append(fmt2(v2))
                    }
                } else stringResource(R.string.chart_tap_details),
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                color = if (s != null) color else Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
        }
        if (hasSecond && (name != null || secondName != null)) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (name != null) {
                    Box(Modifier.size(6.dp).background(color, CircleShape))
                    Text(name, color = Muted, fontSize = 9.sp)
                }
                if (secondName != null) {
                    Box(Modifier.size(6.dp).background(secondColor, CircleShape))
                    Text(secondName, color = Muted, fontSize = 9.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
            Text(format(hi0), color = Muted, fontSize = 9.sp, maxLines = 1)
        }
        Canvas(
            Modifier.fillMaxWidth().height(height).scrubX(values, n) { i ->
                if (sel != i) {
                    sel = i
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        ) {
            val pad = 6.dp.toPx()
            fun px(i: Int) = size.width * (i + 0.5f) / n
            fun py(v: Float) = pad + (size.height - 2 * pad) * (1f - (v - lo) / (hi - lo))
            // Faint gridlines make the scale readable without touching the chart.
            listOf(0.25f, 0.5f, 0.75f).forEach { f ->
                val gy = pad + (size.height - 2 * pad) * f
                drawLine(color.copy(alpha = 0.10f), Offset(0f, gy), Offset(size.width, gy), 1f)
            }

            goal?.let { g ->
                drawLine(
                    Gold.copy(alpha = 0.6f), Offset(0f, py(g)), Offset(size.width, py(g)), 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f))
                )
            }
            fun segments(list: List<Float?>): List<List<Int>> {
                val out = ArrayList<List<Int>>()
                var cur = ArrayList<Int>()
                list.forEachIndexed { i, v ->
                    if (v == null) { if (cur.isNotEmpty()) { out += cur; cur = ArrayList() } } else cur += i
                }
                if (cur.isNotEmpty()) out += cur
                return out
            }
            clipRect(right = size.width * reveal.value) {
                fun drawSeries(list: List<Float?>, c: Color, withFill: Boolean, strokeW: Float) {
                    for (seg in segments(list)) {
                        val line = Path()
                        seg.forEachIndexed { k, i ->
                            val x = px(i); val y = py(list[i]!!)
                            if (k == 0) line.moveTo(x, y) else {
                                val x0 = px(seg[k - 1]); val y0 = py(list[seg[k - 1]]!!)
                                line.cubicTo((x0 + x) / 2f, y0, (x0 + x) / 2f, y, x, y)
                            }
                        }
                        if (seg.size > 1 && withFill) {
                            val fill = Path().apply {
                                addPath(line)
                                lineTo(px(seg.last()), size.height - pad)
                                lineTo(px(seg.first()), size.height - pad)
                                close()
                            }
                            drawPath(fill, Brush.verticalGradient(listOf(c.copy(alpha = 0.28f), Color.Transparent)))
                        }
                        drawPath(line, c, style = Stroke(strokeW.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        if (n <= 31) seg.forEach { i -> drawCircle(c, 3.5.dp.toPx(), Offset(px(i), py(list[i]!!))) }
                    }
                }
                // Secondary series first so the main line stays on top.
                if (hasSecond) drawSeries(secondValues!!, secondColor.copy(alpha = 0.8f), withFill = false, strokeW = 1.8f)
                drawSeries(values, color, withFill = true, strokeW = 2.5f)
            }
            sel?.let { i ->
                values.getOrNull(i)?.let { v ->
                    drawLine(color.copy(alpha = 0.4f), Offset(px(i), 0f), Offset(px(i), size.height), 1.dp.toPx())
                    drawCircle(markerColor, 6.5.dp.toPx(), Offset(px(i), py(v)))
                    drawCircle(color, 4.2.dp.toPx(), Offset(px(i), py(v)))
                }
                if (hasSecond) secondValues?.getOrNull(i)?.let { v ->
                    drawCircle(markerColor, 5.5.dp.toPx(), Offset(px(i), py(v)))
                    drawCircle(secondColor, 3.6.dp.toPx(), Offset(px(i), py(v)))
                }
            }
        }
        AxisLabels(axisLabels)
    }
}

/**
 * Animated bar chart; the latest bar is selected by default, tap or drag across the bars to read them.
 * [goal] draws a dashed target line (e.g. daily calorie target). Empty data shows a placeholder.
 */
@Composable
fun BarChart(
    values: List<Float>, labels: List<String>, axisLabels: List<String>, color: Color,
    format: (Float) -> String, modifier: Modifier = Modifier, height: Dp = 120.dp, goal: Float? = null,
    contentDescription: String? = null
) {
    val haptic = LocalHapticFeedback.current
    var sel by remember(values) { mutableStateOf<Int?>(null) }
    val reveal = remember(values) { Animatable(0f) }
    LaunchedEffect(values) { reveal.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    val n = values.size.coerceAtLeast(1)
    val top = max(values.maxOrNull() ?: 0f, goal ?: 0f).coerceAtLeast(1f)
    if (values.all { it <= 0f }) { EmptyChart(height); return }
    val shown = (sel ?: values.lastIndex).coerceIn(0, values.lastIndex)

    Column(if (contentDescription.isNullOrBlank()) modifier else modifier.clearAndSetSemantics { this.contentDescription = contentDescription }) {
        Surface(shape = RoundedCornerShape(10.dp), color = Surf2) {
            Text(
                "${labels.getOrElse(shown) { "" }} \u00B7 ${format(values[shown])}",
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
            Text(format(top), color = Muted, fontSize = 9.sp, maxLines = 1)
        }
        Canvas(
            Modifier.fillMaxWidth().height(height).scrubX(values, n) { i ->
                if (sel != i) {
                    sel = i
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        ) {
            val slot = size.width / n
            val bw = slot * 0.56f
            listOf(0.25f, 0.5f, 0.75f).forEach { f ->
                val gy = size.height * f
                drawLine(color.copy(alpha = 0.10f), Offset(0f, gy), Offset(size.width, gy), 1f)
            }
            goal?.let { g ->
                val y = size.height * (1f - g / top)
                drawLine(
                    Gold.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f))
                )
            }
            values.forEachIndexed { i, v ->
                val h = (size.height * (v / top) * reveal.value).coerceAtLeast(if (v > 0f) 4.dp.toPx() else 0f)
                drawRoundRect(
                    color.copy(alpha = if (i == shown) 1f else 0.42f),
                    Offset(i * slot + (slot - bw) / 2f, size.height - h), Size(bw, h), CornerRadius(6.dp.toPx())
                )
            }
        }
        AxisLabels(axisLabels)
    }
}

/**
 * Donut chart, e.g. for sleep stages. When [onSelect] is given, tapping or dragging on a slice selects it
 * (the selected slice gets thicker, the others fade) and tapping the inner hole clears the selection.
 */
@Composable
fun Donut(
    slices: List<Slice>, modifier: Modifier = Modifier, stroke: Dp = 22.dp,
    selected: Int? = null, onSelect: ((Int?) -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val reveal = remember(slices) { Animatable(0f) }
    LaunchedEffect(slices) { reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val total = slices.sumOf { it.minutes }.coerceAtLeast(1L).toFloat()
    val touch = if (onSelect == null) Modifier else Modifier.pointerInput(slices) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            fun sliceAt(pos: Offset): Int? {
                val cx = size.width / 2f; val cy = size.height / 2f
                val dx = pos.x - cx; val dy = pos.y - cy
                val dist = hypot(dx, dy)
                val outer = minOf(size.width, size.height) / 2f
                val inner = (outer - stroke.toPx() - 10.dp.toPx()).coerceAtLeast(0f)
                if (dist in inner..outer) {
                    var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    deg = ((deg + 90f) % 360f + 360f) % 360f
                    var acc = 0f
                    var hitIdx: Int? = null
                    slices.forEachIndexed { i, sl ->
                        val sweep = 360f * sl.minutes / total
                        if (deg >= acc && deg < acc + sweep) hitIdx = i
                        acc += sweep
                    }
                    return hitIdx
                }
                return if (dist < inner) null else null
            }
            var dragging = false
            var last: Int? = null
            var has = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed) break
                if (!change.pressed) {
                    if (!dragging) onSelect?.invoke(sliceAt(down.position))
                    break
                }
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (!dragging) {
                    if (abs(dx) >= slop || abs(dy) >= slop) {
                        if (abs(dx) >= abs(dy)) dragging = true else break // vertical scroll
                    }
                }
                if (dragging) {
                    val hit = sliceAt(change.position)
                    if (!has || hit != last) { has = true; last = hit; onSelect?.invoke(hit) }
                    change.consume()
                }
            }
        }
    }
    // Describe only the ring itself; the centre text is separate content and stays readable for TalkBack.
    val chartSem = if (contentDescription.isNullOrBlank()) Modifier
    else Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().then(touch).then(chartSem)) {
            val s = stroke.toPx()
            val d = size.minDimension - s
            val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            var start = -90f
            slices.forEachIndexed { i, sl ->
                val full = 360f * (sl.minutes / total) * reveal.value
                val isSel = selected == null || selected == i
                val w = if (selected == i) s + 5.dp.toPx() else s
                val inset = (w - s) / 2f
                if (full > 2f) {
                    drawArc(
                        sl.color.copy(alpha = if (isSel) 1f else 0.3f), start + 1f, full - 2f, false,
                        Offset(tl.x + inset, tl.y + inset), Size(d - 2 * inset, d - 2 * inset),
                        style = Stroke(w, cap = if (selected == i) StrokeCap.Round else StrokeCap.Butt)
                    )
                }
                start += full
            }
        }
        content()
    }
}

/** Thin stacked bar (e.g. a mini sleep-stage breakdown). */
@Composable
fun StackedBar(
    slices: List<Slice>, modifier: Modifier = Modifier, height: Dp = 10.dp, contentDescription: String? = null
) {
    val chartModifier = if (contentDescription.isNullOrBlank()) modifier
    else modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
    Canvas(chartModifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50))) {
        val total = slices.sumOf { it.minutes }.coerceAtLeast(1L).toFloat()
        var x = 0f
        slices.forEach { sl ->
            val w = size.width * sl.minutes / total
            if (w > 0f) drawRect(sl.color, Offset(x, 0f), Size(w, size.height))
            x += w
        }
    }
}

/**
 * Stacked bars of protein (blue), carbs (orange) and fat (lilac) grams per day. Tap or drag across the bars
 * to read the values; tap a legend entry to show or hide that macro.
 */
@Composable
fun StackedMacroChart(
    protein: List<Int>, carbs: List<Int>, fat: List<Int>, labels: List<String>, axisLabels: List<String>,
    modifier: Modifier = Modifier, height: Dp = 120.dp, contentDescription: String? = null
) {
    val haptic = LocalHapticFeedback.current
    var sel by remember(protein, carbs, fat) { mutableStateOf<Int?>(null) }
    var hidden by remember { mutableStateOf(setOf<String>()) }
    val reveal = remember(protein, carbs, fat) { Animatable(0f) }
    LaunchedEffect(protein, carbs, fat) { reveal.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    val n = protein.size.coerceAtLeast(1)
    // Empty state uses the raw data, never the filtered series: a hidden series must stay re-enable-able.
    val rawTotals = protein.indices.map {
        protein.getOrElse(it) { 0 } + carbs.getOrElse(it) { 0 } + fat.getOrElse(it) { 0 }
    }
    val allRawZero = protein.isEmpty() || rawTotals.all { it <= 0 }
    val totals = protein.indices.map {
        (if ("p" in hidden) 0 else protein.getOrElse(it) { 0 }) + (if ("c" in hidden) 0 else carbs.getOrElse(it) { 0 }) +
            (if ("f" in hidden) 0 else fat.getOrElse(it) { 0 })
    }
    val top = (totals.maxOrNull() ?: 0).coerceAtLeast(1)
    val shown = (sel ?: (n - 1)).coerceIn(0, n - 1)
    Column(modifier) {
        if (allRawZero) {
            EmptyChart(height)
        } else {
            Surface(shape = RoundedCornerShape(10.dp), color = Surf2) {
                Text(
                    "${labels.getOrElse(shown) { "" }} · P ${protein.getOrElse(shown) { 0 }} g · C ${carbs.getOrElse(shown) { 0 }} g · F ${fat.getOrElse(shown) { 0 }} g",
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
                Text(stringResource(R.string.chart_macro_max, rawTotals.maxOrNull() ?: 0), color = Muted, fontSize = 9.sp, maxLines = 1)
            }
            val chartSem = if (contentDescription.isNullOrBlank()) Modifier
            else Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
            Canvas(
                Modifier.fillMaxWidth().height(height).then(chartSem).scrubX(protein to (carbs to fat), n) { i ->
                    if (sel != i) {
                        sel = i
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            ) {
                val slot = size.width / n
                val bw = (slot * 0.56f).coerceAtLeast(4.dp.toPx())
                listOf(0.25f, 0.5f, 0.75f).forEach { f ->
                    val gy = size.height * f
                    drawLine(TextPrimary.copy(alpha = 0.08f), Offset(0f, gy), Offset(size.width, gy), 1f)
                }
                for (i in 0 until n) {
                    val p = if ("p" in hidden) 0 else protein.getOrElse(i) { 0 }
                    val c = if ("c" in hidden) 0 else carbs.getOrElse(i) { 0 }
                    val f = if ("f" in hidden) 0 else fat.getOrElse(i) { 0 }
                    if (p + c + f <= 0) continue
                    val x = i * slot + (slot - bw) / 2f
                    val alpha = if (i == shown) 1f else 0.5f
                    var y = 0f
                    fun seg(v: Int, color: Color) {
                        if (v <= 0) return
                        val h = size.height * (v.toFloat() / top) * reveal.value
                        drawRoundRect(color.copy(alpha = alpha), Offset(x, size.height - y - h), Size(bw, h), CornerRadius(3.dp.toPx()))
                        y += h
                    }
                    seg(c, Orange)
                    seg(f, Purple)
                    seg(p, Blue)
                }
            }
            AxisLabels(axisLabels)
        }
        Row(
            Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple("p", stringResource(R.string.nut_short_protein), Blue),
                Triple("c", stringResource(R.string.nut_short_carbs), Orange),
                Triple("f", stringResource(R.string.nut_short_fat), Purple)
            ).forEach { (key, label, color) ->
                val off = key in hidden
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) {
                            hidden = if (off) hidden - key else if (hidden.size >= 2) hidden else hidden + key
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(Modifier.size(6.dp).background(color.copy(alpha = if (off) 0.3f else 1f), RoundedCornerShape(3.dp)))
                    Text(
                        label, color = if (off) Muted.copy(alpha = 0.6f) else Muted, fontSize = 11.sp,
                        textDecoration = if (off) TextDecoration.LineThrough else null
                    )
                }
            }
        }
    }
}
