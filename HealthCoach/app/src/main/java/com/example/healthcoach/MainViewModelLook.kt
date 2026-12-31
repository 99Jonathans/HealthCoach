package com.example.healthcoach

import android.net.Uri
import java.util.Locale
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.ai.LookAssistantAction
import com.example.healthcoach.ai.LookAssistantPhoto
import com.example.healthcoach.ai.LookPhotoUnusable
import com.example.healthcoach.ai.analyzeLookFace
import com.example.healthcoach.ai.analyzeLookPhysique
import com.example.healthcoach.ai.lookAdvice
import com.example.healthcoach.ai.lookAssistant
import com.example.healthcoach.ai.planLookForecast
import com.example.healthcoach.ai.renderLookForecast
import com.example.healthcoach.ai.tryOnHairstyle
import com.example.healthcoach.data.ImageUtil
import com.example.healthcoach.data.LOOK_HAIR_STYLES
import com.example.healthcoach.data.LookAdviceStore
import com.example.healthcoach.data.LookAiChatStore
import com.example.healthcoach.data.LookAiMessage
import com.example.healthcoach.data.LookCustomStepStore
import com.example.healthcoach.data.LookDraftStore
import com.example.healthcoach.data.LookAnalysis
import com.example.healthcoach.data.LookAnalysisStore
import com.example.healthcoach.data.LookDraft
import com.example.healthcoach.data.LookForecast
import com.example.healthcoach.data.LookForecastStore
import com.example.healthcoach.data.LOOK_FORECAST_GOALS
import com.example.healthcoach.data.LOOK_FORECAST_KINDS
import com.example.healthcoach.data.LOOK_FORECAST_MAX_NOTE
import com.example.healthcoach.data.Measurement
import com.example.healthcoach.data.lookAdviceSourceKey
import com.example.healthcoach.data.LookHabitStore
import com.example.healthcoach.data.LookPhotos
import com.example.healthcoach.data.LookProfile
import com.example.healthcoach.data.LookPhysiqueStore
import com.example.healthcoach.data.LookProfileStore
import com.example.healthcoach.data.LookTryOn
import com.example.healthcoach.data.LookTryOnStore
import com.example.healthcoach.data.LookFavoriteStore
import com.example.healthcoach.data.SkinDiaryEntry
import com.example.healthcoach.data.SkinDiaryStore
import com.example.healthcoach.data.cleanLookProfile
import com.example.healthcoach.data.displayName
import com.example.healthcoach.data.groomingChecks
import com.example.healthcoach.data.lookFormCheck
import com.example.healthcoach.data.hairStyleById
import com.example.healthcoach.data.isGermanLanguage
import com.example.healthcoach.data.ProgressPhotos
import com.example.healthcoach.data.lookFaceSourcePath
import com.example.healthcoach.data.lookHabitsDoneOn
import com.example.healthcoach.data.progressPhotoNewestAvailable
import com.example.healthcoach.data.skinRoutine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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
        finishLookCleanup()
    }
}

/**
 * Removes one pending photo ([side] = true) or both (null) and cleans up the files.
 * Ignored while any Look job is running, because a running analysis, try-on or preview may read the photo.
 */
fun MainViewModel.clearLookDraft(side: Boolean? = null) = viewModelScope.launch {
    if (lookBusy.value != null) return@launch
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
    val m = e.message.orEmpty().lowercase(Locale.ROOT)
    if (m.contains("no look answer")) return ctx.getString(R.string.look_error_no_answer)
    if (m.contains("no physique analysis") || m.contains("no usable physique scores")) {
        return ctx.getString(R.string.look_physique_error_no_analysis)
    }
    if (m.contains("no face analysis") || m.contains("no usable face scores") || m.contains("no advice")) {
        return ctx.getString(if (m.contains("advice")) R.string.look_error_no_advice else R.string.look_error_no_analysis)
    }
    if (m.contains("save the photo")) return ctx.getString(R.string.look_error_save_photo)
    if (m.contains("no image model")) return ctx.getString(R.string.look_tryon_error_model)
    if (m.contains("no image")) return ctx.getString(R.string.look_tryon_error_no_image)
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
        finishLookCleanup()
    }
}

