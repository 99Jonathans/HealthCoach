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
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

val DeepColor = Color(0xFF6C5CE7)
val RemColor = Blue
val LightColor = Color(0xFFB9A7FF)
val AwakeColor = Orange

class Slice(val label: String, val minutes: Long, val color: Color)
class RingSpec(val progress: Float, val color: Color)

fun stageSlices(ctx: Context, d: Daily) = listOf(
    Slice(ctx.getString(R.string.chart_stage_deep), d.deepMin, DeepColor), Slice(ctx.getString(R.string.chart_stage_rem), d.remMin, RemColor),
    Slice(ctx.getString(R.string.chart_stage_light), d.lightMin, LightColor), Slice(ctx.getString(R.string.chart_stage_awake), d.awakeMin, AwakeColor)
)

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
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var last = -1
        fun pick(x: Float) {
            if (n <= 0 || size.width <= 0) return
            val idx = (x / (size.width.toFloat() / n)).toInt().coerceIn(0, n - 1)
            if (idx != last) { last = idx; onPick(idx) }
        }
        pick(down.position.x)
        down.consume()
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: break
            if (!change.pressed) break
            pick(change.position.x)
            change.consume()
        }
    }
}

/** Single animated progress ring (Apple Fitness style). */
@Composable
fun Ring(
    progress: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "ring")
    Box(
        modifier.background(Brush.radialGradient(listOf(color.copy(alpha = 0.14f), Color.Transparent)), CircleShape),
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
    zeroBased: Boolean = true, height: Dp = 140.dp
) {
    val haptic = LocalHapticFeedback.current
    var sel by remember(values) { mutableStateOf<Int?>(null) }
    val reveal = remember(values) { Animatable(0f) }
    LaunchedEffect(values) { reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val n = values.size.coerceAtLeast(1)
    val nn = values.filterNotNull()
    if (nn.isEmpty()) { EmptyChart(height); return }
    val hi0 = max(nn.maxOrNull() ?: 0f, goal ?: 0f)
    val lo: Float
    val hi: Float
    if (zeroBased) {
        lo = 0f; hi = hi0.coerceAtLeast(1f) * 1.12f
    } else {
        val mn = nn.minOrNull() ?: 0f
        val span = (hi0 - mn).coerceAtLeast(0.5f)
        lo = mn - span * 0.25f; hi = hi0 + span * 0.25f
    }

    Column(modifier) {
        val s = sel
        Surface(shape = RoundedCornerShape(10.dp), color = Surf2) {
            Text(
                if (s != null && values.getOrNull(s) != null) "${labels.getOrElse(s) { "" }} \u00B7 ${format(values[s]!!)}" else stringResource(R.string.chart_tap_details),
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                color = if (s != null) color else Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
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

            goal?.let { g ->
                drawLine(
                    Gold.copy(alpha = 0.6f), Offset(0f, py(g)), Offset(size.width, py(g)), 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f))
                )
            }
            val segs = ArrayList<List<Int>>()
            var cur = ArrayList<Int>()
            values.forEachIndexed { i, v ->
                if (v == null) { if (cur.isNotEmpty()) { segs += cur; cur = ArrayList() } } else cur += i
            }
            if (cur.isNotEmpty()) segs += cur

            clipRect(right = size.width * reveal.value) {
                for (seg in segs) {
                    val line = Path()
                    seg.forEachIndexed { k, i ->
                        val x = px(i); val y = py(values[i]!!)
                        if (k == 0) line.moveTo(x, y) else {
                            val x0 = px(seg[k - 1]); val y0 = py(values[seg[k - 1]]!!)
                            line.cubicTo((x0 + x) / 2f, y0, (x0 + x) / 2f, y, x, y)
                        }
                    }
                    if (seg.size > 1) {
                        val fill = Path().apply {
                            addPath(line)
                            lineTo(px(seg.last()), size.height - pad)
                            lineTo(px(seg.first()), size.height - pad)
                            close()
                        }
                        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
                    }
                    drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    if (n <= 31) seg.forEach { i -> drawCircle(color, 3.5.dp.toPx(), Offset(px(i), py(values[i]!!))) }
                }
            }
            sel?.let { i ->
                values.getOrNull(i)?.let { v ->
                    drawLine(color.copy(alpha = 0.4f), Offset(px(i), 0f), Offset(px(i), size.height), 1.dp.toPx())
                    drawCircle(Color.White, 6.5.dp.toPx(), Offset(px(i), py(v)))
                    drawCircle(color, 4.2.dp.toPx(), Offset(px(i), py(v)))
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
    format: (Float) -> String, modifier: Modifier = Modifier, height: Dp = 120.dp, goal: Float? = null
) {
    val haptic = LocalHapticFeedback.current
    var sel by remember(values) { mutableStateOf<Int?>(null) }
    val reveal = remember(values) { Animatable(0f) }
    LaunchedEffect(values) { reveal.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    val n = values.size.coerceAtLeast(1)
    val top = max(values.maxOrNull() ?: 0f, goal ?: 0f).coerceAtLeast(1f)
    if (values.all { it <= 0f }) { EmptyChart(height); return }
    val shown = (sel ?: values.lastIndex).coerceIn(0, values.lastIndex)

    Column(modifier) {
        Surface(shape = RoundedCornerShape(10.dp), color = Surf2) {
            Text(
                "${labels.getOrElse(shown) { "" }} \u00B7 ${format(values[shown])}",
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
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
    content: @Composable BoxScope.() -> Unit = {}
) {
    val reveal = remember(slices) { Animatable(0f) }
    LaunchedEffect(slices) { reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val total = slices.sumOf { it.minutes }.coerceAtLeast(1L).toFloat()
    val touch = if (onSelect == null) Modifier else Modifier.pointerInput(slices) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val cx = size.width / 2f; val cy = size.height / 2f
            val dx = down.position.x - cx; val dy = down.position.y - cy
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
                onSelect?.invoke(hitIdx)
            } else if (dist < inner) {
                onSelect?.invoke(null)
            }
            down.consume()
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().then(touch)) {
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
fun StackedBar(slices: List<Slice>, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50))) {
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
    modifier: Modifier = Modifier, height: Dp = 120.dp
) {
    val haptic = LocalHapticFeedback.current
    var sel by remember(protein, carbs, fat) { mutableStateOf<Int?>(null) }
    var hidden by remember { mutableStateOf(setOf<String>()) }
    val reveal = remember(protein, carbs, fat) { Animatable(0f) }
    LaunchedEffect(protein, carbs, fat) { reveal.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    val n = protein.size.coerceAtLeast(1)
    val totals = protein.indices.map {
        (if ("p" in hidden) 0 else protein[it]) + (if ("c" in hidden) 0 else carbs.getOrElse(it) { 0 }) +
            (if ("f" in hidden) 0 else fat.getOrElse(it) { 0 })
    }
    if (totals.all { it <= 0 }) { EmptyChart(height); return }
    val top = (totals.maxOrNull() ?: 1).coerceAtLeast(1)
    val shown = (sel ?: (n - 1)).coerceIn(0, n - 1)
    Column(modifier) {
        Surface(shape = RoundedCornerShape(10.dp), color = Surf2) {
            Text(
                "${labels.getOrElse(shown) { "" }} · P ${protein.getOrElse(shown) { 0 }} g · C ${carbs.getOrElse(shown) { 0 }} g · F ${fat.getOrElse(shown) { 0 }} g",
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Canvas(
            Modifier.fillMaxWidth().height(height).scrubX(protein to (carbs to fat), n) { i ->
                if (sel != i) {
                    sel = i
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        ) {
            val slot = size.width / n
            val bw = (slot * 0.56f).coerceAtLeast(4.dp.toPx())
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
                        .clickable { hidden = if (off) hidden - key else if (hidden.size >= 2) hidden else hidden + key }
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
