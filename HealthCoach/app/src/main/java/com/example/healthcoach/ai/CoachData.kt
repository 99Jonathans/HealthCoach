package com.example.healthcoach.ai

import com.example.healthcoach.data.*
import com.example.healthcoach.notify.ReminderControls
import com.example.healthcoach.readTargets
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Budget for the extra full-chat context: about 4 characters per token, so 12,000 chars ≈ 3,000 tokens. */
internal const val CHAT_CONTEXT_BUDGET_CHARS = 12_000
/** Budget for one `<read>` result: about 10,000 chars ≈ 2,500 tokens. */
internal const val READ_RESULT_BUDGET_CHARS = 10_000
/** Total `<read>` result budget per chat reply across all read rounds: about 20,000 chars ≈ 5,000 tokens. */
internal const val READ_TOTAL_BUDGET_CHARS = 20_000

/** Formatting and full data-access helpers shared by the system prompt and the `<read>` tool. */
internal object CoachData {
    private val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun hm(m: Long) = "${m / 60}h${(m % 60).toString().padStart(2, '0')}"
    fun hhmm(min: Int) = "%02d:%02d".format(Locale.US, min / 60, min % 60)
    fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    /** Compact prompt number: "24", "23.5" (dot decimal, trailing .0 trimmed). */
    fun n(v: Double): String = v.pnum()
    fun localDate(ts: Long): String =
        Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    fun localDateTime(ts: Long): String =
        Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDateTime().format(dt)

    fun foodLine(f: Food, dishNames: Map<Long, String> = emptyMap()): String = buildString {
        append("#${f.id} ${f.date} [${f.meal}${if (f.planned) ", planned" else ""}]")
        if (f.dishId > 0) append(" {dish #${f.dishId}: ${dishNames[f.dishId] ?: "dish"}}")
        append(" ${f.text.take(100)}")
        if (f.grams > 0) append(" (${f.grams} g)")
        append(": ${f.kcal.pnum()} kcal, P${f.protein.pnum()} C${f.carbs.pnum()} F${f.fat.pnum()} fiber${f.fiber.pnum()} sugar${f.sugar.pnum()} sodium${f.sodium.pnum()}")
    }

    fun workoutLine(w: Workout, rows: List<WorkoutSet> = emptyList(), detail: Boolean = false): String = buildString {
        append("#${w.id} ${w.date} start=${w.startTs} ${w.type} \"${w.name.take(80)}\" ${w.durationMin} min")
        if (w.distanceKm > 0) append(", ${fmt1(w.distanceKm)} km")
        append(", ${w.kcal.roundToInt()} kcal")
        if (w.avgHr > 0) append(", avgHR ${w.avgHr.roundToInt()}")
        append(", source ${w.source}")
        if (detail) {
            val exercises = exercisesFor(w, rows)
            if (w.description.isNotBlank()) append("\n  notes: ${w.description.take(500).replace("\n", " / ")}")
            if (exercises.isNotEmpty()) append("\n  sets: " + exercisesToDescription(exercises).replace("\n", "; ").take(500))
        } else if (rows.isNotEmpty() || w.description.isNotBlank()) {
            val exercises = exercisesFor(w, rows)
            if (exercises.isNotEmpty()) append(", ${exercises.joinToString(", ") { it.name }.take(120)}")
        }
    }

    fun bodyLine(b: Body): String {
        val kg = b.weightKg?.let { "${fmt1(it)} kg" } ?: "-"
        val fat = b.fatPct?.let { "${fmt1(it)} %" } ?: "-"
        val muscle = b.muscleKg?.let { "${fmt1(it)} kg" } ?: "-"
        return "ts=${b.ts} ${localDate(b.ts)}: weight $kg, fat $fat, muscle $muscle, source=${b.source}"
    }

    fun waterLine(w: WaterEntry) = "#${w.id} ${w.date} ${w.amountMl} ml (ts=${w.ts}${if (!w.hcId.isNullOrBlank()) ", synced" else ""})"

    fun measurementLine(m: Measurement): String {
        val parts = buildList {
            if (m.waistCm > 0) add("waist ${fmt1(m.waistCm)}")
            if (m.hipCm > 0) add("hip ${fmt1(m.hipCm)}")
            if (m.chestCm > 0) add("chest ${fmt1(m.chestCm)}")
            if (m.neckCm > 0) add("neck ${fmt1(m.neckCm)}")
            if (m.armCm > 0) add("arm ${fmt1(m.armCm)}")
        }
        return "#${m.id} ${m.date}: ${parts.joinToString(", ").ifBlank { "no values" }} cm"
    }

    fun planLine(p: PlanEntry): String = buildString {
        append("#${p.id} ${p.date} ${p.meal}: ${p.name} x${"%.2f".format(Locale.US, p.servingsX100 / 100.0)} ")
        append("${p.kcal.pnum()} kcal, P${p.protein.pnum()} C${p.carbs.pnum()} F${p.fat.pnum()} fiber${p.fiber.pnum()} sugar${p.sugar.pnum()} sodium${p.sodium.pnum()} grams${p.grams}")
        if (p.recipe.isNotBlank()) append(", recipe=${p.recipe.take(50)}")
        if (p.ingredients.isNotBlank()) append(", ingredients=[${p.ingredients.replace("\n", "; ").take(180)}]")
    }

    fun shoppingLine(s: ShoppingItem): String =
        "#${s.id} ${if (s.done) "[done]" else "[open]"} ${s.name}${if (s.amount.isNotBlank()) " (${s.amount})" else ""}${if (s.fromPlan) " [from plan]" else ""}"

    fun customLine(c: CustomFood): String =
        "#${c.id} ${c.name}: ${c.kcal.pnum()} kcal, P${c.protein.pnum()} C${c.carbs.pnum()} F${c.fat.pnum()}, fiber${c.fiber.pnum()} sugar${c.sugar.pnum()} sodium${c.sodium.pnum()}${if (c.favorite) " [favorite]" else ""}"

    fun templateItems(t: MealTemplate): String =
        decodeTemplate(t.items).joinToString("; ") { (f, d) ->
            (if (d.isNotBlank()) "[$d] " else "") + f.text + (if (f.grams > 0) " ${f.grams}g" else "") + " ${f.kcal.pnum()}kcal P${f.protein.pnum()}/C${f.carbs.pnum()}/F${f.fat.pnum()}"
        }.take(500)

