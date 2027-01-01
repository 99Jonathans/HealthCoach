package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import com.example.healthcoach.ui.normalizeAccentId
import com.example.healthcoach.ui.normalizeDesignId
import com.example.healthcoach.ui.normalizeTextContrastId
import com.example.healthcoach.ui.normalizeTextScaleId
import com.example.healthcoach.ui.normalizeThemeMode
import com.example.healthcoach.notify.FastReminder
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.notify.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** State of the backup preview dialog (reading a backup never touches the database). */
sealed class RestorePreviewState {
    data class Loading(val uri: Uri) : RestorePreviewState()
    data class Ready(val uri: Uri, val preview: BackupPreview) : RestorePreviewState()
    data class NeedsPassword(val uri: Uri, val wrong: Boolean) : RestorePreviewState()
    data class Error(val uri: Uri, val message: String) : RestorePreviewState()
}

/** Writes a backup (ZIP with photos when the target ends in .hcb/.zip, encrypted when a backup password is set). */
fun MainViewModel.exportBackup(uri: Uri) = viewModelScope.launch {
    val msg = try {
        val saved = Backup.exportAny(ctx, uri)
        // A manual export counts as a backup: clears the "no backup yet" hint on Today and Settings.
        tokens.put("auto_backup_last", System.currentTimeMillis())
        lastBackupMs.value = AutoBackup.lastMs(ctx)
        saved
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())
    }
    messages.tryEmit(msg)
}
fun MainViewModel.setBackupFolder(uri: Uri) {
    try { AutoBackup.setFolder(ctx, uri) } catch (e: Exception) { messages.tryEmit(ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())) }
    backupFolder.value = tokens.str("backup_tree")
    // The folder decides the network constraint of the daily job (cloud folder = unmetered only).
    runCatching { AutoBackup.schedule(ctx) }
}
fun MainViewModel.clearBackupFolder() {
    AutoBackup.clearFolder(ctx)
    backupFolder.value = tokens.str("backup_tree")
    runCatching { AutoBackup.schedule(ctx) }
}
fun MainViewModel.saveBackupPassword(pw: String) {
    val p = pw.trim()
    val old = tokens.str("backup_pw")?.trim().orEmpty()
    tokens.put("backup_pw", p)
    backupPasswordSet.value = p.isNotEmpty()
    // Existing backup files keep the password they were written with; the user must know that.
    if (old.isNotEmpty() && old != p) {
        val msg = if (p.isEmpty()) ctx.getString(R.string.backup2_pw_removed_warning)
        else ctx.getString(R.string.backup2_pw_changed_warning)
        messages.tryEmit(msg)
    }
}
/** Reads the picked backup and shows its contents before anything is restored. */
fun MainViewModel.previewRestore(uri: Uri, password: String? = null) {
    restorePreviewJob?.cancel()
    restorePreviewJob = viewModelScope.launch {
        restorePreview.value = RestorePreviewState.Loading(uri)
        val typed = password?.takeIf { it.isNotBlank() }
        val stored = tokens.str("backup_pw")?.takeIf { it.isNotBlank() }
        // Checking/creating the device key and resolving the local backup folder touches disk/Keystore: keep it off the main thread.
        val (local, deviceKey) = withContext(Dispatchers.IO) {
            val isLocal = runCatching { AutoBackup.isLocal(ctx, uri) }.getOrDefault(false)
            val key = runCatching { AutoBackup.storedLocalKey(ctx) }.getOrNull()
                ?: if (isLocal) runCatching { AutoBackup.localKey(ctx) }.getOrNull() else null
            isLocal to key
        }
        val keys = buildList {
            if (typed != null) add(typed)
            if (stored != null) add(stored)
            if (deviceKey != null) add(deviceKey)
        }.distinct()
        try {
            var preview: BackupPreview? = null
            var usedKey: String? = null
            var lastError: Exception? = null
            if (keys.isEmpty()) {
                preview = Backup.preview(ctx, uri, null)
            } else {
                for (key in keys) {
                    try {
                        preview = Backup.preview(ctx, uri, key)
                        usedKey = key
                        break
                    } catch (e: BackupPasswordRequired) {
                        lastError = e
                    } catch (e: BackupWrongPassword) {
                        lastError = e
                    }
                }
            }
            if (!isActive) return@launch
            if (preview == null) {
                val err = lastError
                when (err) {
                    is BackupPasswordRequired -> restorePreview.value = RestorePreviewState.NeedsPassword(uri, wrong = false)
                    is BackupWrongPassword -> restorePreview.value = RestorePreviewState.NeedsPassword(uri, wrong = typed != null)
                    else -> restorePreview.value = RestorePreviewState.Error(uri, err?.message?.take(160).orEmpty())
                }
                return@launch
            }
            // Remember the key that actually opened the file, not just the first one tried.
            previewRestorePassword = if (preview.isEncrypted) usedKey else null
            restorePreview.value = RestorePreviewState.Ready(uri, preview)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupPasswordRequired) {
            restorePreview.value = RestorePreviewState.NeedsPassword(uri, wrong = false)
        } catch (e: BackupWrongPassword) {
            restorePreview.value = RestorePreviewState.NeedsPassword(uri, wrong = typed != null)
        } catch (e: Exception) {
            restorePreview.value = RestorePreviewState.Error(uri, e.message?.take(160).orEmpty())
        }
    }
}

