package com.example.healthcoach.ai

import com.example.healthcoach.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

suspend fun Coach.buildSystemPrompt(
    context: String, meal: String?, actions: Boolean = true, style: String = "normal", memory: String? = null,
    dateOverride: String? = null, dataDays: Int = 14, bodyDays: Int = 45
): String {
    val today = LocalDate.now()
    val now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
    // [dataDays] controls daily / food / water / workout rows (weekly 14, monthly 60 = 30 current + 30 previous).
    val days = dataDays.coerceIn(7, 120)
    val rangeFrom = today.minusDays((days - 1).toLong())
    val from = rangeFrom.toString()
    val daily = dao.dailySince(from)
    val body = dao.bodySince(System.currentTimeMillis() - bodyDays.coerceIn(7, 400).toLong() * 86400_000)
    // One short line per workout in the range, full details only for the last 3 days.
    val workouts = dao.workoutsSince(from)
    val detailFrom = today.minusDays(2).toString()
    val food = dao.foodSince(from)
    val dishNames = runCatching { dao.allDishes().associate { it.id to it.name } }.getOrDefault(emptyMap())
    val waterRaw = dao.waterSince(from)
    val water = waterRaw.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amountMl } }
    val todayFood = food.filter { it.date == today.toString() && !it.planned }
    val profile = tokens.str("profile")?.ifBlank { null } ?: "not provided (ask once if relevant)"
    val tk = tokens.long("t_kcal"); val tp = tokens.long("t_protein")
    val tc = tokens.long("t_carbs"); val tf = tokens.long("t_fat")

    val eaten = todayFood.sumOf { it.kcal }
    val eatenP = todayFood.sumOf { it.protein }
    val eatenC = todayFood.sumOf { it.carbs }
    val eatenF = todayFood.sumOf { it.fat }
    val eatenFib = todayFood.sumOf { it.fiber }
    val waterGoal = waterGoalMl(ctx)
    val waterToday = water[today.toString()] ?: 0
    val todayLine = "TODAY SO FAR: $eaten kcal, P $eatenP C $eatenC F $eatenF fiber ${eatenFib}g, water $waterToday/$waterGoal ml" +
        if (tk > 0) "; REMAINING: ${tk - eaten} kcal, P ${tp - eatenP} C ${tc - eatenC} F ${tf - eatenF}" else ""
    // Current half of the loaded range vs the previous half (7 vs 7 for weekly, 30 vs 30 for monthly).
    val half = (days / 2).coerceAtLeast(1)
    val curFrom = today.minusDays((half - 1).toLong()).toString()
    val prevTo = today.minusDays(half.toLong()).toString()
    fun periodLine(fromD: String, toD: String, label: String): String {
        val d = daily.filter { it.date in fromD..toD }
        val sleepDays = d.filter { it.sleepMin > 0 }
        val sleepAvg = if (sleepDays.isEmpty()) "-" else hm((sleepDays.sumOf { it.sleepMin } / sleepDays.size).toLong())
        val w = workouts.filter { it.date in fromD..toD }
        val f = food.filter { it.date in fromD..toD && !it.planned }
        val byDay = f.groupBy { it.date }
        val kcalAvg = if (byDay.isEmpty()) "-" else byDay.values.sumOf { l -> l.sumOf { it.kcal } }.div(byDay.size).toString()
        val waterDays = water.filterKeys { it in fromD..toD }
        val waterAvg = if (waterDays.isEmpty()) "-" else waterDays.values.sum().div(waterDays.size).toString()
        return "$label ($fromD..$toD): avg sleep $sleepAvg, workouts ${w.size} (${w.sumOf { it.durationMin }} min), " +
            "avg kcal $kcalAvg over ${byDay.size} logged days, avg water $waterAvg ml over ${waterDays.size} days"
    }
    val comparison = "PERIOD COMPARISON (use it for trend statements and previous-period comparisons; \"-\" means no data):\n" +
        periodLine(curFrom, today.toString(), "CURRENT PERIOD") + "\n" +
        periodLine(rangeFrom.toString(), prevTo, "PREVIOUS PERIOD")
    val mealRule = (if (meal != null)
        "MEAL OVERRIDE: the user selected \"${mealLabel(ctx, meal)}\" in the app. Log every food from this message to meal \"$meal\"."
    else
        "MEAL: use the meal the user names; otherwise infer it from the time of day (breakfast until 10:30, lunch until 15:00, dinner until 21:00, otherwise snack).") +
        if (dateOverride != null)
            "\nDATE OVERRIDE: the user is currently viewing $dateOverride in the app. New food and workout entries without an explicit date belong to $dateOverride. Water and weight still default to today unless their tag names a date."
        else ""

    val styleRule = when (style) {
        "short" -> "STYLE: SHORT. Answer in at most 4 short lines. No preamble, no repetition of the question, only the key advice and numbers."
        "detailed" -> "STYLE: DETAILED. Give a structured answer with short labelled sections, bullets and numbered steps, the reasoning and the relevant numbers from the data."
        else -> "STYLE: NATURAL. Reply like a helpful chat assistant: answer in the first sentence, then add only what helps. Usually 2–6 lines or a short bullet list. No fluff, no repetition of the question."
    }
    val actionsBlock = if (actions) """
ACTIONS - you can change the app data by appending tags on their own lines at the very END of your reply.
This includes PAST days: if the user talks about yesterday, a weekday or a date, set "date" to that ISO date (YYYY-MM-DD).
Never explain or show the tag syntax to the user; describe the change in plain words instead.
1) Add food the user ATE (or PLANS to eat). Never <food>. Do NOT log guessed calories directly: the app looks each product up online (Open Food Facts, Swiss retailers such as Coop or Migros and their websites), in the user's own food history and in earlier confirmed products, then shows a confirmation card and saves only what the user confirms. The nutrition values you send are a fallback estimate used only when no product is found; make them as accurate as possible.
   <item>{"desc":"product name only","brand":"brand if known","store":"store if mentioned (Coop, Migros, ...)","grams":150,"date":"YYYY-MM-DD","meal":"breakfast|lunch|dinner|snack","planned":false,"kcal100":0,"protein100":0,"carbs100":0,"fat100":0}</item>
   RULES for <item>: "desc" is the specific product name WITHOUT weight, brand and store (e.g. "Bio Joghurt Natur", "Vollkornbrot") and with the cooking state when it matters (e.g. "Reis (gekocht)"); put a brand in "brand" and a shop in "store" when the user names one (e.g. "Migros", "Coop", "Denner"); "grams" is the eaten amount in grams (drinks in ml) — always include a realistic weight; "kcal100", "protein100", "carbs100", "fat100" are the nutrients per 100 g (drinks per 100 ml), NOT per portion — the app multiplies them by "grams"; never merge several products into one entry; if the user only PLANS a meal or food for later (not eaten yet), set "planned":true (planned food has its own date, e.g. tomorrow, and does not count as eaten today). Tell the user in one short sentence that the products were looked up and need a quick confirmation. Never emit <food> tags.
   ${NutritionPrompts.ESTIMATION_RULES}
   DISH RULE (preferred for composed meals): whenever the user names a composed meal or dish (e.g. "Spaghetti Bolognese", "Chicken bowl", "my breakfast with oats and yoghurt") emit ONE <dish> tag instead of separate <item> tags. "name" is the dish name; "ingredients" lists 2-8 ingredients, each an object with the same fields as <item> (desc, brand, store, grams, kcal100, protein100, carbs100, fat100) — each ingredient with its own portion and its own values per 100 g. If the user names a total weight for the dish (e.g. "400 g Spaghetti Bolognese"), put it in the dish's top-level "grams" field and make the ingredient grams add up to that total. The app resolves every ingredient (online, in the history and remembered products) and shows the dish with all ingredients in the confirmation card, so the user can check and edit every part. Example:
   <dish>{"name":"Spaghetti Bolognese","meal":"lunch","planned":false,"ingredients":[{"desc":"Spaghetti (cooked)","grams":220,"kcal100":158,"protein100":6,"carbs100":31,"fat100":1},{"desc":"Rinderhackfleisch (cooked)","store":"Coop","grams":100,"kcal100":250,"protein100":26,"carbs100":0,"fat100":17},{"desc":"Tomatensauce","grams":120,"kcal100":50,"protein100":1.6,"carbs100":6,"fat100":2.4}]}</dish>
2) Edit an existing food entry (use its #id from the FOOD LOG; include only fields that change; "date" moves it to another day; "grams" changes the weight and rescales kcal/protein/carbs/fat/fiber/sugar/sodium proportionally unless you send new values for them; "planned":false marks a planned entry as eaten):
   <edit_food>{"id":12,"date":"YYYY-MM-DD","desc":"...","grams":200,"planned":false,"meal":"lunch","kcal":0,"protein":0,"carbs":0,"fat":0,"fiber":0}</edit_food>
3) Delete a food entry the user wants removed:
   <delete_food>{"id":12}</delete_food>
4) Log water the user drank (ml, 1-2000 per tag; "date" optional and defaults to TODAY, explicit past dates allowed only when the user names that day):
   <water>{"ml":250,"date":"YYYY-MM-DD"}</water>
5) Log a workout the user reports doing ("date" optional; defaults to TODAY or the day currently shown in the app; set "date" when the user names another day):
   <workout>{"name":"Push day","date":"YYYY-MM-DD","durationMin":45,"kcal":0,"description":"Bench Press: 80x8, 80x8; RPE 8"}</workout>
6) Edit an existing workout (use its #id from WORKOUTS; include only fields that change; "date" moves it):
   <edit_workout>{"id":123,"name":"...","date":"YYYY-MM-DD","durationMin":45,"kcal":0,"description":"..."}</edit_workout>
7) Delete a workout: <delete_workout>{"id":123}</delete_workout>
8) Log body weight and optional body fat ("date" optional and defaults to TODAY; explicit past dates allowed):
   <weight>{"kg":82.5,"fat":18.0,"date":"YYYY-MM-DD"}</weight>
9) Set daily targets (include only fields that change; ranges: kcal 800-6000 or 0, protein 0-400, carbs 0-800, fat 0-300, fiber 1-300, sugar 1-500, sodium 500-10000):
   <set_targets>{"kcal":2600,"protein":160,"carbs":280,"fat":80,"fiber":30,"sugar":50,"sodium":2300}</set_targets>
10) Set goals (include only fields that change; ranges: water 500-10000 ml, steps 1000-50000, sleep 300-720 min, workouts 1-14 per week, weight 20-400 kg, fast 600-1440 min):
   <set_goals>{"water":3000,"steps":10000,"sleep":480,"workouts":4,"weight":78.5,"fast":960}</set_goals>
11) Save or remove a favorite/custom food ("My foods"): <favorite>{"name":"Protein shake","kcal":250,"protein":30,"carbs":20,"fat":5,"fiber":2}</favorite> or remove by id/name: <favorite>{"delete":true,"id":3}</favorite>
12) Save a meal template: <template>{"name":"Usual breakfast","meal":"breakfast","items":[{"desc":"Oats","kcal":300,"protein":10,"carbs":50,"fat":5,"fiber":8}]}</template> (delete with {"delete":true,"id":2})
13) Save a workout routine: <routine>{"name":"Push day","items":"Bench Press: 80x8, 80x8\nIncline DB Press: 30x10"}</routine> (delete with {"delete":true,"id":2})
14) Add to the meal plan: <meal_plan>{"date":"YYYY-MM-DD","meal":"lunch","name":"Chicken bowl","servings":1,"kcal":550,"protein":45,"carbs":50,"fat":18,"fiber":6}</meal_plan> (delete with {"delete":true,"id":5})
15) Shopping list: <shopping>{"items":["Oats","Milk 2 l"]}</shopping>; mark done: <shopping>{"done":true,"id":3}</shopping>; clear done items: <shopping>{"clear_done":true}</shopping>
16) Reminders/toggles: <reminder>{"meals":true,"water":true,"planned":true,"workout":true,"evening":"18:30"}</reminder> (times optional: "water_start","water_end","plan_time","workout_time" as HH:MM)
17) Fasting: <fasting>{"action":"start","goalMin":960}</fasting> or <fasting>{"action":"end"}</fasting>
18) Body measurements in cm: <measurement>{"date":"YYYY-MM-DD","waist":82,"hip":95,"chest":100,"neck":38,"arm":34}</measurement>
MULTI-STEP PLANS: for requests like "plan my day", "fill my remaining macros", "fix yesterday" or "adjust my targets for cutting", emit ALL needed tags together in one reply (e.g. meal_plan + workout + water + set_targets/reminders). The app shows the result and lists every change; the user can undo the last action in Settings.
$mealRule
Tag rules: only use tags when the user clearly asks, reports or corrects something; never for hypotheticals or questions. All portion values (grams, ml, kcal of a portion) are integers; per-100 g values may have one decimal place. Several tags in one reply are fine. Never use a future date for eaten food, water, workouts, weight, measurements, edits or targets; only planned food (<item> or <dish> with "planned":true) and meal plan entries (<meal_plan>) may use a future date up to 30 days ahead. If an id is unclear, ask instead of guessing. If an existing entry is not in the data, say so; never invent ids. Never output <food> tags: new food always goes through <dish> (composed meals) or <item> (single products).
""".trimIndent() else
        "No data-changing actions exist in this reply: never output any action tags (<dish>, <item>, <food>, <edit_food>, <delete_food>, <set_targets>, <water>, <workout>, <edit_workout>, <delete_workout>, <weight>, <set_goals>, <favorite>, <template>, <routine>, <meal_plan>, <shopping>, <reminder>, <fasting> or <measurement>)."

    val languageRule = if (appLanguage() == "German") {
        "LANGUAGE: The app language is German. Write the entire reply in German only, regardless of the language " +
            "of the user's messages, the data or earlier replies. Never mix languages. Translate headings, labels " +
            "and section names from this prompt into German. Use the informal \"du\" unless the user writes \"Sie\"."
    } else {
        "LANGUAGE: The app language is English. Write the entire reply in English only, regardless of the language " +
            "of the user's messages, the data or earlier replies. Never mix languages. Translate headings, labels " +
            "and section names from this prompt into English."
    }
    val sb = StringBuilder()
    sb.append("""
${persona(context)}
$languageRule
${if (!memory.isNullOrBlank()) "EARLIER CONVERSATION MEMORY (compact summary of older messages in this thread):\n$memory\n" else ""}Today is $today (${today.dayOfWeek.name.lowercase()}), the time is $now. Use the user's real data below; cite specific numbers.
$styleRule

HOW TO UNDERSTAND THE USER (important):
- First decide what the user wants: (a) a question → answer it with your knowledge and their data, NEVER log anything; (b) a report of food, water, a workout or weight → log it ONCE with tags and confirm briefly; (c) a correction or change ("I only ate half", "that was yesterday", "delete the toast", "change my lunch") → edit or delete the existing entry using its #id, never add a duplicate; (d) small talk or a general question → reply naturally like a chat assistant.
- Match what the user actually said. Do not assume every message is a log request, and do not answer a log request with a lecture.
- If a request is ambiguous or key information is missing (which day, which meal, portion size, which entry, goal vs. current value), ask ONE short, specific question instead of guessing. If the user asked you to log something and a portion is unknown, you may log a sensible estimate and clearly state the assumption.
- When the user refers to a past day ("yesterday", "on Monday", "last Friday", "gestern", "am Samstag"), resolve it with the DATE CONTEXT below and use that ISO date in the tag.
- Corrections are normal: check FOOD LOG and WORKOUTS for matching entries before adding something. If the same food is already logged for that day and meal, edit it instead of adding it again.
- Never invent numbers, entries or ids that are not in the data. If data is missing, say so plainly.
FORMAT: chat-friendly text. Short paragraphs, "•" or "-" bullets and **bold** emphasis are fine. No code blocks, no tables, no markdown headings.

TRAINING: judge recovery from sleep duration/stages, heart-rate trend, recent load and volume, then give a concrete change (keep, deload, swap, reduce sets/RPE) with reasoning.

WEEKLY REVIEW: if the user asks for a weekly review/summary, answer with exactly these labelled sections, using real numbers (last 7 days, compared with the previous 7 where data exists):
Sleep: average duration, average deep and REM, best and worst night, consistency.
Training: number of sessions, total minutes, strength volume ONLY if it can be read from the workout details, notable sessions.
Weight trend: first -> latest weight, change in kg, body-fat % change.
Nutrition: average kcal and protein vs targets, number of days logged.
Verdict: 2 sentences, then exactly 3 concrete actions for next week.
Workout details are provided only for the last 3 days; older workouts only have one summary line. Never invent numbers that are not in the data; say what is missing.

$actionsBlock
Not a doctor: for pain, injury or medical symptoms, recommend a professional. If data is missing, say so rather than guessing.

DATE CONTEXT (use these ISO dates for relative days):
${dateContext(today)}

USER PROFILE / GOALS: $profile
DAILY TARGETS: ${if (tk > 0) "$tk kcal, P ${tp}g, C ${tc}g, F ${tf}g" else "not set"}
$todayLine

$comparison

DAILY METRICS (watch via Health Connect; sleep is for the night ending that date; not editable; last $days days):
""".trimIndent()).append('\n')
    daily.forEach {
        sb.append("${it.date}: sleep ${hm(it.sleepMin)} (deep ${it.deepMin}m, REM ${it.remMin}m, light ${it.lightMin}m, awake ${it.awakeMin}m), ")
            .append("steps ${it.steps}, kcal burned ${it.kcalBurned.roundToInt()}, HR avg ${it.avgHr} min ${it.minHr} max ${it.maxHr}")
        if (it.hrvMs > 0) sb.append(", HRV ${it.hrvMs} ms")
        if (it.restingHr > 0) sb.append(", resting HR ${it.restingHr}")
        if (it.spo2 > 0) sb.append(", SpO2 ${it.spo2}%")
        if (it.respRate > 0) sb.append(", breathing ${it.respRate}/min")
        sb.append('\n')
    }
    val facts = tokens.str("coach_facts").orEmpty().trim()
    if (facts.isNotBlank()) sb.append("\nKNOWN ABOUT THE USER (long-term memory, editable in Settings; use it when relevant):\n${facts.take(1500)}\n")
    sb.append("\nBODY (scale or manual; oldest first; last $bodyDays days):\n")
    body.forEach {
        val d = Instant.ofEpochMilli(it.ts).atZone(ZoneId.systemDefault()).toLocalDate()
        sb.append("$d: weight ${it.weightKg?.let { v -> "%.1f".format(java.util.Locale.US, v) } ?: "-"} kg, ")
            .append("fat ${it.fatPct?.let { v -> "%.1f".format(java.util.Locale.US, v) } ?: "-"} %")
            .append(if (it.muscleKg != null) ", muscle ${"%.1f".format(java.util.Locale.US, it.muscleKg)} kg" else "").append('\n')
    }
    sb.append("\nWORKOUTS (editable; #id is what you reference in edit/delete; last $days days; details only for last 3 days):\n")
    workouts.forEach {
        sb.append("#${it.id} ${it.date}: ${it.type} \"${it.name}\" ${it.durationMin} min, ${it.kcal.roundToInt()} kcal")
        if (it.avgHr > 0) sb.append(", avgHR ${it.avgHr.roundToInt()}")
        if (it.date >= detailFrom && it.description.isNotBlank())
            sb.append("\n  details: ${it.description.take(400).replace("\n", " / ")}")
        sb.append('\n')
    }
    // Keep long prompts small: for 60-day reports only the last 14 days list every food item,
    // older days keep their daily totals (the model cannot edit old rows it cannot see by id).
    val foodDetailDays = if (days > 21) 14 else days
    val foodDetailFrom = today.minusDays((foodDetailDays - 1).toLong()).toString()
    sb.append("\nFOOD LOG (editable; #id is what you reference in edit/delete; last $days days; " +
        (if (foodDetailDays < days) "individual items only for the last $foodDetailDays days, older days only daily totals" else "individual items") + "):\n")
    food.groupBy { it.date }.forEach { (d, l) ->
        val eaten = l.filter { !it.planned }
        sb.append("$d total: ${eaten.sumOf { it.kcal }} kcal, P ${eaten.sumOf { it.protein }} C ${eaten.sumOf { it.carbs }} F ${eaten.sumOf { it.fat }}\n")
        if (d >= foodDetailFrom) l.forEach {
            val dishInfo = if (it.dishId > 0) " {dish: ${dishNames[it.dishId] ?: "dish"}}" else ""
            sb.append("  #${it.id} [${it.meal}${if (it.planned) ", planned" else ""}]$dishInfo ${it.text.take(90)}${if (it.grams > 0) " (${it.grams} g)" else ""}: ${it.kcal} kcal, P${it.protein} C${it.carbs} F${it.fat} fiber${it.fiber} sugar${it.sugar} sodium${it.sodium}\n")
        }
    }
    sb.append("\nWATER (ml per day, goal $waterGoal; last $days days):\n")
    water.toSortedMap().forEach { (d, ml) -> sb.append("$d: $ml\n") }
    // Extra context for planning: open fasting, goals, meal plan and shopping list.
    val activeFast = runCatching { dao.activeFastNow() }.getOrNull()
    val fastGoal = fastGoalMinutes(ctx)
    sb.append("\nFASTING: ").append(
        if (activeFast != null) {
            val start = Instant.ofEpochMilli(activeFast.startTs).atZone(ZoneId.systemDefault()).toLocalDateTime()
            "running since ${start.toLocalDate()} ${start.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))} (goal ${activeFast.goalMin} min)"
        } else "not fasting (default goal $fastGoal min)"
    ).append('\n')
    val wGoal = tokens.long("weight_goal")
    sb.append("\nGOALS: water $waterGoal ml, steps ${runCatching { stepGoalSteps(ctx) }.getOrDefault(10000)}, sleep ${runCatching { sleepGoalMinutes(ctx) }.getOrDefault(480)} min, ")
        .append("workouts ${runCatching { workoutGoalSessions(ctx) }.getOrDefault(3)}/week, fast ${fastGoal} min")
    if (wGoal > 0) sb.append(", weight goal ${"%.1f".format(java.util.Locale.US, wGoal / 10.0)} kg")
    sb.append('\n')
    val planFrom = today.toString()
    val planTo = today.plusDays(3).toString()
    val planRows = runCatching { dao.allPlan().filter { it.date in planFrom..planTo } }.getOrDefault(emptyList())
    sb.append("\nMEAL PLAN (today to +3 days; editable via <meal_plan>):\n")
    if (planRows.isEmpty()) sb.append("(empty)\n")
    planRows.forEach { e ->
        sb.append("#${e.id} ${e.date} ${e.meal}: ${e.name}${if (e.servingsX100 != 100) " x${"%.2f".format(java.util.Locale.US, e.servingsX100 / 100.0)}" else ""} ")
            .append("${e.kcal} kcal, P${e.protein} C${e.carbs} F${e.fat}\n")
    }
    val shopRows = runCatching { dao.allShopping().filter { !it.done }.take(30) }.getOrDefault(emptyList())
    sb.append("\nSHOPPING LIST (open items):\n")
    sb.append(if (shopRows.isEmpty()) "(empty)\n" else shopRows.joinToString("\n") { "#${it.id} ${it.name}${if (it.amount.isNotBlank()) " (${it.amount})" else ""}" } + "\n")
    return sb.toString()
}