/** Deletes one analysis and its local photos (unless another entry still uses them). */
fun MainViewModel.removeLookAnalysis(id: String) = viewModelScope.launch {
    val (next, removed) = LookAnalysisStore.remove(tokens, id)
    lookAnalyses.value = next
    // While an AI job runs, its source photo may still be in use; the cleanup after that job removes the file.
    if (removed != null) {
        if (lookBusy.value == null) {
            withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
        } else {
            lookCleanupPending.set(true)
        }
    }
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
        val physique = if (k == "style") lookPhysique.value.maxByOrNull { it.createdTs } else null
        val result = coach.lookAdvice(
            kind = k, profile = profile, analysis = analysis,
            german = isGermanLanguage(ctx), nowMs = System.currentTimeMillis(), physique = physique
        ).copy(sourceKey = lookAdviceSourceKey(k, profile, analysis, physique))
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
        finishLookCleanup()
    }
}

/** Removes one saved advice card (e.g. after the profile changed). */
fun MainViewModel.removeLookAdvice(kind: String) {
    lookAdvice.value = LookAdviceStore.remove(tokens, kind)
}

/**
 * Runs the AI hair try-on for [styleId] with the latest front photo (or the pending draft), ONLY on
 * this tap. Sends the photo and haircut request to the configured image model; the result stays local.
 */
fun MainViewModel.startLookTryOn(styleId: String) = viewModelScope.launch {
    if (lookBusy.value != null) return@launch
    val style = hairStyleById(styleId) ?: return@launch
    // Busy and error are set before the first suspension so the UI reacts at once and no stale error stays.
    lookError.value = null
    lookBusy.value = "tryon"
    try {
        // Newest saved analysis photo that still exists, else the draft photo (never a missing file).
        val source = withContext(Dispatchers.IO) { lookFaceSourcePath(lookAnalyses.value, lookDraft.value) }
            .takeIf { it.isNotBlank() }
        if (source == null) {
            val msg = ctx.getString(R.string.look_tryon_need_photo)
            lookError.value = msg
            messages.tryEmit(msg)
            return@launch
        }
        val now = System.currentTimeMillis()
        val image = coach.tryOnHairstyle(source, style)
        val ext = when {
            image.mime.contains("png") -> "png"
            image.mime.contains("webp") -> "webp"
            else -> "jpg"
        }
        val path = withContext(Dispatchers.IO) {
            ImageUtil.saveGeneratedImageTo(ctx, image.bytes, LookPhotos.DIR, "tryon", ext)
        } ?: error("Could not save the photo")
        val entry = LookTryOn(
            id = "tryon_${now}_${java.util.UUID.randomUUID().toString().take(6)}",
            styleId = style.id, createdTs = now, path = path
        )
        val update = LookTryOnStore.add(tokens, entry)
        lookTryOns.value = update.list
        // Keeps the new try-on and every still saved photo, removes dropped ones and orphans.
        withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
        messages.tryEmit(ctx.getString(R.string.look_tryon_saved))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val raw = e.message.orEmpty()
        val msg = if (raw.startsWith("HTTP 400") || raw.startsWith("HTTP 404") || raw.startsWith("HTTP 422")) {
            ctx.getString(R.string.look_tryon_error_model)
        } else lookErrorMessage(e)
        lookError.value = msg
        messages.tryEmit(msg)
    } finally {
        if (lookBusy.value == "tryon") lookBusy.value = null
        finishLookCleanup()
    }
}

/** Deletes one saved try-on and cleans up its local image file (the saved draft always stays). */
fun MainViewModel.removeLookTryOn(id: String) = viewModelScope.launch {
    val (next, removed) = LookTryOnStore.remove(tokens, id)
    lookTryOns.value = next
    if (removed != null) {
        if (lookBusy.value == null) {
            withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
        } else {
            lookCleanupPending.set(true)
        }
        messages.tryEmit(ctx.getString(R.string.look_tryon_deleted))
    }
}

/**
 * Cleans up local files that were removed while an AI job was still running, plus orphaned progress
 * photos. Does nothing when nothing is pending, so a normal job never starts an extra cleanup that
 * could race with a freshly picked photo.
 */