    fun recipeLine(r: SavedRecipe, index: Int): String {
        val text = r.text.replace("\n", " ").take(160)
        return "${index + 1}. ${r.name}: servings ${r.servings}, per serving ${r.kcal.pnum()} kcal, P${r.protein.pnum()} C${r.carbs.pnum()} F${r.fat.pnum()} fiber${r.fiber.pnum()} sugar${r.sugar.pnum()} sodium${r.sodium.pnum()}" +
            (if (text.isNotBlank()) " | text: $text" else "")
    }

    fun shortcutLine(s: FoodShortcut): String =
        "#${s.id} \"${s.phrase}\" -> ${s.name} (${s.grams} g, ${s.meal}): ${s.kcal.pnum()} kcal, P${s.protein.pnum()} C${s.carbs.pnum()} F${s.fat.pnum()} fiber${s.fiber.pnum()} sugar${s.sugar.pnum()} sodium${s.sodium.pnum()}"

    fun flagLine(f: TrainingFlag): String =
        "#${f.id} ${f.date} [${f.kind}] ${f.exercise}${if (f.note.isNotBlank()) " – ${f.note.take(200)}" else ""}"

    fun reportLine(r: Report, full: Boolean = false): String {
        val head = "#${r.id} ${r.kind} weekStart=${r.weekStart} created=${localDateTime(r.createdTs)} chars=${r.text.length}"
        val snippet = r.text.replace("\n", " ").let { if (full) it.take(3000) else it.take(140) }
        return "$head: $snippet"
    }

    fun focusText(f: WeeklyFocus?): String =
        f?.let { "week ${it.weekStart}: " + it.items.joinToString(", ") { item -> "${item.kind.name.lowercase(Locale.ROOT)}=${item.target}" } }
            ?: "none"
}

/**
 * Image paths of earlier chat messages for `<read> attachment`: with an exact message id, that message;
 * otherwise the newest matching user messages (search filters by display name or message text). Up to 4 photos.
 */
internal suspend fun Coach.attachmentImages(query: JsonObject): List<String> {
    val what = query.s("what")?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (what != "attachment" && what != "attachments") return emptyList()
    val search = query.s("search")?.trim().orEmpty()
    val id = query.lng("id") ?: 0L
    val chats = runCatching { dao.allChats() }.getOrDefault(emptyList())
    val candidates = if (id > 0L) chats.filter { it.id == id }
    else chats.filter { it.role == "user" && !it.imagePath.isNullOrBlank() }.sortedByDescending { it.id }
    val out = mutableListOf<String>()
    for (m in candidates) {
        for (p in splitImagePaths(m.imagePath)) {
            if (!FileUtil.isImagePath(p)) continue
            val display = p.substringAfterLast('/').ifBlank { "photo" }
            if (search.isNotBlank() && !display.contains(search, ignoreCase = true) && !m.content.contains(search, ignoreCase = true)) continue
            if (p !in out) out += p
            if (out.size >= 4) return out
        }
        if (id <= 0L && out.isNotEmpty()) break
    }
    return out
}

private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.num(k: String): Int? =
    (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.replace(',', '.')?.toDoubleOrNull()?.roundToInt() }
private fun JsonObject.lng(k: String): Long? =
    (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.trim()?.toLongOrNull() }

private fun Coach.settingsSummary(): String {
    val t = tokens
    val targets = tokens.readTargets()
    val goalW = tokens.long("weight_goal")
        .takeIf { it in Coach.WEIGHT_GOAL_MIN_TENTHS..Coach.WEIGHT_GOAL_MAX_TENTHS }?.let { CoachData.fmt1(it / 10.0) + " kg" } ?: "none"
    val pauseUntil = t.long(ReminderControls.PAUSE_UNTIL)
    val paused = if (pauseUntil > System.currentTimeMillis()) "yes (until ${CoachData.localDateTime(pauseUntil)})" else "no"
    fun on(k: String) = if (t.long(k) == 1L) "on" else "off"
    fun time(k: String) = t.long(k).takeIf { it > 0 }?.let { CoachData.hhmm(it.toInt()) } ?: "default"
    val diet = DietProfileStore.load(t)
    val activityIdx = t.long("activity_level").toInt().coerceIn(0, ActivityLevel.entries.size - 1)
    val energyIdx = t.long("energy_goal").toInt().coerceIn(0, EnergyGoal.entries.size - 1)
    val webOn = !t.has("web_lookup") || t.long("web_lookup") != 0L
    return listOf(
        "profile: ${t.str("profile")?.takeIf { it.isNotBlank() } ?: "(empty)"}",
        "diet profile: ${diet.promptText().ifBlank { "(not set)" }}",
        "structured profile: sex ${t.str("sex")?.takeIf { it == "m" || it == "f" } ?: "not set"}, " +
            "birth year ${t.long("birth_year").takeIf { it in 1900..2100 } ?: "not set"}, " +
            "height ${heightCentimeters(ctx)?.let { "$it cm" } ?: "not set"}, " +
            "activity level $activityIdx (${ActivityLevel.fromIndex(activityIdx).name.lowercase(Locale.ROOT)}), " +
            "energy goal $energyIdx (${EnergyGoal.entries[energyIdx].name.lowercase(Locale.ROOT)})",
        "coach memory: ${t.str("coach_facts")?.takeIf { it.isNotBlank() } ?: "(empty)"}",
        "height: ${heightCentimeters(ctx)?.let { "$it cm" } ?: "not set"}",
        "targets: ${targets.kcal} kcal, P${targets.protein} C${targets.carbs} F${targets.fat} fiber${targets.fiber} sugar${targets.sugar} sodium${targets.sodium}",
        "goals: water ${waterGoalMl(ctx)} ml, steps ${stepGoalSteps(ctx)}, sleep ${sleepGoalMinutes(ctx)} min, workouts ${workoutGoalSessions(ctx)}/week, weight $goalW, fast ${fastGoalMinutes(ctx)} min",
        "reminders: meals ${on("rem_meals")}, water ${on("rem_water")}, planned ${on("rem_planned")}, workout ${on("rem_workout")}, sleep ${on("rem_sleep")}, evening ${on("rem_evening")}",
        "reminder times: water ${time("rem_ws")}–${time("rem_we")}, plan ${time("rem_pt")}, workout ${time("rem_wt")}, sleep ${time("rem_st")}, evening ${time("rem_et")}",
        "reminder pause: $paused, quiet hours: ${if (ReminderControls.quietEnabled(t)) "on ${CoachData.hhmm(ReminderControls.quietStart(t))}–${CoachData.hhmm(ReminderControls.quietEnd(t))}" else "off"}, daily cap: ${ReminderControls.dailyCap(t).let { if (it == 0) "off" else it.toString() }}, sent today: ${ReminderControls.sentToday(t)}",
        "app: theme ${t.str("theme_mode")?.takeIf { it in setOf("system", "light", "dark", "auto", "black") } ?: "system"}, " +
            "coach mode ${t.str("coach_mode") ?: "copilot"}, web lookup ${if (webOn) "on" else "off"}, autopilot ${t.autopilotMode()}, " +
            "answer styles: general ${t.str("style_general") ?: "normal"}, nutrition ${t.str("style_nutrition") ?: "normal"}, " +
            "training ${t.str("style_training") ?: "normal"}, health ${t.str("style_health") ?: "normal"}"
    ).joinToString("\n")
}

