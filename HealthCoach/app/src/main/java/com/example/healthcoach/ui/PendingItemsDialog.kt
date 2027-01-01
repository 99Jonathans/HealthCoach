package com.example.healthcoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.confirmPendingItems
import com.example.healthcoach.dismissPendingItems
import com.example.healthcoach.pendingItemChoose
import com.example.healthcoach.pendingItemDate
import com.example.healthcoach.pendingItemGrams
import com.example.healthcoach.pendingItemMeal
import com.example.healthcoach.pendingItemRemove
import com.example.healthcoach.data.DietProfileStore
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.LOOKUP_SOURCE_CACHE
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LOOKUP_SOURCE_HISTORY
import com.example.healthcoach.data.LOOKUP_SOURCE_OFF
import com.example.healthcoach.data.LOOKUP_SOURCE_WEB
import com.example.healthcoach.data.MEALS
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.mealLabel
import java.time.LocalDate
import kotlin.math.roundToInt

/** True when the candidate is an AI estimate (also when it was stored in the cache with an estimate label). */
private fun isEstimate(c: com.example.healthcoach.data.LookupCandidate): Boolean =
    c.source == LOOKUP_SOURCE_ESTIMATE || c.sourceLabel.contains("estimate", ignoreCase = true) ||
        c.sourceLabel.contains("schätz", ignoreCase = true) || c.sourceLabel.contains("KI-", ignoreCase = true)

/**
 * Confirmation card for food items named by the AI: the app looked up real products (history, remembered
 * products, Open Food Facts, retailer/web pages) and only logs them after the user confirms.
 * Shows a warning when an item conflicts with the diet profile (allergies, diet type, dislikes); the user
 * must tick an extra box before such an item can be logged.
 */
