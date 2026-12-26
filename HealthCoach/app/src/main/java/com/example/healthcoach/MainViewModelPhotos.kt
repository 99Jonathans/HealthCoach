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

/** Removes a progress photo (database row and local file). */
fun MainViewModel.deleteProgressPhoto(photo: ProgressPhoto) = viewModelScope.launch {
    withContext(Dispatchers.IO) { runCatching { ProgressPhotos.delete(ctx, photo) } }
}
