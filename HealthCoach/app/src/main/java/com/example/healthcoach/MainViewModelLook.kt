package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.LookPhotoUnusable
import com.example.healthcoach.ai.analyzeLookFace
import com.example.healthcoach.ai.lookAdvice
import com.example.healthcoach.data.ImageUtil
import com.example.healthcoach.data.LookAdviceStore
import com.example.healthcoach.data.LookCustomStepStore
import com.example.healthcoach.data.LookDraftStore
import com.example.healthcoach.data.LookAnalysis
import com.example.healthcoach.data.LookAnalysisStore
import com.example.healthcoach.data.LookDraft
import com.example.healthcoach.data.lookAdviceSourceKey
import com.example.healthcoach.data.LookHabitStore
import com.example.healthcoach.data.LookPhotos
import com.example.healthcoach.data.LookProfile
import com.example.healthcoach.data.LookProfileStore
import com.example.healthcoach.data.LookFavoriteStore
import com.example.healthcoach.data.SkinDiaryEntry
import com.example.healthcoach.data.SkinDiaryStore
import com.example.healthcoach.data.cleanLookProfile
import com.example.healthcoach.data.isGermanLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Saves the appearance profile (face shape, skin, hair, style preferences) in the encrypted token store. */
fun MainViewModel.saveLookProfile(profile: LookProfile) {
    val clean = LookProfileStore.save(tokens, profile)
    lookProfile.value = clean
    messages.tryEmit(ctx.getString(R.string.look_profile_saved))
}

/**
 * Copies a picked/captured photo into app-private `filesDir/appearance_photos` and keeps it as pending
 * draft. Old unreferenced drafts are removed. Nothing is uploaded here.
 */
fun MainViewModel.setLookDraftPhoto(uri: Uri, side: Boolean = false) = viewModelScope.launch {
    // One photo at a time: a second save could race the cleanup of the first one.
    if (lookBusy.value != null) return@launch
    lookBusy.value = "photo"
    try {
        val saved = withContext(Dispatchers.IO) {
            ImageUtil.saveJpegTo(ctx, uri, LookPhotos.DIR, if (side) "side" else "face", 1024, 82)
        }
        if (saved == null) {
            messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo))
            return@launch
        }
        lookError.value = null
        val cur = lookDraft.value
        val next = LookDraftStore.save(tokens, if (side) cur.copy(sidePath = saved) else cur.copy(frontPath = saved))
        lookDraft.value = next
        withContext(Dispatchers.IO) {
            runCatching { LookPhotos.cleanup(ctx, tokens, keepExtra = setOf(next.frontPath, next.sidePath)) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.data_could_not_read_photo))
    } finally {
        if (lookBusy.value == "photo") lookBusy.value = null
    }
}

/** Removes one pending photo ([side] = true) or both (null) and cleans up the files. */
fun MainViewModel.clearLookDraft(side: Boolean? = null) = viewModelScope.launch {
    if (lookBusy.value == "analyze" || lookBusy.value == "photo") return@launch
    val cur = lookDraft.value
    val next = LookDraftStore.save(tokens, when (side) {
        true -> cur.copy(sidePath = "")
        false -> cur.copy(frontPath = "")
        null -> LookDraft()
    })
    lookDraft.value = next
    withContext(Dispatchers.IO) {
        runCatching { LookPhotos.cleanup(ctx, tokens, keepExtra = setOf(next.frontPath, next.sidePath)) }
    }
}

private fun MainViewModel.lookErrorMessage(e: Exception): String {
    if (e is LookPhotoUnusable) {
        val reason = e.reason.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.look_photo_unusable_hint)
        return ctx.getString(R.string.look_photo_unusable, reason)
    }
    val m = e.message.orEmpty().lowercase()
    if (m.contains("no face analysis") || m.contains("no usable face scores") || m.contains("no advice")) {
        return ctx.getString(if (m.contains("advice")) R.string.look_error_no_advice else R.string.look_error_no_analysis)
    }
    return coach.friendly(e)
}

/**
 * Sends the pending face photo(s) to the configured AI provider ONLY on explicit user action.
 * The result is saved locally in the encrypted token store; profile gaps (face shape, skin type,
 * undertone) are filled from the result, and the pending draft is cleared on success.
 */
