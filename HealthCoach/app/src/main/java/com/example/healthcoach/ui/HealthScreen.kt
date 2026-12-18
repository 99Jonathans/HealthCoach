package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import java.time.format.TextStyle as DayStyle

/** Weekly averages for long ranges (30 / 90 days) so charts stay readable. */
private fun weeklyBuckets(days: List<LocalDate>, values: List<Float?>): Triple<List<Float?>, List<String>, List<String>> {
    val long = DateTimeFormatter.ofPattern("'Week of' d MMM")
    val short = DateTimeFormatter.ofPattern("d/M")
    val groups = LinkedHashMap<LocalDate, MutableList<Float>>()
    days.forEachIndexed { i, d ->
        val key = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val list = groups.getOrPut(key) { mutableListOf() }
        values.getOrNull(i)?.let { list.add(it) }
    }
    return Triple(
        groups.values.map { if (it.isEmpty()) null else it.average().toFloat() },
        groups.keys.map { it.format(long) }, groups.keys.map { it.format(short) }
    )
}

@Composable
private fun ScoreBar(label: String, value: Int, max: Int, color: Color, trailing: String = "$value/$max") {
    Column {
        Row {
            Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(trailing, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { if (max > 0) (value.toFloat() / max).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(5.dp), color = color, trackColor = color.copy(alpha = 0.16f),
            strokeCap = StrokeCap.Round
        )
    }
}

/** Health tab: readiness, sleep (score breakdown, debt, consistency), activity, heart rate and body trends (7/14/30/90 days). */
@Composable
fun HealthScreen(vm: MainViewModel, onAskCoach: () -> Unit, onOpenSettings: () -> Unit) {
    val daily by vm.daily.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableStateOf(7) }
    var showWeight by remember { mutableStateOf(false) }

    val today = LocalDate.now()
    val loc = Locale.getDefault()
    val byDate = daily.associateBy { it.date }
    val days = (range - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val rows = days.map { byDate[it.toString()] }
    val readout = days.map { it.format(DateTimeFormatter.ofPattern("EEE d MMM")) }
    val axis = days.map {
        when {
            range <= 7 -> it.dayOfWeek.getDisplayName(DayStyle.NARROW, loc)
            range <= 14 -> it.dayOfMonth.toString()
            else -> it.format(DateTimeFormatter.ofPattern("d/M"))
        }
    }
    val sleepHours = rows.map { r -> r?.sleepMin?.takeIf { it > 0 }?.let { it / 60f } }
    val steps = rows.map { r -> r?.steps?.takeIf { it > 0 }?.toFloat() }
    val lowHr = rows.map { r -> r?.minHr?.takeIf { it > 0 }?.toFloat() }
    val lastSleep = daily.firstOrNull { it.sleepMin > 0 }
    val td = byDate[today.toString()]
    val ready = remember(daily, workouts) { readiness(daily, workouts) }
    val debt = remember(daily) { sleepDebtMin(daily) }
    val consistency = remember(daily) { sleepConsistency(daily) }
    val insight = remember(daily, workouts) { sleepTrainingInsight(daily, workouts) }

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScreenHeader("Health", "Readiness, sleep, activity & body") {
                IconButton(onClick = onAskCoach) { Icon(Icons.Filled.AutoAwesome, "Ask sleep coach") }
            }
        }
        if (daily.isEmpty() && body.isEmpty()) {
            item {
                EmptyState(
                    Icons.Filled.Favorite, "No health data yet",
                    "Connect Health Connect so your Pixel Watch sleep, steps and heart rate show up here. The first sync pulls up to 90 days.",
                    "Open Sources", onOpenSettings
                )
            }
            item {
                AppCard("BODY", Blue) {
                    Text("You can also add your weight manually.", color = Muted, fontSize = 13.sp)
                    FilledTonalButton(onClick = { showWeight = true }) { Text("+ Add weight") }
                }
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 14, 30, 90).forEach { r ->
                        FilterChip(selected = range == r, onClick = { range = r }, label = { Text("$r days") })
                    }
                }
            }

            // ---- Readiness ----
            if (ready != null) item {
                AppCard("READINESS", Green) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Ring(ready.score / 100f, scoreColor(ready.score), Modifier.size(104.dp), 12.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${ready.score}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(scoreLabel(ready.score), color = Muted, fontSize = 11.sp)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ready.parts.forEach { p -> ScoreBar(p.label, p.score, 100, scoreColor(p.score), "${p.score} \u00B7 ${p.weight}%") }
                        }
                    }
                    ready.parts.forEach { Text("${it.label}: ${it.detail}", color = Muted, fontSize = 11.sp) }
                    Text("App-computed estimate, not medical advice.", color = Muted, fontSize = 10.sp)
                }
            }

            // ---- Trend insight ----
            if (insight != null) item {
                AppCard("TREND INSIGHT", Blue) {
                    Text(insight, style = MaterialTheme.typography.bodyMedium)
                    Text("Sleep vs training over the last 30 days. A correlation, not proof of cause.", color = Muted, fontSize = 11.sp)
                }
            }

            // ---- Sleep ----
            item {
                AppCard("SLEEP", Purple) {
                    if (lastSleep == null) Text("No sleep recorded yet \u2014 wear your watch tonight.", color = Muted, fontSize = 13.sp)
                    else {
                        val slices = stageSlices(lastSleep)
                        val total = slices.sumOf { it.minutes }.coerceAtLeast(1L)
                        val score = sleepScore(lastSleep)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Donut(slices, Modifier.size(130.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(hm(lastSleep.sleepMin), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    Text("asleep", color = Muted, fontSize = 11.sp)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                slices.forEach { s ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).background(s.color, CircleShape))
                                        Spacer(Modifier.width(8.dp))
                                        Text(s.label, Modifier.weight(1f), fontSize = 13.sp)
                                        Text("${hm(s.minutes)} \u00B7 ${s.minutes * 100 / total}%", color = Muted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Sleep score ", color = Muted, fontSize = 13.sp)
                            Text("$score", color = scoreColor(score), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(" \u00B7 ${scoreLabel(score)}", fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            Text(LocalDate.parse(lastSleep.date).format(DateTimeFormatter.ofPattern("'Night ending' EEE d MMM")), color = Muted, fontSize = 11.sp)
                        }
                        sleepParts(lastSleep).forEach { ScoreBar(it.label, it.points, it.max, Purple) }
                        HorizontalDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat("Sleep debt (7 nights)", if (debt == 0L) "none" else hm(debt))
                            Stat("Consistency", consistency?.let { "$it / 100" } ?: "\u2014", if (consistency == null) "needs 4+ nights" else "")
                        }
                        Text(
                            if (debt == 0L) "No sleep debt over the last 7 nights \u2014 you are well rested."
                            else "You are ${hm(debt)} short of 8 h over the last ${daily.filter { it.sleepMin > 0 }.take(7).size} nights \u2014 aim for an earlier bedtime.",
                            color = Muted, fontSize = 12.sp
                        )
                        if (consistency != null) Text(
                            when {
                                consistency >= 80 -> "Bedtime and duration are regular \u2014 good sleep hygiene."
                                consistency >= 60 -> "Your sleep varies a little. A fixed wake-up time helps."
                                else -> "Your sleep is irregular \u2014 keep a steady sleep window."
                            },
                            color = Muted, fontSize = 12.sp
                        )
                    }
                    HorizontalDivider()
                    val sleepChart = if (range >= 30) weeklyBuckets(days, sleepHours) else Triple(sleepHours, readout, axis)
                    SectionTitle("Sleep duration \u00B7 goal 8 h" + if (range >= 30) " \u00B7 weekly avg" else "")
                    LineChart(sleepChart.first, sleepChart.second, sleepChart.third, Purple, format = { hm((it * 60).roundToInt().toLong()) }, goal = 8f)
                    val logged = sleepChart.first.filterNotNull()
                    if (logged.isNotEmpty()) Text("Average ${hm((logged.average() * 60).roundToInt().toLong())} over ${logged.size} ${if (range >= 30) "weeks" else "nights"}", color = Muted, fontSize = 12.sp)
                }
            }

            // ---- Activity ----
            item {
                AppCard("ACTIVITY", Green) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Ring((td?.steps ?: 0L) / 10_000f, Green, Modifier.size(104.dp), 12.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("%,d".format(td?.steps ?: 0L), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text("steps today", color = Muted, fontSize = 10.sp)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stat("Burned", "${(td?.kcalBurned ?: 0.0).roundToInt()} kcal")
                            Stat("Heart rate", if ((td?.avgHr ?: 0L) > 0) "avg ${td?.avgHr} \u00B7 ${td?.minHr}\u2013${td?.maxHr}" else "\u2014")
                        }
                    }
                    HorizontalDivider()
                    val stepChart = if (range >= 30) weeklyBuckets(days, steps) else Triple(steps, readout, axis)
                    SectionTitle("Steps \u00B7 goal 10,000" + if (range >= 30) " \u00B7 weekly avg" else "")
                    LineChart(stepChart.first, stepChart.second, stepChart.third, Green, format = { "%,d steps".format(it.roundToInt()) }, goal = 10_000f)
                    val logged = stepChart.first.filterNotNull()
                    if (logged.isNotEmpty()) Text("Average %,d steps per ${if (range >= 30) "week-day" else "day"}".format(logged.average().roundToInt()), color = Muted, fontSize = 12.sp)
                }
            }

            // ---- Heart rate ----
            item {
                AppCard("LOWEST HEART RATE", Pink) {
                    LineChart(lowHr, readout, axis, Pink, format = { "${it.roundToInt()} bpm" }, zeroBased = false, height = 110.dp)
                    val logged = lowHr.filterNotNull()
                    if (logged.isNotEmpty()) Text("Average ${logged.average().roundToInt()} bpm \u00B7 a falling trend usually means better recovery", color = Muted, fontSize = 12.sp)
                }
            }

            // ---- Body ----
            item {
                val zone = ZoneId.systemDefault()
                val byDay = body.filter { it.weightKg != null }
                    .groupBy { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
                    .mapValues { (_, l) -> l.maxByOrNull { it.ts }!!.weightKg!!.toFloat() }
                val fatByDay = body.filter { it.fatPct != null }
                    .groupBy { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
                    .mapValues { (_, l) -> l.maxByOrNull { it.ts }!!.fatPct!!.toFloat() }
                val span = if (range >= 90) 90 else 30
                val spanDays = (span - 1 downTo 0).map { today.minusDays(it.toLong()) }
                val weights = spanDays.map { byDay[it] }
                val fats = spanDays.map { fatByDay[it] }
                val latest = body.firstOrNull { it.weightKg != null }
                val fat = body.firstOrNull { it.fatPct != null }
                AppCard("BODY", Blue) {
                    if (latest == null) Text("No weight data yet \u2014 add one manually or let your scale app write to Health Connect.", color = Muted, fontSize = 13.sp)
                    else {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat("Weight", "%.1f kg".format(latest.weightKg))
                            if (fat != null) Stat("Body fat", "%.1f %%".format(fat.fatPct))
                        }
                        LineChart(
                            weights, spanDays.map { it.format(DateTimeFormatter.ofPattern("EEE d MMM")) },
                            spanDays.map { it.format(DateTimeFormatter.ofPattern("d/M")) }, Blue,
                            format = { "%.1f kg".format(it) }, zeroBased = false
                        )
                        val first = weights.firstOrNull { it != null }
                        val last = weights.lastOrNull { it != null }
                        if (first != null && last != null) Text("%+.1f kg over the last $span days".format(last - first), color = Muted, fontSize = 12.sp)
                        val ff = fats.firstOrNull { it != null }
                        val lf = fats.lastOrNull { it != null }
                        if (ff != null && lf != null && fats.count { it != null } >= 2)
                            Text("%+.1f %% body fat over the last $span days".format(lf - ff), color = Muted, fontSize = 12.sp)
                    }
                    FilledTonalButton(onClick = { showWeight = true }) { Text("+ Add weight") }
                }
            }
        }
    }

    if (showWeight) WeightDialog(onDismiss = { showWeight = false }) { kg, fat -> vm.addWeight(kg, fat) }
}
