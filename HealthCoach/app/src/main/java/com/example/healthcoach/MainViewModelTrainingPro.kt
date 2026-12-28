package com.example.healthcoach

import androidx.lifecycle.viewModelScope
import com.example.healthcoach.data.*
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * AI training plan: builds the prompt, calls the model once (no chat message) and parses the routines.
 * Throws on AI errors or when the key is missing; the dialog shows [aiErrorText].
 */
suspend fun MainViewModel.aiTrainingPlan(req: AiPlanRequest): List<AiPlanRoutine> {
    val language = coach.appLanguage()
    val text = coach.generateText(aiPlanSystemPrompt(language), aiPlanPrompt(req, language), maxTokens = 1700)
    return parseAiPlan(text)
}

/** Saves generated routines, appends them to the routine order and applies their weekdays. */
fun MainViewModel.saveAiPlan(routines: List<AiPlanRoutine>) = viewModelScope.launch {
    if (routines.isEmpty()) return@launch
    val t = Tokens(ctx)
    val order = RoutinePlanner.order(t).toMutableList()
    var schedule = RoutinePlanner.schedule(t)
    var saved = 0
    for (r in routines) {
        val name = r.name.trim().take(60)
        val items = r.items.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (name.isEmpty() || items.isEmpty()) continue
        val id = dao.addRoutine(Routine(name = name, createdTs = System.currentTimeMillis(), items = items))
        order += id
        if (r.days.isNotEmpty()) schedule = schedule + (id to r.days)
        saved++
    }
    RoutinePlanner.saveOrder(t, order)
    RoutinePlanner.saveSchedule(t, schedule)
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