fun MainViewModel.clearRestorePreview() {
    restorePreviewJob?.cancel()
    restorePreviewJob = null
    restorePreview.value = null
    previewRestorePassword = null
}

/** Called from the password dialog opened by [previewRestore]. */
fun MainViewModel.submitRestorePassword(pw: String) {
    val preview = restorePreview.value
    if (preview is RestorePreviewState.NeedsPassword) previewRestore(preview.uri, pw)
}
/** Encrypted safety snapshots written before earlier restores (newest first). */
fun MainViewModel.safetySnapshots(): List<File> = AutoBackup.listSafety(ctx)
fun MainViewModel.exportFoodCsv(uri: Uri) = viewModelScope.launch {
    messages.tryEmit(try { Backup.exportFoodCsv(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_export_failed, e.message?.take(100).orEmpty()) })
}
fun MainViewModel.exportWorkoutsCsv(uri: Uri) = viewModelScope.launch {
    messages.tryEmit(try { Backup.exportWorkoutsCsv(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_export_failed, e.message?.take(100).orEmpty()) })
}
fun MainViewModel.exportRecipes(uri: Uri) = viewModelScope.launch {
    messages.tryEmit(try { Backup.exportRecipesJson(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_export_failed, e.message?.take(100).orEmpty()) })
}
fun MainViewModel.importRecipes(uri: Uri) = viewModelScope.launch {
    messages.tryEmit(try { Backup.importRecipesJson(ctx, uri) } catch (e: Exception) { ctx.getString(R.string.data_recipe_import_failed, e.message?.take(100).orEmpty()) })
}
private class SnapshotFailed(message: String) : Exception(message)

/**
 * Restores a backup. The safety snapshot is only written after the file was decoded and the password
 * check passed (inside [Backup.restoreAny]); a wrong password never creates or rotates safety copies.
 * For a merge restore [includeSettings] = false keeps the current settings, targets and profile.
 */
