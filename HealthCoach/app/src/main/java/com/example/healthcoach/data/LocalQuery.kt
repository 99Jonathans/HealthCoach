package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Answers a small set of questions about the user's own data without AI or network:
 * last time a food was eaten, exercise trend, water today, workouts this week and yesterday's food.
 * Returns null when the question is not one of these (the caller sends it to the coach).
 */
suspend fun answer(
    ctx: Context, input: String, foods: List<Food>, workouts: List<Workout>,
    setsByWorkout: Map<Long, List<WorkoutSet>>, waterToday: Int, waterGoal: Int,
    today: LocalDate = LocalDate.now(), water: List<WaterEntry> = emptyList()
): String? {
    val trimmed = input.trim()
    if (trimmed.isBlank()) return null
    val low = trimmed.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    // 1) Last time a food was logged: "When did I last eat pizza?" / "Wann habe ich zuletzt Pizza gegessen?"
    if (Regex("""^(when did i last|wann habe ich zuletzt)\b""").containsMatchIn(low)) {
        val target = lastFoodTarget(low)
        if (target.isBlank()) return ctx.getString(R.string.local_last_food_ask)
        if (target == "water" || target == "wasser") {
            val last = water.sortedWith(
                compareByDescending<WaterEntry> { it.date }.thenByDescending { it.ts }.thenByDescending { it.id }
            ).firstOrNull()
            return if (last != null) ctx.getString(R.string.local_last_water, last.amountMl, last.date)
            else ctx.getString(R.string.local_last_water_none)
        }
        // No local food match: maybe the target is a workout, a drink or something else. Let the coach answer.
        val match = foods.filter { !it.planned && it.text.lowercase(Locale.ROOT).contains(target) }
            .sortedWith(compareByDescending<Food> { it.date }.thenByDescending { it.id })
            .firstOrNull() ?: return null
        return ctx.getString(R.string.local_last_food, match.text, match.date, match.kcal.roundToInt(), match.protein.roundToInt())
    }

    // 2) Exercise trend: "How is my bench press trending?" / "Wie entwickelt sich mein Bankdrücken?"
    if (Regex("""^(how is my\b.*trending|wie entwickelt sich)\b""").containsMatchIn(low)) {
        val displayTarget = exerciseDisplay(trimmed)
        val target = cleanTarget(displayTarget)
        val progress = ExerciseStats.build(workouts, setsByWorkout)
        // Not an exercise name we know (e.g. "Schlaf"): not a local exercise question, let the coach answer.
        val h = progress.exercises.firstOrNull { it.name.lowercase(Locale.ROOT) == target }
            ?: progress.exercises.firstOrNull {
                target.isNotBlank() && (it.name.lowercase(Locale.ROOT).contains(target) || target.contains(it.name.lowercase(Locale.ROOT)))
            }
            ?: return null
        val last = h.last
        val base = if (h.hasWeight) {
            val e = h.sessions.map { it.e1rm }.filter { it > 0.0 }
            val trend = if (e.size >= 2) "\n" + ctx.getString(
                R.string.local_exercise_trend_line, fmtW(e.first()), fmtW(e.last())
            ) else ""
            ctx.getString(
                R.string.local_exercise_trend, h.name, h.sessions.size, last.date, last.text(ctx),
                fmtW(h.bestE1rm)
            ) + trend
        } else {
            ctx.getString(
                R.string.local_exercise_trend_reps, h.name, h.sessions.size, last.date,
                last.sets.joinToString(", ") { it.reps.toString() }, h.bestReps
            )
        }
        return base
    }

    // 3) Water today.
    if (Regex("""^((how much|what is my)\s+)?(water today|wasser heute)\b""").containsMatchIn(low)) {
        return if (waterGoal > 0) {
            val pct = (waterToday * 100 / waterGoal).coerceAtLeast(0)
            ctx.getString(R.string.local_water_today, waterToday, waterGoal, pct)
        } else ctx.getString(R.string.local_water_today_no_goal, waterToday)
    }

    // 4) Workouts this week (Monday start).
    if (Regex("""^((how many|what)\s+)?(workouts?\s+(this|the)\s+week|training\s+diese\s+woche)\b""").containsMatchIn(low)) {
        val start = weekStart(today).toString()
        val end = today.toString()
        val week = workouts.filter { it.date >= start && it.date <= end }
        return ctx.getString(R.string.local_workouts_week, week.size, week.sumOf { it.durationMin })
    }

    // 5) Yesterday's food.
    if (Regex("""^(what did i eat yesterday|was habe ich gestern gegessen)\b""").containsMatchIn(low)) {
        val yesterday = today.minusDays(1).toString()
        val eaten = foods.filter { it.date == yesterday && !it.planned }
        if (eaten.isEmpty()) return ctx.getString(R.string.local_yesterday_none)
        val names = eaten.map { it.text.trim() }.filter { it.isNotEmpty() }.distinct()
        val shown = names.take(4).joinToString(", ")
        val namesText = if (names.size > 4) {
            ctx.getString(R.string.local_yesterday_names_more, shown, names.size - 4)
        } else shown
        return ctx.getString(
            R.string.local_yesterday_summary, eaten.sumOf { it.kcal }.roundToInt(), eaten.sumOf { it.protein }.roundToInt(),
            eaten.size, namesText
        )
    }
    return null
}

private fun lastFoodTarget(low: String): String {
    val body = when {
        low.startsWith("when did i last") -> low.removePrefix("when did i last").trim()
        else -> low.removePrefix("wann habe ich zuletzt").trim()
    }.trimEnd('?', '!', '.').trim()
    if (body in setOf("eat", "drink", "have", "log", "track", "gegessen", "getrunken", "gehabt")) return ""
    val en = Regex("""^(eat|drink|have|log|track)\s+(.+)$""").matchEntire(body)
    if (en != null) return cleanTarget(en.groupValues[2])
    return cleanTarget(body.replace(Regex("""\s+(gegessen|getrunken|gehabt|geloggt|getrackt)\b.*$"""), ""))
}

/** Keeps the user's original spelling/case for error messages ("Bankdrücken" stays capitalised). */
private fun exerciseDisplay(input: String): String {
    val t = input.trim()
    val how = Regex("""(?i)^how is my (.+?) trending\b.*$""").matchEntire(t)
    var body = how?.groupValues?.get(1).orEmpty()
    if (body.isBlank()) body = t.replace(Regex("""(?i)^wie entwickelt sich\b"""), "").trim()
    body = body.replace(Regex("""(?i)^(mein|meine|meinen|der|die|das)\s+"""), "")
    return body.trimEnd('?', '!', '.').trim()
}

private fun cleanTarget(s: String): String =
    s.trim().trimEnd('?', '!', '.').trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
