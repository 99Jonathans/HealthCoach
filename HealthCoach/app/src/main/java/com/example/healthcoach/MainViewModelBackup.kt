package com.example.healthcoach

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.FastReminder
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.notify.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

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
/** Called from the restore dialog when the picker selected an encrypted backup. */
fun MainViewModel.submitRestorePassword(pw: String) {
    val p = pendingRestore ?: return
    restoreNeedsPassword.value = false
    restoreBackup(p.first, p.second, pw)
}
fun MainViewModel.cancelRestorePassword() { pendingRestore = null; restoreNeedsPassword.value = false }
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
    var askPassword = false
    val msg = try {
        val userPw = password?.takeIf { it.isNotBlank() } ?: tokens.str("backup_pw")?.takeIf { it.isNotBlank() }
        // Automatic backups on this phone are encrypted with the user password or a device-bound key.
        val localAuto = AutoBackup.isLocal(ctx, uri)
        val result = try {
            Backup.restoreAny(ctx, uri, replace, userPw ?: if (localAuto) AutoBackup.localKey(ctx) else null)
        } catch (e: BackupWrongPassword) {
            if (localAuto && userPw != null) Backup.restoreAny(ctx, uri, replace, AutoBackup.localKey(ctx)) else throw e
        }
        pendingRestore = null
        runCatching { WorkoutSetBackfill.ensure(ctx, force = true) }
        reloadFromTokens()
        if (replace) {
            activeThread.value = 0
            selectThread(ensureThread(coachContext.value))
        }
        // Keep background jobs, notifications and the widget in sync with the restored settings.
        clearPending(); clearPendingActions()
        Reminders.reschedule(ctx)
        ProactiveNotify.schedule(ctx)
        AutoBackup.schedule(ctx)
        if (!tokens.str("watch_folder").isNullOrBlank()) WatchFolder.schedule(ctx) else WatchFolder.cancel(ctx)
        Repo.refreshWidget(ctx)
        dao.activeFastNow()?.let { FastReminder.schedule(ctx, it) } ?: FastReminder.cancel(ctx)
        ChatImageCleanup.cleanup(ctx)
        dataEpoch.value += 1
        result
    } catch (e: CancellationException) {
        throw e
    } catch (e: BackupPasswordRequired) {
        pendingRestore = uri to replace
        restoreNeedsPassword.value = true
        askPassword = true
        ""
    } catch (e: BackupWrongPassword) {
        pendingRestore = uri to replace
        restoreNeedsPassword.value = true
        askPassword = true
        ""
    } catch (e: Exception) {
        ctx.getString(R.string.data_restore_failed, e.message?.take(100).orEmpty())
    }
    if (!askPassword) messages.tryEmit(msg)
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

private fun MainViewModel.reloadFromTokens() {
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