/**
 * Extra overview sections for chat prompts, bounded to [maxChars] characters (about 3,000 tokens by default).
 * It covers saved items, portions, products, plans, companion data, settings and data issues. Recent table
 * rows are already rendered by the main prompt; `<read>` reaches everything that does not fit here.
 */
internal suspend fun Coach.completeChatContext(today: LocalDate, maxChars: Int = CHAT_CONTEXT_BUDGET_CHARS): String {
    val custom = runCatching { dao.allCustom() }.getOrDefault(emptyList())
    val recipes = runCatching { recipesGet(tokens.str("recipes_json")) }.getOrDefault(emptyList())
    val shortcuts = runCatching { FoodShortcuts.load(tokens) }.getOrDefault(emptyList())
    val portions = runCatching { dao.allPortions() }.getOrDefault(emptyList())
    val cached = runCatching { dao.allCachedProducts() }.getOrDefault(emptyList())
    val templates = runCatching { dao.allTemplates() }.getOrDefault(emptyList())
    val routines = runCatching { dao.allRoutines() }.getOrDefault(emptyList())
    val measurements = runCatching { dao.allMeasurements() }.getOrDefault(emptyList())
    val water = runCatching { dao.allWater() }.getOrDefault(emptyList())
    val fasts = runCatching { dao.allFasts() }.getOrDefault(emptyList())
    val plan = runCatching { dao.allPlan() }.getOrDefault(emptyList())
    val shopping = runCatching { dao.allShopping() }.getOrDefault(emptyList())
    val reports = runCatching { dao.allReports() }.getOrDefault(emptyList())
    val flags = runCatching { TrainingFlags.load(tokens) }.getOrDefault(emptyList())
    val issuesAll = runCatching { findDataIssues(dao.allBody(), dao.allWorkoutsList(), dao.allFood()) }.getOrDefault(emptyList())
    val hidden = tokens.str("data_check_hidden").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    val sections = mutableListOf<Pair<String, String>>()
    fun add(title: String, lines: List<String>) {
        sections += title to if (lines.isEmpty()) "(none)" else lines.joinToString("\n")
    }

    add(
        "PROFILE, MEMORY, GOALS & REMINDER SETTINGS (editable via <profile>, <memory>, <set_goals>, <set_targets>, <reminder>)",
        listOf(settingsSummary())
    )
    add(
        "WEEKLY FOCUS (set/clear via <weekly_focus>)",
        listOf(
            "current: ${CoachData.focusText(WeeklyFocusStore.loadCurrent(tokens))}",
            "previous: ${CoachData.focusText(WeeklyFocusStore.loadPrevious(tokens))}"
        )
    )
    val minActions = MinimumDayStore.load(tokens)
    add(
        "MINIMUM DAY PLAN (active actions; set via <minimum_day>)",
        listOf(if (minActions.isEmpty()) "off" else minActions.joinToString(", ") { it.name })
    )
    // Optional Look tab data: profile and the latest AI face/physique photo checks. Only added when present.
    val lookProfile = runCatching { LookProfileStore.load(tokens) }.getOrDefault(LookProfile())
    val lookFace = runCatching { LookAnalysisStore.load(tokens).firstOrNull() }.getOrNull()
    val lookPhysique = runCatching { LookPhysiqueStore.load(tokens).firstOrNull() }.getOrNull()
    lookCheckContextLines(lookProfile, lookFace, lookPhysique).takeIf { it.isNotEmpty() }?.let { lines ->
        add(
            "LOOK PROFILE & AI PHOTO CHECKS (optional; user's Look tab; AI photo estimates, not facts or diagnoses; " +
                "use the visual descriptions as data, never invent visual details)",
            lines
        )
    }
    add(
        "SAVED FOODS / MY FOODS (editable via <favorite> update/delete by #id or name)",
        custom.take(40).map { CoachData.customLine(it) }
    )
    add(
        "SAVED RECIPES (use <log_recipe> to log; edit/save via <recipe>; delete via <recipe> delete)",
        recipes.take(20).mapIndexed { i, r -> CoachData.recipeLine(r, i) }
    )
    add(
        "FOOD SHORTCUTS (exact saved portions; use <log_shortcut> or delete/update via <shortcut>)",
        shortcuts.map { CoachData.shortcutLine(it) }
    )
    add(
        "USUAL PORTIONS (saved by the user; use these grams for the matching food)",
        portions.take(40).map { "- ${it.foodKey}: ${it.label} = ${it.grams} g" }
    )
    add(
        "CONFIRMED PRODUCTS (exact per-100 g values from earlier confirmations; reuse them)",
        cached.take(25).map { p ->
            "${p.name}${if (p.brand.isNotBlank()) " (${p.brand})" else ""}${if (p.store.isNotBlank()) " @ ${p.store}" else ""} [${p.source.ifBlank { "saved" }}]: " +
                "${CoachData.fmt1(p.kcal100)} kcal, P${CoachData.fmt1(p.protein100)} C${CoachData.fmt1(p.carbs100)} F${CoachData.fmt1(p.fat100)}" +
                ", fiber${CoachData.fmt1(p.fiber100)} sugar${CoachData.fmt1(p.sugar100)} sodium${"%.0f".format(Locale.US, p.sodium100)}" +
                (if (p.servingG > 0) ", serving ${p.servingG} g" else "")
        }
    )
    add(
        "MEAL TEMPLATES (editable via <template> with id; log with <log_template>)",
        templates.take(20).map { t -> "#${t.id} ${t.name} (${t.meal}): ${CoachData.templateItems(t)}" }
    )
    add(
        "WORKOUT ROUTINES (editable via <routine> with id)",
        routines.take(20).map { r -> "#${r.id} ${r.name}: ${r.items.replace("\n", "; ").take(600)}" }
    )
    val planLines = plan.sortedWith(compareByDescending<PlanEntry> { it.date }.thenByDescending { it.id })
        .take(40).map { CoachData.planLine(it) }.toMutableList()
    if (plan.size > 40) planLines += "(${plan.size - 40} more planned entries — use <read> what=meal_plan)"
    add("MEAL PLAN (latest and upcoming entries; editable via <meal_plan> with id, delete with delete=true)", planLines)
    val shoppingLines = shopping.sortedWith(compareBy<ShoppingItem> { it.done }.thenByDescending { it.id })
        .take(50).map { CoachData.shoppingLine(it) }.toMutableList()
    if (shopping.size > 50) shoppingLines += "(${shopping.size - 50} more items — use <read> what=shopping)"
    add("SHOPPING LIST (open items first; edit/check/delete via <shopping>)", shoppingLines)
    val visibleIssues = issuesAll.filter { it.id !in hidden }
    val issueLines = issuesAll.take(20).map { issue ->
        "${issue.id}${if (issue.id in hidden) " [hidden]" else " [open]"} kind=${issue.kind} date=${issue.date} rowId=${issue.rowId} source=${issue.source}" +
            (if (issue.value != 0.0) " value=${CoachData.fmt1(issue.value)}" else "")
    }.toMutableList()
    if (issuesAll.size > 20) issueLines += "(${issuesAll.size - 20} more issues — use <read> what=data_check)"
    if (visibleIssues.isNotEmpty()) issueLines += "Open issues: ${visibleIssues.size}"
    add("DATA CHECK ISSUES (view/hide via <data_check>; delete the food/workout/weight with its own action)", issueLines)
    add("TRAINING SAFETY FLAGS (add/delete via <training_flag>)", flags.takeLast(20).map { CoachData.flagLine(it) })
    val exGoals = runCatching { ExerciseGoals.load(tokens) }.getOrDefault(emptyMap())
    add(
        "EXERCISE GOALS (set by the user in Training > Exercises; kg; the user can change them there)",
        exGoals.values.sortedBy { it.exercise.lowercase(Locale.ROOT) }.take(30).map { g ->
            "- ${g.exercise}: ${g.sets} x ${g.reps}" +
                (if (g.weightKg > 0) " @ ${formatWeight(g.weightKg)} kg (target e1RM ${CoachData.fmt1(g.targetE1rmKg)} kg)" else " (bodyweight)")
        }
    )
    val habitWorkouts = runCatching { dao.allWorkoutsList() }.getOrDefault(emptyList())
    val habitSets = runCatching { dao.allSets().groupBy { it.workoutId } }.getOrDefault(emptyMap())
    val habitGoal = runCatching { workoutGoalSessions(ctx) }.getOrDefault(3)
    val habits = runCatching { trainingHabits(habitWorkouts, habitSets, today, habitGoal) }.getOrNull()
    add(
        "TRAINING HABITS (local calculation from logged workouts)",
        if (habits == null) emptyList() else listOf(
            "this week: ${habits.weekSessions}/${habits.weekGoal} sessions, ${habits.weekSets} working sets, ${habits.weekVolumeKg} kg volume",
            "streak: ${habits.streakWeeks} week(s) with a session, longest ${habits.longestStreakWeeks}; average ${CoachData.fmt1(habits.avgPerWeek4)} sessions/week over 4 weeks",
            "weekly goal met in ${habits.weeksGoalMet}/${habits.weeksInGrid} weeks; best weekday ${habits.bestWeekday?.name?.lowercase(Locale.ROOT) ?: "none yet"}; last session ${habits.lastTrainedDaysAgo?.let { "$it day(s) ago" } ?: "never"}"
        )
    )
    add("BODY MEASUREMENTS (cm; editable via <edit_measurement>/<delete_measurement>)", measurements.takeLast(30).map { CoachData.measurementLine(it) })
    val wellbeing = runCatching { WellbeingStore.load(tokens) }.getOrDefault(emptyList())
    add(
        "WELLBEING CHECK-INS (1-5; energy, mood, stress; entered by the user)",
        wellbeing.takeLast(30).map { "${it.date}: energy ${it.energy}/5, mood ${it.mood}/5, stress ${it.stress}/5" }
    )
    add(
        "WATER ENTRIES (editable via <edit_water>/<delete_water>; newest first, up to 30; use <read> for older)",
        water.sortedByDescending { it.ts }.take(30).map { CoachData.waterLine(it) }
    )
    add(
        "FASTING HISTORY (editable via <fasting> action update/delete with #id; newest first, up to 10)",
        fasts.sortedByDescending { it.startTs }.take(10).map { f ->
            val end = f.endTs?.let { CoachData.localDateTime(it) } ?: "running"
            val mins = ((f.endTs ?: System.currentTimeMillis()) - f.startTs).coerceAtLeast(0) / 60_000
            "#${f.id} ${CoachData.localDateTime(f.startTs)} -> $end ($mins min, goal ${f.goalMin} min)"
        }
    )
    add(
        "REPORTS (read-only history; newest 6; delete via <delete_report> with #id)",
        reports.sortedByDescending { it.createdTs }.take(6).map { CoachData.reportLine(it) }
    )

    val footer = "\n[Full context shortened to fit the token budget. Use <read> with a specific \"what\" or date range for more.]\n"
    val limit = (maxChars - footer.length).coerceAtLeast(200)
    val sb = StringBuilder()
    var shortened = false
    for ((title, body) in sections) {
        val full = "\n$title:\n$body\n"
        if (sb.length + full.length <= limit) {
            sb.append(full)
            continue
        }
        val room = limit - sb.length - title.length - 48
        if (room > 160) {
            sb.append('\n').append(title).append(":\n")
            sb.append(body.take(room).trimEnd())
            sb.append("\n[section shortened — use <read> for the rest]\n")
        }
        shortened = true
        break
    }
    if (shortened && sb.length + footer.length <= maxChars) sb.append(footer)
    return sb.toString()
}