fun MainViewModel.restoreBackup(
    uri: Uri, replace: Boolean = false, password: String? = null, includeSettings: Boolean = true,
    onRestored: (() -> Unit)? = null
) = viewModelScope.launch {
    // Capture the password that opened the preview before the dialog state is cleared.
    val previewKey = previewRestorePassword?.takeIf { it.isNotBlank() }
    val userPw = password?.takeIf { it.isNotBlank() } ?: previewKey ?: tokens.str("backup_pw")?.takeIf { it.isNotBlank() }
    // Resolving the local backup file and device key touches disk/Keystore: keep it off the main thread.
    val (localAuto, sourceFile, deviceKey) = withContext(Dispatchers.IO) {
        val local = runCatching { AutoBackup.isLocal(ctx, uri) }.getOrDefault(false)
        val file = AutoBackup.localFile(ctx, uri)
        val key = runCatching { AutoBackup.storedLocalKey(ctx) }.getOrNull()
            ?: if (local) runCatching { AutoBackup.localKey(ctx) }.getOrNull() else null
        Triple(local, file, key)
    }
    restorePreviewJob?.cancel()
    restorePreviewJob = null
    restorePreview.value = null
    previewRestorePassword = null
    val keys = listOfNotNull(userPw, deviceKey).distinct()
    val attempts: List<String?> = if (keys.isEmpty()) listOf(null) else keys
    var result: String? = null
    var snapshotError: String? = null
    var hadWrong = false
    var hadRequired = false
    var otherError: Exception? = null
    for (key in attempts) {
        try {
            result = Backup.restoreAny(ctx, uri, replace, key, includeSettings) {
                // A protected archive (data plus chat photos) is written before any restore changes the database.
                // Never delete the file currently selected for restore during safety-copy rotation.
                try {
                    AutoBackup.snapshotBeforeRestore(ctx, protect = sourceFile)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw SnapshotFailed(e.message?.take(100).orEmpty())
                }
            }
            break
        } catch (e: CancellationException) {
            throw e
        } catch (e: SnapshotFailed) {
            snapshotError = e.message.orEmpty()
            break
        } catch (e: BackupPasswordRequired) {
            hadRequired = true
        } catch (e: BackupWrongPassword) {
            hadWrong = true
        } catch (e: Exception) {
            otherError = e
            break
        }
    }
    if (snapshotError != null) {
        messages.tryEmit(ctx.getString(R.string.x_restore_snapshot_failed, snapshotError))
        return@launch
    }
    val restored = result
    if (restored == null) {
        val err = otherError
        restorePreview.value = when {
            err != null -> RestorePreviewState.Error(uri, err.message?.take(160).orEmpty())
            hadWrong -> RestorePreviewState.NeedsPassword(uri, wrong = true)
            hadRequired -> RestorePreviewState.NeedsPassword(uri, wrong = false)
            else -> RestorePreviewState.NeedsPassword(uri, wrong = false)
        }
        return@launch
    }
    runCatching { WorkoutSetBackfill.ensure(ctx, force = true) }
    reloadFromTokens()
    refreshDataIssues()
    if (replace) {
        activeThread.value = 0
        selectThread(ensureThread(coachContext.value))
    }
    // Keep background jobs, notifications and the widget in sync with the restored settings.
    // Scheduling problems must never turn a successful restore into an error.
    clearPending(); clearPendingActions()
    // A stale Undo of an earlier history import must never write rows into the restored database.
    LastImportUndo.result = null
    runCatching { Reminders.reschedule(ctx) }
    runCatching { ProactiveNotify.schedule(ctx) }
    runCatching { AutoBackup.schedule(ctx) }
    runCatching { Repo.refreshWidget(ctx) }
    runCatching { dao.activeFastNow()?.let { FastReminder.schedule(ctx, it) } ?: FastReminder.cancel(ctx) }
    runCatching { ChatImageCleanup.cleanup(ctx) }
    dataEpoch.value += 1
    messages.tryEmit(restored)
    onRestored?.invoke()
}

/** Deletes every table, setting and local file and shows the onboarding again. */
fun MainViewModel.wipeAllData() = viewModelScope.launch {
    sendJob?.cancel(); sendJob?.join()
    cancelUpdateDownload()
    com.example.healthcoach.PlanUndo.clear()
    try {
        Backup.wipeAll(ctx, includeBackups = true)
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.data_wipe_failed, e.message?.take(100).orEmpty()))
        return@launch
    }
    reloadFromTokens()
    restorePreviewJob?.cancel()
    restorePreviewJob = null
    restorePreview.value = null
    previewRestorePassword = null
    refreshDataIssues()
    activeThread.value = 0
    clearPending(); clearPendingActions()
    LastImportUndo.result = null
    Reminders.reschedule(ctx)
    ProactiveNotify.schedule(ctx)
    AutoBackup.schedule(ctx)
    FastReminder.cancel(ctx)
    Repo.refreshWidget(ctx)
    onboarded.value = false
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.data_wipe_done))
}

