package com.example.healthcoach.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.Product
import com.example.healthcoach.data.mealLabel
import com.example.healthcoach.data.suggestedMeal
import kotlin.math.roundToInt

@Composable
fun WaterCard(ml: Int, goal: Int, onAdd: (Int) -> Unit, onUndo: () -> Unit, onSetGoal: (Int) -> Unit = {}) {
    val haptic = LocalHapticFeedback.current
    var editGoal by remember { mutableStateOf(false) }
    val p by animateFloatAsState((ml.toFloat() / goal).coerceIn(0f, 1f), label = "water")
    AppCard("WATER", Blue, trailing = {
        TextButton(onClick = { editGoal = true }, contentPadding = PaddingValues(0.dp)) { Text("Goal", fontSize = 12.sp) }
    }) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%,d".format(ml), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(" / %,d ml".format(goal), color = Muted, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            if (ml >= goal) Text("\uD83C\uDF89 Goal reached", color = Green, fontSize = 12.sp)
        }
        LinearProgressIndicator(
            progress = { p }, color = Blue, trackColor = Blue.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(250, 500).forEach { v ->
                FilledTonalButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onAdd(v) }) { Text("+$v ml") }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onUndo, enabled = ml > 0) { Text("Undo") }
        }
    }
    if (editGoal) {
        var v by remember { mutableStateOf(goal.toString()) }
        AppSheet(
            title = "Daily water goal", onDismiss = { editGoal = false },
            confirmEnabled = (v.toIntOrNull() ?: 0) in 500..10000,
            onConfirm = { onSetGoal(v.toIntOrNull() ?: goal) }
        ) {
            NumField("Water goal per day (ml)", v, Modifier.fillMaxWidth()) { v = it }
            Text("Between 500 and 10,000 ml. The goal is used by the water card, reminders, widget and Coach.", color = Muted, fontSize = 12.sp)
        }
    }
}

/** Barcode / search result: per-100 g values, adjustable portion, live totals, meal selector (bottom sheet). */
@Composable
fun PortionDialog(p: Product, onDismiss: () -> Unit, onSave: (String, Int, Int, Int, Int, Int, String) -> Unit) {
    var grams by remember { mutableStateOf((p.servingG ?: 100).toString()) }
    var meal by remember { mutableStateOf(suggestedMeal()) }
    val g = grams.toIntOrNull() ?: 0
    fun v(per100: Double) = (per100 * g / 100.0).roundToInt()
    AppSheet(
        title = p.name, onDismiss = onDismiss, confirmEnabled = g > 0,
        onConfirm = { onSave("${p.name} ($g g)", v(p.kcal100), v(p.protein100), v(p.carbs100), v(p.fat100), v(p.fiber100), meal) }
    ) {
        Text(
            "Per 100 g: ${p.kcal100.roundToInt()} kcal \u00B7 P ${p.protein100.roundToInt()} \u00B7 C ${p.carbs100.roundToInt()} \u00B7 F ${p.fat100.roundToInt()}",
            color = Muted, fontSize = 12.sp
        )
        NumField("Portion (g)", grams, Modifier.fillMaxWidth()) { grams = it }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOfNotNull(p.servingG) + listOf(50, 100, 150, 200)).distinct().forEach { q ->
                AssistChip(onClick = { grams = q.toString() }, label = { Text("$q g") })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MEALS.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(mealLabel(m)) }) }
        }
        Text(
            "${v(p.kcal100)} kcal \u00B7 P ${v(p.protein100)} \u00B7 C ${v(p.carbs100)} \u00B7 F ${v(p.fat100)}",
            fontWeight = FontWeight.SemiBold, color = Green
        )
    }
}
