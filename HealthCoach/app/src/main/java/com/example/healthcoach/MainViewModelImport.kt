package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.extractHistory
import com.example.healthcoach.data.CsvImport
import com.example.healthcoach.data.CsvText
import com.example.healthcoach.data.FileUtil
import com.example.healthcoach.data.HistoryImport
import com.example.healthcoach.data.ImportHistoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

/** Result of the last applied import batch, kept for the immediate "Undo" action (in memory only). */
internal object LastImportUndo {
    var result: HistoryImport.ApplyResult? = null
}

/**
 * Reads picked history files (CSV, JSON, text, PDF, DOCX), parses known formats locally, asks the AI
 * for unknown files and shows a review with overlap choices. Nothing is written before
 * [applyHistoryImport].
 */
fun MainViewModel.importHistoryUris(uris: List<Uri>) = viewModelScope.launch {
    if (uris.isEmpty() || importBusy.value != null) return@launch
    LastImportUndo.result = null
    importBusy.value = ctx.getString(R.string.import_busy_reading)
    val notes = ArrayList<String>()
    val parsed = ArrayList<HistoryImport.ParsedFile>()
    val unmapped = ArrayList<HistoryImport.Unmapped>()
    try {
        withContext(Dispatchers.IO) {
            for (uri in uris.take(HistoryImport.MAX_FILES)) {
                val name = FileUtil.displayName(ctx, uri)
                val text = readImportText(name, uri)
                if (text.isNullOrBlank()) {
                    notes += ctx.getString(R.string.import_note_unreadable, name)
                    continue
                }
                val local = HistoryImport.parseText(ctx, name, text)
                if (local.entries.isNotEmpty()) {
                    parsed += local
                    local.note.takeIf { it.isNotBlank() }?.let { notes += it }
                    continue
                }
                if (!local.needsAi) {
                    local.note.takeIf { it.isNotBlank() }?.let { notes += it }
                    continue
                }
                // Unknown CSV/TSV tables get a column mapping instead of an AI guess.
                val csvLike = name.lowercase(Locale.ROOT).let { it.endsWith(".csv") || it.endsWith(".tsv") }
                val table = if (csvLike) CsvImport.rawTable(text) else null
                if (table != null) {
                    unmapped += HistoryImport.Unmapped(name, text, table)
                    notes += ctx.getString(R.string.imp2_unmapped_note, name)
                    continue
                }
                importBusy.value = ctx.getString(R.string.import_busy_ai, name)
                val raw = try {
                    coach.extractHistory(name, text)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    notes += ctx.getString(R.string.import_note_ai_failed, name, coach.friendly(e))
                    null
                }
                if (raw != null) {
                    val entries = HistoryImport.parseAiAnswer(raw, name, LocalDate.now())
                    if (entries.isEmpty()) notes += ctx.getString(R.string.import_note_nothing, name)
                    else {
                        val aiNote = ctx.getString(R.string.import_note_ai, name, entries.size)
                        parsed += HistoryImport.ParsedFile(name, entries, aiNote, viaAi = true)
                        notes += aiNote
                    }
                }
            }
        }
        if (parsed.isEmpty() && unmapped.isEmpty()) {
            messages.tryEmit(notes.joinToString("\n").ifBlank { ctx.getString(R.string.import_nothing_found) })
            return@launch
        }
        val review = withContext(Dispatchers.IO) { HistoryImport.review(parsed, dao.allFood(), dao.allWorkoutsList()) }
        val merged = ArrayList<String>()
        notes.forEach { if (it !in merged) merged += it }
        review.notes.forEach { if (it !in merged) merged += it }
        if (review.duplicates > 0) merged += ctx.getString(R.string.import_note_duplicates, review.duplicates)
        importReview.value = review.copy(notes = merged, unmapped = unmapped)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.import_failed, e.message?.take(100).orEmpty()))
    } finally {
        importBusy.value = null
    }
}

