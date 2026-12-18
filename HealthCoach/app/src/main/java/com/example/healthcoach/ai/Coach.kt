package com.example.healthcoach.ai

import android.content.Context
import com.example.healthcoach.BuildConfig
import com.example.healthcoach.R
import com.example.healthcoach.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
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
 * No message cap is enforced in the app; usage is limited only by your provider plan.
 * The model changes app data through tags at the end of its reply (food add/edit/delete, targets).
 * All data changes go through [Repo] (Health Connect export + widget refresh).
 */
class Coach(private val ctx: Context) {
    private val dao = AppDb.get(ctx).dao()
    private val tokens = Tokens(ctx)

    private fun tag(name: String) = Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
    private val addTag = tag("food")
    private val editTag = tag("edit_food")
    private val delTag = tag("delete_food")
    private val targetTag = tag("set_targets")
    private val waterTag = tag("water")
    private val workoutTag = tag("workout")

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
            "You are a personal fitness, recovery and nutrition coach inside the user's health dashboard app."
    }

    suspend fun buildSystemPrompt(
        context: String, meal: String?, actions: Boolean = true, style: String = "", memory: String? = null
    ): String {
        val today = LocalDate.now()
        val now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        val daily = dao.dailySince(today.minusDays(13).toString())
        val body = dao.bodySince(System.currentTimeMillis() - 45L * 86400_000)
        // Token optimisation: one short line per workout for 7 days, full details only for the last 3 days.
        val workouts = dao.workoutsSince(today.minusDays(7).toString())
        val detailFrom = today.minusDays(2).toString()
        val food = dao.foodSince(today.minusDays(6).toString())
        val water = dao.waterSince(today.minusDays(6).toString()).groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amountMl } }
        val todayFood = food.filter { it.date == today.toString() }
        val profile = tokens.str("profile")?.ifBlank { null } ?: "not provided (ask once if relevant)"
        val tk = tokens.long("t_kcal"); val tp = tokens.long("t_protein")
        val tc = tokens.long("t_carbs"); val tf = tokens.long("t_fat")

        val eaten = todayFood.sumOf { it.kcal }
        val eatenP = todayFood.sumOf { it.protein }
        val eatenC = todayFood.sumOf { it.carbs }
        val eatenF = todayFood.sumOf { it.fat }
        val eatenFib = todayFood.sumOf { it.fiber }
        val waterGoal = tokens.long("water_goal").toInt().takeIf { it in 500..10000 } ?: 3000
        val waterToday = water[today.toString()] ?: 0
        val todayLine = "TODAY SO FAR: $eaten kcal, P $eatenP C $eatenC F $eatenF fiber ${eatenFib}g, water $waterToday/$waterGoal ml" +
            if (tk > 0) "; REMAINING: ${tk - eaten} kcal, P ${tp - eatenP} C ${tc - eatenC} F ${tf - eatenF}" else ""
        val mealRule = if (meal != null)
            "MEAL OVERRIDE: the user selected \"${mealLabel(ctx, meal)}\" in the app. Log every food from this message to meal \"$meal\"."
        else
            "MEAL: use the meal the user names; otherwise infer it from the time of day (breakfast until 10:30, lunch until 15:00, dinner until 21:00, otherwise snack)."

        val styleRule = when (style) {
            "short" -> "STYLE: SHORT. Answer in at most 4 short lines. No preamble, no repetition of the question, only the key advice and numbers."
            "detailed" -> "STYLE: DETAILED. Give a structured answer: short labelled sections, \u2022 bullets and numbered steps, with the reasoning and the relevant numbers from the data. Still plain text."
            else -> ""
        }
        val actionsBlock = if (actions) """
ACTIONS - you can change the user's app data by appending tags on their own lines at the very END of your reply. Never explain or show the tag syntax to the user; describe the change in plain words instead.
1) Add food the user ATE (estimate calories/macros, state assumptions briefly):
   <food>{"desc":"short name","meal":"breakfast|lunch|dinner|snack","kcal":0,"protein":0,"carbs":0,"fat":0,"fiber":0}</food>
2) Edit an existing food entry (use its #id from the FOOD LOG; include only fields that change):
   <edit_food>{"id":12,"desc":"...","meal":"lunch","kcal":0,"protein":0,"carbs":0,"fat":0,"fiber":0}</edit_food>
3) Delete a food entry the user wants removed:
   <delete_food>{"id":12}</delete_food>
4) Set daily targets (include only fields that change):
   <set_targets>{"kcal":2600,"protein":160,"carbs":280,"fat":80}</set_targets>
5) Log water the user drank (ml, 1-2000):
   <water>{"ml":250}</water>
6) Log a workout the user reports doing:
   <workout>{"name":"Push day","date":"YYYY-MM-DD","durationMin":45,"kcal":0,"description":"Bench Press: 80x8, 80x8; RPE 8"}</workout>
$mealRule
Rules: only use tags when the user clearly asks or reports eating something; never for hypotheticals or questions. All values are integers (kcal / grams). Several tags in one reply are fine. If an id is unclear, ask instead of guessing.
""".trimIndent() else "No data-changing actions exist in this reply: never output <food>, <edit_food>, <delete_food> or <set_targets> tags."
        val sb = StringBuilder()
        sb.append("""
${persona(context)}
${if (!memory.isNullOrBlank()) "EARLIER CONVERSATION MEMORY (compact summary of older messages in this thread):\n$memory\n" else ""}
Today is $today, the time is $now. Use the user's real data below; cite specific numbers. Be concise and practical (phone screen).
FORMAT: plain text only. No markdown symbols (no **, #, backticks). Use short lines and "•" bullets.
$styleRule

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

USER PROFILE / GOALS: $profile
DAILY TARGETS: ${if (tk > 0) "$tk kcal, P ${tp}g, C ${tc}g, F ${tf}g" else "not set"}
$todayLine

DAILY METRICS (Pixel Watch via Health Connect; sleep is for the night ending that date):
""".trimIndent()).append('\n')
        daily.forEach {
            sb.append("${it.date}: sleep ${hm(it.sleepMin)} (deep ${it.deepMin}m, REM ${it.remMin}m, light ${it.lightMin}m, awake ${it.awakeMin}m), ")
                .append("steps ${it.steps}, kcal burned ${it.kcalBurned.roundToInt()}, HR avg ${it.avgHr} min ${it.minHr} max ${it.maxHr}\n")
        }
        sb.append("\nBODY (scale via Health Connect, oldest first):\n")
        body.forEach {
            val d = Instant.ofEpochMilli(it.ts).atZone(ZoneId.systemDefault()).toLocalDate()
            sb.append("$d: weight ${it.weightKg?.let { v -> "%.1f".format(v) } ?: "-"} kg, ")
                .append("fat ${it.fatPct?.let { v -> "%.1f".format(v) } ?: "-"} %\n")
        }
        sb.append("\nWORKOUTS (watch, imported CSV, manual; last 7 days; details only for last 3 days):\n")
        workouts.forEach {
            sb.append("${it.date}: ${it.type} \"${it.name}\" ${it.durationMin} min, ${it.kcal.roundToInt()} kcal")
            if (it.avgHr > 0) sb.append(", avgHR ${it.avgHr.roundToInt()}")
            if (it.date >= detailFrom && it.description.isNotBlank())
                sb.append("\n  details: ${it.description.take(400).replace("\n", " / ")}")
            sb.append('\n')
        }
        sb.append("\nFOOD LOG (editable; #id is what you reference in edit/delete):\n")
        food.groupBy { it.date }.forEach { (d, l) ->
            sb.append("$d total: ${l.sumOf { it.kcal }} kcal, P ${l.sumOf { it.protein }} C ${l.sumOf { it.carbs }} F ${l.sumOf { it.fat }}\n")
            l.forEach { sb.append("  #${it.id} [${it.meal}] ${it.text}: ${it.kcal} kcal, P${it.protein} C${it.carbs} F${it.fat} fiber${it.fiber}\n") }
        }
        sb.append("\nWATER (ml per day, goal $waterGoal):\n")
        water.toSortedMap().forEach { (d, ml) -> sb.append("$d: $ml\n") }
        return sb.toString()
    }

    private suspend fun completion(payload: JsonObject): String {
        if (!Net.isOnline(ctx)) throw UnknownHostException("offline")
        val req = Request.Builder().url(BuildConfig.AI_BASE_URL.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${BuildConfig.AI_API_KEY}")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val res = Http.json(req).jsonObject
        val choice = res["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: error("The AI returned no answer")
        val text = choice["message"]?.jsonObject?.get("content").str().orEmpty()
        if (text.isBlank()) error("The AI returned an empty answer (${choice["finish_reason"].str() ?: "no reason"}). Tap Retry.")
        return text
    }

    /** Executes action tags, returns the reply with tags stripped plus a confirmation list. */
    internal suspend fun applyActions(raw: String, userText: String, mealOverride: String?): String {
        var reply = raw
        val notes = mutableListOf<String>()
        fun obj(s: String) = runCatching { Json.parseToJsonElement(s).jsonObject }.getOrNull()
        fun JsonObject.i(k: String): Int? = this[k].dbl()?.roundToInt()

        for (m in addTag.findAll(raw)) {
            obj(m.groupValues[1])?.let { j ->
                val f = Food(
                    date = LocalDate.now().toString(), text = j["desc"].str() ?: userText.take(60),
                    kcal = j.i("kcal") ?: 0, protein = j.i("protein") ?: 0, carbs = j.i("carbs") ?: 0, fat = j.i("fat") ?: 0, fiber = j.i("fiber") ?: 0,
                    meal = mealOverride ?: normalizeMeal(j["meal"].str()) ?: suggestedMeal()
                )
                Repo.addFood(ctx, f); notes += ctx.getString(R.string.data_coach_logged_food, mealLabel(ctx, f.meal), f.text, f.kcal)
            }
            reply = reply.replace(m.value, "")
        }
        for (m in editTag.findAll(raw)) {
            val j = obj(m.groupValues[1])
            val old = j?.get("id").lng().takeIf { it != 0L }?.let { dao.foodById(it) }
            if (j != null && old != null) {
                val n = old.copy(
                    text = j["desc"].str() ?: old.text, kcal = j.i("kcal") ?: old.kcal,
                    protein = j.i("protein") ?: old.protein, carbs = j.i("carbs") ?: old.carbs, fat = j.i("fat") ?: old.fat,
                    fiber = j.i("fiber") ?: old.fiber,
                    meal = normalizeMeal(j["meal"].str()) ?: old.meal
                )
                Repo.updateFood(ctx, n); notes += ctx.getString(R.string.data_coach_updated_food, n.text, n.kcal, mealLabel(ctx, n.meal))
            } else notes += ctx.getString(R.string.data_coach_food_not_found_edit)
            reply = reply.replace(m.value, "")
        }
        for (m in delTag.findAll(raw)) {
            val id = obj(m.groupValues[1])?.get("id").lng()
            val old = if (id != 0L) dao.foodById(id) else null
            if (old != null) { Repo.deleteFood(ctx, old); notes += ctx.getString(R.string.data_coach_removed_food, old.text) }
            else notes += ctx.getString(R.string.data_coach_food_not_found_delete)
            reply = reply.replace(m.value, "")
        }
        for (m in targetTag.findAll(raw)) {
            obj(m.groupValues[1])?.let { j ->
                j.i("kcal")?.let { tokens.put("t_kcal", it.toLong()) }
                j.i("protein")?.let { tokens.put("t_protein", it.toLong()) }
                j.i("carbs")?.let { tokens.put("t_carbs", it.toLong()) }
                j.i("fat")?.let { tokens.put("t_fat", it.toLong()) }
                notes += ctx.getString(
                    R.string.data_coach_targets_updated,
                    tokens.long("t_kcal"), tokens.long("t_protein"), tokens.long("t_carbs"), tokens.long("t_fat")
                )
                Repo.refreshWidget(ctx)
            }
            reply = reply.replace(m.value, "")
        }
        for (m in waterTag.findAll(raw)) {
            val ml = obj(m.groupValues[1])?.get("ml")?.dbl()?.roundToInt()?.coerceIn(1, 2000) ?: 0
            if (ml > 0) {
                Repo.addWater(ctx, ml)
                notes += ctx.getString(R.string.data_coach_water_logged, ml)
            }
            reply = reply.replace(m.value, "")
        }
        for (m in workoutTag.findAll(raw)) {
            obj(m.groupValues[1])?.let { j ->
                val name = j["name"].str()?.takeIf { it.isNotBlank() } ?: "Workout"
                val zone = ZoneId.systemDefault()
                val date = runCatching { LocalDate.parse(j["date"].str().orEmpty()) }.getOrNull()
                    ?.takeIf { !it.isAfter(LocalDate.now()) } ?: LocalDate.now()
                val start = date.atTime(LocalTime.now().withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
                val w = Workout(
                    id = (1L shl 42) + start + (name.hashCode().toLong() and 0xFF),
                    date = date.toString(), startTs = start, name = name.take(80), type = j["type"].str() ?: "Workout",
                    durationMin = (j["durationMin"].dbl()?.roundToInt() ?: 0).coerceIn(0, 600),
                    distanceKm = 0.0, kcal = (j["kcal"].dbl() ?: 0.0).coerceIn(0.0, 5000.0), avgHr = 0.0,
                    description = (j["description"].str() ?: j["notes"].str() ?: "").take(2000), source = "manual"
                )
                dao.upsertWorkouts(listOf(w))
                notes += ctx.getString(R.string.data_coach_workout_logged, w.name) +
                    (if (w.durationMin > 0) ctx.getString(R.string.data_coach_workout_minutes, w.durationMin) else "")
            }
            reply = reply.replace(m.value, "")
        }
        reply = reply.trim()
        return if (notes.isEmpty()) reply else reply + "\n\n" + notes.joinToString("\n")
    }

    /** Friendly, actionable text for a failed AI call (HTTP 429, bad key, offline, ...). */
    fun friendly(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("AI_API_KEY") -> ctx.getString(R.string.data_ai_no_key)
            m.startsWith("HTTP 429") -> ctx.getString(R.string.data_ai_rate_limit)
            m.startsWith("HTTP 401") || m.startsWith("HTTP 403") -> ctx.getString(R.string.data_ai_bad_key)
            m.startsWith("HTTP 5") -> ctx.getString(R.string.data_ai_service_trouble)
            e is UnknownHostException || e is SocketTimeoutException || e is ConnectException ->
                ctx.getString(R.string.data_ai_no_connection)
            e is java.io.InterruptedIOException || m.contains("timeout", true) || m.contains("timed out", true) ->
                ctx.getString(R.string.data_ai_timeout)
            m.contains("empty answer", true) || m.contains("no answer", true) ->
                ctx.getString(R.string.data_ai_empty_answer)
            m.startsWith("HTTP 400") -> ctx.getString(R.string.data_ai_rejected, m.take(140))
            m.startsWith("HTTP 408") -> ctx.getString(R.string.data_ai_timed_out)
            else -> ctx.getString(R.string.data_ai_generic, m.take(160))
        }
    }

    /** Removes action tags (also an unfinished one at the end) so they never show up while streaming. */
    fun stripTags(s: String): String =
        s.replace(Regex("<(food|edit_food|delete_food|set_targets|water|workout)>.*?(</\\1>|$)", RegexOption.DOT_MATCHES_ALL), "").trimEnd()

    /** Compact local memory of older messages (no extra API call), used when a thread grows long. */
    private fun summarize(older: List<Chat>): String {
        val lines = older.takeLast(40).map { m ->
            val who = if (m.role == "user") "User" else "Coach"
            "$who: " + m.content.replace("\n", " ").trim().take(140)
        }
        val s = lines.joinToString("\n")
        return if (s.length > 1800) s.takeLast(1800) else s
    }

    /**
     * SSE streaming (OpenAI-compatible `stream: true`). [onDelta] receives the text so far.
     * Throws IOException when the endpoint does not stream, so the caller can fall back to [completion].
     */
    private suspend fun completionStream(payload: JsonObject, onDelta: (String) -> Unit): String {
        if (!Net.isOnline(ctx)) throw UnknownHostException("offline")
        val body = buildJsonObject { payload.forEach { (k, v) -> put(k, v) }; put("stream", true) }
        val req = Request.Builder().url(BuildConfig.AI_BASE_URL.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${BuildConfig.AI_API_KEY}")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val call = Http.client.newCall(req)
        return coroutineScope {
            // Cancels the blocking HTTP call as soon as the user taps Stop.
            val watcher = launch {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                runInterruptible(Dispatchers.IO) {
                    call.execute().use { r ->
                        if (!r.isSuccessful) throw IOException("HTTP ${r.code}: ${r.body?.string().orEmpty().take(300)}")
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
     * vision model); [onDelta] enables streaming with automatic fallback to a normal request.
     * Returns the reply, or null if an error bubble was stored.
     */
    suspend fun reply(threadId: Long, context: String, meal: String?, style: String, onDelta: ((String) -> Unit)? = null): String? {
        if (BuildConfig.AI_API_KEY.isBlank()) {
            storeError(threadId, context, ctx.getString(R.string.data_ai_no_key_short))
            return null
        }
        return try {
            val all = dao.recentChat(threadId, 80).reversed().filter { !it.content.startsWith("\u26A0\uFE0F") }
            val memoryKey = "thread_mem_$threadId"
            var memory = tokens.str(memoryKey)
            val history = if (all.size > 20) {
                // Older messages are folded into a compact memory so the model stays within context.
                memory = summarize(all.dropLast(14))
                tokens.put(memoryKey, memory)
                all.takeLast(14)
            } else all
            val last = history.lastOrNull()
            val image = if (last != null && last.role == "user") last.imagePath?.let { ImageUtil.fileBase64(it) } else null
            val payload = buildJsonObject {
                put("model", BuildConfig.AI_MODEL)
                put("temperature", 0.5)
                put("messages", buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt(context, meal, style = style, memory = memory)) })
                    history.forEach { m ->
                        if (m === last && image != null) {
                            val ask = when {
                                !m.content.startsWith("\uD83D\uDCF7") -> m.content
                                context == "nutrition" -> "What food is this? Estimate the calories and macros, then log it. If several foods are visible, log each one separately."
                                else -> "Look at this photo and tell me what is relevant for my health goals."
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
                        } else add(buildJsonObject {
                            put("role", m.role)
                            put("content", if (m.role == "user" && m.imagePath != null) m.content + " [photo attached earlier]" else m.content)
                        })
                    }
                })
            }
            val raw = if (onDelta == null) completion(payload) else try {
                completionStream(payload, onDelta)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive() // Stop pressed: do not fall back
                val msg = e.message.orEmpty()
                if (msg.startsWith("HTTP 401") || msg.startsWith("HTTP 403") || msg.startsWith("HTTP 429")) throw e
                completion(payload) // endpoint without SSE support
            }
            val text = applyActions(raw, last?.content.orEmpty(), meal)
            dao.addChat(Chat(role = "assistant", content = text, ts = System.currentTimeMillis(), context = context, threadId = threadId))
            text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storeError(threadId, context, friendly(e))
            null
        }
    }

    /** Adds a user message to the thread (optionally with a photo) and answers it. */
    suspend fun ask(
        text: String, context: String, threadId: Long, meal: String? = null, imagePath: String? = null,
        style: String = "short", onDelta: ((String) -> Unit)? = null
    ): String? {
        dao.addChat(Chat(role = "user", content = text, ts = System.currentTimeMillis(), context = context, threadId = threadId, imagePath = imagePath))
        return reply(threadId, context, meal, style, onDelta)
    }

    /** Short "daily briefing" for the Today tab. Not stored in any chat thread. */
    suspend fun briefing(): String {
        check(BuildConfig.AI_API_KEY.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val payload = buildJsonObject {
            put("model", BuildConfig.AI_MODEL)
            put("temperature", 0.5)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false)) })
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        "Give me my daily briefing in at most 80 words, plain text, exactly 3 short lines starting with " +
                            "\"Recovery:\", \"Training:\" and \"Nutrition:\". Base it on last night's sleep, heart rate, my recent " +
                            "workouts and what I have eaten so far today versus my targets. Do not use any action tags."
                    )
                })
            })
        }
        return sanitizeReport(completion(payload))
    }

    /** Structured monthly report over the last 30 days. Not stored in a chat thread; callers save it to reports. */
    suspend fun monthlyReport(): String {
        check(BuildConfig.AI_API_KEY.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val payload = buildJsonObject {
            put("model", BuildConfig.AI_MODEL)
            put("temperature", 0.4)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false)) })
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        "Write my monthly report for the last 30 days (today included). Plain text, these sections separated by a blank line: " +
                            "Overview, Sleep, Training, Nutrition & water, Trends, Goals for next month. Use real numbers from the data and " +
                            "compare with the previous period where data exists. Under \"Goals for next month\" list exactly 3 numbered, " +
                            "measurable actions. Say what data is missing instead of guessing. Do not use any action tags."
                    )
                })
            })
        }
        return sanitizeReport(completion(payload))
    }

    /** Structured report over the last 7 days (sleep, training, nutrition, water). Not stored in a chat thread. */
    suspend fun weeklyReport(): String {
        check(BuildConfig.AI_API_KEY.isNotBlank()) { "No AI_API_KEY set in local.properties" }
        val payload = buildJsonObject {
            put("model", BuildConfig.AI_MODEL)
            put("temperature", 0.4)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", buildSystemPrompt("general", null, actions = false)) })
                add(buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        "Write my weekly report for the last 7 days (today included). Plain text, these sections separated by a blank line: " +
                            "Overview, Sleep, Training, Nutrition & water, Achievements, Goals for next week. Use real numbers and compare " +
                            "with the previous week where data exists. Under \"Goals for next week\" list exactly 3 numbered, measurable " +
                            "actions. Say what data is missing instead of guessing. Do not use any action tags."
                    )
                })
            })
        }
        return sanitizeReport(completion(payload))
    }

    /** Reports and briefings are read-only: tags in the answer are stripped and never executed. */
    internal fun sanitizeReport(s: String): String =
        s.replace(Regex("<[a-z_]+>.*?</[a-z_]+>", RegexOption.DOT_MATCHES_ALL), "").trim()
}
