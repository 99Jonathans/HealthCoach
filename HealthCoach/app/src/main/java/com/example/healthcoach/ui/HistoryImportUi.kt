package com.example.healthcoach.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.applyHistoryImport
import com.example.healthcoach.importMappedCsv
import com.example.healthcoach.data.CsvImport
import com.example.healthcoach.data.HistoryImport
import com.example.healthcoach.data.ImportHistoryStore
import com.example.healthcoach.data.mealLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** File types offered by the history import picker (CSV, text, JSON, PDF, Word). */
val HISTORY_IMPORT_MIMES = arrayOf(
    "text/csv", "text/comma-separated-values", "application/csv", "application/vnd.ms-excel",
    "text/plain", "text/tab-separated-values", "text/markdown", "application/json", "text/xml", "application/xml",
    "application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/octet-stream"
)

private val IMPORT_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** Modal progress notice while files are read or the AI is working; cannot be dismissed. */
@Composable
fun ImportBusyDialog(text: String) {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        title = { Text(stringResource(R.string.import_busy_title)) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text(text, fontSize = 13.sp)
            }
        }
    )
}

private fun entrySummary(ctx: Context, e: HistoryImport.Entry): String {
    val d = runCatching { LocalDate.parse(e.date).format(IMPORT_DATE) }.getOrDefault(e.date)
    return when (e) {
        is HistoryImport.Entry.FoodEntry -> "$d · ${mealLabel(ctx, e.food.meal)} · ${e.food.text} · ${e.food.kcal} kcal"
        is HistoryImport.Entry.WorkoutEntry ->
            "$d · ${e.workout.name}" + if (e.workout.durationMin > 0) " · ${e.workout.durationMin} min" else ""
    }
}

/**
 * Review of the picked history files: overlaps with existing entries are shown first and the user
 * picks "keep existing" (default) or "take imported" for each one; fresh entries are listed below.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryImportSheet(vm: MainViewModel, review: HistoryImport.Review, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var replace by remember(review) { mutableStateOf(emptySet<String>()) }
    // Files the user deselected: their entries are hidden from the counts and never written.
    var excluded by remember(review) { mutableStateOf(emptySet<String>()) }
    val shown = remember(review, excluded) { review.excluding(excluded) }
    val conflicts = shown.conflicts
    val fresh = shown.fresh
    val chosen = fresh.size + conflicts.count { it.key in replace }
    var mappingFor by remember(review) { mutableStateOf<HistoryImport.Unmapped?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surf) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .navigationBarsPadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.import_review_title), style = MaterialTheme.typography.titleLarge)
            review.notes.forEach { Text(it, color = Muted, fontSize = 12.sp) }
            if (shown.unmapped.isNotEmpty()) {
                Text(stringResource(R.string.imp2_unmapped_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                shown.unmapped.forEach { u ->
                    Surface(
                        shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, Line)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    u.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    stringResource(R.string.imp2_mapping_rows, u.table.dataRows.size, u.table.columnCount),
                                    color = Muted, fontSize = 11.5.sp
                                )
                            }
                            TextButton(onClick = { mappingFor = u }) {
                                Text(stringResource(R.string.imp2_unmapped_button), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            if (review.files.isNotEmpty()) {
                Text(stringResource(R.string.import_files_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                review.files.forEach { f ->
                    val on = f.name !in excluded
                    Surface(
                        shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, Line)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 2.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = on,
                                onCheckedChange = { checked ->
                                    excluded = if (checked) excluded - f.name else excluded + f.name
                                }
                            )
                            Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    f.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) Color.Unspecified else Muted
                                )
                                val kcalPart = if (f.kcalSum > 0) " \u00B7 " + stringResource(R.string.import_file_kcal, f.kcalSum) else ""
                                Text(
                                    stringResource(R.string.import_file_stats, f.foodCount, f.workoutCount, kcalPart),
                                    color = Muted, fontSize = 11.5.sp
                                )
                                if (f.firstDate.isNotBlank() && f.lastDate.isNotBlank()) {
                                    val from = runCatching { LocalDate.parse(f.firstDate).format(IMPORT_DATE) }.getOrDefault(f.firstDate)
                                    val to = runCatching { LocalDate.parse(f.lastDate).format(IMPORT_DATE) }.getOrDefault(f.lastDate)
                                    Text(stringResource(R.string.import_file_range, from, to), color = Muted, fontSize = 11.5.sp)
                                }
                                if (!on) Text(stringResource(R.string.import_file_excluded), color = Warn, fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.import_review_summary, fresh.size, conflicts.size),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold
            )
            if (conflicts.isNotEmpty()) {
                Text(stringResource(R.string.import_conflicts_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { replace = emptySet() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(stringResource(R.string.import_keep_all), fontSize = 12.sp)
                    }
                    TextButton(
                        onClick = { replace = conflicts.map { it.key }.toSet() },
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) { Text(stringResource(R.string.import_take_all), fontSize = 12.sp) }
                }
                conflicts.forEach { item ->
                    val take = item.key in replace
                    Surface(
                        shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, Line)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entrySummary(ctx, item.entry), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(
                                    R.string.import_existing,
                                    item.conflict!!.existing.joinToString("; ") { entrySummary(ctx, it) }
                                ),
                                fontSize = 12.sp, color = Muted
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = !take, onClick = { replace = replace - item.key },
                                    label = { Text(stringResource(R.string.import_keep_existing), fontSize = 12.sp) }
                                )
                                FilterChip(
                                    selected = take, onClick = { replace = replace + item.key },
                                    label = { Text(stringResource(R.string.import_take_new), fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }
            }
            if (fresh.isNotEmpty()) {
                Text(stringResource(R.string.import_new_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                fresh.take(60).forEach { item -> Text(entrySummary(ctx, item.entry), fontSize = 12.5.sp) }
                if (fresh.size > 60) Text(stringResource(R.string.import_more, fresh.size - 60), color = Muted, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text(stringResource(R.string.common_cancel)) }
                Button(onClick = { vm.applyHistoryImport(replace, excluded) }, Modifier.weight(1f), enabled = chosen > 0) {
                    Text(stringResource(R.string.import_apply, chosen))
                }
            }
        }
    }
    mappingFor?.let { u ->
        CsvMappingDialog(
            name = u.name, table = u.table,
            onDismiss = { mappingFor = null },
            onImport = { mapping ->
                mappingFor = null
                vm.importMappedCsv(u.name, u.table, mapping)
            }
        )
    }
}

@Composable
private fun fieldLabel(field: CsvImport.Field): String = stringResource(
    when (field) {
        CsvImport.Field.IGNORE -> R.string.imp2_field_ignore
        CsvImport.Field.DATE -> R.string.imp2_field_date
        CsvImport.Field.NAME -> R.string.imp2_field_name
        CsvImport.Field.MEAL -> R.string.imp2_field_meal
        CsvImport.Field.KCAL -> R.string.imp2_field_kcal
        CsvImport.Field.PROTEIN -> R.string.imp2_field_protein
        CsvImport.Field.CARBS -> R.string.imp2_field_carbs
        CsvImport.Field.FAT -> R.string.imp2_field_fat
        CsvImport.Field.FIBER -> R.string.imp2_field_fiber
        CsvImport.Field.SUGAR -> R.string.imp2_field_sugar
        CsvImport.Field.SODIUM -> R.string.imp2_field_sodium
        CsvImport.Field.GRAMS -> R.string.imp2_field_grams
        CsvImport.Field.PLANNED -> R.string.imp2_field_planned
    }
)

/**
 * Dialog for unknown CSV tables: the user assigns each column to a food field. Importing builds a
 * canonical food table and runs the normal food importer (with review of the parsed rows).
 */
