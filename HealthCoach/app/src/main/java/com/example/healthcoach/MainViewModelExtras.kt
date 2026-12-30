package com.example.healthcoach

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import com.example.healthcoach.ui.normalizeAccentId
import com.example.healthcoach.ui.normalizeDesignId
import com.example.healthcoach.ui.normalizeTextContrastId
import com.example.healthcoach.ui.normalizeTextScaleId
import com.example.healthcoach.ui.normalizeThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/** Reloads token-backed flows after the AI changed data (profile, memory, saved items, focus, flags, settings). */
internal fun MainViewModel.refreshAiState() {
    targets.value = readTargets()
    waterGoal.value = waterGoalMl(ctx); stepGoal.value = stepGoalSteps(ctx)
    sleepGoal.value = sleepGoalMinutes(ctx); workoutGoal.value = workoutGoalSessions(ctx)
    heightCm.value = heightCentimeters(ctx)
    weightGoal.value = readWeightGoal(); fastGoalMin.value = readFastGoal()
    profile.value = tokens.str("profile") ?: ""
    dietProfile.value = DietProfileStore.load(tokens)
    themeMode.value = normalizeThemeMode(tokens.str("theme_mode"))
    themeColor.value = normalizeAccentId(tokens.str("theme_color"))
    themeDesign.value = normalizeDesignId(tokens.str("theme_design"))
    textScale.value = normalizeTextScaleId(tokens.str("text_scale"))
    textContrast.value = normalizeTextContrastId(tokens.str("text_contrast"))
    appLock.value = tokens.long("app_lock") == 1L
    appLockDelay.value = tokens.long("app_lock_delay").toInt().takeIf { it in setOf(0, 60, 300) } ?: 0
    coachMode.value = tokens.str("coach_mode")?.takeIf { it in setOf("copilot", "chat") } ?: "copilot"
    autopilot.value = tokens.autopilotMode()
    chatStyles.value = listOf("general", "nutrition", "training", "health").associateWith { tokens.str("style_$it") ?: "normal" }
    recipes.value = recipesGet(tokens.str("recipes_json"))
    foodShortcuts.value = FoodShortcuts.load(tokens)
    wellbeing.value = WellbeingStore.load(tokens)
    minimumDay.value = MinimumDayStore.load(tokens)
    weeklyFocus.value = WeeklyFocusStore.loadCurrent(tokens)
    previousFocus.value = WeeklyFocusStore.loadPrevious(tokens)
    trainingFlags.value = TrainingFlags.load(tokens)
    refreshAiActions()
    refreshDataIssues()
    dataEpoch.value++
    refreshFocusSuggestion()
    viewModelScope.launch { runCatching { Repo.refreshWidget(ctx) } }
}

// ---- weekly focus ----
internal fun MainViewModel.focusLabel(item: FocusItem): String = when (item.kind) {
    FocusKind.PROTEIN_DAYS -> ctx.getString(R.string.x_focus_kind_protein_days, item.target)
    FocusKind.WORKOUTS -> ctx.getString(R.string.x_focus_kind_workouts, item.target)
    FocusKind.WATER_DAYS -> ctx.getString(R.string.x_focus_kind_water_days, item.target)
    FocusKind.SLEEP_NIGHTS -> ctx.getString(R.string.x_focus_kind_sleep_nights, item.target)
    FocusKind.STEPS_DAYS -> ctx.getString(R.string.x_focus_kind_steps_days, item.target)
}

/** Rolls the weekly focus over for [today] and refreshes both focus flows. */
internal fun MainViewModel.syncWeeklyFocus(today: LocalDate = LocalDate.now()) {
    WeeklyFocusStore.rollover(tokens, today)
    weeklyFocus.value = WeeklyFocusStore.loadCurrent(tokens)
    previousFocus.value = WeeklyFocusStore.loadPrevious(tokens)
}

internal fun MainViewModel.currentFocus(today: LocalDate = LocalDate.now()): WeeklyFocus? =
    weeklyFocus.value?.takeIf { it.weekStart == weekStart(today).toString() }

internal fun MainViewModel.previousWeekFocus(today: LocalDate = LocalDate.now()): WeeklyFocus? =
    previousFocus.value?.takeIf { it.weekStart == weekStart(today).minusWeeks(1).toString() }

/** Focus proposed from the last seven days and the current goals. */
internal suspend fun MainViewModel.proposeFocusFor(today: LocalDate): WeeklyFocus {
    val from = today.minusDays(6).toString()
    return WeeklyFocus(
        weekStart = weekStart(today).toString(),
        items = proposeWeeklyFocus(
            today, dao.dailySince(from), dao.allWorkoutsList(), dao.foodSince(from), dao.waterSince(from),
            readTargets(), waterGoal.value, sleepGoalMinutes(ctx).toLong(), workoutGoalSessions(ctx), stepGoalSteps(ctx)
        )
    )
}

