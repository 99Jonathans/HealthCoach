package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.ProgressPhoto
import com.example.healthcoach.data.ProgressPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves an optional progress photo for [date] (ISO yyyy-MM-dd) with an optional short note. */
fun MainViewModel.addProgressPhoto(uri: Uri, date: String, note: String = "") = viewModelScope.launch {
    try {
        val saved = withContext(Dispatchers.IO) { ProgressPhotos.save(ctx, uri, date, note) }
        if (saved == null) messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo))
        else messages.tryEmit(ctx.getString(R.string.health_progress_saved))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo))
    }
}

/** Changes date and note of a saved progress photo; the photo file stays untouched. */
fun MainViewModel.updateProgressPhoto(photo: ProgressPhoto, date: String, note: String) = viewModelScope.launch {
    val updated = try {
        withContext(Dispatchers.IO) { ProgressPhotos.update(ctx, photo, date, note) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    messages.tryEmit(ctx.getString(if (updated != null) R.string.look_form_photo_updated else R.string.look_form_photo_update_failed))
}

/** Removes a progress photo (database row and local file). */
fun MainViewModel.deleteProgressPhoto(photo: ProgressPhoto) = viewModelScope.launch {
    // A running AI preview/try-on may still read this file; the cleanup after that job removes it then.
    val keepFile = lookBusy.value != null
    if (keepFile) lookCleanupPending.set(true)
    withContext(Dispatchers.IO) { runCatching { ProgressPhotos.delete(ctx, photo, keepFile = keepFile) } }
}
