package com.example.healthcoach

import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

/**
 * AI training plan: builds the prompt, calls the model once (no chat message) and parses the routines.
 * Throws on AI errors or when the key is missing; the dialog shows [aiErrorText].
 */
suspend fun MainViewModel.aiTrainingPlan(req: AiPlanRequest): List<AiPlanRoutine> {
    val language = coach.appLanguage()
    val text = coach.generateText(aiPlanSystemPrompt(language), aiPlanPrompt(req, language), maxTokens = 1700)
    return parseAiPlan(text)
}

/**
 * Saves generated routines. An existing routine with the same name (case-insensitive) is updated instead of
 * creating a duplicate. When two routines claim the same weekday, the newly saved plan wins and the day is
 * removed from the other routine, so every weekday has at most one planned routine.
 */
fun MainViewModel.saveAiPlan(routines: List<AiPlanRoutine>) = viewModelScope.launch {
    if (routines.isEmpty()) return@launch
    val t = Tokens(ctx)
    val existing = runCatching { dao.allRoutines() }.getOrDefault(emptyList())
    val currentOrder = RoutinePlanner.order(t)
    val order = RoutinePlanner.ordered(existing, currentOrder).map { it.id }.toMutableList()
    val byName = existing.associateBy { it.name.trim().lowercase(Locale.ROOT) }.toMutableMap()
    var schedule = RoutinePlanner.schedule(t).toMutableMap()
    var saved = 0
    for (r in routines) {
        val name = r.name.trim().take(60)
        val items = r.items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (name.isEmpty() || items.isEmpty()) continue
        val key = name.lowercase(Locale.ROOT)
        val same = byName[key]
        val id = if (same != null) {
            dao.updateRoutine(same.id, name, items)
            byName[key] = same.copy(name = name, items = items)
            same.id
        } else {
            val newId = dao.addRoutine(Routine(name = name, createdTs = System.currentTimeMillis(), items = items))
            byName[key] = Routine(newId, name, System.currentTimeMillis(), items)
            if (newId !in order) order += newId
            newId
        }
        // Only one routine per weekday: remove the new weekdays from every other routine's plan.
        val days = r.days.filter { it in 1..7 }.toSet()
        if (days.isNotEmpty()) {
            for ((otherId, otherDays) in schedule.toList()) {
                if (otherId != id) {
                    val left = otherDays - days
                    if (left.isEmpty()) schedule.remove(otherId) else schedule[otherId] = left
                }
            }
            schedule[id] = days
        }
        saved++
    }
    RoutinePlanner.saveOrder(t, order)
    RoutinePlanner.saveSchedule(t, schedule)
    // Reload the order and weekly plan in the Training tab right away, so today's routine is suggested at once.
    dataEpoch.value += 1
    if (saved > 0) messages.tryEmit(ctx.getString(R.string.tp_plan_saved, saved))
}

/** Local facts plus one AI call for a training analysis (no chat message). Throws on AI errors. */
suspend fun MainViewModel.aiTrainingAnalysis(): String {
    val workouts = allWorkouts.value
    val setsByWorkout = workoutSets.value.groupBy { it.workoutId }
    val today = LocalDate.now()
    val facts = trainingAnalysisFacts(
        workouts = workouts, setsByWorkout = setsByWorkout, today = today,
        goals = ExerciseGoals.load(tokens)
    )
    val language = coach.appLanguage()
    return coach.generateText(
        trainingAnalysisSystemPrompt(language), trainingAnalysisPrompt(facts, language), maxTokens = 900
    )
}

/** Friendly error text for failed AI calls in training dialogs (also handles a missing key). */
fun MainViewModel.aiErrorText(e: Exception): String =
    if (!AiConfig.read(ctx).hasKey) ctx.getString(R.string.tp_ai_missing) else coach.friendly(e)