internal fun MainViewModel.focusBlock(focus: WeeklyFocus): String = buildString {
    appendLine(ctx.getString(R.string.x_focus_new_title))
    focus.items.forEach { appendLine("• " + focusLabel(it)) }
}.trim()

/** Review of last week's focus, evaluated through Sunday of that week. Empty when no focus was set. */
internal suspend fun MainViewModel.focusReviewBlock(today: LocalDate): String? {
    val last = previousWeekFocus(today) ?: return null
    val start = weekStart(today).minusWeeks(1)
    val end = start.plusDays(6)
    val results = evaluateWeeklyFocus(
        last, end, dao.dailySince(start.toString()), dao.allWorkoutsList(), dao.foodSince(start.toString()),
        dao.waterSince(start.toString()), readTargets(), waterGoal.value, sleepGoalMinutes(ctx).toLong(), stepGoalSteps(ctx)
    )
    if (results.isEmpty()) return null
    return buildString {
        appendLine(ctx.getString(R.string.x_focus_review_title))
        results.forEach { r ->
            appendLine(
                ctx.getString(
                    R.string.x_focus_review_line, focusLabel(r.item), r.current, r.item.target,
                    ctx.getString(if (r.done) R.string.x_focus_status_done else R.string.x_focus_status_missed)
                )
            )
        }
    }.trim()
}

/** Creates (or refreshes) this week's focus from recent data. */
fun MainViewModel.createWeeklyFocus(today: LocalDate = LocalDate.now()) = viewModelScope.launch {
    syncWeeklyFocus(today)
    val proposed = proposeFocusFor(today)
    if (proposed.items.isEmpty()) {
        messages.tryEmit(ctx.getString(R.string.x_focus_empty))
    } else {
        WeeklyFocusStore.saveCurrent(tokens, proposed)
        messages.tryEmit(ctx.getString(R.string.x_focus_saved))
    }
    syncWeeklyFocus(today)
    // The proposal is only shown while this week's focus is open; refresh it right away.
    refreshFocusSuggestion(today)
}

// ---- data check ----
private fun MainViewModel.hiddenIssueIds(): Set<String> =
    tokens.str("data_check_hidden").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

fun MainViewModel.refreshDataIssues() {
    lastDataIssuesRefreshMs = System.currentTimeMillis()
    viewModelScope.launch(Dispatchers.IO) {
        val hidden = hiddenIssueIds()
        val list = runCatching {
            findDataIssues(dao.allBody(), dao.allWorkoutsList(), dao.allFood(), hidden)
        }.getOrDefault(emptyList())
        dataIssues.value = list
    }
}

/** Hides one warning until the user clears app data. */
fun MainViewModel.dismissDataIssue(id: String) = viewModelScope.launch {
    val next = hiddenIssueIds() + id
    tokens.put("data_check_hidden", next.joinToString(","))
    messages.tryEmit(ctx.getString(R.string.x_check_hidden))
    refreshDataIssues()
}

/** Deletes the suspicious weight row or duplicate workout. Zero-calorie days can only be hidden. */
fun MainViewModel.resolveDataIssue(issue: DataIssue) {
    if (issue.kind != "weight_jump" && issue.kind != "duplicate_workout") {
        dismissDataIssue(issue.id)
        return
    }
    viewModelScope.launch {
        when (issue.kind) {
            "weight_jump" -> {
                // Health Connect readings cannot be deleted here; they would come back on the next sync.
                if (dao.bodyAt(issue.rowId)?.source == "health_connect") {
                    dismissDataIssue(issue.id)
                    return@launch
                }
                dao.deleteBody(issue.rowId)
            }
            "duplicate_workout" -> {
                val w = dao.allWorkoutsList().firstOrNull { it.id == issue.rowId }
                if (w != null) Repo.deleteWorkout(ctx, w)
            }
        }
        messages.tryEmit(ctx.getString(R.string.x_check_deleted))
        refreshDataIssues()
    }
}

// ---- minimum day ----
fun MainViewModel.saveMinimumDay(actions: Set<MinAction>) = viewModelScope.launch {
    MinimumDayStore.save(tokens, actions)
    minimumDay.value = MinimumDayStore.load(tokens)
    messages.tryEmit(ctx.getString(R.string.x_min_saved))
}

