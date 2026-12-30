package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.DEFAULT_PLATES_KG
import com.example.healthcoach.data.OneRmFormula
import com.example.healthcoach.data.STARTER_PLANS
import com.example.healthcoach.data.StarterPlan
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.fmtW
import com.example.healthcoach.data.formatWeight
import com.example.healthcoach.data.oneRepMax
import com.example.healthcoach.data.platesPerSide
import com.example.healthcoach.data.warmupSets
import kotlin.math.roundToInt

/** Parses a plate list like "25 20 15 10 5 2.5 1.25" (spaces or semicolons; decimal comma allowed). */
private fun parsePlates(text: String): List<Double> =
    text.split(Regex("[;\\s]+")).mapNotNull {
        it.trim().replace(',', '.').toDoubleOrNull()?.takeIf { v -> v >= 0.25 && v <= 500.0 }
    }.distinct().sortedDescending()

/**
 * Plate calculator with the user's bar and plates (stored in Tokens). Used in the Tools tab and
 * inside the live workout options, so both always show the same setup.
 */
@Composable
fun PlateCalculatorContent(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val tokens = remember { Tokens(ctx) }
    var target by rememberSaveable { mutableStateOf("") }
    var barText by rememberSaveable {
        mutableStateOf(
            tokens.str("plate_bar_kg")?.toDoubleOrNull()?.takeIf { it in 0.0..500.0 }?.let { formatWeight(it) } ?: "20"
        )
    }
    var platesText by rememberSaveable {
        mutableStateOf(
            tokens.str("plate_plates_kg")?.takeIf { it.isNotBlank() }
                ?: DEFAULT_PLATES_KG.joinToString(" ") { formatWeight(it) }
        )
    }
    LaunchedEffect(barText, platesText) {
        val bar = barText.trim().replace(',', '.').toDoubleOrNull()
        if (bar != null && bar in 0.0..500.0) tokens.put("plate_bar_kg", bar.toString())
        // A 0 kg bar is allowed (dumbbells); keep the same range here and in the result below.
        val plates = parsePlates(platesText)
        if (plates.isNotEmpty()) tokens.put("plate_plates_kg", plates.joinToString(" "))
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            target,
            { v -> target = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
            Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.r2_plate_target, "kg"), maxLines = 1, fontSize = 12.sp) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            shape = RoundedCornerShape(12.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                barText,
                { v -> barText = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(5) },
                Modifier.weight(0.7f), singleLine = true,
                label = { Text(stringResource(R.string.r2_plate_bar, "kg"), maxLines = 1, fontSize = 11.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(12.dp)
            )
            OutlinedTextField(
                platesText,
                { v -> platesText = v.filter { c -> c.isDigit() || c == '.' || c == ',' || c == ' ' || c == ';' }.take(60) },
                Modifier.weight(1.3f), singleLine = true,
                label = { Text(stringResource(R.string.r2_plate_plates, "kg"), maxLines = 1, fontSize = 11.sp) },
                shape = RoundedCornerShape(12.dp)
            )
        }
        val targetKg = target.trim().replace(',', '.').toDoubleOrNull()
        if (targetKg != null && targetKg > 1000.0) {
            Text(stringResource(R.string.t6_plate_too_heavy), color = Warn, fontSize = 11.sp)
        } else if (targetKg != null && targetKg > 0.0) {
            val barKg = barText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..500.0 } ?: 20.0
            val plateList = parsePlates(platesText).ifEmpty { DEFAULT_PLATES_KG }
            val (plates, left) = platesPerSide(targetKg, barKg, plateList)
            val text = when {
                targetKg <= barKg -> stringResource(R.string.r2_plate_bar_only, formatWeight(barKg), "kg")
                plates.isEmpty() -> stringResource(R.string.t2_plate_none)
                else -> {
                    val list = plates.joinToString(" + ") { formatWeight(it) }
                    if (left > 0.01) stringResource(
                        R.string.r2_plate_result_left, list, "kg", formatWeight((left * 100).roundToInt() / 100.0)
                    ) else stringResource(R.string.r2_plate_result, list, "kg")
                }
            }
            Text(
                text, color = if (left > 0.01) Orange else Green, fontSize = 13.sp, fontWeight = FontWeight.Medium
            )
        }
        Text(stringResource(R.string.r2_plate_note), color = Muted, fontSize = 10.5.sp)
    }
}