private suspend fun MainViewModel.finishLookCleanup() {
    if (lookBusy.value != null || !lookCleanupPending.get()) return
    withContext(NonCancellable + Dispatchers.IO) {
        runCatching {
            LookPhotos.cleanup(ctx, tokens)
            ProgressPhotos.cleanupOrphans(ctx)
            lookCleanupPending.set(false)
        }.onFailure { lookCleanupPending.set(true) }
    }
}

/**
 * Newest suitable source photo for a progress preview: newest progress photo whose file exists for body,
 * analysis front photo or draft front for face. Never returns a missing file.
 */
private suspend fun MainViewModel.forecastSource(kind: String): String? = withContext(Dispatchers.IO) {
    val raw = if (kind == "body") {
        runCatching { progressPhotoNewestAvailable(dao.allProgressPhotos())?.path }.getOrNull()
    } else {
        lookFaceSourcePath(lookAnalyses.value, lookDraft.value)
    }
    raw?.takeIf { it.isNotBlank() && java.io.File(it).isFile }
}

/** Tracking data for the thinking step: weight, measurements and training for body; routine adherence for face. */
private suspend fun MainViewModel.forecastExtraContext(kind: String): String = withContext(Dispatchers.IO) {
    runCatching {
        if (kind == "body") {
            val weights = dao.allBody().filter { it.weightKg != null && it.weightKg!! > 0.0 }.sortedBy { it.ts }
            val latestW = weights.lastOrNull()?.weightKg
            val firstW = weights.firstOrNull()?.weightKg
            val measurements = dao.allMeasurements().sortedWith(compareBy<Measurement> { it.ts }.thenBy { it.id })
            val latestM = measurements.lastOrNull()
            val today = LocalDate.now()
            val since = today.minusDays(28)
            val sessions = dao.allWorkoutsList().count { w ->
                val d = runCatching { LocalDate.parse(w.date) }.getOrNull()
                d != null && !d.isAfter(today) && d.isAfter(since)
            }
            buildString {
                if (latestW != null) append("latest_weight_kg: " + String.format(java.util.Locale.ROOT, "%.1f", latestW) + "\n")
                if (latestW != null && firstW != null && weights.size >= 2) {
                    append("weight_change_kg: " + String.format(java.util.Locale.ROOT, "%.1f", latestW - firstW) + "\n")
                }
                if (latestM != null) {
                    append("latest_measurements_cm: waist=${latestM.waistCm}, hip=${latestM.hipCm}, chest=${latestM.chestCm}, neck=${latestM.neckCm}, arm=${latestM.armCm}\n")
                }
                append("workouts_last_28_days: $sessions\n")
            }
        } else {
            val steps = skinRoutine(lookProfile.value, lookCustomSteps.value)
            val done = lookHabitsDoneOn(LookHabitStore.load(tokens), LocalDate.now())
            "skin_routine_done_today: ${steps.count { it.id in done }}/${steps.size}\n"
        }
    }.getOrDefault("")
}

/**
 * Two-step AI progress preview for "face" or "body" over [months] months, ONLY on this tap: first the
 * text model thinks through a realistic change (honest summary + visual brief), then the image model
 * renders it from the newest suitable photo. The result stays local under filesDir/appearance_photos.
 */
