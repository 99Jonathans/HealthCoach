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
import com.example.healthcoach.data.HistoryImport
import com.example.healthcoach.data.mealLabel
import java.time.LocalDate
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surf) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .navigationBarsPadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.import_review_title), style = MaterialTheme.typography.titleLarge)
            review.notes.forEach { Text(it, color = Muted, fontSize = 12.sp) }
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
}