@Composable
fun PendingItemsDialog(vm: MainViewModel) {
    val items by vm.pendingItems.collectAsStateWithLifecycle()
    val profile by vm.dietProfile.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val list = items ?: return
    if (list.isEmpty()) return
    // Keep the displayed grams and date text in the dialog so invalid/blank input cannot silently save an old value.
    var texts by remember { mutableStateOf(list.map { it.grams.toString() }) }
    var dateTexts by remember { mutableStateOf(list.map { it.date }) }
    var lastIds by remember { mutableStateOf(emptyList<String>()) }
    var excluded by remember { mutableStateOf(setOf<Int>()) }
    var conflictAck by remember { mutableStateOf(false) }
    // Item identity: a new card with the same number of rows must not keep the old grams/date texts.
    val ids = list.map { "${it.query.desc}|${it.dishKey}|${it.dishName}|${it.chosen.name}|${it.chosen.kcal100}|${it.grams}|${it.date}" }
    LaunchedEffect(ids) {
        if (texts.size != list.size || dateTexts.size != list.size || lastIds.size != list.size) {
            texts = list.map { it.grams.toString() }
            dateTexts = list.map { it.date }
        } else if (lastIds != ids) {
            texts = texts.mapIndexed { i, t -> if (lastIds[i] != ids[i]) list[i].grams.toString() else t }
            dateTexts = dateTexts.mapIndexed { i, d -> if (lastIds[i] != ids[i]) list[i].date else d }
        }
        lastIds = ids
        if (excluded.any { it >= list.size }) excluded = excluded.filter { it < list.size }.toSet()
        if (list.isEmpty()) conflictAck = false
    }
    val parsed = texts.map { it.toIntOrNull() }
    // Keep date validation in sync when the confirmation card stays open over midnight.
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val datesValid = list.indices.map { i ->
        val planned = list[i].planned
        val d = runCatching { LocalDate.parse(dateTexts.getOrElse(i) { list[i].date }.trim()) }.getOrNull()
        d != null && !d.isAfter(today.plusDays(if (planned) 30L else 0L))
    }
    fun conflictFor(m: FoodMatch): String? {
        val names = listOf(m.displayName, if (m.dishKey.isNotBlank()) m.dishName else "").filter { it.isNotBlank() }.distinct()
        return names.firstOrNull { DietProfileStore.conflicts(it, profile) }
    }
    val selectedIndices = list.indices.filter { it !in excluded }
    val selected = selectedIndices.map { list[it] }
    val selectedConflicts = selected.mapNotNull { conflictFor(it) }.distinct()
    // A new selection or a different conflicting product needs a fresh acknowledgement.
    LaunchedEffect(selectedConflicts) { conflictAck = false }
    val allValid = texts.size == list.size && dateTexts.size == list.size &&
        parsed.all { it != null && it in 1..5000 } &&
        list.indices.all { parsed.getOrNull(it) == list[it].grams } &&
        list.indices.all { dateTexts.getOrNull(it) == list[it].date } &&
        datesValid.all { it }
    val canConfirm = allValid && selected.isNotEmpty() && (selectedConflicts.isEmpty() || conflictAck)
    Dialog(onDismissRequest = { vm.dismissPendingItems() }) {
        Surface(shape = RoundedCornerShape(28.dp), color = Surf, border = BorderStroke(1.dp, Line)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.items_dialog_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.items_dialog_note), color = Muted, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (excluded.isNotEmpty()) {
                        TextButton(onClick = { excluded = emptySet() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Text(stringResource(R.string.coach2_select_all), fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { vm.dismissPendingItems() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                        Text(stringResource(R.string.coach2_remove_all), fontSize = 12.sp, color = Warn)
                    }
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    var lastKey = ""
                    list.forEachIndexed { i, m ->
                        if (m.dishKey.isNotBlank() && m.dishKey != lastKey) {
                            lastKey = m.dishKey
                            val group = list.filter { it.dishKey == m.dishKey }
                            PendingDishHeader(
                                m.dishName.ifBlank { stringResource(R.string.dish_label) },
                                group.size, group.sumOf { it.kcal }
                            )
                        }
                        key(i) {
                            val text = texts.getOrElse(i) { m.grams.toString() }
                            val dateText = dateTexts.getOrElse(i) { m.date }
                            PendingItemRow(
                                m = m,
                                selected = i !in excluded,
                                onSelectedChange = { sel -> excluded = if (sel) excluded - i else excluded + i },
                                gramsText = text,
                                invalid = text.toIntOrNull() !in 1..5000,
                                onGramsChange = { clean ->
                                    if (i in texts.indices) texts = texts.toMutableList().also { it[i] = clean }
                                    clean.toIntOrNull()?.takeIf { it in 1..5000 }?.let { vm.pendingItemGrams(i, it) }
                                },
                                dateText = dateText,
                                dateInvalid = !datesValid.getOrElse(i) { false },
                                onDateChange = { raw ->
                                    val clean = raw.filter { it.isDigit() || it == '-' }.take(10)
                                    if (i in dateTexts.indices) dateTexts = dateTexts.toMutableList().also { it[i] = clean }
                                    val d = runCatching { LocalDate.parse(clean) }.getOrNull()
                                    val maxFuture = if (m.planned) 30L else 0L
                                    if (d != null && !d.isAfter(today.plusDays(maxFuture))) vm.pendingItemDate(i, clean)
                                },
                                onMealChange = { meal -> vm.pendingItemMeal(i, meal) },
                                conflict = conflictFor(m),
                                onChoose = { vm.pendingItemChoose(i, it) },
                                onRemove = {
                                    texts = texts.filterIndexed { idx, _ -> idx != i }
                                    dateTexts = dateTexts.filterIndexed { idx, _ -> idx != i }
                                    excluded = excluded.mapNotNull { idx ->
                                        when { idx == i -> null; idx > i -> idx - 1; else -> idx }
                                    }.toSet()
                                    vm.pendingItemRemove(i)
                                }
                            )
                        }
                    }
                }
                if (selectedConflicts.isNotEmpty()) {
                    Surface(color = Warn.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            selectedConflicts.forEach { c ->
                                Text(stringResource(R.string.coach2_allergy_conflict, c), color = Warn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Checkbox(checked = conflictAck, onCheckedChange = { conflictAck = it })
                                Text(stringResource(R.string.coach2_allergy_ack), fontSize = 12.sp, color = Warn)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.dismissPendingItems() }, Modifier.weight(1f)) { Text(stringResource(R.string.common_cancel)) }
                    Button(
                        onClick = { if (canConfirm) vm.confirmPendingItems(selected) },
                        enabled = canConfirm, modifier = Modifier.weight(1.4f)
                    ) {
                        Text(stringResource(R.string.items_confirm, selected.size))
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingDishHeader(name: String, count: Int, kcal: Double) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Filled.LunchDining, null, tint = Gold, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2)
            Text(pluralStringResource(R.plurals.pending_dish_header, count, count, kcal.roundToInt()), color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun PendingItemRow(
    m: FoodMatch,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    gramsText: String,
    invalid: Boolean,
    onGramsChange: (String) -> Unit,
    dateText: String,
    dateInvalid: Boolean,
    onDateChange: (String) -> Unit,
    onMealChange: (String) -> Unit,
    conflict: String?,
    onChoose: (com.example.healthcoach.data.LookupCandidate) -> Unit,
    onRemove: () -> Unit
) {
    val ctx = LocalContext.current
    val c = m.chosen
    val estimate = isEstimate(c)
    val sourceText = when {
        estimate -> stringResource(R.string.coach2_source_ai_estimate)
        c.source == LOOKUP_SOURCE_HISTORY -> stringResource(R.string.items_source_history)
        c.source == LOOKUP_SOURCE_CACHE -> c.sourceLabel.ifBlank { stringResource(R.string.items_source_cache) }
        c.source == LOOKUP_SOURCE_OFF -> stringResource(R.string.items_source_off)
        c.source == LOOKUP_SOURCE_WEB -> c.detail.ifBlank { stringResource(R.string.items_source_web) }
        else -> c.sourceLabel.ifBlank { c.source }
    }
    val badgeColor = when {
        estimate -> Orange
        c.source == LOOKUP_SOURCE_WEB -> Blue
        c.source == LOOKUP_SOURCE_OFF -> Purple
        else -> Green
    }
    var mealMenu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(
            if (selected) Surf2.copy(alpha = 0.55f) else Surf2.copy(alpha = 0.25f),
            RoundedCornerShape(16.dp)
        ).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Checkbox(checked = selected, onCheckedChange = onSelectedChange, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(m.displayName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(shape = RoundedCornerShape(8.dp), color = badgeColor.copy(alpha = 0.16f)) {
                        Text(
                            listOf(c.store, sourceText).filter { it.isNotBlank() }.joinToString(" · "),
                            color = badgeColor, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.pending_remove_item), tint = Muted, modifier = Modifier.size(16.dp))
            }
        }
        if (conflict != null) {
            Text(stringResource(R.string.coach2_allergy_conflict, conflict), color = Warn, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
        if (m.aiNote.isNotBlank() || m.aiCorrected) {
            val note = m.aiNote.ifBlank { stringResource(R.string.items_ai_check_generic) }
            Text(
                stringResource(if (m.aiCorrected) R.string.items_ai_check_corrected else R.string.items_ai_check_note, note),
                color = Warn, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            stringResource(R.string.coach2_items_macros, m.kcal.fmt1(), m.protein.fmt1(), m.carbs.fmt1(), m.fat.fmt1()),
            color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium
        )
        Text(
            stringResource(R.string.coach2_pending_per100, c.kcal100.fmt1(), c.protein100.fmt1(), c.carbs100.fmt1(), c.fat100.fmt1()),
            color = Muted, fontSize = 10.5.sp
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = gramsText,
                onValueChange = { v -> onGramsChange(v.filter(Char::isDigit).take(4)) },
                label = { Text(stringResource(R.string.items_grams), fontSize = 11.sp) },
                singleLine = true,
                isError = invalid,
                supportingText = if (invalid) { { Text("1–5000 g", fontSize = 10.sp) } } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(112.dp)
            )
            Box(Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { mealMenu = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(mealLabel(ctx, m.meal), fontSize = 11.5.sp, maxLines = 1) }
                DropdownMenu(mealMenu, { mealMenu = false }) {
                    MEALS.forEach { mm ->
                        DropdownMenuItem(
                            text = { Text(mealLabel(ctx, mm), fontSize = 13.sp) },
                            onClick = { mealMenu = false; onMealChange(mm) }
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = dateText,
                onValueChange = onDateChange,
                label = { Text(stringResource(R.string.coach2_date), fontSize = 11.sp) },
                singleLine = true,
                isError = dateInvalid,
                supportingText = if (dateInvalid) { { Text(stringResource(R.string.coach2_date_error), fontSize = 10.sp) } } else null,
                modifier = Modifier.width(140.dp)
            )
            if (m.all.size > 1) {
                OutlinedButton(
                    onClick = { onChoose(m.all[(m.chosenIndex + 1) % m.all.size]) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) { Text(stringResource(R.string.items_other), fontSize = 12.sp, maxLines = 1) }
            }
        }
        if (estimate) {
            Text(stringResource(R.string.items_estimate_hint), color = Orange, fontSize = 11.sp)
        }
    }
}