fun MainViewModel.startLookForecast(kind: String, months: Int, goal: String, note: String = "") = viewModelScope.launch {
    if (lookBusy.value != null) return@launch
    val k = kind.takeIf { it in LOOK_FORECAST_KINDS } ?: return@launch
    if (!LookForecastStore.validMonths(months)) return@launch
    val g = goal.takeIf { LookForecastStore.validGoal(k, it) } ?: LOOK_FORECAST_GOALS[k]!!.first()
    // Busy and error are set before the first suspension so the UI reacts at once and no stale error stays.
    lookError.value = null
    lookBusy.value = "forecast"
    try {
        val source = forecastSource(k)
        if (source == null) {
            val msg = ctx.getString(if (k == "body") R.string.look_forecast_need_photo_body else R.string.look_forecast_need_photo_face)
            lookError.value = msg
            messages.tryEmit(msg)
            return@launch
        }
        val now = System.currentTimeMillis()
        val cleanNote = note.trim().take(LOOK_FORECAST_MAX_NOTE)
        val german = isGermanLanguage(ctx)
        val profile = lookProfile.value
        val plan = coach.planLookForecast(
            kind = k, months = months, goal = g, note = cleanNote, profile = profile,
            analysis = lookAnalyses.value.firstOrNull(), routine = skinRoutine(profile, lookCustomSteps.value),
            extraContext = forecastExtraContext(k), german = german,
            physique = lookPhysique.value.maxByOrNull { it.createdTs }
        )
        val image = coach.renderLookForecast(source, k, months, g, plan)
        val ext = when {
            image.mime.contains("png") -> "png"
            image.mime.contains("webp") -> "webp"
            else -> "jpg"
        }
        val path = withContext(Dispatchers.IO) {
            ImageUtil.saveGeneratedImageTo(ctx, image.bytes, LookPhotos.DIR, "forecast", ext)
        } ?: error("Could not save the photo")
        // Small copy of the source photo so the saved preview can show before/after even if the original goes away.
        val sourceCopy = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = java.io.File(source).readBytes()
                ImageUtil.saveGeneratedImageTo(ctx, bytes, LookPhotos.DIR, "forecastsrc", "jpg", maxPx = 960, quality = 82)
            }.getOrNull()
        }.orEmpty()
        val entry = LookForecast(
            id = "forecast_${now}_${java.util.UUID.randomUUID().toString().take(6)}",
            kind = k, months = months, goal = g, createdTs = now, path = path,
            note = cleanNote, summary = plan.summary, sourcePath = sourceCopy
        )
        val update = LookForecastStore.add(tokens, entry)
        lookForecasts.value = update.list
        // Keeps the new preview and every still saved photo, removes dropped ones and orphans.
        withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
        messages.tryEmit(ctx.getString(R.string.look_forecast_saved))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val raw = e.message.orEmpty()
        val msg = when {
            raw.startsWith("HTTP 400") || raw.startsWith("HTTP 404") || raw.startsWith("HTTP 422") ||
                raw.contains("no image model") -> ctx.getString(R.string.look_forecast_error_model)
            raw.contains("no forecast plan") -> ctx.getString(R.string.look_forecast_error_plan)
            else -> lookErrorMessage(e)
        }
        lookError.value = msg
        messages.tryEmit(msg)
    } finally {
        if (lookBusy.value == "forecast") lookBusy.value = null
        finishLookCleanup()
    }
}

/** Deletes one saved progress preview and cleans up its local image file (the saved draft always stays). */
fun MainViewModel.removeLookForecast(id: String) = viewModelScope.launch {
    val (next, removed) = LookForecastStore.remove(tokens, id)
    lookForecasts.value = next
    if (removed != null) {
        if (lookBusy.value == null) {
            withContext(Dispatchers.IO) { runCatching { LookPhotos.cleanup(ctx, tokens) } }
        } else {
            lookCleanupPending.set(true)
        }
        messages.tryEmit(ctx.getString(R.string.look_forecast_deleted))
    }
}

/**
 * Honest AI physique check of the newest available progress photo, ONLY on this tap. Sends the
 * photo, profile and body/training summary to the configured AI provider; the result stays local.
 * The progress photo itself is never copied or deleted here.
 */
fun MainViewModel.analyzeLookPhysique() = viewModelScope.launch {
    if (lookBusy.value != null) return@launch
    lookError.value = null
    lookBusy.value = "physique"
    try {
        val source = forecastSource("body")
        if (source == null) {
            val msg = ctx.getString(R.string.look_physique_need_photo)
            lookError.value = msg
            messages.tryEmit(msg)
            return@launch
        }
        val now = System.currentTimeMillis()
        val result = coach.analyzeLookPhysique(
            photoPath = source, profile = lookProfile.value, extraContext = forecastExtraContext("body"),
            german = isGermanLanguage(ctx), nowMs = now, id = "phys_$now"
        )
        val update = LookPhysiqueStore.add(tokens, result)
        lookPhysique.value = update.list
        messages.tryEmit(ctx.getString(R.string.look_physique_saved))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val msg = lookErrorMessage(e)
        lookError.value = msg
        messages.tryEmit(msg)
    } finally {
        if (lookBusy.value == "physique") lookBusy.value = null
        finishLookCleanup()
    }
}