/** Compact, high-value context for the dedicated food-estimate pass. */
internal suspend fun Coach.estimationContext(today: LocalDate): String {
    val sb = StringBuilder()
    val profile = tokens.str("profile").orEmpty().trim()
    if (profile.isNotBlank()) sb.append("Profile: ${profile.take(500)}\n")
    val facts = tokens.str("coach_facts").orEmpty().trim()
    if (facts.isNotBlank()) sb.append("Remembered facts: ${facts.take(800)}\n")
    val diet = DietProfileStore.load(tokens).promptText()
    if (diet.isNotBlank()) sb.append("Diet profile (respect strictly): $diet\n")
    val targets = tokens.readTargets()
    val goalW = tokens.long("weight_goal")
        .takeIf { it in Coach.WEIGHT_GOAL_MIN_TENTHS..Coach.WEIGHT_GOAL_MAX_TENTHS }?.let { CoachData.fmt1(it / 10.0) + " kg" } ?: "none"
    sb.append("Targets: ${targets.kcal} kcal, P${targets.protein} C${targets.carbs} F${targets.fat}\n")
    sb.append("Goals: water ${waterGoalMl(ctx)} ml, steps ${stepGoalSteps(ctx)}, sleep ${sleepGoalMinutes(ctx)} min, workouts ${workoutGoalSessions(ctx)}/week, weight $goalW\n")
    val body = runCatching { dao.allBody() }.getOrDefault(emptyList()).lastOrNull { it.weightKg != null }
    if (body != null) sb.append("Latest body: ${CoachData.fmt1(body.weightKg!!)} kg${body.fatPct?.let { ", ${CoachData.fmt1(it)} % fat" } ?: ""} (${CoachData.localDate(body.ts)})\n")
    val custom = runCatching { dao.allCustom() }.getOrDefault(emptyList())
    if (custom.isNotEmpty()) sb.append("Saved foods: " + custom.take(15).joinToString("; ") {
        "${it.name} ${it.kcal.pnum()}kcal P${it.protein.pnum()}/C${it.carbs.pnum()}/F${it.fat.pnum()} fiber${it.fiber.pnum()} (portion from entry)"
    } + "\n")
    val recipes = runCatching { recipesGet(tokens.str("recipes_json")) }.getOrDefault(emptyList())
    if (recipes.isNotEmpty()) sb.append("Saved recipes (per serving): " + recipes.take(10).joinToString("; ") {
        "${it.name} ${it.kcal.pnum()}kcal P${it.protein.pnum()}/C${it.carbs.pnum()}/F${it.fat.pnum()}/fiber${it.fiber.pnum()}"
    } + "\n")
    val shortcuts = runCatching { FoodShortcuts.load(tokens) }.getOrDefault(emptyList())
    if (shortcuts.isNotEmpty()) sb.append("Saved shortcuts: " + shortcuts.take(12).joinToString("; ") {
        "\"${it.phrase}\"=${it.name} ${it.grams}g ${it.kcal.pnum()}kcal P${it.protein.pnum()}/C${it.carbs.pnum()}/F${it.fat.pnum()}"
    } + "\n")
    val portions = runCatching { dao.allPortions() }.getOrDefault(emptyList())
    if (portions.isNotEmpty()) sb.append("Usual portions: " + portions.take(25).joinToString("; ") {
        "${it.foodKey} ${it.label}=${it.grams}g"
    } + "\n")
    val cached = runCatching { dao.allCachedProducts() }.getOrDefault(emptyList())
    if (cached.isNotEmpty()) sb.append("Confirmed products per 100 g: " + cached.take(20).joinToString("; ") {
        "${it.name}${if (it.brand.isNotBlank()) " (${it.brand})" else ""} ${CoachData.fmt1(it.kcal100)}kcal P${CoachData.fmt1(it.protein100)}/C${CoachData.fmt1(it.carbs100)}/F${CoachData.fmt1(it.fat100)} fiber${CoachData.fmt1(it.fiber100)} sugar${CoachData.fmt1(it.sugar100)} sodium${"%.0f".format(Locale.US, it.sodium100)}"
    } + "\n")
    // Recent history grouped by name, newest per food, with per-100 g values so the estimator can reuse them.
    val since = today.minusDays(59).toString()
    val history = runCatching {
        dao.foodSince(since).filter { !it.planned && it.grams > 0 && it.kcal > 0 }
            .groupBy { FoodLookup.normalize(it.text) }.values
            .mapNotNull { list -> list.maxByOrNull { it.id } }
            .sortedByDescending { it.id }.take(25)
    }.getOrDefault(emptyList())
    if (history.isNotEmpty()) sb.append("Recent logged foods per 100 g: " + history.joinToString("; ") { f ->
        val k = 100.0 / f.grams
        "${f.text} ${CoachData.fmt1(f.kcal * k)}kcal P${CoachData.fmt1(f.protein * k)}/C${CoachData.fmt1(f.carbs * k)}/F${CoachData.fmt1(f.fat * k)} fiber${CoachData.fmt1(f.fiber * k)} sugar${CoachData.fmt1(f.sugar * k)} sodium${"%.0f".format(Locale.US, f.sodium * k)}"
    } + "\n")
    return sb.toString().take(4500)
}

