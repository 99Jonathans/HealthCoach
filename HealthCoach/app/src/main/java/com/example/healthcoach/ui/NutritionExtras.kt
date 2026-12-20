package com.example.healthcoach.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import com.example.healthcoach.R
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.Portion
import com.example.healthcoach.data.Product
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.suggestedMeal
import kotlin.math.roundToInt

@Composable
fun WaterCard(ml: Int, goal: Int, onAdd: (Int) -> Unit, onUndo: () -> Unit, onSetGoal: (Int) -> Unit = {}) {
    val haptic = LocalHapticFeedback.current
    var editGoal by remember { mutableStateOf(false) }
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
}

/** Barcode, search or label result: per-100 g values, adjustable portion, saved portions, live totals, meal selector. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortionDialog(
    p: Product, initialGrams: Int? = null, savedPortions: List<Portion> = emptyList(),
    onSavePortion: (String, Int) -> Unit = { _, _ -> }, onDeletePortion: (Portion) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, Int, Int, Int, Int, Int, Int, String) -> Unit
) {
    val ctx = LocalContext.current
    var grams by remember(p, initialGrams) { mutableStateOf((initialGrams ?: p.servingG ?: 100).toString()) }
    var meal by remember { mutableStateOf(suggestedMeal()) }
    var portionLabel by remember { mutableStateOf("") }
    val g = grams.toIntOrNull() ?: 0
    fun v(per100: Double) = (per100 * g / 100.0).roundToInt()
    AppSheet(
        title = p.name, onDismiss = onDismiss, confirmEnabled = g > 0,
        onConfirm = {
            onSave(
                p.name, g, v(p.kcal100), v(p.protein100), v(p.carbs100), v(p.fat100),
                v(p.fiber100), v(p.sugar100), v(p.sodium100), meal
            )
        }
    ) {
        Text(
            stringResource(
                R.string.nut_per_100g,
                p.kcal100.roundToInt().toString(), p.protein100.roundToInt().toString(),
                p.carbs100.roundToInt().toString(), p.fat100.roundToInt().toString()
            ),
            color = Muted, fontSize = 12.sp
        )
        if (p.fiber100 > 0 || p.sugar100 > 0 || p.sodium100 > 0)
            Text(
                stringResource(
                    R.string.nut_per_100g_extra,
                    p.fiber100.roundToInt().toString(), p.sugar100.roundToInt().toString(), p.sodium100.roundToInt().toString()
                ),
                color = Muted, fontSize = 11.sp
            )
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
                        onClick = { grams = portion.grams.toString() },
                        label = { Text("${portion.label} · ${portion.grams} g") },
                        trailingIcon = {
                            Icon(
                                Icons.Filled.Close, stringResource(R.string.common_delete), tint = Muted,
                                modifier = Modifier.size(16.dp).clickable { onDeletePortion(portion) }
                            )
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
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(ctx, m)) }) }
        }
        Text(
            stringResource(
                R.string.nut_totals,
                v(p.kcal100).toString(), v(p.protein100).toString(), v(p.carbs100).toString(), v(p.fat100).toString()
            ),
            fontWeight = FontWeight.SemiBold, color = Green
        )
        Text(
            stringResource(R.string.nut_totals_extra, v(p.fiber100), v(p.sugar100), v(p.sodium100)),
            color = Muted, fontSize = 11.sp
        )
    }
}
