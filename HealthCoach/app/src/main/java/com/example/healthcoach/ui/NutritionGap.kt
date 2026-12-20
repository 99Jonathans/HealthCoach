package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import kotlin.math.roundToInt

/**
 * Energy share of the three macros in percent (protein and carbs 4 kcal/g, fat 9 kcal/g).
 * Returns 0/0/0 when nothing is logged yet. Values are rounded so they add up to 100.
 */
fun macroPercentages(protein: Int, carbs: Int, fat: Int): Triple<Int, Int, Int> {
    val p = protein.coerceAtLeast(0) * 4
    val c = carbs.coerceAtLeast(0) * 4
    val f = fat.coerceAtLeast(0) * 9
    val sum = p + c + f
    if (sum <= 0) return Triple(0, 0, 0)
    val pp = (p * 100.0 / sum).roundToInt()
    val cp = (c * 100.0 / sum).roundToInt()
    val fp = (100 - pp - cp).coerceAtLeast(0)
    return Triple(pp, cp, fp)
}

/** Thin stacked bar (protein = blue, carbs = amber, fat = lilac) with an optional legend. */
@Composable
fun MacroSplitBar(protein: Int, carbs: Int, fat: Int, modifier: Modifier = Modifier, showLegend: Boolean = true) {
    val (p, c, f) = macroPercentages(protein, carbs, fat)
    if (p + c + f == 0) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Line.copy(alpha = 0.5f))
        ) {
            if (p > 0) Box(Modifier.weight(p.toFloat()).fillMaxHeight().background(Blue))
            if (c > 0) Box(Modifier.weight(c.toFloat()).fillMaxHeight().background(Orange))
            if (f > 0) Box(Modifier.weight(f.toFloat()).fillMaxHeight().background(Purple))
        }
        if (showLegend) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MacroLegend(stringResource(R.string.nut_short_protein), p, Blue)
            MacroLegend(stringResource(R.string.nut_short_carbs), c, Orange)
            MacroLegend(stringResource(R.string.nut_short_fat), f, Purple)
        }
    }
}

@Composable
private fun MacroLegend(label: String, pct: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(6.dp).background(color, RoundedCornerShape(3.dp)))
        Text(stringResource(R.string.nut_macro_legend, label, pct), color = Muted, fontSize = 11.sp, maxLines = 1)
    }
}

/**
 * Visual nutrient balance for the AI coach (Nutrition tab and full chat): what is still open today
 * (ring = calories left, three macro tiles = grams left, pills = fiber and water) instead of only text.
 */
@Composable
fun NutritionGapCard(
    kcal: Int, protein: Int, carbs: Int, fat: Int, fiber: Int, sodium: Int,
    targets: Targets, water: Int, waterGoal: Int, modifier: Modifier = Modifier,
    dateLabel: String? = null, accent: Color = Pink
) {
    val hasTarget = targets.kcal > 0
    val remKcal = targets.kcal - kcal
    val over = hasTarget && remKcal < 0
    val headerRight = listOfNotNull(
        dateLabel,
        if (hasTarget) stringResource(R.string.chat_gap_total, "%,d".format(kcal), "%,d".format(targets.kcal)) else "%,d kcal".format(kcal)
    ).joinToString(" \u00B7 ")
    Surface(
        modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Surf2.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_gap_title), color = accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text(headerRight, color = Muted, fontSize = 11.sp, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Ring(
                    progress = if (hasTarget) kcal.toFloat() / targets.kcal else 0f,
                    color = if (over) Warn else accent, modifier = Modifier.size(60.dp), stroke = 6.dp
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when {
                                !hasTarget -> "%,d".format(kcal)
                                over -> "+%,d".format(-remKcal)
                                else -> "%,d".format(remKcal)
                            },
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1
                        )
                        Text(
                            when {
                                !hasTarget -> stringResource(R.string.chat_gap_kcal)
                                over -> stringResource(R.string.chat_gap_over)
                                else -> stringResource(R.string.chat_gap_left)
                            },
                            color = if (over) Warn else Muted, fontSize = 8.5.sp, maxLines = 1
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GapMacro(stringResource(R.string.nut_short_protein), protein, targets.protein, Blue, Modifier.weight(1f))
                        GapMacro(stringResource(R.string.nut_short_carbs), carbs, targets.carbs, Orange, Modifier.weight(1f))
                        GapMacro(stringResource(R.string.nut_short_fat), fat, targets.fat, Purple, Modifier.weight(1f))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GapPill(
                    stringResource(R.string.nut_fiber), "$fiber / ${targets.fiber} g",
                    if (targets.fiber > 0) fiber.toFloat() / targets.fiber else 0f, Green, Modifier.weight(1f)
                )
                GapPill(
                    stringResource(R.string.chat_gap_water), "%,d / %,d ml".format(water, waterGoal),
                    if (waterGoal > 0) water.toFloat() / waterGoal else 0f, Blue, Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun GapMacro(label: String, value: Int, target: Int, color: Color, modifier: Modifier = Modifier) {
    val over = target > 0 && value > target
    val left = (target - value).coerceAtLeast(0)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Muted, fontSize = 9.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                target <= 0 -> "$value g"
                left > 0 -> "$left g"
                else -> "\u2713"
            },
            fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            color = if (over) Warn else TextPrimary
        )
        LinearProgressIndicator(
            progress = { if (target > 0) (value.toFloat() / target).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(3.5.dp), color = if (over) Warn else color,
            trackColor = color.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
    }
}

@Composable
private fun GapPill(label: String, value: String, progress: Float, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(Surf, RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label, color = Muted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(2.5.dp), color = color,
            trackColor = color.copy(alpha = 0.16f), strokeCap = StrokeCap.Round, drawStopIndicator = {}
        )
    }
}