/**
 * Executes one `<read>` request from the model. Works for every app table and token store, supports
 * date ranges, text search, an exact id and a row limit (1..500). Nothing is changed here.
 */
internal suspend fun Coach.readData(query: JsonObject, today: LocalDate): String {
    val what = query.s("what")?.trim()?.lowercase(Locale.ROOT).orEmpty().ifBlank { "all" }
    val from = AiActions.parseDate(query.s("from"), today) ?: LocalDate.of(2000, 1, 1)
    val to = AiActions.parseDate(query.s("to"), today) ?: today.plusDays(30)
    val search = query.s("search")?.trim().orEmpty()
    val id = query.lng("id") ?: 0L
    // String ids (training flags, data-check issues like "pain-bench-press-...") cannot be read as numbers.
    val idText = query.s("id")?.trim().orEmpty()
    val limit = (query.num("limit") ?: 200).coerceIn(1, 500)
    val fromS = from.toString()
    val toS = to.toString()
    val allQuery = what == "all" || what == "everything"
    val parts = if (allQuery) {
        listOf(
            "food", "workouts", "water", "body", "measurements", "daily", "wellbeing", "meal_plan", "shopping", "fasting",
            "reports", "custom", "templates", "routines", "recipes", "portions", "shortcuts", "flags", "focus",
            "min_day", "dishes", "action_log", "data_check", "settings", "chats", "counts"
        )
    } else listOf(what)
    val sb = StringBuilder("DATA ACCESS RESULT (read-only; source of truth for this reply):\n")
    // For "all" every section gets a fair slice instead of letting the first section consume the whole budget.
    val perSection = if (allQuery) (((READ_RESULT_BUDGET_CHARS - 120) / parts.size) - 32).coerceAtLeast(180) else 0
    val sectionLimit = if (allQuery) minOf(limit, 20) else limit
    parts.forEach { part ->
        sb.append("\n== ${part.uppercase(Locale.ROOT)} ==\n")
        val body = renderReadSection(part, fromS, toS, search, sectionLimit, id, idText)
        if (allQuery && body.length > perSection) {
            val note = "\n[... shortened; request this section directly]\n"
            sb.append(body.take((perSection - note.length).coerceAtLeast(40))).append(note)
        } else sb.append(body)
    }
    val marker = "\n[RESULT SHORTENED — request a narrower date range or search]"
    val text = sb.toString()
    return if (text.length > READ_RESULT_BUDGET_CHARS) {
        text.take(READ_RESULT_BUDGET_CHARS - marker.length) + marker
    } else text
}

