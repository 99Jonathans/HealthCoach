package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.LOOKUP_SOURCE_CACHE
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LOOKUP_SOURCE_HISTORY
import com.example.healthcoach.data.LOOKUP_SOURCE_OFF
import com.example.healthcoach.data.LOOKUP_SOURCE_WEB
import com.example.healthcoach.data.mealLabel

/**
 * Confirmation card for food items named by the AI: the app looked up real products (history, remembered
 * products, Open Food Facts, retailer/web pages) and only logs them after the user confirms.
 */
@Composable
fun PendingItemsDialog(vm: MainViewModel) {
    val items by vm.pendingItems.collectAsStateWithLifecycle()
    val list = items ?: return
    if (list.isEmpty()) return
    Dialog(onDismissRequest = { vm.dismissPendingItems() }) {
        Surface(shape = RoundedCornerShape(28.dp), color = Surf, border = androidx.compose.foundation.BorderStroke(1.dp, Line)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.items_dialog_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.items_dialog_note), color = Muted, fontSize = 12.sp)
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    list.forEachIndexed { i, m -> PendingItemRow(vm, i, m) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.dismissPendingItems() }, Modifier.weight(1f)) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { vm.confirmPendingItems() }, Modifier.weight(1.4f)) {
                        Text(stringResource(R.string.items_confirm, list.size))
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingItemRow(vm: MainViewModel, index: Int, m: FoodMatch) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = m.chosen
    var gramsText by remember(m.chosen) { mutableStateOf(m.grams.toString()) }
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
        Text(m.displayName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2)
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
        Text(
            stringResource(R.string.items_macros, m.kcal, m.protein, m.carbs, m.fat),
            color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = gramsText,
                onValueChange = { v ->
                    val clean = v.filter(Char::isDigit).take(4)
                    gramsText = clean
                    clean.toIntOrNull()?.let { if (it in 1..5000) vm.pendingItemGrams(index, it) }
                },
                label = { Text(stringResource(R.string.items_grams), fontSize = 11.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(118.dp)
            )
            if (m.all.size > 1) {
                OutlinedButton(
                    onClick = { vm.pendingItemChoose(index, m.all[(m.chosenIndex + 1) % m.all.size]) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) { Text(stringResource(R.string.items_other), fontSize = 12.sp, maxLines = 1) }
            }
        }
        if (c.source == LOOKUP_SOURCE_ESTIMATE && m.all.size > 1) {
            Text(stringResource(R.string.items_estimate_hint), color = Orange, fontSize = 11.sp)
        }
    }
}
