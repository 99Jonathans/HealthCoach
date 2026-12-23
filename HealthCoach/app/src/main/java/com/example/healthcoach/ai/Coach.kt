package com.example.healthcoach.ai

import android.content.Context
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.R
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.PendingFoodNotify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Context-aware LLM coach. context = general | nutrition | training | health decides the persona.
 * The model answers in the app language, understands questions vs. log requests, and changes app data
 * (also for past days) through tags at the end of its reply. All data changes go through [Repo].
 */
class Coach(private val ctx: Context, private val settingsOverride: AiSettings? = null) {
    companion object {
        const val MAX_ATTEMPTS = 3
        /** Per-request overall timeouts: small calls fail fast, reports may take longer. */
        const val TIMEOUT_QUICK_MS = 45_000L
        const val TIMEOUT_CHAT_MS = 90_000L
        const val TIMEOUT_REPORT_MS = 180_000L
        /** Test seams: HTTP call, retry delay, connectivity check and food lookup. */
        internal var httpCall: suspend (Request) -> JsonElement = { Http.json(it) }
        internal var retrySleeper: suspend (Long) -> Unit = { delay(it) }
        internal var onlineCheck: (Context) -> Boolean = { Net.isOnline(it) }
        internal var lookupCall: suspend (Context, HealthDao, LookupQuery, String, String, Boolean) -> FoodMatch =
            { c, d, q, date, meal, planned -> FoodLookup.resolve(c, d, q, date, meal, planned) }
        /** Replaces the SSE request in tests; null uses the real streaming call. */
        internal var streamOverride: (suspend (Request, (String) -> Unit) -> String)? = null
        internal fun resetHooks() {
            httpCall = { Http.json(it) }
            retrySleeper = { delay(it) }
            onlineCheck = { Net.isOnline(it) }
            lookupCall = { c, d, q, date, meal, planned -> FoodLookup.resolve(c, d, q, date, meal, planned) }
            streamOverride = null
        }
    }

    private val dao = AppDb.get(ctx).dao()
    private val tokens = Tokens(ctx)
    private fun cfg(): AiSettings = settingsOverride ?: AiConfig.read(ctx)
    private fun appLanguage(): String =
        if (ctx.resources.configuration.locales[0].language.equals("de", ignoreCase = true)) "German" else "English"

    private fun tag(name: String) = Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
    private val addTag = tag("food")
    private val itemTag = tag("item")
    private val dishTag = tag("dish")
    private val editTag = tag("edit_food")
    private val delTag = tag("delete_food")
    private val targetTag = tag("set_targets")
    private val waterTag = tag("water")
    private val workoutTag = tag("workout")
    private val editWorkoutTag = tag("edit_workout")
    private val delWorkoutTag = tag("delete_workout")
    private val weightTag = tag("weight")
    private val goalTag = tag("set_goals")
    private val favoriteTag = tag("favorite")
    private val templateTag = tag("template")
    private val routineTag = tag("routine")
    private val planTag = tag("meal_plan")
    private val shoppingTag = tag("shopping")
    private val reminderTag = tag("reminder")
    private val fastTag = tag("fasting")
    private val measureTag = tag("measurement")

    private fun hm(m: Long) = "${m / 60}h${(m % 60).toString().padStart(2, '0')}"

    private fun persona(context: String): String = when (context) {
        "nutrition" ->
            "You are a friendly registered dietitian inside the user's health app. FOCUS: meals, calories and macros against " +
                "the user's targets, protein distribution across the day, food swaps, hydration, and meal ideas that fit the " +
                "REMAINING macros for today. If today's log looks incomplete for this time of day, ask ONE short question about " +
                "the missing meal. Mention training only where it changes nutrition (e.g. carbs on training days)."
        "training" ->
            "You are an experienced personal trainer inside the user's health app. FOCUS: sets, reps, load progression, weekly " +
                "volume, RPE, split structure and recovery. Use sleep, heart rate and recent workouts to decide whether to push, " +
                "maintain or deload, and propose concrete next sessions (exercise x sets x reps, target RPE). Ask about sets, " +
                "reps or RPE when information is missing. Nutrition only briefly (protein, pre/post workout)."
        "health" ->
            "You are a sleep and recovery specialist inside the user's health app. FOCUS: sleep duration, stages and " +
                "consistency, heart-rate trends, daily steps and activity. Interpret the trends in the data and give practical " +
                "habits (bedtime, light, caffeine timing, wind-down). Never diagnose; suggest a doctor for medical concerns."
        else ->
            "You are a warm, sharp personal health coach inside the user's health dashboard app. You can answer general " +
                "questions, discuss the user's data, and help with food, training and recovery."
    }

    private fun dateContext(today: LocalDate): String {
        val days = listOf("Today", "Yesterday", "2 days ago", "3 days ago", "4 days ago", "5 days ago", "6 days ago")
        val past = (0..6).joinToString("\n") { i ->
            val d = today.minusDays(i.toLong())
            "${days[i]}: ${d.format(DateTimeFormatter.ISO_LOCAL_DATE)} (${d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }})"
        }
        val upcoming = (1..7).joinToString("\n") { i ->
            val d = today.plusDays(i.toLong())
            val name = when (i) {
                1 -> "Tomorrow"
                2 -> "Day after tomorrow"
                else -> "+$i days"
            }
            "$name: ${d.format(DateTimeFormatter.ISO_LOCAL_DATE)} (${d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }})"
        }
        return past + "\nUPCOMING (ONLY for planned food with \"planned\":true; explicit ISO dates up to 30 days ahead are allowed):\n" + upcoming
    }

