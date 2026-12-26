package com.example.healthcoach.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.Portion
import com.example.healthcoach.data.Product
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.normalizeMeal
import com.example.healthcoach.data.suggestedMeal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun WaterCard(ml: Int, goal: Int, onAdd: (Int) -> Unit, onUndo: () -> Unit, onSetGoal: (Int) -> Unit = {}) {
    val haptic = LocalHapticFeedback.current
    var editGoal by remember { mutableStateOf(false) }
    var customAmount by remember { mutableStateOf(false) }
    val p by animateFloatAsState((ml.toFloat() / goal).coerceIn(0f, 1f), label = "water")
    AppCard(stringResource(R.string.nut_water_title), Blue, trailing = {
        TextButton(onClick = { editGoal = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.nut_goal), fontSize = 12.sp) }
    }) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%,d".format(ml), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.nut_of_goal_ml, "%,d".format(goal)), color = Muted, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            if (ml >= goal) Text(stringResource(R.string.nut_goal_reached), color = Green, fontSize = 12.sp)
        }
        LinearProgressIndicator(
            progress = { p }, color = Blue, trackColor = Blue.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)), drawStopIndicator = {}
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(250, 500).forEach { v ->
                FilledTonalButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onAdd(v) }) { Text("+$v ml") }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onUndo, enabled = ml > 0) { Text(stringResource(R.string.common_undo)) }
        }
        TextButton(onClick = { customAmount = true }, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.plan_custom_amount), fontSize = 12.sp)
        }
    }
    if (editGoal) {
        var v by remember { mutableStateOf(goal.toString()) }
        AppSheet(
            title = stringResource(R.string.nut_water_goal_title), onDismiss = { editGoal = false },
            confirmEnabled = (v.toIntOrNull() ?: 0) in 500..10000,
            onConfirm = { onSetGoal(v.toIntOrNull() ?: goal) }
        ) {
            NumField(stringResource(R.string.nut_water_goal_label), v, Modifier.fillMaxWidth()) { v = it }
            Text(stringResource(R.string.nut_water_goal_hint), color = Muted, fontSize = 12.sp)
        }
    }
    if (customAmount) {
        var v by remember { mutableStateOf("") }
        val amount = v.toIntOrNull() ?: 0
        AppSheet(
            title = stringResource(R.string.plan_custom_amount_title), onDismiss = { customAmount = false },
            confirmEnabled = amount in 1..2000,
            onConfirm = { onAdd(amount) }
        ) {
            NumField(stringResource(R.string.plan_custom_amount_label), v, Modifier.fillMaxWidth()) { v = it }
        }
    }
}