internal fun MainViewModel.reloadFromTokens() {
    onboarded.value = tokens.long("onboarded") == 1L
    themeMode.value = normalizeThemeMode(tokens.str("theme_mode"))
    themeColor.value = normalizeAccentId(tokens.str("theme_color"))
    themeDesign.value = normalizeDesignId(tokens.str("theme_design"))
    textScale.value = normalizeTextScaleId(tokens.str("text_scale"))
    textContrast.value = normalizeTextContrastId(tokens.str("text_contrast"))
    lastMeal.value = tokens.str("last_meal")?.takeIf { normalizeMeal(it) != null } ?: suggestedMeal()
    briefing.value = if (tokens.str("briefing_date") == LocalDate.now().toString()) tokens.str("briefing_text") else null
    targets.value = readTargets()
    profile.value = tokens.str("profile") ?: ""
    waterGoal.value = waterGoalMl(ctx)
    stepGoal.value = stepGoalSteps(ctx)
    sleepGoal.value = sleepGoalMinutes(ctx)
    heightCm.value = heightCentimeters(ctx)
    workoutGoal.value = workoutGoalSessions(ctx)
    weightGoal.value = readWeightGoal()
    fastGoalMin.value = readFastGoal()
    aiSettings.value = AiConfig.read(ctx)
    autoBackup.value = AutoBackup.enabled(ctx)
    autoBackupKeep.value = AutoBackup.keep(ctx)
    recipes.value = recipesGet(tokens.str("recipes_json"))
    chatStyles.value = listOf("general", "nutrition", "training", "health").associateWith { tokens.str("style_$it") ?: "normal" }
    backupFolder.value = tokens.str("backup_tree")?.takeIf { it.isNotBlank() }
    backupPasswordSet.value = !tokens.str("backup_pw").isNullOrBlank()
    // Listing a SAF backup folder can block (cloud provider): refresh the timestamp off the main thread.
    viewModelScope.launch(Dispatchers.IO) {
        runCatching { lastBackupMs.value = AutoBackup.lastMs(ctx) }
    }
    foodShortcuts.value = FoodShortcuts.load(tokens)
    wellbeing.value = WellbeingStore.load(tokens)
    minimumDay.value = MinimumDayStore.load(tokens)
    dietProfile.value = DietProfileStore.load(tokens)
    lookProfile.value = LookProfileStore.load(tokens)
    lookAnalyses.value = LookAnalysisStore.load(tokens)
    lookPhysique.value = LookPhysiqueStore.load(tokens)
    lookHabits.value = LookHabitStore.load(tokens)
    lookDiary.value = SkinDiaryStore.load(tokens)
    lookFavorites.value = LookFavoriteStore.load(tokens)
    lookAdvice.value = LookAdviceStore.load(tokens)
    lookCustomSteps.value = LookCustomStepStore.load(tokens)
    lookDraft.value = LookDraft()
    LookDraftStore.clear(tokens)
    lookTryOns.value = LookTryOnStore.load(tokens)
    lookForecasts.value = LookForecastStore.load(tokens)
    lookIntroDone.value = tokens.long("look_intro_done") == 1L
    lookAiChat.value = LookAiChatStore.load(tokens)
    lookAiSendPhotos.value = false
    lookDiaryDraft = null
    lookError.value = null
    lookBusy.value = null
    lookCleanupPending.set(false)
    appLock.value = tokens.long("app_lock") == 1L
    appLockDelay.value = tokens.long("app_lock_delay").toInt().takeIf { it in setOf(0, 60, 300) } ?: 0
    syncWeeklyFocus()
    refreshFocusSuggestion()
    trainingFlags.value = TrainingFlags.load(tokens)
    // Restore and wipe change the token store: refresh the AI action log and coach settings too.
    refreshAiActions()
    coachMode.value = tokens.str("coach_mode")?.takeIf { it in setOf("copilot", "chat") } ?: "copilot"
    autopilot.value = tokens.autopilotMode()
}

fun MainViewModel.saveAutoBackup(on: Boolean) {
    tokens.put(AutoBackup.KEY, if (on) 1L else 0L)
    autoBackup.value = on
    AutoBackup.schedule(ctx)
}
fun MainViewModel.saveAutoBackupKeep(n: Int) {
    val v = n.coerceIn(1, 30)
    tokens.put(AutoBackup.KEEP_KEY, v.toLong())
    autoBackupKeep.value = v
}
/** Local automatic backup files (newest first) for the "Restore from auto backup" list in Settings. */
fun MainViewModel.localAutoBackups(): List<File> = AutoBackup.listLocal(ctx)
fun MainViewModel.runAutoBackupNow() = viewModelScope.launch {
    val msg = try {
        AutoBackup.run(ctx)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())
    }
    messages.tryEmit(msg)
    lastBackupMs.value = AutoBackup.lastMs(ctx)
}