/** 1RM calculator with Epley and Brzycki and a kg/lb switch. */
@Composable
fun OneRmCalculatorContent(modifier: Modifier = Modifier) {
    var unit by rememberSaveable { mutableStateOf("kg") }
    var weight by rememberSaveable { mutableStateOf("") }
    var reps by rememberSaveable { mutableStateOf("") }
    var formulaName by rememberSaveable { mutableStateOf(OneRmFormula.EPLEY.name) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                weight,
                { v -> weight = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.r2_orm_weight, unit), fontSize = 11.sp, maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(12.dp)
            )
            OutlinedTextField(
                reps,
                { v -> reps = v.filter(Char::isDigit).take(2) },
                Modifier.weight(0.8f), singleLine = true,
                label = { Text(stringResource(R.string.r2_orm_reps), fontSize = 11.sp, maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(12.dp)
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                listOf("kg", "lb").forEach { u ->
                    FilterChip(
                        selected = unit == u,
                        onClick = { unit = u },
                        label = { Text(u, fontSize = 11.sp) },
                        modifier = Modifier.padding(vertical = 1.dp)
                    )
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = formulaName == OneRmFormula.EPLEY.name,
                onClick = { formulaName = OneRmFormula.EPLEY.name },
                label = { Text(stringResource(R.string.r2_orm_epley), fontSize = 12.sp) }
            )
            FilterChip(
                selected = formulaName == OneRmFormula.BRZYCKI.name,
                onClick = { formulaName = OneRmFormula.BRZYCKI.name },
                label = { Text(stringResource(R.string.r2_orm_brzycki), fontSize = 12.sp) }
            )
        }
        val w = weight.trim().replace(',', '.').toDoubleOrNull()
        val r = reps.trim().toIntOrNull()
        val formula = runCatching { OneRmFormula.valueOf(formulaName) }.getOrDefault(OneRmFormula.EPLEY)
        val oneRm = if (w != null && r != null) oneRepMax(w, r, formula) else 0.0
        when {
            oneRm > 0.0 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.r2_orm_result, fmtW((oneRm * 10).roundToInt() / 10.0), unit),
                    color = Orange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
            }
            weight.isNotBlank() || reps.isNotBlank() -> Text(
                stringResource(R.string.r2_orm_invalid), color = Warn, fontSize = 11.sp
            )
            else -> Text(stringResource(R.string.t5_orm_hint), color = Muted, fontSize = 11.sp)
        }
        // Small percentage table for common rep targets (uses the same formula).
        if (oneRm > 0.0) {
            val rows = listOf(5 to 0.87, 8 to 0.80, 10 to 0.75, 12 to 0.70)
            Text(
                rows.joinToString("  ·  ") { (rep, pct) ->
                    "$rep× ${fmtW(((oneRm * pct) * 10).roundToInt() / 10.0)} $unit"
                },
                color = Muted, fontSize = 11.sp
            )
        }
    }
}

/** Warm-up ramp for a working weight, using the same rule as the live workout. */
@Composable
fun WarmupCalculatorContent(modifier: Modifier = Modifier) {
    val lbPerKg = 2.20462262
    val kgPerLb = 0.45359237
    var unit by rememberSaveable { mutableStateOf("kg") }
    var weight by rememberSaveable { mutableStateOf("") }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                weight,
                { v -> weight = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.t6_warmup_weight, unit), fontSize = 11.sp, maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(12.dp)
            )
            listOf("kg", "lb").forEach { u ->
                FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u, fontSize = 11.sp) })
            }
        }
        val raw = weight.trim().replace(',', '.').toDoubleOrNull()
        val kg = when {
            raw == null || raw <= 0.0 || !raw.isFinite() -> 0.0
            unit == "lb" -> raw * kgPerLb
            else -> raw
        }
        val sets = if (kg > 0.0) warmupSets(kg, unit) else emptyList()
        if (sets.isNotEmpty()) {
            sets.forEach { w ->
                val shown = if (unit == "lb") formatWeight(((w.weightKg * lbPerKg) * 10).roundToInt() / 10.0) else formatWeight(w.weightKg)
                Text(
                    stringResource(R.string.t6_warmup_row, shown, unit, w.reps),
                    color = Orange, fontSize = 13.sp, fontWeight = FontWeight.Medium
                )
            }
            Text(stringResource(R.string.t6_warmup_tool_desc), color = Muted, fontSize = 10.5.sp)
        } else if (weight.isNotBlank()) {
            Text(stringResource(R.string.t6_warmup_none), color = Muted, fontSize = 11.sp)
        } else {
            Text(stringResource(R.string.t6_warmup_tool_desc), color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
fun starterPlanTitle(id: String): String = stringResource(
    when (id) {
        "ppl3" -> R.string.t5_plan_ppl_title
        "upper_lower" -> R.string.t5_plan_ul_title
        else -> R.string.t5_plan_fb_title
    }
)

@Composable
fun starterPlanDescription(id: String): String = stringResource(
    when (id) {
        "ppl3" -> R.string.t5_plan_ppl_desc
        "upper_lower" -> R.string.t5_plan_ul_desc
        else -> R.string.t5_plan_fb_desc
    }
)

@Composable
fun starterRoutineName(key: String): String = stringResource(
    when (key) {
        "push" -> R.string.t5_rt_push
        "pull" -> R.string.t5_rt_pull
        "legs" -> R.string.t5_rt_legs
        "upper_a" -> R.string.t5_rt_upper_a
        "lower_a" -> R.string.t5_rt_lower_a
        "upper_b" -> R.string.t5_rt_upper_b
        "lower_b" -> R.string.t5_rt_lower_b
        "full_a" -> R.string.t5_rt_full_a
        else -> R.string.t5_rt_full_b
    }
)

/** Ready-made plans: preview of routines and days, one tap adds all routines with a schedule. */
@Composable
fun TrainingTemplatesDialog(
    onDismiss: () -> Unit,
    onAdd: (planId: String, names: List<String>) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.t5_template_title), maxLines = 2) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.t5_template_note), color = Muted, fontSize = 12.sp)
                STARTER_PLANS.forEach { plan ->
                    val names = plan.routines.map { starterRoutineName(it.nameKey) }
                    TemplatePlanCard(plan) {
                        onAdd(plan.id, names)
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

@Composable
private fun TemplatePlanCard(plan: StarterPlan, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.45f), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(starterPlanTitle(plan.id), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(starterPlanDescription(plan.id), color = Muted, fontSize = 11.5.sp)
        val parts = plan.routines.map { r ->
            val names = starterRoutineName(r.nameKey)
            val days = r.days.sorted().map { weekdayLabel(it) }.joinToString("/")
            "$names ($days)"
        }
        Text(parts.joinToString("  ·  "), color = Orange, fontSize = 11.sp, lineHeight = 15.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.t5_template_routines, plan.routines.size),
                Modifier.weight(1f), color = Muted, fontSize = 11.sp
            )
            Button(
                onClick = onAdd,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp)
            ) { Text(stringResource(R.string.t5_template_add), fontSize = 12.sp) }
        }
    }
}