/** Deletes one saved physique check. The source progress photo stays untouched. */
fun MainViewModel.removeLookPhysique(id: String) = viewModelScope.launch {
    val (next, removed) = LookPhysiqueStore.remove(tokens, id)
    lookPhysique.value = next
    if (removed != null) messages.tryEmit(ctx.getString(R.string.look_physique_deleted))
}

/**
 * Photos attached to a Look AI message when the user turned on "Send photos": the newest face
 * check front + optional side photo and the newest available progress photo. Only existing files.
 */
private suspend fun MainViewModel.lookChatPhotos(): List<LookAssistantPhoto> = withContext(Dispatchers.IO) {
    val out = ArrayList<LookAssistantPhoto>()
    val a = lookAnalyses.value.sortedByDescending { it.createdTs }
        .firstOrNull { it.frontPath.isNotBlank() && java.io.File(it.frontPath).isFile }
    if (a != null) {
        out += LookAssistantPhoto(a.frontPath, "face check front (${a.date})")
        if (a.sidePath.isNotBlank() && java.io.File(a.sidePath).isFile) {
            out += LookAssistantPhoto(a.sidePath, "face check side (${a.date})")
        }
    }
    val p = runCatching { progressPhotoNewestAvailable(dao.allProgressPhotos()) }.getOrNull()
    if (p != null) out += LookAssistantPhoto(p.path, "progress photo (${p.date})")
    out.distinctBy { it.path }.take(3)
}

/** Clears the persisted Look assistant chat. */
fun MainViewModel.clearLookAiChat() {
    lookAiChat.value = emptyList()
    LookAiChatStore.clear(tokens)
}

/** Marks the one-time Look intro as seen (stored locally in the encrypted token store). */
fun MainViewModel.completeLookIntro() {
    tokens.put("look_intro_done", 1L)
    lookIntroDone.value = true
}

private fun resolveLookAssistantDate(raw: String, today: LocalDate): LocalDate? {
    val t = raw.trim()
    if (t.isEmpty()) return today
    val d = runCatching { LocalDate.parse(t) }.getOrNull() ?: return null
    return d.takeIf { !it.isAfter(today) }
}

private fun MainViewModel.applyLookProfileAction(a: LookAssistantAction.Profile): Boolean {
    val cur = lookProfile.value
    var p = cur
    a.fields.forEach { (key, value) ->
        p = when (key) {
            "faceShape" -> p.copy(faceShape = value)
            "skinType" -> p.copy(skinType = value)
            "hairTexture" -> p.copy(hairTexture = value)
            "hairLength" -> p.copy(hairLength = value)
            "hairEffort" -> p.copy(hairEffort = value)
            "styleGoal" -> p.copy(styleGoal = value)
            "undertone" -> p.copy(undertone = value)
            "beard" -> p.copy(beard = value)
            "notes" -> p.copy(notes = value.take(300))
            else -> p
        }
    }
    if (a.glasses != null) p = p.copy(glasses = a.glasses)
    val concerns = (p.concerns - a.removeConcerns.toSet() + a.addConcerns).distinct()
    if (concerns != p.concerns) p = p.copy(concerns = concerns)
    val clean = cleanLookProfile(p)
    if (clean == cur) return false
    lookProfile.value = LookProfileStore.save(tokens, clean)
    return true
}

