package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.extractHistory
import com.example.healthcoach.data.CsvText
import com.example.healthcoach.data.FileUtil
import com.example.healthcoach.data.HistoryImport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Reads picked history files (CSV, JSON, text, PDF, DOCX), parses known formats locally, asks the AI
 * for unknown files and shows a review with overlap choices. Nothing is written before
 * [applyHistoryImport].
 */
fun MainViewModel.importHistoryUris(uris: List<Uri>) = viewModelScope.launch {
    if (uris.isEmpty() || importBusy.value != null) return@launch
    importBusy.value = ctx.getString(R.string.import_busy_reading)
    val notes = ArrayList<String>()
    val parsed = ArrayList<HistoryImport.ParsedFile>()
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
        if (parsed.isEmpty()) {
            messages.tryEmit(notes.joinToString("\n").ifBlank { ctx.getString(R.string.import_nothing_found) })
            return@launch
        }
        val review = withContext(Dispatchers.IO) { HistoryImport.review(parsed, dao.allFood(), dao.allWorkoutsList()) }
        val merged = ArrayList<String>()
        notes.forEach { if (it !in merged) merged += it }
        review.notes.forEach { if (it !in merged) merged += it }
        if (review.duplicates > 0) merged += ctx.getString(R.string.import_note_duplicates, review.duplicates)
        importReview.value = review.copy(notes = merged)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.import_failed, e.message?.take(100).orEmpty()))
    } finally {
        importBusy.value = null
    }
}

private fun MainViewModel.readImportText(name: String, uri: Uri): String? {
    val lower = name.lowercase()
    val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
    val document = lower.endsWith(".pdf") || lower.endsWith(".docx") || mime == "application/pdf" ||
        mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    return if (document) FileUtil.extractText(ctx, uri, name, mime) else CsvText.read(ctx.contentResolver, uri)
}

/** Saves the reviewed import: [replaceKeys] are the overlapping entries where the imported row wins. */
fun MainViewModel.applyHistoryImport(replaceKeys: Set<String>) = viewModelScope.launch {
    val review = importReview.value ?: return@launch
    if (importBusy.value != null) return@launch
    importBusy.value = ctx.getString(R.string.import_busy_saving)
    try {
        val res = withContext(Dispatchers.IO) { HistoryImport.apply(ctx, review, replaceKeys) }
        importReview.value = null
        refreshDataIssues()
        messages.tryEmit(ctx.getString(R.string.import_done, res.addedFoods + res.addedWorkouts, res.replaced, res.kept))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.import_failed, e.message?.take(100).orEmpty()))
    } finally {
        importBusy.value = null
    }
}

fun MainViewModel.cancelHistoryImport() {
    if (importBusy.value == null) importReview.value = null
}