// ---- food shortcuts ----
fun MainViewModel.saveFoodShortcut(phrase: String, food: Food) {
    val p = FoodShortcuts.normalizePhrase(phrase).take(40)
    if (p.isBlank()) {
        messages.tryEmit(ctx.getString(R.string.x_shortcut_phrase_missing))
        return
    }
    val existing = foodShortcuts.value
    val isNew = existing.none { it.phrase == p }
    foodShortcuts.value = FoodShortcuts.upsert(
        tokens,
        FoodShortcut(
            phrase = p, name = food.text, kcal = food.kcal, protein = food.protein, carbs = food.carbs,
            fat = food.fat, fiber = food.fiber, sugar = food.sugar, sodium = food.sodium,
            grams = food.grams, meal = food.meal
        )
    )
    viewModelScope.launch { Repo.refreshWidget(ctx) }
    messages.tryEmit(
        if (isNew && existing.size >= FoodShortcuts.MAX) ctx.getString(R.string.x_shortcut_replaced)
        else ctx.getString(R.string.shortcut_saved, p)
    )
}

fun MainViewModel.deleteFoodShortcut(id: Long) {
    foodShortcuts.value = FoodShortcuts.remove(tokens, id)
    viewModelScope.launch { Repo.refreshWidget(ctx) }
    messages.tryEmit(ctx.getString(R.string.shortcut_removed))
}

internal fun MainViewModel.logShortcut(s: FoodShortcut, date: LocalDate = LocalDate.now()) = viewModelScope.launch {
    rememberMeal(s.meal)
    Repo.addFood(
        ctx,
        Food(
            date = date.toString(), text = s.name, kcal = s.kcal, protein = s.protein, carbs = s.carbs, fat = s.fat,
            meal = s.meal, fiber = s.fiber, sugar = s.sugar, sodium = s.sodium, grams = s.grams, planned = false
        )
    )
    refreshDataIssues()
    messages.tryEmit(ctx.getString(R.string.n2_shortcut_logged, s.name, s.kcal.fmt1()))
}

