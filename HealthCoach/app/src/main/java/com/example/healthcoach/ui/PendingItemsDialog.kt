package com.example.healthcoach.ui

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
import com.example.healthcoach.pendingItemGrams
import com.example.healthcoach.pendingItemRemove
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.LOOKUP_SOURCE_CACHE
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LOOKUP_SOURCE_HISTORY
import com.example.healthcoach.data.LOOKUP_SOURCE_OFF
import com.example.healthcoach.data.LOOKUP_SOURCE_WEB
import com.example.healthcoach.data.mealLabel
import kotlin.math.roundToInt

/**
 * Confirmation card for food items named by the AI: the app looked up real products (history, remembered
 * products, Open Food Facts, retailer/web pages) and only logs them after the user confirms.
 */
@Composable
fun PendingItemsDialog(vm: MainViewModel) {
    val items by vm.pendingItems.collectAsStateWithLifecycle()
    val list = items ?: return
    if (list.isEmpty()) return
    // Keep the displayed grams text in the dialog so invalid/blank input cannot silently save an old value.
    var texts by remember { mutableStateOf(list.map { it.grams.toString() }) }
    LaunchedEffect(list.size) {
        if (texts.size != list.size) texts = list.map { it.grams.toString() }
    }
    val parsed = texts.map { it.toIntOrNull() }
    val allValid = texts.size == list.size &&
        parsed.all { it != null && it in 1..5000 } &&
        list.indices.all { parsed.getOrNull(it) == list[it].grams }
    Dialog(onDismissRequest = { vm.dismissPendingItems() }) {
        Surface(shape = RoundedCornerShape(28.dp), color = Surf, border = androidx.compose.foundation.BorderStroke(1.dp, Line)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.items_dialog_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.items_dialog_note), color = Muted, fontSize = 12.sp)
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
                            PendingItemRow(
                                m = m,
                                gramsText = text,
                                invalid = text.toIntOrNull() !in 1..5000,
                                onGramsChange = { clean ->
                                    if (i in texts.indices) texts = texts.toMutableList().also { it[i] = clean }
                                    clean.toIntOrNull()?.takeIf { it in 1..5000 }?.let { vm.pendingItemGrams(i, it) }
                                },
                                onChoose = { vm.pendingItemChoose(i, it) },
                                onRemove = {
                                    texts = texts.filterIndexed { idx, _ -> idx != i }
                                    vm.pendingItemRemove(i)
                                }
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.dismissPendingItems() }, Modifier.weight(1f)) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { if (allValid) vm.confirmPendingItems() }, enabled = allValid, modifier = Modifier.weight(1.4f)) {
                        Text(stringResource(R.string.items_confirm, list.size))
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
    gramsText: String,
    invalid: Boolean,
    onGramsChange: (String) -> Unit,
    onChoose: (com.example.healthcoach.data.LookupCandidate) -> Unit,
    onRemove: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = m.chosen
    val sourceText = when (c.source) {
        LOOKUP_SOURCE_HISTORY -> stringResource(R.string.items_source_history)
        LOOKUP_SOURCE_CACHE -> stringResource(R.string.items_source_cache)
        LOOKUP_SOURCE_OFF -> stringResource(R.string.items_source_off)
        LOOKUP_SOURCE_WEB -> c.detail.ifBlank { stringResource(R.string.items_source_web) }
        LOOKUP_SOURCE_ESTIMATE -> stringResource(R.string.items_source_estimate)
        else -> c.source
    }
    val badgeColor = when (c.source) {
        LOOKUP_SOURCE_ESTIMATE -> Orange
        LOOKUP_SOURCE_WEB -> Blue
        LOOKUP_SOURCE_OFF -> Purple
        else -> Green
    }
    Column(
        Modifier.fillMaxWidth().background(Surf2.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(m.displayName, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2)
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.pending_remove_item), tint = Muted, modifier = Modifier.size(16.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = RoundedCornerShape(8.dp), color = badgeColor.copy(alpha = 0.16f)) {
                Text(
                    listOf(c.store, sourceText).filter { it.isNotBlank() }.joinToString(" · "),
                    color = badgeColor, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Text(
                listOf(m.date, mealLabel(ctx, m.meal)).joinToString(" · "),
                color = Muted, fontSize = 11.sp, maxLines = 1
            )
        }
        // items_macros uses %d in the string resources; round only for this line.
        Text(
            stringResource(R.string.items_macros, m.kcal.roundToInt(), m.protein.roundToInt(), m.carbs.roundToInt(), m.fat.roundToInt()),
            color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium
        )
        Text(
            stringResource(
                R.string.pending_per100, c.kcal100.roundToInt(), c.protein100.roundToInt(),
                c.carbs100.roundToInt(), c.fat100.roundToInt()
            ),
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
                modifier = Modifier.width(118.dp)
            )
            if (m.all.size > 1) {
                OutlinedButton(
                    onClick = { onChoose(m.all[(m.chosenIndex + 1) % m.all.size]) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) { Text(stringResource(R.string.items_other), fontSize = 12.sp, maxLines = 1) }
            }
        }
        if (c.source == LOOKUP_SOURCE_ESTIMATE) {
            Text(stringResource(R.string.items_estimate_hint), color = Orange, fontSize = 11.sp)
        }
    }
}