private suspend fun Coach.renderReadSection(
    what: String, fromS: String, toS: String, search: String, limit: Int, id: Long, idText: String = ""
): String {
    fun matchSearch(vararg fields: String): Boolean =
        search.isBlank() || fields.any { it.contains(search, ignoreCase = true) }
    fun <T> limited(rows: List<T>, takeLatest: Boolean = false, line: (T) -> String): String {
        if (rows.isEmpty()) return "(no rows)\n"
        val shown = if (rows.size > limit) (if (takeLatest) rows.takeLast(limit) else rows.take(limit)) else rows
        val body = shown.joinToString("\n") { line(it) }
        return body + if (rows.size > limit) "\n(Showing $limit of ${rows.size} rows — narrow from/to, add search, or increase limit up to 500.)\n" else "\n"
    }
    return when (what) {
        "food" -> {
            val dishes = runCatching { dao.allDishes() }.getOrDefault(emptyList()).associate { it.id to it.name }
            val rows = if (id > 0) listOfNotNull(dao.foodById(id)) else {
                runCatching { dao.allFood() }.getOrDefault(emptyList())
                    .filter { it.date in fromS..toS && matchSearch(it.text, it.meal) }
                    .sortedWith(compareBy<Food> { it.date }.thenBy { it.id })
            }
            "Planned rows are NOT eaten and do not count toward intake or remaining.\n" +
                limited(rows, takeLatest = true) { CoachData.foodLine(it, dishes) }
        }
        "workouts" -> {
            val sets = runCatching { dao.allSets().groupBy { it.workoutId } }.getOrDefault(emptyMap())
            val rows = if (id != 0L) listOfNotNull(dao.workoutById(id)) else {
                runCatching { dao.allWorkoutsList() }.getOrDefault(emptyList())
                    .filter { it.date in fromS..toS && matchSearch(it.name, it.type, it.description) }
                    .sortedWith(compareBy<Workout> { it.date }.thenBy { it.startTs })
            }
            limited(rows, takeLatest = true) { CoachData.workoutLine(it, sets[it.id].orEmpty(), detail = true) }
        }
        "water" -> {
            val rows = if (id > 0) listOfNotNull(dao.waterById(id)) else {
                runCatching { dao.allWater() }.getOrDefault(emptyList())
                    .filter { it.date in fromS..toS && matchSearch(it.amountMl.toString(), it.date) }
                    .sortedWith(compareBy<WaterEntry> { it.date }.thenBy { it.ts })
            }
            val total = rows.sumOf { it.amountMl }
            "Total ${total} ml over ${rows.size} entries\n" + limited(rows, takeLatest = true) { CoachData.waterLine(it) }
        }
        "body", "weight" -> {
            val rows = if (id > 0) listOfNotNull(dao.bodyAt(id)) else {
                runCatching { dao.allBody() }.getOrDefault(emptyList())
                    .filter { CoachData.localDate(it.ts) in fromS..toS && matchSearch(it.source) }
                    .sortedBy { it.ts }
            }
            limited(rows, takeLatest = true) { CoachData.bodyLine(it) }
        }
        "measurements" -> {
            val rows = if (id > 0) runCatching { dao.allMeasurements().filter { it.id == id } }.getOrDefault(emptyList()) else {
                runCatching { dao.allMeasurements() }.getOrDefault(emptyList())
                    .filter { it.date in fromS..toS }
                    .sortedWith(compareBy<Measurement> { it.date }.thenBy { it.id })
            }
            limited(rows, takeLatest = true) { CoachData.measurementLine(it) }
        }
        "daily" -> {
            val rows = runCatching { dao.dailySince("0000-01-01") }.getOrDefault(emptyList())
                .filter { it.date in fromS..toS }.sortedBy { it.date }
            limited(rows, takeLatest = true) { d ->
                "${d.date}: sleep ${CoachData.hm(d.sleepMin)} (deep ${d.deepMin}m, REM ${d.remMin}m, light ${d.lightMin}m, awake ${d.awakeMin}m), " +
                    "steps ${d.steps}, kcal burned ${d.kcalBurned.roundToInt()}, HR avg ${d.avgHr} min ${d.minHr} max ${d.maxHr}" +
                    (if (d.hrvMs > 0) ", HRV ${d.hrvMs} ms" else "") +
                    (if (d.restingHr > 0) ", resting HR ${d.restingHr}" else "") +
                    (if (d.spo2 > 0) ", SpO2 ${d.spo2}%" else "") +
                    (if (d.respRate > 0) ", breathing ${d.respRate}/min" else "")
            }
        }
        "meal_plan", "plan" -> {
            val rows = runCatching { dao.allPlan() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && it.date in fromS..toS && matchSearch(it.name, it.meal, it.recipe, it.ingredients) }
                .sortedWith(compareBy<PlanEntry> { it.date }.thenBy { it.id })
            limited(rows, takeLatest = true) { CoachData.planLine(it) }
        }
        "shopping" -> {
            val rows = runCatching { dao.allShopping() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && matchSearch(it.name, it.amount) }
            limited(rows) { CoachData.shoppingLine(it) }
        }
        "fasting", "fasts" -> {
            val rows = if (id > 0) runCatching { dao.allFasts().filter { it.id == id } }.getOrDefault(emptyList()) else {
                runCatching { dao.allFasts() }.getOrDefault(emptyList())
                    .filter { CoachData.localDate(it.startTs) in fromS..toS }
                    .sortedBy { it.startTs }
            }
            limited(rows, takeLatest = true) { f ->
                val end = f.endTs?.let { CoachData.localDateTime(it) } ?: "running"
                val mins = ((f.endTs ?: System.currentTimeMillis()) - f.startTs).coerceAtLeast(0) / 60_000
                "#${f.id} ${CoachData.localDateTime(f.startTs)} -> $end ($mins min, goal ${f.goalMin} min)"
            }
        }
        "reports" -> {
            val rows = if (id > 0) runCatching { dao.allReports().filter { it.id == id } }.getOrDefault(emptyList()) else {
                runCatching { dao.allReports() }.getOrDefault(emptyList())
                    .filter { (it.weekStart in fromS..toS || CoachData.localDate(it.createdTs) in fromS..toS) &&
                        (it.kind.contains(search, true) || it.weekStart.contains(search, true) || it.text.contains(search, true)) }
                    .sortedByDescending { it.createdTs }
            }
            limited(rows) { CoachData.reportLine(it, full = id > 0) }
        }
        "custom", "favorites" -> {
            val rows = runCatching { dao.allCustom() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && matchSearch(it.name) }.sortedBy { it.name.lowercase(Locale.ROOT) }
            limited(rows) { CoachData.customLine(it) }
        }
        "templates" -> {
            val rows = runCatching { dao.allTemplates() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && matchSearch(it.name, it.meal, it.items) }
            limited(rows) { "#${it.id} ${it.name} (${it.meal}): ${CoachData.templateItems(it)}" }
        }
        "routines" -> {
            val rows = runCatching { dao.allRoutines() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && matchSearch(it.name, it.items) }
            limited(rows) { "#${it.id} ${it.name}: ${it.items.replace("\n", "; ").take(1000)}" }
        }
        "recipes" -> {
            val rows = runCatching { recipesGet(tokens.str("recipes_json")) }.getOrDefault(emptyList())
                .mapIndexed { i, r -> Triple(i + 1L, r, "${r.name} ${r.text}") }
                .filter { (n, _, text) -> (id <= 0 || id == n) && (search.isBlank() || text.contains(search, true)) }
            limited(rows) { (n, r, _) -> CoachData.recipeLine(r, (n - 1).toInt()) }
        }
        "portions" -> {
            val rows = runCatching { dao.allPortions() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && matchSearch(it.foodKey, it.label) }
            limited(rows) { "#${it.id} ${it.foodKey}: ${it.label} = ${it.grams} g" }
        }
        "shortcuts" -> {
            val rows = runCatching { FoodShortcuts.load(tokens) }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && matchSearch(it.phrase, it.name) }
            limited(rows) { CoachData.shortcutLine(it) }
        }
        "flags" -> {
            val wanted = idText.ifBlank { if (id > 0) id.toString() else "" }
            val rows = runCatching { TrainingFlags.load(tokens) }.getOrDefault(emptyList())
                .filter { (wanted.isBlank() || wanted == "0" || it.id.equals(wanted, ignoreCase = true)) && matchSearch(it.exercise, it.kind, it.note) }
            limited(rows) { CoachData.flagLine(it) }
        }
        "focus" -> "current: ${CoachData.focusText(WeeklyFocusStore.loadCurrent(tokens))}\nprevious: ${CoachData.focusText(WeeklyFocusStore.loadPrevious(tokens))}\n"
        "min_day" -> MinimumDayStore.load(tokens).let { if (it.isEmpty()) "off\n" else it.joinToString(", ") { a -> a.name } + "\n" }
        "dishes" -> {
            val dishes = runCatching { dao.allDishes() }.getOrDefault(emptyList())
                .filter { (id <= 0 || it.id == id) && it.date in fromS..toS && matchSearch(it.name) }
                .sortedWith(compareBy<Dish> { it.date }.thenBy { it.id })
            val shown = if (dishes.size > limit) dishes.takeLast(limit) else dishes
            val rows = shown.map { d ->
                val items = runCatching { dao.foodsOfDish(d.id) }.getOrDefault(emptyList())
                "#${d.id} ${d.date} ${d.meal}: ${d.name} (${d.grams} g)${if (d.recipe.isNotBlank()) " recipe=${d.recipe}" else ""}\n  " +
                    items.joinToString("; ") { CoachData.foodLine(it) }
            }
            if (rows.isEmpty()) "(no rows)\n" else rows.joinToString("\n") +
                (if (dishes.size > limit) "\n(Showing $limit of ${dishes.size} rows — narrow from/to, add search, or increase limit up to 500.)\n" else "\n")
        }
        "action_log" -> {
            val rows = runCatching { ActionLog.list(tokens) }.getOrDefault(emptyList())
                .filter { CoachData.localDate(it.ts) in fromS..toS && matchSearch(it.summary, it.kind) }
                .sortedByDescending { it.ts }
            limited(rows) { r -> "${CoachData.localDateTime(r.ts)} [${r.kind}] ${r.summary}${if (r.undoable) " [undoable]" else ""}" }
        }
        "data_check" -> {
            val all = runCatching { findDataIssues(dao.allBody(), dao.allWorkoutsList(), dao.allFood()) }.getOrDefault(emptyList())
            val hidden = tokens.str("data_check_hidden").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val wanted = idText.ifBlank { if (id > 0) id.toString() else "" }
            val rows = if (wanted.isNotBlank() && wanted != "0") all.filter { it.id == wanted } else all
            "Open: ${all.count { it.id !in hidden }}, hidden: ${all.count { it.id in hidden}}\n" + limited(rows) { issue ->
                "${issue.id}${if (issue.id in hidden) " [hidden]" else ""} kind=${issue.kind} date=${issue.date} rowId=${issue.rowId} source=${issue.source}" +
                    (if (issue.value != 0.0) " value=${CoachData.fmt1(issue.value)}" else "")
            }
        }
        "wellbeing", "checkins", "check-in" -> {
            val rows = runCatching { WellbeingStore.load(tokens) }.getOrDefault(emptyList())
                .filter { it.date in fromS..toS }
            limited(rows, takeLatest = true) { e -> "${e.date}: energy ${e.energy}/5, mood ${e.mood}/5, stress ${e.stress}/5" }
        }
        "settings", "profile", "memory" -> settingsSummary() + "\n"
        "chats", "chat" -> {
            if (id > 0) {
                val thread = runCatching { dao.threadById(id) }.getOrNull()
                val msgs = runCatching { dao.recentChat(id, 100).reversed() }.getOrDefault(emptyList())
                "thread #$id ${thread?.context.orEmpty()} \"${thread?.title.orEmpty()}\"\n" +
                    msgs.joinToString("\n") { m -> "#${m.id} ${m.role} ${CoachData.localDateTime(m.ts)}: ${m.content.replace("\n", " ").take(500)}" } + "\n"
            } else {
                val threads = runCatching { dao.allThreads() }.getOrDefault(emptyList())
                if (threads.isEmpty()) "(no chats)\n" else threads.joinToString("\n") { t ->
                    "#${t.id} [${t.context}] ${t.title} (created ${CoachData.localDateTime(t.createdTs)})"
                } + "\n"
            }
        }
        "attachment", "attachments" -> {
            // Files/photos attached to chat messages. id = chat message id; without id the newest attached
            // messages are searched. Document text is returned (bounded); images cannot be shown as text.
            val chats = runCatching { dao.allChats() }.getOrDefault(emptyList())
            val withFiles = if (id > 0) chats.filter { it.id == id }
            else chats.filter { it.role == "user" && !it.imagePath.isNullOrBlank() }.sortedByDescending { it.id }.take(limit)
            val out = StringBuilder()
            var budget = READ_RESULT_BUDGET_CHARS - 400
            for (m in withFiles) {
                val paths = splitImagePaths(m.imagePath)
                if (paths.isEmpty()) continue
                val names = Attachments.names(m.content)
                var docIndex = 0
                for (p in paths) {
                    val isImg = FileUtil.isImagePath(p)
                    val display = if (isImg) p.substringAfterLast('/').ifBlank { "photo" }
                    else names.getOrNull(docIndex) ?: p.substringAfterLast('/').ifBlank { "file" }
                    if (!isImg) docIndex++
                    if (!matchSearch(display, m.content.take(200))) continue
                    if (isImg) {
                        out.append("message #${m.id} [photo] $display: photo is attached to the model again in the next message. Use it to answer.\n")
                    } else {
                        val text = runCatching { FileUtil.readText(p) }.getOrNull()
                        if (text == null) out.append("message #${m.id} [file] $display: (file could not be read)\n")
                        else {
                            val room = budget.coerceAtLeast(0)
                            if (room <= 80) {
                                out.append("message #${m.id} [file] $display: [budget reached — request this message alone with its id]\n")
                                continue
                            }
                            val allowed = minOf(text.length, room, ATTACHMENT_PER_DOC_CHARS)
                            budget -= allowed
                            val cut = if (allowed < text.length) "\n[... shortened: request this message alone or a narrower search]" else ""
                            out.append("message #${m.id} [file] $display:\n${text.take(allowed)}$cut\n")
                        }
                    }
                }
            }
            if (out.isBlank()) "(no attachments found${if (id > 0) " for message #$id" else ""})\n" else out.toString()
        }
        "counts" -> {
            val counts = listOf(
                "food" to runCatching { dao.allFood().size }.getOrDefault(0),
                "water" to runCatching { dao.allWater().size }.getOrDefault(0),
                "workouts" to runCatching { dao.allWorkoutsList().size }.getOrDefault(0),
                "body" to runCatching { dao.allBody().size }.getOrDefault(0),
                "measurements" to runCatching { dao.allMeasurements().size }.getOrDefault(0),
                "daily" to runCatching { dao.allDaily().size }.getOrDefault(0),
                "meal_plan" to runCatching { dao.allPlan().size }.getOrDefault(0),
                "shopping" to runCatching { dao.allShopping().size }.getOrDefault(0),
                "fasts" to runCatching { dao.allFasts().size }.getOrDefault(0),
                "reports" to runCatching { dao.allReports().size }.getOrDefault(0),
                "custom" to runCatching { dao.allCustom().size }.getOrDefault(0),
                "templates" to runCatching { dao.allTemplates().size }.getOrDefault(0),
                "routines" to runCatching { dao.allRoutines().size }.getOrDefault(0),
                "portions" to runCatching { dao.allPortions().size }.getOrDefault(0),
                "cached_products" to runCatching { dao.allCachedProducts().size }.getOrDefault(0),
                "chats" to runCatching { dao.allChats().size }.getOrDefault(0),
                "threads" to runCatching { dao.allThreads().size }.getOrDefault(0),
                "wellbeing" to runCatching { WellbeingStore.load(tokens).size }.getOrDefault(0)
            )
            counts.joinToString(", ") { (k, v) -> "$k=$v" } + "\n"
        }
        "all", "everything" -> "Use a specific section.\n"
        else -> "Unknown section \"$what\". Supported: food, workouts, water, body/weight, measurements, daily, wellbeing, meal_plan, shopping, fasting, reports, custom, templates, routines, recipes, portions, shortcuts, flags, focus, min_day, dishes, action_log, data_check, settings/profile/memory, chats, attachment, counts, all.\n"
    }
}