/** Applies validated assistant actions in order. Returns localized change notes and the skipped count. */
private fun MainViewModel.applyLookActions(
    actions: List<LookAssistantAction>, today: LocalDate
): Pair<List<String>, Int> {
    val changes = ArrayList<String>()
    var skipped = 0
    actions.forEach { a ->
        val applied = when (a) {
            is LookAssistantAction.Profile -> {
                if (applyLookProfileAction(a)) changes += ctx.getString(R.string.look_ai_change_profile)
                true
            }
            is LookAssistantAction.Diary -> {
                val date = resolveLookAssistantDate(a.date, today)
                if (date == null || a.condition !in 1..5) false
                else {
                    val existing = lookDiary.value.firstOrNull { it.date == date.toString() }
                    val note = a.note ?: existing?.note.orEmpty()
                    lookDiary.value = SkinDiaryStore.save(
                        tokens, SkinDiaryEntry(date.toString(), a.condition, note, System.currentTimeMillis())
                    )
                    changes += ctx.getString(R.string.look_ai_change_diary, date.toString())
                    true
                }
            }
            is LookAssistantAction.Measure -> {
                val date = resolveLookAssistantDate(a.date, today)
                val vals = a.values.filterValues { it.isFinite() && it in 20.0..300.0 }
                if (date == null || vals.isEmpty()) false
                else {
                    addMeasurement(date, vals["waist"], vals["hip"], vals["chest"], vals["neck"], vals["arm"])
                    changes += ctx.getString(R.string.look_ai_change_measure, date.toString())
                    true
                }
            }
            is LookAssistantAction.Weight -> {
                if (!a.kg.isFinite() || a.kg !in 30.0..400.0) false
                else {
                    addWeight(a.kg, a.fatPct?.takeIf { it in 3.0..70.0 })
                    changes += ctx.getString(R.string.look_ai_change_weight)
                    true
                }
            }
            is LookAssistantAction.CustomStep -> {
                val old = lookCustomSteps.value
                val next = LookCustomStepStore.add(tokens, a.period, a.title, a.note)
                if (next == old) false
                else {
                    lookCustomSteps.value = next
                    changes += ctx.getString(R.string.look_ai_change_custom, a.title)
                    true
                }
            }
            is LookAssistantAction.Habit -> {
                val date = resolveLookAssistantDate(a.date, today)
                if (date == null) false
                else {
                    val p = lookProfile.value
                    val validIds = (skinRoutine(p, lookCustomSteps.value).map { it.id } + groomingChecks(p).map { it.id }).toSet()
                    if (a.id !in validIds) false
                    else {
                        val old = lookHabits.value
                        val next = LookHabitStore.setDone(tokens, date, a.id, a.done)
                        lookHabits.value = next
                        if (next != old) {
                            changes += ctx.getString(
                                if (a.done) R.string.look_ai_change_habit_on else R.string.look_ai_change_habit_off,
                                date.toString()
                            )
                        }
                        true
                    }
                }
            }
            is LookAssistantAction.Habits -> {
                val date = resolveLookAssistantDate(a.date, today)
                if (date == null) false
                else {
                    val p = lookProfile.value
                    val validIds = (skinRoutine(p, lookCustomSteps.value).map { it.id } + groomingChecks(p).map { it.id }).toSet()
                    val ids = a.ids.filter { it in validIds }
                    if (ids.isEmpty()) false
                    else {
                        var next = lookHabits.value
                        var changed = 0
                        ids.forEach { id ->
                            val before = next
                            next = LookHabitStore.setDone(tokens, date, id, a.done)
                            if (next != before) changed++
                        }
                        lookHabits.value = next
                        if (changed > 0) changes += ctx.getString(R.string.look_ai_change_habits, date.toString(), changed)
                        true
                    }
                }
            }
            is LookAssistantAction.DeleteDiary -> {
                val date = resolveLookAssistantDate(a.date, today)
                if (date == null || lookDiary.value.none { it.date == date.toString() }) false
                else {
                    lookDiary.value = SkinDiaryStore.remove(tokens, date.toString())
                    changes += ctx.getString(R.string.look_ai_change_diary_deleted, date.toString())
                    true
                }
            }
            is LookAssistantAction.DeleteCustomStep -> {
                val steps = lookCustomSteps.value
                val byId = if (a.id.isNotBlank()) steps.firstOrNull { it.id == a.id } else null
                val match = byId ?: a.title.takeIf { it.isNotBlank() }?.let { t ->
                    steps.firstOrNull { it.title.equals(t, ignoreCase = true) }
                        ?: steps.firstOrNull { it.title.contains(t, ignoreCase = true) }
                }
                if (match == null) false
                else {
                    lookCustomSteps.value = LookCustomStepStore.remove(tokens, match.id)
                    changes += ctx.getString(R.string.look_ai_change_custom_deleted, match.title)
                    true
                }
            }
            is LookAssistantAction.FavoriteHair -> {
                val style = LOOK_HAIR_STYLES.firstOrNull { it.id == a.styleId }
                if (style == null) false
                else {
                    val cur = lookFavorites.value
                    val next = LookFavoriteStore.save(tokens, if (a.favorite) cur + style.id else cur - style.id)
                    if (next == cur) true
                    else {
                        lookFavorites.value = next
                        changes += ctx.getString(
                            if (a.favorite) R.string.look_ai_change_hair_fav_on else R.string.look_ai_change_hair_fav_off,
                            style.displayName(isGermanLanguage(ctx))
                        )
                        true
                    }
                }
            }
        }
        if (!applied) skipped++
    }
    return changes to skipped
}