/** Barcode, search or label result: per-100 g values, adjustable portion, saved portions, live totals, meal selector. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortionDialog(
    p: Product, initialGrams: Int? = null, savedPortions: List<Portion> = emptyList(),
    defaultMeal: String = suggestedMeal(),
    onSavePortion: (String, Int) -> Unit = { _, _ -> }, onDeletePortion: (Portion) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, Int, Int, Int, Int, Int, Int, String) -> Unit
) {
    val ctx = LocalContext.current
    var grams by remember(p, initialGrams) { mutableStateOf((initialGrams ?: p.servingG ?: 100).toString()) }
    var meal by remember(p, defaultMeal) { mutableStateOf(normalizeMeal(defaultMeal) ?: suggestedMeal()) }
    var portionLabel by remember { mutableStateOf("") }
    // Editable per-100 g values (correct wrong OpenFoodFacts or label values before saving).
    var editValues by remember { mutableStateOf(false) }
    var kcal100 by remember(p) { mutableStateOf(p.kcal100.roundToInt().toString()) }
    var protein100 by remember(p) { mutableStateOf(p.protein100.roundToInt().toString()) }
    var carbs100 by remember(p) { mutableStateOf(p.carbs100.roundToInt().toString()) }
    var fat100 by remember(p) { mutableStateOf(p.fat100.roundToInt().toString()) }
    var fiber100 by remember(p) { mutableStateOf(p.fiber100.roundToInt().toString()) }
    var sugar100 by remember(p) { mutableStateOf(p.sugar100.roundToInt().toString()) }
    var sodium100 by remember(p) { mutableStateOf(p.sodium100.roundToInt().toString()) }
    fun d(s: String) = s.replace(',', '.').toDoubleOrNull() ?: 0.0
    val k100 = d(kcal100); val p100 = d(protein100); val c100 = d(carbs100); val f100 = d(fat100)
    val fib100 = d(fiber100); val sug100 = d(sugar100); val sod100 = d(sodium100)
    val g = grams.toIntOrNull() ?: 0
    fun v(per100: Double) = (per100 * g / 100.0).roundToInt()
    AppSheet(
        title = p.name, onDismiss = onDismiss, confirmEnabled = g > 0,
        onConfirm = {
            onSave(
                p.name, g, v(k100), v(p100), v(c100), v(f100),
                v(fib100), v(sug100), v(sod100), meal
            )
        }
    ) {
        // Meal first: it is the most important choice before saving and should not hide below the fold.
        Text(stringResource(R.string.food_detail_meal), color = Muted, fontSize = 11.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
        }
        Text(
            stringResource(
                R.string.nut_per_100g,
                k100.roundToInt().toString(), p100.roundToInt().toString(),
                c100.roundToInt().toString(), f100.roundToInt().toString()
            ),
            color = Muted, fontSize = 12.sp
        )
        if (fib100 > 0 || sug100 > 0 || sod100 > 0)
            Text(
                stringResource(
                    R.string.nut_per_100g_extra,
                    fib100.roundToInt().toString(), sug100.roundToInt().toString(), sod100.roundToInt().toString()
                ),
                color = Muted, fontSize = 11.sp
            )
        TextButton(onClick = { editValues = !editValues }, contentPadding = PaddingValues(0.dp)) {
            Text(
                stringResource(if (editValues) R.string.plan_edit_values_hide else R.string.plan_edit_values),
                fontSize = 12.sp
            )
        }
        if (editValues) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumField(stringResource(R.string.nut_calories_kcal), kcal100, Modifier.weight(1f)) { kcal100 = it }
                NumField(stringResource(R.string.nut_protein_g), protein100, Modifier.weight(1f)) { protein100 = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumField(stringResource(R.string.nut_carbs_g), carbs100, Modifier.weight(1f)) { carbs100 = it }
                NumField(stringResource(R.string.nut_fat_g), fat100, Modifier.weight(1f)) { fat100 = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumField(stringResource(R.string.nut_fiber_g_optional), fiber100, Modifier.weight(1f)) { fiber100 = it }
                NumField(stringResource(R.string.nut_sugar_g_optional), sugar100, Modifier.weight(1f)) { sugar100 = it }
            }
            NumField(stringResource(R.string.nut_sodium_mg_optional), sodium100, Modifier.fillMaxWidth()) { sodium100 = it }
        }
        NumField(stringResource(R.string.nut_portion_g), grams, Modifier.fillMaxWidth()) { grams = it }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOfNotNull(p.servingG) + listOf(50, 100, 150, 200)).distinct().forEach { q ->
                AssistChip(onClick = { grams = q.toString() }, label = { Text(stringResource(R.string.nut_grams, q.toString())) })
            }
        }
        if (savedPortions.isNotEmpty()) {
            Text(stringResource(R.string.nut_saved_portions), color = Muted, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                savedPortions.forEach { portion ->
                    InputChip(
                        selected = g == portion.grams,
                        onClick = { grams = portion.grams.toString(); portionLabel = portion.label },
                        label = { Text("${portion.label} · ${portion.grams} g") },
                        trailingIcon = {
                            Box(
                                Modifier.size(24.dp).clickable { onDeletePortion(portion) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Close, stringResource(R.string.common_delete), tint = Muted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                portionLabel, { portionLabel = it.take(24) }, Modifier.weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.nut_portion_name), fontSize = 12.sp) }
            )
            TextButton(
                onClick = { onSavePortion(portionLabel.trim(), g); portionLabel = "" },
                enabled = portionLabel.isNotBlank() && g > 0
            ) { Text(stringResource(R.string.nut_portion_save)) }
        }
        Text(
            stringResource(
                R.string.nut_totals,
                v(k100).toString(), v(p100).toString(), v(c100).toString(), v(f100).toString()
            ),
            fontWeight = FontWeight.SemiBold, color = Green
        )
        Text(
            stringResource(R.string.nut_totals_extra, v(fib100), v(sug100), v(sod100)),
            color = Muted, fontSize = 11.sp
        )
    }
}

/**
 * Describe a meal in own words (typed or spoken). The dietitian AI parses the meal, looks up products and
 * shows the pending confirmation card; nothing is saved before the user taps Confirm there.
 */
@Composable
fun AiLogSheet(
    vm: MainViewModel, initialText: String = "", date: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit, onLog: (String, String?) -> Unit
) {
    val ctx = LocalContext.current
    var text by remember(initialText) { mutableStateOf(initialText) }
    var meal by remember { mutableStateOf<String?>(null) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val heard = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == Activity.RESULT_OK && !heard.isNullOrBlank()) {
            text = if (text.isBlank()) heard else text.trimEnd() + " " + heard
        }
    }
    fun startVoice() {
        try {
            voice.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, ctx.getString(R.string.nut_voice_prompt))
            )
        } catch (e: ActivityNotFoundException) {
            vm.say(ctx.getString(R.string.nut_voice_unavailable))
        }
    }
    AppSheet(
        title = stringResource(R.string.nut_ai_log_title), onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.nut_ai_log_button),
        confirmEnabled = text.isNotBlank(),
        onConfirm = { onLog(text.trim(), meal) }
    ) {
        Text(stringResource(R.string.nut_ai_log_hint), color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            text, { text = it.take(500) }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
            label = { Text(stringResource(R.string.nut_ai_log_label)) },
            placeholder = { Text(stringResource(R.string.nut_ai_log_placeholder)) },
            trailingIcon = {
                IconButton(onClick = { startVoice() }) {
                    Icon(Icons.Filled.Mic, stringResource(R.string.chat_voice_input), tint = Pink)
                }
            }
        )
        Text(stringResource(R.string.nut_ai_log_meal), color = Muted, fontSize = 11.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = meal == null, onClick = { meal = null },
                label = { Text(stringResource(R.string.chat_auto), fontSize = 12.sp) }
            )
            MEALS.forEach { m ->
                FilterChip(
                    selected = meal == m, onClick = { meal = m },
                    label = { Text(mealLabel(ctx, m), fontSize = 12.sp) }
                )
            }
        }
        if (date != LocalDate.now()) Text(
            stringResource(R.string.nut_ai_log_date, date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.getDefault()))),
            color = Blue, fontSize = 12.sp
        )
        Text(stringResource(R.string.nut_ai_log_note), color = Muted, fontSize = 11.sp)
    }
}
