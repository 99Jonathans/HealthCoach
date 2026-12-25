package com.example.healthcoach.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.saveTargets
import com.example.healthcoach.data.ActivityLevel
import com.example.healthcoach.data.EnergyGoal
import com.example.healthcoach.data.EnergyInput
import com.example.healthcoach.data.EnergyProfile
import com.example.healthcoach.data.EnergyResult
import com.example.healthcoach.data.Tokens
import java.time.LocalDate

@StringRes
private fun activityLabel(a: ActivityLevel): Int = when (a) {
    ActivityLevel.SEDENTARY -> R.string.en_act_sedentary
    ActivityLevel.LIGHT -> R.string.en_act_light
    ActivityLevel.MODERATE -> R.string.en_act_moderate
    ActivityLevel.ACTIVE -> R.string.en_act_active
    ActivityLevel.VERY_ACTIVE -> R.string.en_act_very
}

@StringRes
private fun goalLabel(g: EnergyGoal): Int = when (g) {
    EnergyGoal.LOSE -> R.string.en_goal_lose
    EnergyGoal.MAINTAIN -> R.string.en_goal_maintain
    EnergyGoal.GAIN -> R.string.en_goal_gain
}

private fun fmtKg(v: Double): String {
    val loc = java.util.Locale.getDefault()
    val s = String.format(loc, "%.1f", v)
    val sep = java.text.DecimalFormatSymbols.getInstance(loc).decimalSeparator
    return if (s.endsWith("${sep}0")) s.dropLast(2) else s
}

/**
 * Target calculator (Mifflin-St Jeor): estimates BMR, TDEE and daily targets from sex, age, height,
 * weight, activity and goal. Structured profile keys in Tokens: "sex" ("m"/"f"), "birth_year", "activity_level" (0..4).
 */
@Composable
fun TargetCalculatorCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val tokens = remember { Tokens(ctx) }
    val targets by vm.targets.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val heightCm by vm.heightCm.collectAsStateWithLifecycle()
    val year = remember { LocalDate.now().year }
    var sex by remember { mutableStateOf(tokens.str("sex")?.takeIf { it == "m" || it == "f" } ?: "m") }
    var age by remember { mutableStateOf(EnergyProfile.ageFromBirthYear(tokens.long("birth_year"), year)?.toString() ?: "") }
    var height by remember(heightCm) { mutableStateOf(heightCm?.toString() ?: "") }
    // Filled from the latest weight once, but never overwritten after the user starts typing.
    var weight by remember { mutableStateOf("") }
    var weightTouched by remember { mutableStateOf(false) }
    var activityIdx by remember { mutableStateOf(tokens.long("activity_level").toInt().coerceIn(0, ActivityLevel.entries.size - 1)) }
    var goalIdx by remember { mutableStateOf(tokens.long("energy_goal").toInt().coerceIn(0, EnergyGoal.entries.size - 1)) }
    var result by remember { mutableStateOf<EnergyResult?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(body) {
        if (!weightTouched && weight.isBlank()) {
            body.firstOrNull { it.weightKg != null }?.let { weight = fmtKg(it.weightKg!!) }
        }
    }
    // Any input change makes a previously calculated result stale; require a fresh calculation.
    LaunchedEffect(sex, age, height, weight, activityIdx, goalIdx) {
        result = null
        error = false
    }

    AppCard(stringResource(R.string.en_calc_title), Purple) {
        Text(stringResource(R.string.en_calc_sub), color = Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = sex == "m", onClick = { sex = "m" }, label = { Text(stringResource(R.string.en_male)) })
            FilterChip(selected = sex == "f", onClick = { sex = "f" }, label = { Text(stringResource(R.string.en_female)) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField(stringResource(R.string.en_age), age, Modifier.weight(1f)) { age = it }
            NumField(stringResource(R.string.en_height), height, Modifier.weight(1f)) { height = it }
            OutlinedTextField(
                weight,
                { weightTouched = true; weight = it.replace(',', '.').filter { c -> c.isDigit() || c == '.' }.take(6) },
                Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.en_weight), maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
        Text(stringResource(R.string.en_activity), color = Muted, fontSize = 11.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActivityLevel.entries.forEachIndexed { i, a ->
                FilterChip(selected = activityIdx == i, onClick = { activityIdx = i }, label = { Text(stringResource(activityLabel(a))) })
            }
        }
        Text(stringResource(R.string.en_goal), color = Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EnergyGoal.entries.forEachIndexed { i, g ->
                FilterChip(selected = goalIdx == i, onClick = { goalIdx = i }, label = { Text(stringResource(goalLabel(g))) })
            }
        }
        Text(stringResource(R.string.en_profile_note), color = Muted, fontSize = 11.sp)
        Button(
            onClick = {
                val a = age.toIntOrNull()
                val h = height.toIntOrNull()
                val w = weight.replace(',', '.').toDoubleOrNull()
                val r = if (a != null && h != null && w != null) {
                    EnergyProfile.suggest(EnergyInput(sex, a, h, w, ActivityLevel.fromIndex(activityIdx), EnergyGoal.entries[goalIdx]))
                } else null
                result = r
                error = r == null
                if (r != null && a != null) {
                    tokens.put("sex", sex)
                    tokens.put("birth_year", EnergyProfile.birthYearFromAge(a, year))
                    tokens.put("activity_level", activityIdx.toLong())
                    tokens.put("energy_goal", goalIdx.toLong())
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.en_calc_button)) }
        if (error) Text(stringResource(R.string.en_invalid), color = Warn, fontSize = 12.sp)
        result?.let { r ->
            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Stat(stringResource(R.string.en_bmr), "${r.bmr}")
                Stat(stringResource(R.string.en_tdee), "${r.tdee}")
            }
            Text(
                stringResource(R.string.en_result, r.kcal, r.protein, r.carbs, r.fat, r.fiber),
                color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
            )
            Text(stringResource(R.string.en_result_note, targets.kcal), color = Muted, fontSize = 11.sp)
            FilledTonalButton(
                onClick = {
                    vm.saveTargets(r.kcal, r.protein, r.carbs, r.fat, fiber = r.fiber)
                    height.toIntOrNull()?.let { vm.saveHeight(it) }
                    val a = age.toIntOrNull()
                    if (a != null && EnergyProfile.validAge(a)) {
                        tokens.put("sex", sex)
                        tokens.put("birth_year", EnergyProfile.birthYearFromAge(a, year))
                    }
                    tokens.put("activity_level", activityIdx.toLong())
                    tokens.put("energy_goal", goalIdx.toLong())
                    vm.say(ctx.getString(R.string.en_applied_ok))
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.en_apply)) }
        }
    }
}
