package com.example.healthcoach.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.nutrientBalance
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

@Composable
private fun BalanceRow(label: String, value: String, sub: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
        }
        if (sub.isNotEmpty()) Text(sub, color = Muted, fontSize = 11.sp)
    }
}

private fun gText(v: Int?) = if (v == null) "—" else "$v g"
private fun mgText(v: Int?) = if (v == null) "—" else "%,d mg".format(v)

/** Offline nutrition statistics for the 7 / 14 / 30 days ending on [today]: averages, charts, nutrient balance, best days and streak. */
@Composable
fun NutritionStatsDialog(food: List<Food>, water: List<WaterEntry>, targets: Targets, onDismiss: () -> Unit, today: LocalDate = LocalDate.now()) {
    val ctx = LocalContext.current
    val loc = Locale.getDefault()
    var days by remember { mutableStateOf(7) }
    val s = remember(food, water, targets.protein, days, today) { nutritionStats(today, food, water, targets.protein, days) }
    val bal = remember(food, targets, days, today) { nutrientBalance(today, food, targets, days) }
    val eatenFood = remember(food) { food.filter { !it.planned } }
    val dayLabels = (days - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val dayFmt = DateTimeFormatter.ofPattern("d MMM", loc)
    val longFmt = DateTimeFormatter.ofPattern("EEE d MMM", loc)
    val shortFmt = DateTimeFormatter.ofPattern("d/M")
    fun daySum(d: LocalDate, f: (Food) -> Int) = eatenFood.filter { it.date == d.toString() }.sumOf(f)
    val dailyKcal = dayLabels.map { d -> daySum(d) { it.kcal }.toFloat() }

    val pSub = listOf(
        if (targets.protein > 0) stringResource(R.string.nut_balance_goal_hit, "${targets.protein} g", bal.hitProteinDays, bal.loggedDays) else "",
        if (bal.prevAvgProtein != null) stringResource(R.string.nut_balance_prev, "${bal.prevAvgProtein} g") else ""
    ).filter { it.isNotEmpty() }.joinToString(" · ")
    val cSub = if (bal.prevAvgCarbs != null) stringResource(R.string.nut_balance_prev, "${bal.prevAvgCarbs} g") else ""
    val fSub = if (bal.prevAvgFat != null) stringResource(R.string.nut_balance_prev, "${bal.prevAvgFat} g") else ""
    val fibSub = listOf(
        if (targets.fiber > 0) stringResource(R.string.nut_balance_goal_hit, "${targets.fiber} g", bal.hitFiberDays, bal.loggedDays) else "",
        if (bal.prevAvgFiber != null) stringResource(R.string.nut_balance_prev, "${bal.prevAvgFiber} g") else ""
    ).filter { it.isNotEmpty() }.joinToString(" · ")
    val sugSub = if (targets.sugar > 0) stringResource(R.string.nut_balance_goal_low, "${targets.sugar} g", bal.lowSugarDays, bal.loggedDays) else ""
    val sodSub = if (targets.sodium > 0) stringResource(R.string.nut_balance_goal_low, "%,d mg".format(targets.sodium), bal.lowSodiumDays, bal.loggedDays) else ""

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
                        dailyKcal, dayLabels.map { it.format(longFmt) }, dayLabels.map { it.format(shortFmt) },
                        Pink,
                        { ctx.getString(R.string.nut_stats_high_value, "%,d".format(it.roundToInt())) },
                        height = 110.dp, goal = targets.kcal.takeIf { it > 0 }?.toFloat()
                    )
                    if (targets.kcal > 0) Text(
                        stringResource(R.string.chart_goal_value, "%,d kcal".format(targets.kcal)),
                        color = Gold, fontSize = 11.sp
                    )
                    SectionTitle(stringResource(R.string.nut_stats_macro_chart))
                    StackedMacroChart(
                        protein = dayLabels.map { d -> daySum(d) { it.protein } },
                        carbs = dayLabels.map { d -> daySum(d) { it.carbs } },
                        fat = dayLabels.map { d -> daySum(d) { it.fat } },
                        labels = dayLabels.map { it.format(longFmt) },
                        axisLabels = dayLabels.map { it.format(shortFmt) },
                        height = 110.dp,
                        contentDescription = stringResource(R.string.a11y_chart_macros)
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
                            if (s.bestStreak > 0) pluralStringResource(R.plurals.nut_stats_streak_value, s.bestStreak, s.bestStreak) else "—",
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
                    HorizontalDivider(color = Line.copy(alpha = 0.6f))
                    SectionTitle(stringResource(R.string.nut_stats_balance))
                    if (bal.loggedDays == 0) {
                        Text(stringResource(R.string.nut_balance_empty), color = Muted, fontSize = 13.sp)
                    } else {
                        BalanceRow(stringResource(R.string.nut_short_protein), gText(bal.avgProtein), pSub, Blue)
                        BalanceRow(stringResource(R.string.nut_short_carbs), gText(bal.avgCarbs), cSub, Orange)
                        BalanceRow(stringResource(R.string.nut_short_fat), gText(bal.avgFat), fSub, Purple)
                        BalanceRow(stringResource(R.string.nut_fiber), gText(bal.avgFiber), fibSub, Green)
                        BalanceRow(stringResource(R.string.nut_sugar), gText(bal.avgSugar), sugSub, Orange)
                        BalanceRow(stringResource(R.string.nut_sodium), mgText(bal.avgSodium), sodSub, Blue)
                    }
                }
            }
        }
    )
}
