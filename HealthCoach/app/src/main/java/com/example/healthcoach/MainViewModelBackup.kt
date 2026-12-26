package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.FastReminder
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.notify.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
        Backup.exportAny(ctx, uri).also {
            // A manual export counts as a backup: clears the "no backup yet" hint on Today and Settings.
            tokens.put("auto_backup_last", System.currentTimeMillis())
            lastBackupMs.value = AutoBackup.lastMs(ctx)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())
    }
    messages.tryEmit(msg)
    lastBackupMs.value = AutoBackup.lastMs(ctx)
}
fun MainViewModel.setBackupFolder(uri: Uri) {
    try { AutoBackup.setFolder(ctx, uri) } catch (e: Exception) { messages.tryEmit(ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())) }
    backupFolder.value = tokens.str("backup_tree")
}
fun MainViewModel.clearBackupFolder() {
    AutoBackup.clearFolder(ctx)
    backupFolder.value = tokens.str("backup_tree")
}
fun MainViewModel.saveBackupPassword(pw: String) {
    val p = pw.trim()
    tokens.put("backup_pw", p)
    backupPasswordSet.value = p.isNotEmpty()
}
/** Reads the picked backup and shows its contents before anything is restored. */
fun MainViewModel.previewRestore(uri: Uri, password: String? = null) {
    restorePreviewJob?.cancel()
    restorePreviewJob = viewModelScope.launch {
        restorePreview.value = RestorePreviewState.Loading(uri)
        val typed = password?.takeIf { it.isNotBlank() }
        val stored = tokens.str("backup_pw")?.takeIf { it.isNotBlank() }
        val local = runCatching { AutoBackup.isLocal(ctx, uri) }.getOrDefault(false)
        val keys = buildList {
            if (typed != null) add(typed)
            if (stored != null) add(stored)
            if (local) add(AutoBackup.localKey(ctx))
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
fun MainViewModel.restoreBackup(uri: Uri, replace: Boolean = false, password: String? = null) = viewModelScope.launch {
    // Capture the password that opened the preview before the dialog state is cleared.
    val previewKey = previewRestorePassword?.takeIf { it.isNotBlank() }
    val userPw = password?.takeIf { it.isNotBlank() } ?: previewKey ?: tokens.str("backup_pw")?.takeIf { it.isNotBlank() }
    val localAuto = runCatching { AutoBackup.isLocal(ctx, uri) }.getOrDefault(false)
    val sourceFile = AutoBackup.localFile(ctx, uri)
    restorePreviewJob?.cancel()
    restorePreviewJob = null
    restorePreview.value = null
    previewRestorePassword = null
    // A protected archive (data plus chat photos) is written before any restore changes the database.
    // Never delete the file currently selected for restore during safety-copy rotation.
    try {
        AutoBackup.snapshotBeforeRestore(ctx, protect = sourceFile)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.tryEmit(ctx.getString(R.string.x_restore_snapshot_failed, e.message?.take(100).orEmpty()))
        return@launch
    }
    try {
        val result = try {
            Backup.restoreAny(ctx, uri, replace, userPw ?: if (localAuto) AutoBackup.localKey(ctx) else null)
        } catch (e: BackupWrongPassword) {
            if (localAuto && userPw != null) Backup.restoreAny(ctx, uri, replace, AutoBackup.localKey(ctx)) else throw e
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
        runCatching { Reminders.reschedule(ctx) }
        runCatching { ProactiveNotify.schedule(ctx) }
        runCatching { AutoBackup.schedule(ctx) }
        runCatching { if (!tokens.str("watch_folder").isNullOrBlank()) WatchFolder.schedule(ctx) else WatchFolder.cancel(ctx) }
        runCatching { Repo.refreshWidget(ctx) }
        runCatching { dao.activeFastNow()?.let { FastReminder.schedule(ctx, it) } ?: FastReminder.cancel(ctx) }
        runCatching { ChatImageCleanup.cleanup(ctx) }
        dataEpoch.value += 1
        messages.tryEmit(result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: BackupPasswordRequired) {
        restorePreview.value = RestorePreviewState.NeedsPassword(uri, wrong = false)
    } catch (e: BackupWrongPassword) {
        restorePreview.value = RestorePreviewState.NeedsPassword(uri, wrong = true)
    } catch (e: Exception) {
        restorePreview.value = RestorePreviewState.Error(uri, e.message?.take(160).orEmpty())
    }
}

/** Deletes every table, setting and local file and shows the onboarding again. */
fun MainViewModel.wipeAllData() = viewModelScope.launch {
    sendJob?.cancel(); sendJob?.join()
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
    Reminders.reschedule(ctx)
    ProactiveNotify.schedule(ctx)
    AutoBackup.schedule(ctx)
    WatchFolder.cancel(ctx)
    FastReminder.cancel(ctx)
    Repo.refreshWidget(ctx)
    onboarded.value = false
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.data_wipe_done))
}

internal fun MainViewModel.reloadFromTokens() {
    onboarded.value = tokens.long("onboarded") == 1L
    themeMode.value = tokens.str("theme_mode")?.takeIf { it in setOf("system", "light", "dark") } ?: "system"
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
    lastBackupMs.value = AutoBackup.lastMs(ctx)
    foodShortcuts.value = FoodShortcuts.load(tokens)
    minimumDay.value = MinimumDayStore.load(tokens)
    dietProfile.value = DietProfileStore.load(tokens)
    appLock.value = tokens.long("app_lock") == 1L
    syncWeeklyFocus()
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
    messages.tryEmit(
        try {
            AutoBackup.run(ctx).also { lastBackupMs.value = AutoBackup.lastMs(ctx) }
        } catch (e: Exception) {
            ctx.getString(R.string.data_backup_failed, e.message?.take(100).orEmpty())
        }
    )
    lastBackupMs.value = AutoBackup.lastMs(ctx)
}