/**
 * Sends one message to the Look assistant (answers questions, makes explicit changes to profile,
 * skin diary, measurements, weight, custom routine steps, habit ticks and hair favorites).
 * The chat is persisted locally; the photo switch stays off by default and in memory.
 */
fun MainViewModel.sendLookAiMessage(raw: String) = viewModelScope.launch {
    val text = raw.trim().take(600)
    if (text.isEmpty() || lookBusy.value != null) return@launch
    lookError.value = null
    val history = lookAiChat.value
    val withUser = (history + LookAiMessage("user", text)).takeLast(24)
    lookAiChat.value = withUser
    LookAiChatStore.save(tokens, withUser)
    runLookAssistant(text, history, LocalDate.now())
}

/** Removes the last error bubble and repeats the last unanswered user message. */
fun MainViewModel.retryLookAiMessage() = viewModelScope.launch {
    if (lookBusy.value != null) return@launch
    val chat = lookAiChat.value
    val errIdx = chat.indexOfLast { it.role == "assistant" && it.error }
    if (errIdx < 0) return@launch
    val userIdx = chat.take(errIdx).indexOfLast { it.role == "user" }
    if (userIdx < 0) return@launch
    val text = chat[userIdx].text
    val history = chat.take(userIdx).filter { !it.error }
    lookError.value = null
    lookAiChat.value = chat.take(errIdx)
    runLookAssistant(text, history, LocalDate.now())
}

private suspend fun MainViewModel.runLookAssistant(text: String, history: List<LookAiMessage>, today: LocalDate) {
    lookBusy.value = "assistant"
    try {
        val photos = if (lookAiSendPhotos.value) lookChatPhotos() else emptyList()
        val profile = lookProfile.value
        val analyses = lookAnalyses.value
        val measureList = measurements.value
        val bodyList = body.value
        val workoutList = allWorkouts.value
        val customSteps = lookCustomSteps.value
        val physique = lookPhysique.value
        val form = lookFormCheck(measureList, bodyList, workoutList, progressPhotos.value, today, workoutGoal.value)
        val reply = coach.lookAssistant(
            message = text, history = history, profile = profile, analyses = analyses,
            diary = lookDiary.value, habits = lookHabits.value, measurements = measureList,
            body = bodyList, customSteps = customSteps, german = isGermanLanguage(ctx), today = today,
            physique = physique, workouts = workoutList, photos = photos,
            favorites = lookFavorites.value, tryOns = lookTryOns.value, forecasts = lookForecasts.value,
            advice = lookAdvice.value, form = form
        )
        val (changes, skipped) = applyLookActions(reply.actions, today)
        var answer = listOf(
            reply.answer.trim(),
            if (reply.imagesUnsupported) ctx.getString(R.string.look_assistant_images_unsupported) else "",
            if (skipped > 0) ctx.getString(R.string.look_ai_skipped, skipped) else ""
        ).filter { it.isNotBlank() }.joinToString("\n\n")
        if (answer.isBlank()) answer = ctx.getString(R.string.look_ai_action_done)
        val withAnswer = (lookAiChat.value + LookAiMessage("assistant", answer, changes, followups = reply.followups)).takeLast(24)
        lookAiChat.value = withAnswer
        LookAiChatStore.save(tokens, withAnswer)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Error bubbles stay in memory for the retry button and are not persisted.
        lookAiChat.value = (lookAiChat.value + LookAiMessage("assistant", lookErrorMessage(e), error = true)).takeLast(24)
    } finally {
        if (lookBusy.value == "assistant") lookBusy.value = null
        finishLookCleanup()
    }
}