fun MainViewModel.analyzeLook() = viewModelScope.launch {
    if (lookBusy.value != null) return@launch
    val draft = lookDraft.value
    if (draft.frontPath.isBlank()) {
        messages.tryEmit(ctx.getString(R.string.look_photo_need))
        return@launch
    }
    lookError.value = null
    lookBusy.value = "analyze"
    try {
        val now = System.currentTimeMillis()
        val result = coach.analyzeLookFace(
            frontPath = draft.frontPath, sidePath = draft.sidePath, profile = lookProfile.value,
            german = isGermanLanguage(ctx), nowMs = now, id = "look_$now"
        )
        val update = LookAnalysisStore.add(tokens, result)
        lookAnalyses.value = update.list
        val cur = lookProfile.value
        val merged = cleanLookProfile(
            cur.copy(
                faceShape = cur.faceShape.ifBlank { result.faceShape },
                skinType = cur.skinType.ifBlank { result.skinType },
                undertone = cur.undertone.ifBlank { result.undertone }
            )
        )
        if (merged != cur) lookProfile.value = LookProfileStore.save(tokens, merged)
        lookDraft.value = LookDraft()
        LookDraftStore.clear(tokens)
        withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
        dataEpoch.value += 1
        messages.tryEmit(ctx.getString(R.string.look_analysis_saved))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val msg = lookErrorMessage(e)
        lookError.value = msg
        messages.tryEmit(msg)
    } finally {
        if (lookBusy.value == "analyze") lookBusy.value = null
    }
}

/** Deletes one analysis and its local photos (unless another entry still uses them). */
fun MainViewModel.removeLookAnalysis(id: String) = viewModelScope.launch {
    val (next, removed) = LookAnalysisStore.remove(tokens, id)
    lookAnalyses.value = next
    withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
    if (removed != null) messages.tryEmit(ctx.getString(R.string.look_analysis_deleted))
    dataEpoch.value += 1
}

/** Checks or unchecks a skin/grooming habit for [date]. */
fun MainViewModel.toggleLookHabit(id: String, date: LocalDate = LocalDate.now()) {
    lookHabits.value = LookHabitStore.toggle(tokens, date, id)
}

/** Saves today's (or the given day's) skin feeling and optional note. */
fun MainViewModel.saveSkinDiary(condition: Int, note: String, date: LocalDate = LocalDate.now()) {
    val entry = SkinDiaryEntry(date.toString(), condition.coerceIn(1, 5), note.trim(), System.currentTimeMillis())
    lookDiary.value = SkinDiaryStore.save(tokens, entry)
    messages.tryEmit(ctx.getString(R.string.look_diary_saved))
}

fun MainViewModel.deleteSkinDiary(date: String) {
    lookDiary.value = SkinDiaryStore.remove(tokens, date)
    messages.tryEmit(ctx.getString(R.string.look_diary_deleted))
}

/** Adds an own skin routine step (title required, period am/pm). */
fun MainViewModel.addLookCustomStep(period: String, title: String, note: String = "") {
    val old = lookCustomSteps.value
    val next = LookCustomStepStore.add(tokens, period, title, note)
    if (next == old) return
    lookCustomSteps.value = next
    messages.tryEmit(ctx.getString(R.string.look_skin_custom_saved))
}

/** Removes an own skin routine step. Past habit ticks stay stored but no longer count. */
fun MainViewModel.removeLookCustomStep(id: String) {
    val old = lookCustomSteps.value
    val next = LookCustomStepStore.remove(tokens, id)
    if (next == old) return
    lookCustomSteps.value = next
    messages.tryEmit(ctx.getString(R.string.look_skin_custom_deleted))
}

fun MainViewModel.toggleLookFavorite(styleId: String) {
    lookFavorites.value = LookFavoriteStore.toggle(tokens, styleId)
}

fun MainViewModel.clearLookError() { lookError.value = null }

/**
 * One-shot AI advice for "hair", "skin" or "style" from the saved profile and latest analysis.
 * Uses the configured AI provider only on explicit user action; result is stored locally.
 */
fun MainViewModel.requestLookAdvice(kind: String) = viewModelScope.launch {
    val k = kind.takeIf { it in setOf("hair", "skin", "style") } ?: return@launch
    if (lookBusy.value != null) return@launch
    lookError.value = null
    lookBusy.value = k
    try {
        val profile = lookProfile.value
        val analysis = lookAnalyses.value.firstOrNull()
        val result = coach.lookAdvice(
            kind = k, profile = profile, analysis = analysis,
            german = isGermanLanguage(ctx), nowMs = System.currentTimeMillis()
        ).copy(sourceKey = lookAdviceSourceKey(k, profile, analysis))
        lookAdvice.value = LookAdviceStore.save(tokens, result)
        messages.tryEmit(ctx.getString(R.string.look_advice_saved))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val msg = lookErrorMessage(e)
        lookError.value = msg
        messages.tryEmit(msg)
    } finally {
        if (lookBusy.value == k) lookBusy.value = null
    }
}

/** Removes one saved advice card (e.g. after the profile changed). */
fun MainViewModel.removeLookAdvice(kind: String) {
    lookAdvice.value = LookAdviceStore.remove(tokens, kind)
}