@Composable
fun CsvMappingDialog(
    name: String,
    table: CsvImport.Table,
    onDismiss: () -> Unit,
    onImport: (Map<Int, CsvImport.Field>) -> Unit
) {
    var mapping by remember(table) { mutableStateOf(CsvImport.guessMapping(table)) }
    val valid = remember(table, mapping) { CsvImport.buildMappedCsv(table, mapping) != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(R.string.imp2_mapping_title, name),
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.imp2_mapping_hint), color = Muted, fontSize = 12.sp)
                Text(
                    stringResource(R.string.imp2_mapping_rows, table.dataRows.size, table.columnCount),
                    color = Muted, fontSize = 11.5.sp
                )
                table.header.forEachIndexed { i, raw ->
                    var open by remember(i) { mutableStateOf(false) }
                    val field = mapping[i] ?: CsvImport.Field.IGNORE
                    val sample = table.dataRows.asSequence()
                        .mapNotNull { it.getOrNull(i)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                        .firstOrNull().orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            raw + if (sample.isNotBlank()) " \u00B7 " + sample.take(24) else "",
                            fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Box {
                            OutlinedButton(
                                onClick = { open = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text(fieldLabel(field), fontSize = 12.sp) }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                CsvImport.Field.values().forEach { f ->
                                    DropdownMenuItem(
                                        text = { Text(fieldLabel(f), fontSize = 13.sp) },
                                        onClick = { mapping = mapping + (i to f); open = false }
                                    )
                                }
                            }
                        }
                    }
                }
                if (!valid) Text(stringResource(R.string.imp2_mapping_incomplete), color = Warn, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(mapping) }, enabled = valid) {
                Text(stringResource(R.string.imp2_mapping_import))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
private fun historyKindLabel(kind: String): String = when (kind) {
    "food" -> stringResource(R.string.imp2_kind_food)
    "workout" -> stringResource(R.string.imp2_kind_workout)
    "mixed" -> stringResource(R.string.imp2_kind_mixed)
    else -> kind
}

/** Local import history list (device only): newest imports with time, kind and counts. */
@Composable
fun ImportHistorySection(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var version by remember { mutableStateOf(0) }
    val entries = remember(version) { ImportHistoryStore.load(ctx) }
    val fmt = remember { DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm") }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.imp2_history_title), fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp, modifier = Modifier.weight(1f)
            )
            if (entries.isNotEmpty()) {
                TextButton(onClick = { ImportHistoryStore.clear(ctx); version++ }) {
                    Text(stringResource(R.string.imp2_history_clear), fontSize = 12.sp)
                }
            }
        }
        if (entries.isEmpty()) {
            Text(stringResource(R.string.imp2_history_empty), color = Muted, fontSize = 12.sp)
        } else {
            entries.take(8).forEach { e ->
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            e.name, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        Text(historyKindLabel(e.kind), fontSize = 11.sp, color = Green)
                    }
                    val whenText = remember(e.ts) {
                        runCatching { fmt.format(Instant.ofEpochMilli(e.ts).atZone(ZoneId.systemDefault())) }.getOrDefault("")
                    }
                    Text(
                        stringResource(R.string.imp2_history_line, whenText, e.added + e.updated),
                        color = Muted, fontSize = 11.sp
                    )
                    if (e.updated > 0 || e.skipped > 0) {
                        Text(
                            stringResource(R.string.imp2_history_detail, e.added, e.updated, e.skipped),
                            color = Muted, fontSize = 11.sp
                        )
                    }
                }
            }
            if (entries.size > 8) {
                Text(stringResource(R.string.imp2_changed_more, entries.size - 8), color = Muted, fontSize = 11.sp)
            }
        }
    }
}
