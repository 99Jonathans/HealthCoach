package com.example.healthcoach.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.nutritionStats
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun NutStat(label: String, value: String, sub: String = "", modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label.uppercase(), color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (sub.isNotEmpty()) Text(sub, color = Muted, fontSize = 11.sp, maxLines = 1)
    }
}

/** Offline nutrition statistics for the last 7 / 14 / 30 days: averages, best days, top meal, streak and a bar chart. */
@Composable
fun NutritionStatsDialog(food: List<Food>, water: List<WaterEntry>, proteinTarget: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val loc = Locale.getDefault()
    var days by remember { mutableStateOf(7) }
    val today = LocalDate.now()
    val s = remember(food, water, proteinTarget, days, today) { nutritionStats(today, food, water, proteinTarget, days) }
    val dayLabels = (days - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val dayFmt = DateTimeFormatter.ofPattern("d MMM", loc)
    val longFmt = DateTimeFormatter.ofPattern("EEE d MMM", loc)
    val dailyKcal = dayLabels.map { d -> food.filter { it.date == d.toString() }.sumOf { it.kcal }.toFloat() }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        title = { Text(stringResource(R.string.nut_stats_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 14, 30).forEach { d ->
                        FilterChip(selected = days == d, onClick = { days = d }, label = { Text(stringResource(R.string.nut_stats_days, d)) })
                    }
                }
                if (!s.hasAnyData) {
                    Text(stringResource(R.string.nut_stats_empty), color = Muted, fontSize = 13.sp)
                } else {
                    SectionTitle(stringResource(R.string.nut_stats_kcal_chart))
                    BarChart(
                        dailyKcal, dayLabels.map { it.format(longFmt) }, dayLabels.map { it.format(DateTimeFormatter.ofPattern("d/M")) },
                        Pink,
                        { ctx.getString(R.string.nut_stats_high_value, "%,d".format(it.roundToInt())) },
                        height = 110.dp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        NutStat(stringResource(R.string.nut_stats_logged), "${s.loggedDays} / ${s.days}", modifier = Modifier.weight(1f))
                        NutStat(stringResource(R.string.nut_stats_avg_kcal), s.avgKcal?.let { "%,d".format(it) } ?: "—", modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        NutStat(stringResource(R.string.nut_stats_avg_protein), s.avgProtein?.let { "$it g" } ?: "—", modifier = Modifier.weight(1f))
                        NutStat(stringResource(R.string.nut_stats_avg_water), s.avgWaterMl?.let { "%,d ml".format(it) } ?: "—", modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        NutStat(
                            stringResource(R.string.nut_stats_protein_goal),
                            if (s.proteinTargetSet) "${s.proteinHitDays} / ${s.loggedDays}" else "—",
                            modifier = Modifier.weight(1f)
                        )
                        NutStat(
                            stringResource(R.string.nut_stats_streak),
                            if (s.bestStreak > 0) stringResource(R.string.nut_stats_streak_value, s.bestStreak) else "—",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        NutStat(
                            stringResource(R.string.nut_stats_high),
                            s.highKcalDay?.let { "%,d kcal".format(it.kcal) } ?: "—",
                            s.highKcalDay?.let { runCatching { LocalDate.parse(it.date).format(dayFmt) }.getOrDefault(it.date) } ?: "",
                            Modifier.weight(1f)
                        )
                        NutStat(
                            stringResource(R.string.nut_stats_low),
                            s.lowKcalDay?.let { "%,d kcal".format(it.kcal) } ?: "—",
                            s.lowKcalDay?.let { runCatching { LocalDate.parse(it.date).format(dayFmt) }.getOrDefault(it.date) } ?: "",
                            Modifier.weight(1f)
                        )
                    }
                    NutStat(
                        stringResource(R.string.nut_stats_top_meal),
                        s.topMeal?.let { mealLabel(ctx, it.meal) } ?: "—",
                        s.topMeal?.let { stringResource(R.string.nut_stats_meal_total, it.kcal) } ?: ""
                    )
                }
            }
        }
    )
}