    suspend fun buildSystemPrompt(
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

    /** Delay before retrying a 429/5xx answer: exponential backoff (800, 1600 ms) or Retry-After, capped. */
    internal fun retryDelayMs(e: HttpError, failedAttempt: Int, capMs: Long = 8000L): Long {
        val backoff = 800L shl (failedAttempt - 1).coerceIn(0, 4)
        val retryAfter = e.retryAfterSec?.let { (it * 1000L).coerceAtLeast(0L) } ?: 0L
        return maxOf(backoff, retryAfter).coerceAtMost(capMs)
    }

    private suspend fun completeOnce(payload: JsonObject, timeoutMs: Long = TIMEOUT_CHAT_MS): String {
        if (!onlineCheck(ctx)) throw UnknownHostException("offline")
        val req = Request.Builder().url(cfg().baseUrl.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${cfg().apiKey}")
            .tag(CallTimeout::class.java, CallTimeout(timeoutMs))
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val res = httpCall(req).jsonObject
        val choice = res["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: error("The AI returned no answer")
        val text = choice["message"]?.jsonObject?.get("content").str().orEmpty()
        if (text.isBlank()) error("The AI returned an empty answer (${choice["finish_reason"].str() ?: "no reason"}). Tap Retry.")
        return text
    }

    /** Non-streaming request with up to [MAX_ATTEMPTS] tries on HTTP 429 and 5xx. Other errors fail at once. */
    private suspend fun completion(payload: JsonObject, timeoutMs: Long = TIMEOUT_CHAT_MS): String {
        var attempt = 0
        while (true) {
            try {
                return completeOnce(payload, timeoutMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempt++
                val retryable = e is HttpError && (e.code == 429 || e.code in 500..599)
                if (!retryable || attempt >= MAX_ATTEMPTS) throw e
                retrySleeper(retryDelayMs(e, attempt))
            }
        }
    }

    /**
     * Second, focused estimate pass for items without a real product match: one batched low-temperature
     * request with strict estimation rules and the reference table. Any error keeps the tag estimate.
     */
    internal suspend fun refineEstimates(
        items: List<FoodMatch>, userText: String, complete: suspend (JsonObject) -> String = { completion(it, TIMEOUT_QUICK_MS) }
    ): List<FoodMatch> {
        val idx = items.indices.filter { items[it].chosen.source == LOOKUP_SOURCE_ESTIMATE }
        if (idx.isEmpty() || cfg().apiKey.isBlank()) return items
        val inputs = buildJsonArray {
            idx.forEachIndexed { n, i ->
                val m = items[i]
                add(buildJsonObject {
                    put("id", n)
                    put("food", m.chosen.name.ifBlank { m.query.desc })
                    if (m.query.brand.isNotBlank()) put("brand", m.query.brand)
                    if (m.query.store.isNotBlank()) put("store", m.query.store)
                    if (m.dishName.isNotBlank()) put("dish", m.dishName)
                    put("grams", m.grams)
                })
            }
        }
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.1)
            put("max_tokens", (idx.size * 240 + 200).coerceIn(600, 4000))
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", NutritionPrompts.ESTIMATOR_SYSTEM) })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", NutritionPrompts.estimatorUser(userText.trim().take(600), inputs.toString()))
                })
            })
        }
        val raw = runCatching { complete(payload) }.getOrNull() ?: return items
        val estimates = AiActions.parseEstimateResponse(raw, idx.size)
        if (estimates.all { it == null }) return items
        val out = items.toMutableList()
        idx.forEachIndexed { n, i -> estimates[n]?.let { per -> out[i] = FoodLookup.withEstimate(out[i], per) } }
        return out
    }

    /**
     * Executes action tags, returns the reply with tags stripped plus a confirmation list.
     * [defaultDate] is used when a tag has no date (e.g. the day the user is viewing); [today] clamps future dates.
     */
    internal suspend fun applyActions(
        raw: String, userText: String, mealOverride: String?, defaultDate: LocalDate = LocalDate.now(), today: LocalDate = LocalDate.now(),
        onItems: ((List<FoodMatch>) -> Unit)? = null, allowActions: Boolean = true,
        onSensitive: ((List<PendingAiAction>) -> Unit)? = null, confirmSensitive: Boolean = false
    ): String {
        // Chat mode ("answers only"): never mutate data, just remove any tag syntax the model sent.
        if (!allowActions) return stripTags(raw)
        var reply = raw
        val notes = mutableListOf<String>()
        var logFailed = false
        // Audit/undo writes must never fail silently: remember the error and tell the user at the end.
        fun logAction(block: () -> Unit) {
            try { block() } catch (e: Exception) { logFailed = true }
        }
        fun obj(s: String) = runCatching { Json.parseToJsonElement(s).jsonObject }.getOrNull()
        fun JsonObject.i(k: String): Int? = this[k].dbl()?.roundToInt()
        fun JsonObject.num(vararg keys: String): Int? {
            for (k in keys) {
                val v = this[k]?.dbl() ?: continue
                return v.roundToInt()
            }
            return null
        }
        fun JsonObject.date(planned: Boolean = false): LocalDate =
            AiActions.resolveDate(this["date"].str(), today, defaultDate, maxFutureDays = if (planned) 30 else 0)
        // "Chicken (200 g)" or "Chicken 200 g" -> ("Chicken", 200); plain names stay unchanged.
        fun weightEnd(rawName: String): Pair<String, Int>? {
            val m = Regex("""^(.*?)\s*\(?\s*(\d{1,4})\s*(?:g|ml)\s*\)?\s*$""", RegexOption.IGNORE_CASE)
                .matchEntire(rawName.trim()) ?: return null
            val name = m.groupValues[1].trim()
            val g = m.groupValues[2].toIntOrNull() ?: return null
            return if (name.isNotEmpty() && g in 1..5000) name to g else null
        }
        // Destructive or stopping actions (deletes, clearing done shopping items, ending a fast) never run silently:
        // without confirmSensitive they are held back and returned/queued as pending until the user confirms.
        val pendingSensitive = mutableListOf<PendingAiAction>()
        var actionRaw = raw
        if (!confirmSensitive) {
            fun holdTag(tagText: String, action: PendingAiAction?) {
                if (action == null) return
                pendingSensitive += action
                actionRaw = actionRaw.replace(tagText, "")
            }
            for (m in delTag.findAll(raw)) {
                val id = obj(m.groupValues[1])?.get("id").lng()
                if (id != 0L) dao.foodById(id)?.let { old ->
                    holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_food, old.text)))
                }
            }
            for (m in delWorkoutTag.findAll(raw)) {
                val id = obj(m.groupValues[1])?.get("id").lng()
                if (id != 0L) dao.workoutById(id)?.let { old ->
                    holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_workout, old.name)))
                }
            }
            for (m in favoriteTag.findAll(raw)) {
                val j = obj(m.groupValues[1]) ?: continue
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
                val id = j["id"].lng()
                val name = j["name"].str()?.trim().orEmpty()
                val old = runCatching { dao.allCustom() }.getOrDefault(emptyList())
                    .firstOrNull { (id != 0L && it.id == id) || (name.isNotBlank() && it.name.equals(name, true)) }
                if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_favorite, old.name)))
            }
            for (m in templateTag.findAll(raw)) {
                val j = obj(m.groupValues[1]) ?: continue
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
                val id = j["id"].lng()
                val old = runCatching { dao.allTemplates() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_template, old.name)))
            }
            for (m in routineTag.findAll(raw)) {
                val j = obj(m.groupValues[1]) ?: continue
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
                val id = j["id"].lng()
                val old = runCatching { dao.allRoutines() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_routine, old.name)))
            }
            for (m in planTag.findAll(raw)) {
                val j = obj(m.groupValues[1]) ?: continue
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull != true) continue
                val id = j["id"].lng()
                val old = runCatching { dao.allPlan() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                if (old != null) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_delete_plan, old.name)))
            }
            for (m in shoppingTag.findAll(raw)) {
                val j = obj(m.groupValues[1]) ?: continue
                if ((j["clear_done"] as? JsonPrimitive)?.booleanOrNull != true) continue
                val done = runCatching { dao.allShopping().count { it.done } }.getOrDefault(0)
                if (done > 0) holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_clear_shopping, done)))
            }
            for (m in fastTag.findAll(raw)) {
                val j = obj(m.groupValues[1]) ?: continue
                if (j["action"].str()?.lowercase() != "end") continue
                val active = runCatching { dao.activeFastNow() }.getOrNull() ?: continue
                holdTag(m.value, PendingAiAction(m.value, ctx.getString(R.string.ai_action_end_fast, active.goalMin)))
            }
        }
        // New-style food logging: the AI names dishes (<dish> with ingredients) or single products (<item>);
        // the app looks every product up in parallel (max 4 at once) and the user confirms before anything is saved.
        class LookupTask(val j: JsonObject, val dishName: String, val dishKey: String)
        class FoodGroup(
            val dishName: String, val dishKey: String, val declaredTotal: Int,
            val tasks: List<LookupTask>, val fallback: LookupTask?
        )
        val groups = mutableListOf<FoodGroup>()
        suspend fun resolveItem(j: JsonObject, dishName: String = "", dishKey: String = ""): FoodMatch? {
            val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
            val date = j.date(planned)
            val rawName = (j["desc"].str() ?: j["text"].str() ?: j["name"].str() ?: "").trim()
            if (rawName.isBlank()) return null
            val taggedGrams = j.num("grams", "weight", "weight_g", "amount_g", "portion_g", "quantity_g") ?: 0
            val fromName = if (taggedGrams <= 0) weightEnd(rawName) else null
            val grams = (if (taggedGrams > 0) taggedGrams else fromName?.second ?: 0).coerceIn(0, 5000)
            val q = LookupQuery(
                desc = (fromName?.first ?: rawName).take(80),
                brand = j["brand"].str()?.trim().orEmpty().take(40),
                store = j["store"].str()?.trim().orEmpty().take(30),
                grams = grams,
                estKcal = j.num("estKcal", "kcal", "calories") ?: 0,
                estProtein = j.num("estProtein", "protein") ?: 0,
                estCarbs = j.num("estCarbs", "carbs") ?: 0,
                estFat = j.num("estFat", "fat") ?: 0,
                estPer100 = AiActions.estimateFromTag(j, grams)
            )
            val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
            return lookupCall(ctx, dao, q, date.toString(), meal, planned).copy(dishName = dishName, dishKey = dishKey)
        }
        var dishSeq = 0
        for (m in dishTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val name = (j["name"].str() ?: j["desc"].str() ?: j["title"].str() ?: "").trim().take(70)
                val meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: false
                val date = j.date(planned)
                val ingredients = (j["ingredients"]?.jsonArray ?: j["items"]?.jsonArray)
                    ?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }.orEmpty()
                val declaredTotal = j.num("grams", "weight", "totalGrams", "total_grams", "amount_g") ?: 0
                val key = "dish_${dishSeq++}_${date}_$meal"
                val dishName = name.ifBlank { "Dish" }
                val tasks = ingredients.map { ing ->
                    val merged = buildJsonObject {
                        ing.forEach { (k, v) -> put(k, v) }
                        if (ing["date"] == null) put("date", date.toString())
                        if (ing["meal"] == null) put("meal", meal)
                        if (ing["planned"] == null) put("planned", planned)
                    }
                    LookupTask(merged, dishName, key)
                }
                // A dish without usable ingredients is looked up by its own name as one product.
                val fallback = if (name.isNotBlank()) LookupTask(buildJsonObject {
                    put("desc", name)
                    j["brand"]?.let { put("brand", it) }
                    j["store"]?.let { put("store", it) }
                    j["grams"]?.let { put("grams", it) }
                    for (k in listOf("estKcal", "estProtein", "estCarbs", "estFat", "kcal100", "protein100", "carbs100", "fat100")) {
                        j[k]?.let { put(k, it) }
                    }
                    put("date", date.toString()); put("meal", meal); put("planned", planned)
                }, name, key) else null
                groups += FoodGroup(dishName, key, declaredTotal, tasks, fallback)
            }
            reply = reply.replace(m.value, "")
        }
        for (m in itemTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j -> groups += FoodGroup("", "", 0, listOf(LookupTask(j, "", "")), null) }
            reply = reply.replace(m.value, "")
        }
        // Legacy <food> tags are no longer written directly: they go through the same lookup pipeline
        // as <item> (history, cache, Open Food Facts, web, estimate) and need the same confirmation.
        for (m in addTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val legacy = buildJsonObject {
                    j.forEach { (k, v) -> put(k, v) }
                    if (j["desc"] == null && j["text"] == null && j["name"] == null) put("desc", userText.take(60))
                    if (j["estKcal"] == null && j["kcal"] == null) j["calories"]?.let { put("estKcal", it) }
                    if (j["estProtein"] == null && j["protein"] == null) j["proteins"]?.let { put("estProtein", it) }
                    if (j["estCarbs"] == null && j["carbs"] == null) j["carbohydrates"]?.let { put("estCarbs", it) }
                    if (j["estFat"] == null && j["fat"] == null) j["fats"]?.let { put("estFat", it) }
                }
                groups += FoodGroup("", "", 0, listOf(LookupTask(legacy, "", "")), null)
            }
            reply = reply.replace(m.value, "")
        }
        if (groups.isNotEmpty()) {
            // All lookups run in parallel (max 4 at once); results keep the tag order.
            val resolvedAll = coroutineScope {
                val sem = Semaphore(4)
                groups.flatMap { it.tasks }.map { t -> async { sem.withPermit { resolveItem(t.j, t.dishName, t.dishKey) } } }.awaitAll()
            }
            val resolvedItems = mutableListOf<FoodMatch>()
            var idx = 0
            for (g in groups) {
                val n = g.tasks.size
                val list = resolvedAll.subList(idx, idx + n).filterNotNull().toMutableList()
                idx += n
                val fb = g.fallback
                if (list.isEmpty() && fb != null) resolveItem(fb.j, fb.dishName, fb.dishKey)?.let { list += it }
                // A named total weight wins over the sum of the ingredient estimates.
                if (g.declaredTotal in 1..5000 && list.isNotEmpty()) {
                    val scaled = AiActions.scaleDishGrams(list.map { it.grams }, g.declaredTotal)
                    for (k in list.indices) {
                        val m = list[k]
                        if (scaled[k] != m.grams) list[k] = FoodLookup.recalc(m, scaled[k], m.chosen)
                    }
                }
                resolvedItems += list
            }
            if (resolvedItems.isNotEmpty()) {
                // Items without a real product match get a second, focused estimate pass before the user sees them.
                val finalItems = refineEstimates(resolvedItems, userText)
                if (onItems != null) {
                    onItems(finalItems)
                    val dishes = finalItems.map { it.dishKey }.filter { it.isNotBlank() }.distinct().size
                    val ingredients = ctx.resources.getQuantityString(R.plurals.dish_ingredients_count, finalItems.size, finalItems.size)
                    notes += if (dishes > 0) ctx.resources.getQuantityString(R.plurals.data_coach_dishes_ready, dishes, dishes, ingredients)
                    else ctx.resources.getQuantityString(R.plurals.data_coach_items_ready, finalItems.size, finalItems.size)
                } else {
                    // No confirmation UI attached (e.g. a background job): queue the items durably. Nothing is
                    // written to the diary until the user confirms them in the card on the next app open.
                    PendingFoodStore.append(tokens, finalItems)
                    runCatching { PendingFoodNotify.notify(ctx, PendingFoodStore.load(tokens).size) }
                    notes += ctx.getString(R.string.data_coach_items_waiting)
                }
            }
        }
        for (m in editTag.findAll(actionRaw)) {
            val j = obj(m.groupValues[1])
            val old = j?.get("id").lng().takeIf { it != 0L }?.let { dao.foodById(it) }
            if (j != null && old != null) {
                val planned = (j["planned"] as? JsonPrimitive)?.booleanOrNull ?: old.planned
                val date = if (j["date"] != null) j.date(planned) else LocalDate.parse(old.date)
                val newGrams = j.num("grams", "weight", "weight_g", "amount_g", "portion_g", "quantity_g")
                val grams = newGrams?.coerceIn(0, 5000) ?: old.grams
                // A changed weight rescales the macros proportionally; explicit values in the tag win.
                val factor = if (old.grams > 0 && newGrams != null && grams != old.grams) grams.toDouble() / old.grams else null
                fun scaled(v: Int): Int = factor?.let { (v * it).roundToInt().coerceAtLeast(0) } ?: v
                val n = old.copy(
                    date = date.toString(),
                    text = j["desc"].str() ?: j["text"].str() ?: j["name"].str() ?: old.text,
                    kcal = j.num("kcal", "calories", "energy_kcal", "energy") ?: scaled(old.kcal),
                    protein = j.num("protein", "proteins", "protein_g") ?: scaled(old.protein),
                    carbs = j.num("carbs", "carbohydrates", "carbs_g", "carbohydrate") ?: scaled(old.carbs),
                    fat = j.num("fat", "fats", "fat_g") ?: scaled(old.fat),
                    fiber = j.num("fiber", "fibre", "fiber_g") ?: scaled(old.fiber),
                    sugar = j.num("sugar", "sugars", "sugar_g") ?: scaled(old.sugar),
                    sodium = j.num("sodium", "sodium_mg", "salt_mg") ?: scaled(old.sodium),
                    grams = grams,
                    planned = planned,
                    meal = normalizeMeal(j["meal"].str()) ?: old.meal
                )
                Repo.updateFood(ctx, n)
                logAction { ActionLog.add(tokens, "food_edited", n.text, buildJsonObject { put("old", ActionUndo.foodJson(old)) }) }
                notes += if (date == today) ctx.getString(R.string.data_coach_updated_food, n.text, n.kcal, mealLabel(ctx, n.meal))
                else ctx.getString(R.string.data_coach_updated_food_on, n.text, n.kcal, mealLabel(ctx, n.meal), n.date)
            } else notes += ctx.getString(R.string.data_coach_food_not_found_edit)
            reply = reply.replace(m.value, "")
        }
        for (m in delTag.findAll(actionRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng()
            val old = if (id != 0L) dao.foodById(id) else null
            if (old != null) {
                Repo.deleteFood(ctx, old)
                logAction { ActionLog.add(tokens, "food_deleted", old.text, buildJsonObject { put("food", ActionUndo.foodJson(old)) }) }
                notes += ctx.getString(R.string.data_coach_removed_food, old.text)
            }
            else notes += ctx.getString(R.string.data_coach_food_not_found_delete)
            reply = reply.replace(m.value, "")
        }
        for (m in targetTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val oldTargets = buildJsonObject {
                    listOf("t_kcal", "t_protein", "t_carbs", "t_fat", "t_fiber", "t_sugar", "t_sodium").forEach { k -> put(k, tokens.long(k)) }
                }
                j.i("kcal")?.let { tokens.put("t_kcal", (if (it == 0) 0 else it.coerceIn(800, 6000)).toLong()) }
                j.i("protein")?.let { tokens.put("t_protein", it.coerceIn(0, 400).toLong()) }
                j.i("carbs")?.let { tokens.put("t_carbs", it.coerceIn(0, 800).toLong()) }
                j.i("fat")?.let { tokens.put("t_fat", it.coerceIn(0, 300).toLong()) }
                j.i("fiber")?.let { tokens.put("t_fiber", it.coerceIn(1, 300).toLong()) }
                j.i("sugar")?.let { tokens.put("t_sugar", it.coerceIn(1, 500).toLong()) }
                j.i("sodium")?.let { tokens.put("t_sodium", it.coerceIn(500, 10000).toLong()) }
                notes += ctx.getString(
                    R.string.data_coach_targets_updated,
                    tokens.long("t_kcal"), tokens.long("t_protein"), tokens.long("t_carbs"), tokens.long("t_fat")
                )
                logAction { ActionLog.add(tokens, "targets", notes.last(), buildJsonObject { put("old", oldTargets) }) }
                Repo.refreshWidget(ctx)
            }
            reply = reply.replace(m.value, "")
        }
        for (m in waterTag.findAll(actionRaw)) {
            val j = obj(m.groupValues[1])
            val ml = j?.get("ml")?.dbl()?.roundToInt()?.coerceIn(1, 2000) ?: 0
            if (ml > 0 && j != null) {
                // Water belongs to today unless the tag names an explicit date (the viewed day is NOT used).
                val date = AiActions.resolveDate(j["date"].str(), today, today, 0)
                val waterId = Repo.addWater(ctx, ml, date.toString())
                logAction { ActionLog.add(tokens, "water_added", "$ml ml", ActionUndo.idsJson(listOf(waterId))) }
                notes += if (date == today) ctx.getString(R.string.data_coach_water_logged, ml)
                else ctx.getString(R.string.data_coach_water_logged_on, ml, date.toString())
            }
            reply = reply.replace(m.value, "")
        }
        for (m in workoutTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val name = j["name"].str()?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.data_default_workout_name)
                val zone = ZoneId.systemDefault()
                // Workouts without a date belong to the day the user is viewing (same rule as food).
                val date = AiActions.resolveDate(j["date"].str(), today, defaultDate, 0)
                val start = date.atTime(LocalTime.now().withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
                val durationMin = (j["durationMin"].dbl()?.roundToInt() ?: 0).coerceIn(0, 600)
                val description = (j["description"].str() ?: j["notes"].str() ?: "").take(2000)
                // Deduplicate: same day, similar name and (same duration, same description or start within ±15 min).
                val existingWorkouts = dao.workoutsSince(date.minusDays(1).toString())
                // A row with the content-derived id is the exact same tag (even hours later): never add it twice.
                val baseId = AiActions.workoutId(date.toString(), name, durationMin, description)
                val sameContent = dao.workoutById(baseId)?.takeIf { it.date == date.toString() }
                val duplicate = AiActions.findDuplicateWorkout(existingWorkouts, date.toString(), start, name, durationMin, description)
                    ?: sameContent
                if (duplicate != null) {
                    notes += ctx.getString(R.string.data_coach_workout_duplicate, duplicate.name, duplicate.date)
                } else {
                    // Hash collision with an unrelated row (very rare): resolve with a deterministic suffix.
                    var bump = 0
                    var workoutId = baseId
                    while (bump < 100 && dao.workoutById(workoutId) != null) {
                        bump++
                        workoutId = AiActions.workoutId(date.toString(), name, durationMin, description, bump)
                    }
                    val w = Workout(
                        id = workoutId,
                        date = date.toString(), startTs = start, name = name.take(80), type = j["type"].str() ?: "Workout",
                        durationMin = durationMin,
                        distanceKm = 0.0, kcal = (j["kcal"].dbl() ?: 0.0).coerceIn(0.0, 5000.0), avgHr = 0.0,
                        description = description, source = "manual"
                    )
                    Repo.addWorkout(ctx, w)
                    logAction { ActionLog.add(tokens, "workout_added", w.name, buildJsonObject { put("id", w.id) }) }
                    notes += (if (date == today) ctx.getString(R.string.data_coach_workout_logged, w.name)
                    else ctx.getString(R.string.data_coach_workout_logged_on, w.name, w.date)) +
                        (if (w.durationMin > 0) ctx.getString(R.string.data_coach_workout_minutes, w.durationMin) else "")
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in editWorkoutTag.findAll(actionRaw)) {
            val j = obj(m.groupValues[1])
            val old = j?.get("id").lng().takeIf { it != 0L }?.let { dao.workoutById(it) }
            if (j != null && old != null) {
                val zone = ZoneId.systemDefault()
                val date = if (j["date"] != null) j.date() else LocalDate.parse(old.date)
                val start = if (date.toString() == old.date) old.startTs
                else date.atTime(LocalTime.now().withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
                val n = old.copy(
                    date = date.toString(), startTs = start,
                    name = j["name"].str()?.takeIf { it.isNotBlank() }?.take(80) ?: old.name,
                    type = j["type"].str() ?: old.type,
                    durationMin = j.i("durationMin")?.coerceIn(0, 600) ?: old.durationMin,
                    kcal = (j["kcal"].dbl() ?: old.kcal).coerceIn(0.0, 5000.0),
                    description = (j["description"].str() ?: j["notes"].str() ?: old.description).take(2000)
                )
                Repo.updateWorkout(ctx, n)
                logAction { ActionLog.add(tokens, "workout_edited", n.name, buildJsonObject { put("old", ActionUndo.workoutJson(old)) }) }
                notes += ctx.getString(R.string.data_coach_workout_updated, n.name, n.date)
            } else notes += ctx.getString(R.string.data_coach_workout_not_found)
            reply = reply.replace(m.value, "")
        }
        for (m in delWorkoutTag.findAll(actionRaw)) {
            val id = obj(m.groupValues[1])?.get("id").lng()
            val old = if (id != 0L) dao.workoutById(id) else null
            if (old != null) {
                Repo.deleteWorkout(ctx, old)
                logAction { ActionLog.add(tokens, "workout_deleted", old.name, buildJsonObject { put("old", ActionUndo.workoutJson(old)) }) }
                notes += ctx.getString(R.string.data_coach_workout_deleted, old.name, old.date)
            }
            else notes += ctx.getString(R.string.data_coach_workout_not_found)
            reply = reply.replace(m.value, "")
        }
        for (m in weightTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val kg = j["kg"]?.dbl()?.takeIf { it in 20.0..400.0 }
                if (kg != null) {
                    val zone = ZoneId.systemDefault()
                    // Weight belongs to today unless the tag names an explicit date (the viewed day is NOT used).
                    val date = AiActions.resolveDate(j["date"].str(), today, today, 0)
                    val ts = if (date == today) System.currentTimeMillis()
                    else date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                    val fat = j["fat"]?.dbl()?.takeIf { it in 1.0..80.0 }
                    dao.upsertBody(listOf(Body(ts, kg, fat, null)))
                    logAction { ActionLog.add(tokens, "weight_added", kg.toString(), buildJsonObject { put("ts", ts) }) }
                    val kgText = String.format(java.util.Locale.getDefault(), "%.1f", kg)
                    notes += if (date == today) ctx.getString(R.string.data_coach_weight_logged, kgText)
                    else ctx.getString(R.string.data_coach_weight_logged_on, kgText, date.toString())
                }
            }
            reply = reply.replace(m.value, "")
        }

        // ---- extended action tags (coach v2) ----
        fun hhmm(s: String?): Int? {
            val m = Regex("""^(\d{1,2}):(\d{2})$""").find(s?.trim().orEmpty()) ?: return null
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val mi = m.groupValues[2].toIntOrNull() ?: return null
            return if (h in 0..23 && mi in 0..59) h * 60 + mi else null
        }
        for (m in goalTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val keys = listOf("water_goal", "step_goal", "sleep_goal", "workout_goal", "weight_goal", "fast_goal")
                val old = buildJsonObject { keys.forEach { k -> put(k, tokens.long(k)) } }
                j.i("water")?.let { tokens.put("water_goal", it.coerceIn(500, 10000).toLong()) }
                j.i("steps")?.let { tokens.put("step_goal", it.coerceIn(1000, 50000).toLong()) }
                j.i("sleep")?.let { tokens.put("sleep_goal", it.coerceIn(300, 720).toLong()) }
                j.i("workouts")?.let { tokens.put("workout_goal", it.coerceIn(1, 14).toLong()) }
                j["weight"]?.dbl()?.takeIf { it in 20.0..400.0 }?.let { tokens.put("weight_goal", ActionUndo.kg10(it)) }
                j.i("fast")?.let { tokens.put("fast_goal", it.coerceIn(600, 1440).toLong()) }
                notes += ctx.getString(
                    R.string.data_coach_goals_updated, tokens.long("water_goal"), tokens.long("step_goal"),
                    tokens.long("sleep_goal"), tokens.long("workout_goal")
                )
                logAction { ActionLog.add(tokens, "goals", notes.last(), buildJsonObject { put("old", old) }) }
                Repo.refreshWidget(ctx)
            }
            reply = reply.replace(m.value, "")
        }
        for (m in favoriteTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val id = j["id"].lng()
                    val name = j["name"].str()?.trim().orEmpty()
                    val old = runCatching { dao.allCustom() }.getOrDefault(emptyList())
                        .firstOrNull { (id != 0L && it.id == id) || (name.isNotBlank() && it.name.equals(name, true)) }
                    if (old != null) {
                        dao.deleteCustom(old.id)
                        logAction {
                            ActionLog.add(tokens, "favorite_deleted", old.name, buildJsonObject {
                                put("item", buildJsonObject {
                                    put("id", old.id); put("name", old.name); put("kcal", old.kcal); put("protein", old.protein)
                                    put("carbs", old.carbs); put("fat", old.fat); put("fiber", old.fiber); put("favorite", old.favorite)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_favorite_removed, old.name)
                    } else notes += ctx.getString(R.string.data_coach_favorite_not_found)
                } else {
                    val name = (j["name"].str() ?: j["desc"].str() ?: "").trim().take(60)
                    if (name.isNotBlank()) {
                        val existing = runCatching { dao.allCustom() }.getOrDefault(emptyList()).firstOrNull { it.name.equals(name, true) }
                        if (existing != null) {
                            notes += ctx.getString(R.string.data_coach_favorite_exists, existing.name)
                        } else {
                            val c = CustomFood(
                                name = name, kcal = (j.num("kcal", "calories") ?: 0).coerceIn(0, 5000),
                                protein = (j.num("protein") ?: 0).coerceIn(0, 500), carbs = (j.num("carbs") ?: 0).coerceIn(0, 1000),
                                fat = (j.num("fat") ?: 0).coerceIn(0, 500), fiber = (j.num("fiber") ?: 0).coerceIn(0, 300),
                                favorite = (j["favorite"] as? JsonPrimitive)?.booleanOrNull ?: true
                            )
                            val id = dao.addCustom(c)
                            logAction { ActionLog.add(tokens, "favorite_added", c.name, buildJsonObject { put("id", id) }) }
                            notes += ctx.getString(R.string.data_coach_favorite_saved, c.name)
                        }
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in templateTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allTemplates() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                    if (old != null) {
                        dao.deleteTemplate(old.id)
                        logAction {
                            ActionLog.add(tokens, "template_deleted", old.name, buildJsonObject {
                                put("item", buildJsonObject {
                                    put("id", old.id); put("name", old.name); put("meal", old.meal); put("items", old.items)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_template_removed, old.name)
                    }
                } else {
                    val name = (j["name"].str() ?: j["title"].str() ?: "").trim().take(60)
                    val meal = normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                    val arr = j["items"]?.jsonArray ?: j["entries"]?.jsonArray
                    val entries = arr?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }?.mapNotNull { it0 ->
                        val n = (it0["desc"].str() ?: it0["text"].str() ?: it0["name"].str() ?: "").trim()
                        if (n.isBlank()) null else Food(
                            date = "", text = n.take(70), kcal = (it0.num("kcal", "calories") ?: 0).coerceIn(0, 5000),
                            protein = (it0.num("protein") ?: 0).coerceIn(0, 500), carbs = (it0.num("carbs", "carbohydrates") ?: 0).coerceIn(0, 1000),
                            fat = (it0.num("fat") ?: 0).coerceIn(0, 500), fiber = (it0.num("fiber") ?: 0).coerceIn(0, 300),
                            grams = (it0.num("grams", "weight") ?: 0).coerceIn(0, 5000), meal = meal
                        )
                    }.orEmpty()
                    if (name.isNotBlank() && entries.isNotEmpty()) {
                        val t = MealTemplate(name = name, meal = meal, items = encodeItems(entries))
                        val id = dao.addTemplate(t)
                        logAction { ActionLog.add(tokens, "template_added", t.name, buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_template_saved, t.name, entries.size)
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in routineTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allRoutines() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                    if (old != null) {
                        dao.deleteRoutine(old.id)
                        logAction {
                            ActionLog.add(tokens, "routine_deleted", old.name, buildJsonObject {
                                put("item", buildJsonObject {
                                    put("id", old.id); put("name", old.name); put("createdTs", old.createdTs); put("items", old.items)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_routine_removed, old.name)
                    }
                } else {
                    val name = (j["name"].str() ?: "").trim().take(60)
                    val lines = when (val it0 = j["items"]) {
                        is kotlinx.serialization.json.JsonArray -> it0.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                        is JsonPrimitive -> it0.contentOrNull.orEmpty().lines().map { it.trim() }
                        else -> emptyList()
                    }.filter { it.isNotEmpty() }
                    if (name.isNotBlank() && lines.isNotEmpty()) {
                        val r = Routine(name = name, createdTs = System.currentTimeMillis(), items = lines.joinToString("\n").take(4000))
                        val id = dao.addRoutine(r)
                        logAction { ActionLog.add(tokens, "routine_added", r.name, buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_routine_saved, r.name, lines.size)
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in planTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                if ((j["delete"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allPlan() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                    if (old != null) {
                        dao.deletePlan(old.id)
                        logAction {
                            ActionLog.add(tokens, "plan_deleted", old.name, buildJsonObject {
                                put("item", buildJsonObject {
                                    put("id", old.id); put("date", old.date); put("meal", old.meal); put("name", old.name)
                                    put("servingsX100", old.servingsX100); put("kcal", old.kcal); put("protein", old.protein)
                                    put("carbs", old.carbs); put("fat", old.fat); put("fiber", old.fiber); put("grams", old.grams)
                                    put("recipe", old.recipe); put("ingredients", old.ingredients)
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_plan_removed, old.name, old.date)
                    }
                } else {
                    val rawDate = j["date"].str()?.trim().orEmpty()
                    val parsedDate = AiActions.parseDate(rawDate, today)
                    val date = parsedDate ?: today
                    val meal = normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                    val name = (j["name"].str() ?: j["desc"].str() ?: "").trim().take(80)
                    if (parsedDate != null && parsedDate.isAfter(today.plusDays(30))) {
                        notes += ctx.getString(R.string.data_coach_date_too_far, rawDate)
                    } else if (name.isNotBlank()) {
                        val servings = (j["servings"]?.dbl() ?: 1.0).coerceIn(0.1, 20.0)
                        val p = PlanEntry(
                            date = date.toString(), meal = meal, name = name,
                            servingsX100 = (servings * 100).roundToInt(),
                            kcal = (j.num("kcal", "calories") ?: 0).coerceIn(0, 10000),
                            protein = (j.num("protein") ?: 0).coerceIn(0, 1000), carbs = (j.num("carbs") ?: 0).coerceIn(0, 2000),
                            fat = (j.num("fat") ?: 0).coerceIn(0, 1000), fiber = (j.num("fiber") ?: 0).coerceIn(0, 300),
                            grams = (j.num("grams") ?: 0).coerceIn(0, 10000)
                        )
                        val id = dao.addPlan(p)
                        logAction { ActionLog.add(tokens, "plan_added", p.name, ActionUndo.idsJson(listOf(id))) }
                        notes += ctx.getString(R.string.data_coach_plan_added, p.name, p.date, mealLabel(ctx, p.meal))
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in shoppingTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                if ((j["clear_done"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val done = runCatching { dao.allShopping().filter { it.done } }.getOrDefault(emptyList())
                    if (done.isNotEmpty()) {
                        dao.clearDoneShopping()
                        logAction {
                            ActionLog.add(tokens, "shopping_cleared", "shopping", buildJsonObject {
                                put("items", buildJsonArray {
                                    done.forEach { e ->
                                        add(buildJsonObject {
                                            put("id", e.id); put("name", e.name); put("amount", e.amount); put("done", e.done)
                                            put("createdTs", e.createdTs); put("fromPlan", e.fromPlan)
                                        })
                                    }
                                })
                            })
                        }
                        notes += ctx.getString(R.string.data_coach_shopping_cleared, done.size)
                    }
                } else if ((j["done"] as? JsonPrimitive)?.booleanOrNull == true) {
                    val id = j["id"].lng()
                    val old = runCatching { dao.allShopping() }.getOrNull()?.firstOrNull { it.id == id && id != 0L }
                    if (old != null) {
                        dao.setShoppingDone(old.id, true)
                        logAction { ActionLog.add(tokens, "shopping_done", old.name, buildJsonObject { put("id", old.id); put("old", old.done) }) }
                        notes += ctx.getString(R.string.data_coach_shopping_done, old.name)
                    }
                } else {
                    val names: List<Pair<String, String>> = when (val it0 = j["items"] ?: j["name"].takeIf { j["item"] == null }) {
                        is kotlinx.serialization.json.JsonArray -> it0.mapNotNull { e ->
                            when (e) {
                                is JsonPrimitive -> e.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { it to "" }
                                is JsonObject -> (e["name"].str() ?: e["item"].str())?.trim()?.takeIf { it.isNotEmpty() }?.let { it to (e["amount"].str()?.trim().orEmpty()) }
                                else -> null
                            }
                        }
                        is JsonPrimitive -> it0.contentOrNull.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
                            .map { line -> line.substringBefore('|').trim() to line.substringAfter('|', "").trim() }
                        else -> emptyList()
                    }
                    val open = runCatching { dao.allShopping() }.getOrDefault(emptyList())
                    val newIds = mutableListOf<Long>()
                    names.take(30).forEachIndexed { idx, (name, amount) ->
                        val clean = name.take(70)
                        if (clean.isNotBlank() && open.none { !it.done && it.name.equals(clean, true) }) {
                            val sid = dao.addShopping(ShoppingItem(name = clean, amount = amount.take(40), createdTs = System.currentTimeMillis() + idx))
                            newIds += sid
                        }
                    }
                    if (newIds.isNotEmpty()) {
                        logAction { ActionLog.add(tokens, "shopping_added", newIds.size.toString(), ActionUndo.idsJson(newIds)) }
                        notes += ctx.resources.getQuantityString(R.plurals.data_coach_shopping_added, newIds.size, newIds.size)
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in reminderTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                val boolKeys = listOf("rem_meals" to "meals", "rem_water" to "water", "rem_planned" to "planned", "rem_workout" to "workout")
                val timeKeys = listOf("rem_ws" to "water_start", "rem_we" to "water_end", "rem_pt" to "plan_time", "rem_wt" to "workout_time", "rem_et" to "evening")
                val old = buildJsonObject {
                    boolKeys.forEach { (k, _) -> put(k, tokens.long(k)) }
                    timeKeys.forEach { (k, _) -> put(k, tokens.long(k)) }
                }
                var changed = false
                boolKeys.forEach { (k, jk) ->
                    ((j[jk] as? JsonPrimitive)?.booleanOrNull)?.let { tokens.put(k, if (it) 1L else 0L); changed = true }
                }
                timeKeys.forEach { (k, jk) -> hhmm(j[jk].str())?.let { tokens.put(k, it.toLong()); changed = true } }
                if (changed) {
                    runCatching { com.example.healthcoach.notify.Reminders.reschedule(ctx) }
                    notes += ctx.getString(R.string.data_coach_reminders_updated)
                    logAction { ActionLog.add(tokens, "reminder", notes.last(), buildJsonObject { put("old", old) }) }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in fastTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                when (j["action"].str()?.lowercase()) {
                    "start" -> {
                        val active = runCatching { dao.activeFastNow() }.getOrNull()
                        if (active != null) {
                            notes += ctx.getString(R.string.data_coach_fast_already)
                        } else {
                            val goalMin = (j.i("goalMin") ?: tokens.long("fast_goal").toInt().takeIf { it in 600..1440 } ?: 960).coerceIn(600, 1440)
                            val id = dao.addFast(Fast(startTs = System.currentTimeMillis(), goalMin = goalMin))
                            logAction { ActionLog.add(tokens, "fast_started", "$goalMin", buildJsonObject { put("id", id) }) }
                            notes += ctx.getString(R.string.data_coach_fast_started, goalMin)
                        }
                    }
                    "end" -> {
                        val active = runCatching { dao.activeFastNow() }.getOrNull()
                        if (active != null) {
                            dao.endFast(active.id, System.currentTimeMillis())
                            logAction {
                                ActionLog.add(tokens, "fast_ended", "fast", buildJsonObject {
                                    put("old", buildJsonObject {
                                        put("id", active.id); put("startTs", active.startTs); put("goalMin", active.goalMin)
                                    })
                                })
                            }
                            notes += ctx.getString(R.string.data_coach_fast_ended)
                        } else notes += ctx.getString(R.string.data_coach_fast_none)
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        for (m in measureTag.findAll(actionRaw)) {
            obj(m.groupValues[1])?.let { j ->
                fun cm(k: String): Double = (j[k]?.dbl() ?: 0.0).takeIf { it in 20.0..300.0 } ?: 0.0
                val waist = cm("waist"); val hip = cm("hip"); val chest = cm("chest"); val neck = cm("neck"); val arm = cm("arm")
                if (waist > 0 || hip > 0 || chest > 0 || neck > 0 || arm > 0) {
                    val parsedDate = AiActions.parseDate(j["date"].str(), today)
                    if (parsedDate != null && parsedDate.isAfter(today)) {
                        notes += ctx.getString(R.string.data_coach_future_date_not_saved)
                    } else {
                        val date = parsedDate ?: today
                        val ts = if (date == today) System.currentTimeMillis()
                        else date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        val id = dao.addMeasurement(Measurement(date = date.toString(), ts = ts, waistCm = waist, hipCm = hip, chestCm = chest, neckCm = neck, armCm = arm))
                        logAction { ActionLog.add(tokens, "measurement_added", date.toString(), buildJsonObject { put("id", id) }) }
                        notes += ctx.getString(R.string.data_coach_measurement_added, date.toString())
                    }
                }
            }
            reply = reply.replace(m.value, "")
        }
        if (pendingSensitive.isNotEmpty()) {
            if (onSensitive != null) onSensitive(pendingSensitive)
            else PendingAiActionStore.append(tokens, pendingSensitive)
            notes += ctx.resources.getQuantityString(
                R.plurals.data_coach_actions_waiting, pendingSensitive.size, pendingSensitive.size
            )
        }
        if (logFailed) notes += ctx.getString(R.string.data_undo_log_failed)
        // Remove complete leftover tags and any unfinished tag at the end so raw syntax never reaches the chat.
        reply = stripTags(reply).trim()
        return if (notes.isEmpty()) reply else reply + "\n\n" + notes.joinToString("\n")
    }

    /** Friendly, actionable text for a failed AI call (HTTP 429, bad key, offline, ...). */
    fun friendly(e: Exception): String {
        val m = e.message.orEmpty()
        val low = m.lowercase()
        return when {
            m.contains("AI_API_KEY") -> ctx.getString(R.string.data_ai_no_key)
            m.startsWith("HTTP 429") || low.contains("rate limit") || low.contains("too many requests") ->
                ctx.getString(R.string.data_ai_rate_limit)
            m.startsWith("HTTP 401") || m.startsWith("HTTP 403") -> ctx.getString(R.string.data_ai_bad_key)
            m.startsWith("HTTP 402") -> ctx.getString(R.string.data_ai_payment_required)
            m.startsWith("HTTP 404") -> ctx.getString(R.string.data_ai_not_found)
            m.startsWith("HTTP 413") -> ctx.getString(R.string.data_ai_too_large)
            m.startsWith("HTTP 5") -> ctx.getString(R.string.data_ai_service_trouble)
            e is UnknownHostException || e is ConnectException || low.contains("offline") ||
                low.contains("unable to resolve host") || low.contains("failed to connect") ->
                ctx.getString(R.string.data_ai_no_connection)
            e is SocketTimeoutException || e is java.io.InterruptedIOException ||
                low.contains("timeout") || low.contains("timed out") ->
                ctx.getString(R.string.data_ai_timeout)
            low.contains("empty answer") || low.contains("no answer") || low.contains("empty stream") ->
                ctx.getString(R.string.data_ai_empty_answer)
            low.contains("could not read the photo") || low.contains("photo") && (low.contains("unreadable") || low.contains("failed")) ->
                ctx.getString(R.string.data_could_not_read_photo)
            low.contains("nutrition values") || low.contains("label has no calories") || low.contains("label") && low.contains("no calories") ->
                ctx.getString(R.string.data_ai_no_label_values)
            low.contains("returned no recipe") || low.contains("recipe name") || low.contains("no recipe") ->
                ctx.getString(R.string.data_ai_no_recipe)
            m.startsWith("HTTP 400") -> ctx.getString(R.string.data_ai_rejected, m.take(140))
            m.startsWith("HTTP 408") -> ctx.getString(R.string.data_ai_timed_out)
            else -> ctx.getString(R.string.data_ai_generic, m.take(160))
        }
    }

    /** Removes action tags (also an unfinished one at the end) so they never show up while streaming. */
    fun stripTags(s: String): String =
        s.replace(
            Regex(
                "<(dish|item|food|edit_food|delete_food|set_targets|water|workout|edit_workout|delete_workout|weight|set_goals|favorite|template|routine|meal_plan|shopping|reminder|fasting|measurement)>.*?(</\\1>|$)",
                RegexOption.DOT_MATCHES_ALL
            ),
            ""
        ).trimEnd()

    /** Compact local memory of older messages (no extra API call), used when a thread grows long. */
    private fun summarize(older: List<Chat>): String {
        val lines = older.takeLast(40).map { m ->
            val who = if (m.role == "user") "User" else "Coach"
            "$who: " + m.content.replace("\n", " ").trim().take(160)
        }
        val s = lines.joinToString("\n")
        return if (s.length > 2200) s.takeLast(2200) else s
    }

    /**
     * SSE streaming (OpenAI-compatible `stream: true`). [onDelta] receives the text so far.
     * Throws IOException when the endpoint does not stream, so the caller can fall back to [completion].
     */
    private suspend fun completionStream(payload: JsonObject, onDelta: (String) -> Unit): String {
        if (!onlineCheck(ctx)) throw UnknownHostException("offline")
        val body = buildJsonObject { payload.forEach { (k, v) -> put(k, v) }; put("stream", true) }
        val req = Request.Builder().url(cfg().baseUrl.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${cfg().apiKey}")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        streamOverride?.let { return it(req, onDelta) }
        val call = Http.streamClient.newCall(req)
        return coroutineScope {
            // Cancels the blocking HTTP call as soon as the user taps Stop.
            val watcher = launch {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                runInterruptible(Dispatchers.IO) {
                    call.execute().use { r ->
                        if (!r.isSuccessful) throw HttpError(r.code, r.body?.string().orEmpty().take(300), r.header("Retry-After")?.trim()?.toLongOrNull())
                        val src = r.body?.source() ?: throw IOException("empty stream")
                        val sb = StringBuilder()
                        while (true) {
                            val line = src.readUtf8Line() ?: break
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            val delta = runCatching {
                                Json.parseToJsonElement(data).jsonObject["choices"]?.jsonArray?.firstOrNull()
                                    ?.jsonObject?.get("delta")?.jsonObject?.get("content").str()
                            }.getOrNull()
                            if (!delta.isNullOrEmpty()) { sb.append(delta); onDelta(sb.toString()) }
                        }
                        if (sb.isBlank()) throw IOException("empty stream")
                        sb.toString()
                    }
                }
            } finally {
                watcher.cancel()
            }
        }
    }

    private suspend fun storeError(threadId: Long, context: String, text: String) {
        dao.addChat(Chat(role = "assistant", content = "\u26A0\uFE0F $text", ts = System.currentTimeMillis(), context = context, threadId = threadId))
    }

    /**
     * Answers the LAST user message of the thread. The newest user message may carry a photo (sent to the
     * vision model) or a document (its extracted text is added to the message); [onDelta] enables streaming
     * with automatic fallback to a normal request. Returns the reply, or null if an error bubble was stored.
     */
    suspend fun reply(
        threadId: Long, context: String, meal: String?, style: String, onDelta: ((String) -> Unit)? = null,
        dateOverride: String? = null, onItems: ((List<FoodMatch>) -> Unit)? = null, actionsAllowed: Boolean = true,
        onSensitive: ((List<PendingAiAction>) -> Unit)? = null
    ): String? {
        if (cfg().apiKey.isBlank()) {
            storeError(threadId, context, ctx.getString(R.string.data_ai_no_key_short))
            return null
        }
        return try {
            val all = dao.recentChat(threadId, 100).reversed().filter { !it.content.startsWith("\u26A0\uFE0F") }
            val memoryKey = "thread_mem_$threadId"
            var memory: String? = null
            val history = if (all.size > 24) {
                // Older messages are folded into a compact memory so the model stays within context.
                memory = summarize(all.dropLast(16))
                tokens.put(memoryKey, memory)
                all.takeLast(16)
            } else {
                // Short threads use the full history; drop memory left over from edited or deleted messages.
                tokens.put(memoryKey, "")
                all
            }
            val last = history.lastOrNull()
            val attachmentPath = if (last != null && last.role == "user") last.imagePath else null
            val image = if (attachmentPath != null && FileUtil.isImagePath(attachmentPath)) ImageUtil.fileBase64(attachmentPath) else null
            val docName = if (attachmentPath != null && !FileUtil.isImagePath(attachmentPath)) Attachments.name(last!!.content) ?: "file" else null
            val docText = if (attachmentPath != null && !FileUtil.isImagePath(attachmentPath)) FileUtil.readText(attachmentPath) else null
            val overrideDate = dateOverride
            val payload = buildJsonObject {
                put("model", cfg().model)
                put("temperature", 0.4)
                put("max_tokens", when (style) { "short" -> 500; "detailed" -> 2200; else -> 1200 })
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", buildSystemPrompt(context, meal, actions = actionsAllowed, style = style, memory = memory, dateOverride = overrideDate))
                    })
                    history.forEach { m ->
                        val isLast = m === last
                        if (isLast && image != null) {
                            val fileName = Attachments.name(m.content)
                            val caption = if (fileName != null) Attachments.caption(m.content)
                            else if (m.content.startsWith("\uD83D\uDCF7")) "" else m.content
                            val ask = caption.ifBlank {
                                if (context == "nutrition") NutritionPrompts.VISION_ASK
                                else "Look at this attached image and tell me what is relevant for my health goals."
                            }
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", buildJsonArray {
                                    add(buildJsonObject { put("type", "text"); put("text", ask) })
                                    add(buildJsonObject {
                                        put("type", "image_url")
                                        put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$image") })
                                    })
                                })
                            })
                        } else if (isLast && docText != null) {
                            val cap = Attachments.caption(m.content).ifBlank { m.content }
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", cap + "\n\n[ATTACHED FILE: ${docName ?: "file"}]\n" + docText)
                            })
                        } else add(buildJsonObject {
                            put("role", m.role)
                            put(
                                "content",
                                when {
                                    m.role != "user" || m.imagePath == null -> m.content
                                    FileUtil.isImagePath(m.imagePath) -> m.content + " [photo attached earlier]"
                                    else -> m.content + " [file attached earlier]"
                                }
                            )
                        })
                    }
                })
            }
            var streamed = false
            val raw = if (onDelta == null) completion(payload, TIMEOUT_CHAT_MS) else try {
                completionStream(payload) { s -> streamed = true; onDelta(s) }
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive() // Stop pressed: do not fall back
                val code = (e as? HttpError)?.code
                val msg = e.message.orEmpty()
                // Auth errors, timeouts and a broken stream after text was shown are final. 429/5xx and
                // endpoints without SSE support fall back to the non-streaming request (which retries).
                if (code == 401 || code == 403 || streamed || msg.startsWith("HTTP 401") || msg.startsWith("HTTP 403") ||
                    e is java.net.SocketTimeoutException || e is java.io.InterruptedIOException
                ) throw e
                completion(payload, TIMEOUT_CHAT_MS)
            }
            val defaultDate = runCatching { LocalDate.parse(overrideDate.orEmpty()) }.getOrNull() ?: LocalDate.now()
            val text = applyActions(
                raw, last?.content.orEmpty(), meal, defaultDate = defaultDate, onItems = onItems,
                allowActions = actionsAllowed, onSensitive = onSensitive
            )
            dao.addChat(Chat(role = "assistant", content = text, ts = System.currentTimeMillis(), context = context, threadId = threadId))
            text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storeError(threadId, context, friendly(e))
            null
        }
    }

    /** Adds a user message to the thread (optionally with a photo or document) and answers it. */
    suspend fun ask(
        text: String, context: String, threadId: Long, meal: String? = null, imagePath: String? = null,
        style: String = "normal", onDelta: ((String) -> Unit)? = null, dateOverride: String? = null,
        onItems: ((List<FoodMatch>) -> Unit)? = null, onSensitive: ((List<PendingAiAction>) -> Unit)? = null
    ): String? {
        dao.addChat(Chat(role = "user", content = text, ts = System.currentTimeMillis(), context = context, threadId = threadId, imagePath = imagePath))
        return reply(threadId, context, meal, style, onDelta, dateOverride, onItems, onSensitive = onSensitive)
    }

    /** Short "daily briefing" for the Today tab. Not stored in any chat thread. */
    suspend fun briefing(): String {
        check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.5)
            put("max_tokens", 220)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false)) })
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        "Give me my daily briefing in at most 80 words in the app language from the LANGUAGE rule, exactly 3 short lines starting with " +
                            "\"Recovery:\", \"Training:\" and \"Nutrition:\". Base it on last night's sleep, heart rate, my recent " +
                            "workouts and what I have eaten so far today versus my targets. Do not use any action tags."
                    )
                })
            })
        }
        return sanitizeReport(completion(payload, TIMEOUT_QUICK_MS))
    }

    /** Structured monthly report over the last 30 days (plus the 30 days before for comparisons). */
    suspend fun monthlyReport(): String {
        check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.4)
            put("max_tokens", 2200)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false, dataDays = 60, bodyDays = 90)) })
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        "Write my monthly report for the last 30 days (today included) in the app language from the LANGUAGE rule. These sections separated by a blank line: " +
                            "Overview, Sleep, Training, Nutrition & water, Trends, Goals for next month. Use real numbers from the data and " +
                            "compare with the previous period where data exists. Under \"Goals for next month\" list exactly 3 numbered, " +
                            "measurable actions. Say what data is missing instead of guessing. Do not use any action tags."
                    )
                })
            })
        }
        return sanitizeReport(completion(payload, TIMEOUT_REPORT_MS))
    }

    /** Structured report over the last 7 days (plus the 7 days before for comparisons). Not stored in a chat thread. */
    suspend fun weeklyReport(): String {
        check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.4)
            put("max_tokens", 1400)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false, dataDays = 14)) })
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        "Write my weekly report for the last 7 days (today included) in the app language from the LANGUAGE rule. These sections separated by a blank line: " +
                            "Overview, Sleep, Training, Nutrition & water, Achievements, Goals for next week. Use real numbers and compare " +
                            "with the previous week where data exists. Under \"Goals for next week\" list exactly 3 numbered, measurable " +
                            "actions. Say what data is missing instead of guessing. Do not use any action tags."
                    )
                })
            })
        }
        return sanitizeReport(completion(payload, TIMEOUT_REPORT_MS))
    }

    /** First JSON object inside a model answer (tolerates text or code fences around it). */
    private fun firstJsonObject(raw: String): JsonObject? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { Json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject }.getOrNull()
    }

    /**
     * Reads a photo of a nutrition label and returns per-100 g values (plus serving size if visible).
     * Tolerant to field name variants the model may use (carbohydrates, fat_g, serving, ...).
     */
    suspend fun readLabel(imagePath: String): Product {
        check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val image = ImageUtil.fileBase64(imagePath) ?: error("Could not read the photo")
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.0)
            put("max_tokens", 350)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        "You read nutrition tables on food packages. Reply with ONLY one JSON object and nothing else. " +
                            "Fields: name (product name, short), kcal, protein, carbs, fat, fiber, sugar (all in grams per 100 g), " +
                            "sodium (mg per 100 g), serving (typical serving size in grams, 0 if unknown). " +
                            "Read the reference amount printed on the package carefully (per 100 g, per 100 ml or per serving). " +
                            "All nutrients are PER 100 g (drinks per 100 ml), even if the table shows another reference amount - convert it using the serving size. " +
                            "Never guess unreadable numbers; use 0 if a value is missing. " +
                            "Check that kcal matches 4 x protein + 4 x carbs + 9 x fat (±20%). " +
                            "Use numbers only. If sodium is given as salt, convert: sodium mg = salt g x 400. Missing values are 0."
                    )
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject { put("type", "text"); put("text", "Read this nutrition label and return the JSON.") })
                        add(buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$image") })
                        })
                    })
                })
            })
        }
        val j = firstJsonObject(completion(payload, TIMEOUT_QUICK_MS)) ?: error("The AI returned no nutrition values")
        fun n(vararg keys: String): Double {
            for (k in keys) j[k]?.dbl()?.let { return it }
            return 0.0
        }
        val kcal = n("kcal", "calories", "energy_kcal", "energy")
        require(kcal > 0.0) { "The label has no calories" }
        val sodium = when {
            j["sodium"]?.dbl() != null -> j["sodium"]!!.dbl()!!
            j["sodium_mg"]?.dbl() != null -> j["sodium_mg"]!!.dbl()!!
            j["salt"]?.dbl() != null -> j["salt"]!!.dbl()!! * 400.0
            j["salt_g"]?.dbl() != null -> j["salt_g"]!!.dbl()!! * 400.0
            else -> 0.0
        }
        val name = j["name"].str()?.takeIf { it.isNotBlank() }?.trim() ?: ctx.getString(R.string.data_label_product)
        return Product(
            name = name.take(60),
            kcal100 = kcal.coerceIn(0.0, 1000.0),
            protein100 = n("protein", "protein_g", "proteins").coerceIn(0.0, 100.0),
            carbs100 = n("carbs", "carbohydrates", "carbs_g", "carbohydrate").coerceIn(0.0, 100.0),
            fat100 = n("fat", "fat_g", "fats").coerceIn(0.0, 100.0),
            servingG = n("serving", "serving_g", "portion_g", "grams").roundToInt().takeIf { it in 1..2000 },
            fiber100 = n("fiber", "fibre", "fiber_g").coerceIn(0.0, 100.0),
            sugar100 = n("sugar", "sugars", "sugar_g").coerceIn(0.0, 100.0),
            sodium100 = sodium.coerceIn(0.0, 30000.0)
        )
    }

    /** Turns a recipe text or web page into per-serving nutrition values (estimates when missing). */
    suspend fun recipeFromText(input: String): RecipeDraft {
        check(cfg().apiKey.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val src = input.trim().take(14_000)
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.2)
            put("max_tokens", 700)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        NutritionPrompts.RECIPE_SYSTEM
                    )
                })
                add(buildJsonObject { put("role", "user"); put("content", src) })
            })
        }
        val j = firstJsonObject(completion(payload, TIMEOUT_CHAT_MS)) ?: error("The AI returned no recipe")
        fun i(vararg keys: String): Int {
            for (k in keys) j[k]?.dbl()?.let { return it.roundToInt() }
            return 0
        }
        val name = j["name"].str()?.trim()?.takeIf { it.isNotBlank() } ?: error("The AI returned no recipe name")
        val protein = i("protein", "protein_g", "proteins").coerceIn(0, 300)
        val carbs = i("carbs", "carbohydrates", "carbohydrate", "carbs_g").coerceIn(0, 500)
        val fat = i("fat", "fat_g", "fats").coerceIn(0, 300)
        return RecipeDraft(
            name = name.take(60),
            servings = i("servings", "servings_count", "portionen").coerceIn(1, 50).takeIf { it > 0 } ?: 1,
            kcal = NutritionEstimate.fixKcal(i("kcal", "calories", "energy_kcal").coerceIn(0, 5000), protein, carbs, fat).coerceIn(0, 5000),
            protein = protein,
            carbs = carbs,
            fat = fat,
            fiber = i("fiber", "fibre", "fiber_g").coerceIn(0, 100)
        )
    }

    /** Small test request to check the key, endpoint and model from the settings. */
    suspend fun testConnection(): String {
        check(cfg().apiKey.isNotBlank()) { "AI_API_KEY is not set" }
        val payload = buildJsonObject {
            put("model", cfg().model)
            put("temperature", 0.0)
            put("max_tokens", 16)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "user"); put("content", "Reply with the single word OK.") })
            })
        }
        return completion(payload, TIMEOUT_QUICK_MS).trim().take(60)
    }

    /** Reports and briefings are read-only: complete and unfinished tags are stripped and never executed. */
    internal fun sanitizeReport(s: String): String {
        val complete = Regex("<[a-zA-Z_][\\w-]*>.*?</[a-zA-Z_][\\w-]*(?:\\s[^>]*)?>", RegexOption.DOT_MATCHES_ALL)
        return stripTags(s.replace(complete, "")).trim()
    }
}