private fun MainViewModel.readImportText(name: String, uri: Uri): String? {
    val lower = name.lowercase(Locale.ROOT)
    val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
    val document = lower.endsWith(".pdf") || lower.endsWith(".docx") || mime == "application/pdf" ||
        mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    return if (document) FileUtil.extractText(ctx, uri, name, mime) else CsvText.read(ctx.contentResolver, uri)
}

/**
 * Saves the reviewed import: [replaceKeys] are the overlapping entries where the imported row wins,
 * [excludedFiles] are files the user deselected in the review. The snackbar offers an immediate undo
 * of the whole batch.
 */
fun MainViewModel.applyHistoryImport(replaceKeys: Set<String>, excludedFiles: Set<String> = emptySet()) = viewModelScope.launch {
    val full = importReview.value ?: return@launch
    if (importBusy.value != null) return@launch
    val review = full.excluding(excludedFiles)
    if (review.items.isEmpty()) return@launch
    importBusy.value = ctx.getString(R.string.import_busy_saving)
    try {
        val res = withContext(Dispatchers.IO) {
            val applied = HistoryImport.apply(ctx, review, replaceKeys)
            // Local import history: one entry per imported file with the counts really written
            // (fresh entries, replaced overlaps and kept overlaps; device only, never in backups).
            val ts = System.currentTimeMillis()
            review.files.forEach { f ->
                val entries = review.items.filter { it.source == f.name }
                val fresh = entries.count { it.conflict == null }
                val replaced = entries.count { it.conflict != null && it.key in replaceKeys }
                val kept = entries.count { it.conflict != null && it.key !in replaceKeys }
                val kind = when {
                    f.foodCount > 0 && f.workoutCount > 0 -> "mixed"
                    f.foodCount > 0 -> "food"
                    f.workoutCount > 0 -> "workout"
                    else -> ""
                }
                if (kind.isNotBlank() && entries.isNotEmpty()) {
                    ImportHistoryStore.record(ctx, f.name, kind, fresh, replaced, kept, ts)
                }
            }
            applied
        }
        LastImportUndo.result = res.takeIf { it.undoable }
        importReview.value = null
        refreshDataIssues()
        val msg = ctx.getString(R.string.import_done, res.addedFoods + res.addedWorkouts, res.replaced, res.kept)
        if (res.undoable) promptUndo(msg) { undoLastHistoryImport() } else messages.tryEmit(msg)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.import_failed, e.message?.take(100).orEmpty()))
    } finally {
        importBusy.value = null
    }
}

/** Reverses the last applied import batch (removes added rows, restores replaced rows). */
fun MainViewModel.undoLastHistoryImport() = viewModelScope.launch {
    val res = LastImportUndo.result ?: return@launch
    LastImportUndo.result = null
    try {
        withContext(Dispatchers.IO) { HistoryImport.undo(ctx, res) }
        refreshDataIssues()
        messages.tryEmit(ctx.getString(R.string.import_undo_action))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LastImportUndo.result = res
        messages.tryEmit(ctx.getString(R.string.import_failed, e.message?.take(100).orEmpty()))
    }
}

fun MainViewModel.cancelHistoryImport() {
    if (importBusy.value == null) importReview.value = null
}

/** Imports an unknown CSV table after the user assigned its columns to food fields. */
fun MainViewModel.importMappedCsv(name: String, table: CsvImport.Table, mapping: Map<Int, CsvImport.Field>) = viewModelScope.launch {
    if (importBusy.value != null) return@launch
    importBusy.value = ctx.getString(R.string.import_busy_saving)
    try {
        val out = withContext(Dispatchers.IO) { CsvImport.importMapped(ctx, name, table, mapping) }
        messages.tryEmit(out.message)
        if (out.kind.isNotBlank()) {
            dropUnmapped(name)
            refreshDataIssues()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.import_failed, e.message?.take(100).orEmpty()))
    } finally {
        importBusy.value = null
    }
}

/** Removes a mapped file from the review; closes the review when nothing else is left. */
fun MainViewModel.dropUnmapped(name: String) {
    val r = importReview.value ?: return
    val left = r.unmapped.filter { it.name != name }
    importReview.value = if (r.items.isEmpty() && left.isEmpty()) null else r.copy(unmapped = left)
}