// ---- offline data questions ----
/** Answers one offline data question and stores the question and answer in the active chat thread. */
internal fun MainViewModel.answerLocalQuery(input: String, meal: String? = null, dateOverride: String? = null) {
    // Local answers run through the same generation guard as streamed replies so they can never
    // interleave with a running answer. A stopped reply may still be saving its partial text; wait for
    // it instead of silently dropping the local question.
    val previous = sendJob
    val gen = ++replyGen
    thinking.value = true
    sendJob = viewModelScope.launch {
        try {
            if (previous != null && previous.isActive) previous.join()
            val today = LocalDate.now()
            val reply = try {
                withContext(Dispatchers.IO) {
                    val sets = dao.allSets().groupBy { it.workoutId }
                    answer(
                        ctx, input, dao.allFood(), dao.allWorkoutsList(), sets, dao.waterTotalNow(today.toString()),
                        waterGoal.value, today, dao.allWater()
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (gen != replyGen) return@launch
            if (reply.isNullOrBlank()) {
                // Not a local data question (e.g. "When did I last train?"): let the AI coach answer as usual.
                thinking.value = false
                send(input, meal, dateOverride = dateOverride)
                return@launch
            }
            val ctxId = coachContext.value
            val threadId = activeThread.value.takeIf { it != 0L && dao.threadById(it)?.context == ctxId } ?: ensureThread(ctxId)
            if (activeThread.value != threadId) {
                activeThread.value = threadId
                tokens.put("thread_$ctxId", threadId)
            }
            autoTitle(threadId, input)
            val now = System.currentTimeMillis()
            dao.addChat(Chat(role = "user", content = input.trim(), ts = now, context = ctxId, threadId = threadId))
            dao.addChat(Chat(role = "assistant", content = reply, ts = now + 1, context = ctxId, threadId = threadId))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.tryEmit(coach.friendly(e))
        } finally {
            if (gen == replyGen) { thinking.value = false; streaming.value = null }
        }
    }
}

// ---- batch cooking and leftovers ----
/** Logs one portion as eaten, plans the remaining portions as leftovers and subtracts used ingredients. */
fun MainViewModel.batchCook(p: PlanEntry, portions: Int) = viewModelScope.launch {
    val count = portions.coerceIn(2, 8)
    val leftovers = leftoverEntries(p, count, ctx.getString(R.string.x_plan_leftover_label))
    if (leftovers.isEmpty()) return@launch
    // A multi-serving plan entry is split into single-portion rows so every day gets one portion.
    val one = onePortion(p)
    Repo.addFood(
        ctx,
        Food(
            date = p.date, text = p.name, kcal = one.kcal, protein = one.protein, carbs = one.carbs, fat = one.fat,
            fiber = one.fiber, sugar = one.sugar, sodium = one.sodium, meal = p.meal, grams = one.grams, planned = false
        )
    )
    dao.deletePlan(p.id)
    leftovers.forEach { dao.addPlan(it) }
    if (p.ingredients.isNotBlank()) {
        val before = dao.allShopping()
        // Plan ingredients are stored per serving; the shopping list holds all portions of the entry.
        val usedIngredients = scaledPlanIngredients(p.ingredients, p.servingsX100)
        val after = subtractUsedShopping(before, usedIngredients)
        after.forEach { updated ->
            val old = before.firstOrNull { it.id == updated.id } ?: return@forEach
            if (old == updated) return@forEach
            if (old.amount != updated.amount || old.name != updated.name) dao.upsertShopping(updated)
            else dao.setShoppingDone(updated.id, updated.done)
        }
    }
    messages.tryEmit(ctx.getString(R.string.x_plan_batch_done, p.name, leftovers.size))
    refreshDataIssues()
}

// ---- training safety ----
fun MainViewModel.addTrainingFlag(exercise: String, kind: String, note: String = "") {
    val focus = exercise.trim().ifBlank { ctx.getString(R.string.x_safety_exercise) }
    val now = System.currentTimeMillis()
    trainingFlags.value = TrainingFlags.add(
        tokens,
        TrainingFlag(
            id = "", date = LocalDate.now().toString(), exercise = focus.take(60), kind = kind,
            note = note.trim().take(300), createdTs = now
        )
    )
    messages.tryEmit(ctx.getString(R.string.x_safety_saved))
}

fun MainViewModel.removeTrainingFlag(id: String) {
    trainingFlags.value = TrainingFlags.remove(tokens, id)
    messages.tryEmit(ctx.getString(R.string.x_safety_deleted))
}

/** Creates a copy of [r] with about 70 % of the weight on every weighted set (rounded to 0.5 kg). */
fun MainViewModel.makeLighterRoutine(r: Routine) = viewModelScope.launch {
    val exercises = runCatching { exercisesFromDescription(r.items) }.getOrDefault(emptyList())
    val scaled = exercises.map { ex ->
        ex.copy(sets = ex.sets.map { s ->
            val w = if (s.weight > 0.0) ((s.weight * 0.7) * 2.0).roundToInt() / 2.0 else 0.0
            s.copy(weight = w)
        })
    }
    val notes = runCatching { parseWorkout(r.items).notes }.getOrDefault("")
    val items = if (scaled.isNotEmpty()) {
        listOf(exercisesToDescription(scaled), notes).filter { it.isNotBlank() }.joinToString("\n")
    } else r.items
    val suffix = ctx.getString(R.string.x_safety_lighter_suffix)
    val name = (r.name.trim() + " ($suffix)").take(60)
    val newId = dao.addRoutine(Routine(name = name, createdTs = System.currentTimeMillis(), items = items))
    RoutineSupersets.copyRoutine(Tokens(ctx), r.id, newId)
    dataEpoch.value += 1
    messages.tryEmit(ctx.getString(R.string.x_safety_lighter_done, name))
}

// ---- doctor / dietitian summary ----
/** Builds the local one-page summary for the last [days] days (30 or 90). */
suspend fun MainViewModel.buildClinicianSummary(days: Int): String {
    val today = LocalDate.now()
    val from = today.minusDays((days.coerceIn(1, 365) - 1).toLong())
    val fromS = from.toString()
    val todayS = today.toString()
    val flags = TrainingFlags.load(tokens)
        .filter { it.kind == "pain" && it.date in fromS..todayS }
        .sortedWith(compareBy<TrainingFlag> { it.date }.thenBy { it.createdTs })
        .map { f ->
            val note = f.note.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            "${f.exercise} – ${f.date}$note"
        }
    return withContext(Dispatchers.IO) {
        buildClinicianSummary(
            ctx = ctx, profile = profile.value, targets = readTargets(), weightGoalKg = readWeightGoal(),
            daily = dao.dailySince(fromS), body = dao.allBody(), workouts = dao.allWorkoutsList(),
            setsByWorkout = dao.allSets().groupBy { it.workoutId }, food = dao.foodSince(fromS),
            water = dao.waterSince(fromS), painNotes = flags, from = from, to = today,
            generatedAtMs = System.currentTimeMillis()
        )
    }
}

/** Writes a text export (clinician summary) to a user-picked document URI. */
fun MainViewModel.saveTextDocument(uri: Uri, text: String) = viewModelScope.launch {
    val msg = try {
        withContext(Dispatchers.IO) {
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: error(ctx.getString(R.string.data_could_not_open_file))
        }
        ctx.getString(R.string.x_doctor_saved)
    } catch (e: Exception) {
        ctx.getString(R.string.x_doctor_failed, e.message?.take(100).orEmpty())
    }
    messages.tryEmit(msg)
}
