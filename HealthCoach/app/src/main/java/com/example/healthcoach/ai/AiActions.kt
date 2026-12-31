package com.example.healthcoach.ai

import com.example.healthcoach.data.NutritionEstimate
import com.example.healthcoach.data.NutritionReview
import com.example.healthcoach.data.Per100Estimate
import com.example.healthcoach.data.Workout
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** Pure helpers for the data actions the AI can trigger with tags. */
object AiActions {
    private val iso = DateTimeFormatter.ISO_LOCAL_DATE
    private val german = DateTimeFormatter.ofPattern("d.M.uuuu")

    /** Parses the "date" field without clamping. Returns null when it is blank or unreadable. */
    fun parseDate(raw: String?, today: LocalDate): LocalDate? {
        val s = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (s.isEmpty()) return null
        return when (s) {
            "today", "heute" -> today
            "yesterday", "gestern" -> today.minusDays(1)
            "day before yesterday", "vorgestern" -> today.minusDays(2)
            "tomorrow", "morgen" -> today.plusDays(1)
            "day after tomorrow", "übermorgen", "uebermorgen" -> today.plusDays(2)
            else -> runCatching { LocalDate.parse(s, iso) }.getOrNull()
                ?: runCatching { LocalDate.parse(s, german) }.getOrNull()
                ?: runCatching { LocalDate.parse(s.trimEnd('.') + "." + today.year, german) }.getOrNull()
        }
    }

    /**
     * Resolves the optional "date" field of an AI action.
     * Accepts ISO (2026-12-19), German (19.12.2026), "today"/"heute", "yesterday"/"gestern",
     * "tomorrow"/"morgen" and "day after tomorrow"/"übermorgen".
     * Blank or unreadable values fall back to [default]. Dates in the future fall back to [today]
     * unless [maxFutureDays] allows them (planned food: up to 30 days ahead).
     */
    fun resolveDate(raw: String?, today: LocalDate, default: LocalDate = today, maxFutureDays: Int = 0): LocalDate {
        val parsed = parseDate(raw, today) ?: return default
        if (parsed.isAfter(today)) {
            val lastAllowed = today.plusDays(maxFutureDays.coerceAtLeast(0).toLong())
            return if (maxFutureDays > 0 && !parsed.isAfter(lastAllowed)) parsed else today
        }
        return parsed
    }

    /** Lower-case word tokens of a workout name for fuzzy duplicate checks. */
    fun workoutTokens(name: String): Set<String> =
        name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\u00e4\u00f6\u00fc\u00df]+"), " ").trim()
            .split(' ').filter { it.length >= 3 }.toSet()

    /** True when two workout names look like the same session (equal, containment or a shared word). */
    fun similarWorkoutName(a: String, b: String): Boolean {
        val na = a.lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")
        val nb = b.lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")
        if (na.isBlank() || nb.isBlank()) return false
        if (na == nb || na.contains(nb) || nb.contains(na)) return true
        val ta = workoutTokens(a)
        val tb = workoutTokens(b)
        return ta.isNotEmpty() && tb.isNotEmpty() && ta.any { it in tb }
    }

    /**
     * Finds an existing workout that would be duplicated by a new one: start time within ±[windowMs]
     * (default 15 min) and a similar name. Covers manual, Health Connect, CSV and LiftOff workouts alike.
     */
    fun findSimilarWorkout(
        existing: List<Workout>, date: String, startTs: Long, name: String, windowMs: Long = 15 * 60_000L
    ): Workout? = existing
        .filter { kotlin.math.abs(it.startTs - startTs) < windowMs }
        .filter { similarWorkoutName(it.name, name) }
        .minByOrNull { kotlin.math.abs(it.startTs - startTs) }

    private fun normalizeText(s: String): String =
        s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    /**
     * Finds an existing workout that a new AI workout log would duplicate: same day, similar name and
     * (start within ±[windowMs] OR same duration OR same non-blank description). Covers manual, Health
     * Connect, CSV and LiftOff rows, also when the same session is reported hours later.
     */
    fun findDuplicateWorkout(
        existing: List<Workout>, date: String, startTs: Long, name: String, durationMin: Int, description: String,
        windowMs: Long = 15 * 60_000L
    ): Workout? {
        val desc = normalizeText(description)
        return existing
            .filter { it.date == date }
            .filter { similarWorkoutName(it.name, name) }
            .filter {
                kotlin.math.abs(it.startTs - startTs) < windowMs ||
                    (durationMin > 0 && it.durationMin == durationMin) ||
                    (desc.isNotBlank() && normalizeText(it.description) == desc)
            }
            .minByOrNull { kotlin.math.abs(it.startTs - startTs) }
    }

    /**
     * Stable id of an AI-logged workout, derived from its content (SHA-256). The same tag yields the
     * same id, so a repeated log can never insert a second row; [bump] resolves rare real collisions.
     * Positive large ids (>= 2^42) never clash with Room auto-ids or negative Health Connect ids.
     */
    fun workoutId(date: String, name: String, durationMin: Int, description: String, bump: Int = 0): Long {
        val key = "$date|${normalizeText(name)}|$durationMin|${normalizeText(description)}|$bump"
        val d = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        var v = 0L
        for (i in 0 until 5) v = (v shl 8) or (d[i].toLong() and 0xFF)
        return (1L shl 42) + v
    }

    private fun JsonElement?.number(): Double? {
        val p = this as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.trim()?.replace(',', '.')?.toDoubleOrNull()
    }

    private fun JsonObject.num(vararg keys: String): Double? {
        for (k in keys) this[k].number()?.let { return it }
        return null
    }

    private fun JsonObject.declaredPer100(): Per100Estimate? {
        val k = num("kcal100", "kcal_100", "kcal_100g", "kcal100g", "kcalPer100", "kcal_per_100g", "calories100", "energy100")
        val p = num("protein100", "protein_100", "protein_100g", "protein100g", "proteinPer100", "protein_per_100g")
        val c = num("carbs100", "carbs_100", "carbs_100g", "carbs100g", "carbsPer100", "carbs_per_100g", "carbohydrates100")
        val f = num("fat100", "fat_100", "fat_100g", "fat100g", "fatPer100", "fat_per_100g")
        val fib = num("fiber100", "fibre100", "fiber_100", "fiber_100g", "fiber100g", "fiberPer100")
        val sug = num("sugar100", "sugar_100", "sugar_100g", "sugar100g", "sugarPer100")
        val sod = num("sodium100", "sodium_100", "sodium_100g", "sodium100g", "sodiumPer100", "sodium_mg100")
        if (k == null && p == null && c == null && f == null && fib == null && sug == null && sod == null) return null
        return NutritionEstimate.sanitizePer100(
            k ?: 0.0, p ?: 0.0, c ?: 0.0, f ?: 0.0, fib ?: 0.0, sug ?: 0.0, sod ?: 0.0
        )
    }

    /**
     * Nutrition estimate of an AI food tag: per-100 g fields (kcal100, protein100, carbs100, fat100) are
     * preferred and checked; older portion fields (estKcal, estProtein, ...) are converted with [grams].
     */
    fun estimateFromTag(j: JsonObject, grams: Int): Per100Estimate? {
        val portion = NutritionEstimate.fromPortion(
            grams,
            j.num("estKcal", "kcal", "calories") ?: 0.0,
            j.num("estProtein", "protein", "proteins") ?: 0.0,
            j.num("estCarbs", "carbs", "carbohydrates", "carbohydrate") ?: 0.0,
            j.num("estFat", "fat", "fats") ?: 0.0,
            j.num("estFiber", "fiber", "fibre") ?: 0.0,
            j.num("estSugar", "sugar") ?: 0.0,
            j.num("estSodium", "sodium") ?: 0.0
        )
        return NutritionEstimate.combine(j.declaredPer100(), portion)
    }

    /**
     * Scales ingredient grams so they add up to a named dish total (e.g. "400 g Spaghetti Bolognese").
     * Every ingredient keeps at least 1 g; empty, zero or impossible input is returned unchanged.
     */
    fun scaleDishGrams(grams: List<Int>, total: Int): List<Int> {
        val sum = grams.sum()
        if (grams.isEmpty() || total !in 1..5000 || sum <= 0 || total < grams.size || sum == total) return grams
        val out = grams.map { (it.toDouble() * total / sum).roundToInt().coerceAtLeast(1) }.toMutableList()
        var diff = total - out.sum()
        var guard = 0
        while (diff != 0 && guard++ < 10_000) {
            val i = out.indices.maxByOrNull { out[it] } ?: break
            if (diff > 0) {
                out[i]++
                diff--
            } else if (out[i] > 1) {
                out[i]--
                diff++
            } else break
        }
        return out
    }

    /**
     * Parses the answer of the dedicated estimator pass. Returns per-100 g values indexed by input id
     * (0-based); missing or unusable rows stay null so the caller keeps the previous estimate.
     */
    /** Reads the JSON item array of an AI answer (tolerates code fences/text around it) by id or position. */
    private fun parseItemObjects(raw: String, count: Int): List<JsonObject?> {
        val out = MutableList<JsonObject?>(count) { null }
        if (count <= 0) return out
        val text = raw.trim().removePrefix("```json").removePrefix("```JSON").removePrefix("```").removeSuffix("```").trim()
        val element = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: run {
            val starts = listOf(text.indexOf('{'), text.indexOf('[')).filter { it >= 0 }
            val ends = listOf(text.lastIndexOf('}'), text.lastIndexOf(']')).filter { it >= 0 }
            if (starts.isEmpty() || ends.isEmpty()) return out
            val s = starts.min()
            val e = ends.max()
            if (s >= e) return out
            runCatching { Json.parseToJsonElement(text.substring(s, e + 1)) }.getOrNull()
        } ?: return out
        val arr: JsonArray = when (element) {
            is JsonArray -> element
            is JsonObject -> listOf("items", "foods", "results", "data", "reviews")
                .firstNotNullOfOrNull { element[it] as? JsonArray } ?: return out
            else -> return out
        }
        val objs = arr.mapNotNull { it as? JsonObject }
        if (objs.isEmpty()) return out
        val byId = mutableMapOf<Int, JsonObject>()
        for (o in objs) {
            val id = o.num("id")?.roundToInt() ?: continue
            if (id in 0 until count) byId[id] = o
        }
        for (n in 0 until count) out[n] = byId[n] ?: if (byId.isEmpty()) objs.getOrNull(n) else null
        return out
    }

    fun parseEstimateResponse(raw: String, count: Int): List<Per100Estimate?> =
        parseItemObjects(raw, count).map { o ->
            if (o == null) return@map null
            val k = o.num("kcal100", "kcal_100", "kcal_100g", "kcalPer100", "kcal_per_100g", "kcal", "calories", "energy_kcal")
            val p = o.num("protein100", "protein_100", "protein_100g", "proteinPer100", "protein_per_100g", "protein") ?: 0.0
            val c = o.num("carbs100", "carbs_100", "carbs_100g", "carbsPer100", "carbs_per_100g", "carbs", "carbohydrates") ?: 0.0
            val f = o.num("fat100", "fat_100", "fat_100g", "fatPer100", "fat_per_100g", "fat") ?: 0.0
            val fib = o.num("fiber100", "fibre100", "fiber_100", "fiber100g", "fiberPer100", "fiber") ?: 0.0
            val sug = o.num("sugar100", "sugar_100", "sugar100g", "sugarPer100", "sugar") ?: 0.0
            val sod = o.num("sodium100", "sodium_100", "sodium100g", "sodiumPer100", "sodium", "sodium_mg") ?: 0.0
            if (k == null && p == 0.0 && c == 0.0 && f == 0.0 && fib == 0.0 && sug == 0.0 && sod == 0.0) return@map null
            NutritionEstimate.sanitizePer100(k ?: 0.0, p, c, f, fib, sug, sod)
        }

    /**
     * Parses the answer of the fast nutrition review. Returns one [NutritionReview] per input id
     * (0-based); missing or unusable rows stay null so the caller keeps the item unchanged.
     * Tolerates string booleans ("false") and corrected values nested in "fix"/"corrected" or at top level.
     */
    fun parseReviewResponse(raw: String, count: Int): List<NutritionReview?> =
        parseItemObjects(raw, count).map { o ->
            if (o == null) return@map null
            val okEl = o["ok"] ?: o["pass"] ?: o["plausible"]
            val okPrim = okEl as? JsonPrimitive
            val okText = okPrim?.contentOrNull?.trim()?.lowercase(Locale.ROOT)
            val ok: Boolean? = when {
                okPrim?.booleanOrNull != null -> okPrim.booleanOrNull
                okText in setOf("true", "yes", "ja", "ok", "1") -> true
                okText in setOf("false", "no", "nein", "0") -> false
                else -> null
            }
            val issue = listOf("issue", "reason", "note", "problem", "message", "hint", "comment")
                .firstNotNullOfOrNull { k ->
                    (o[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf {
                        it.isNotEmpty() && it.lowercase(Locale.ROOT) !in setOf("null", "none", "ok", "true", "false")
                    }
                }.orEmpty().take(120)
            val fixObj = listOf("fix", "corrected", "correction", "correct", "values")
                .firstNotNullOfOrNull { k -> o[k] as? JsonObject }
                ?: (o["fix"] as? JsonPrimitive)?.contentOrNull?.let { parseTagObject(it) }
            val src = fixObj ?: o
            val k = src.num("kcal100", "kcal_100", "kcal_100g", "kcalPer100", "kcal_per_100g", "kcal", "calories", "energy_kcal")
            val p = src.num("protein100", "protein_100", "protein_100g", "proteinPer100", "protein_per_100g", "protein") ?: 0.0
            val c = src.num("carbs100", "carbs_100", "carbs_100g", "carbsPer100", "carbs_per_100g", "carbs", "carbohydrates") ?: 0.0
            val f = src.num("fat100", "fat_100", "fat_100g", "fatPer100", "fat_per_100g", "fat") ?: 0.0
            val fib = src.num("fiber100", "fibre100", "fiber_100", "fiber100g", "fiberPer100", "fiber") ?: 0.0
            val sug = src.num("sugar100", "sugar_100", "sugar100g", "sugarPer100", "sugar") ?: 0.0
            val sod = src.num("sodium100", "sodium_100", "sodium100g", "sodiumPer100", "sodium", "sodium_mg") ?: 0.0
            val fix = if (k != null && k > 0.0) NutritionEstimate.sanitizePer100(k, p, c, f, fib, sug, sod) else null
            if (ok == null && issue.isBlank() && fix == null) return@map null
            NutritionReview(ok = ok ?: (issue.isBlank() && fix == null), issue = issue, fix = fix)
        }

    // ---- tolerant food tag reading (a cut-off or slightly invalid tag must not lose the card) ----

    /** End index of the bracket that opens at [start] (string-aware), or null when it is not closed. */
    private fun balancedEnd(s: String, start: Int): Int? {
        val open = s[start]
        val close = when (open) { '{' -> '}'; '[' -> ']'; else -> return null }
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until s.length) {
            val ch = s[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                open -> depth++
                close -> { depth--; if (depth == 0) return i }
            }
        }
        return null
    }

    /**
     * Reads the JSON value of an action tag body. Tolerates markdown code fences, text around the JSON
     * and trailing commas (models sometimes add them), so a nearly valid food tag still works.
     */
    fun parseTagJson(body: String): JsonElement? {
        val text = body.trim()
        if (text.isEmpty()) return null
        fun tryParse(s: String): JsonElement? = runCatching { Json.parseToJsonElement(s) }.getOrNull()
        tryParse(text)?.let { return it }
        val cleaned = text.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```\\s*$"), "").trim()
        tryParse(cleaned)?.let { return it }
        val start = cleaned.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val end = balancedEnd(cleaned, start) ?: cleaned.lastIndexOfAny(charArrayOf('}', ']')).takeIf { it > start }
        if (end == null || end <= start) return null
        val slice = cleaned.substring(start, end + 1)
        tryParse(slice)?.let { return it }
        return tryParse(slice.replace(Regex(",(\\s*[}\\]])"), "\$1"))
    }

    /** Parses the JSON object of an action tag; null when the tag body is unusable. */
    fun parseTagObject(body: String): JsonObject? = parseTagJson(body) as? JsonObject

    /**
     * Ingredient list of a dish tag. Accepts a JSON array (objects or plain text), one object, a JSON
     * string and the aliases "ingredients", "items", "components" and "foods".
     */
    fun foodIngredients(j: JsonObject): List<JsonObject> {
        val el = j["ingredients"] ?: j["items"] ?: j["components"] ?: j["foods"] ?: return emptyList()
        fun from(e: JsonElement): List<JsonObject> = when (e) {
            is JsonObject -> listOf(e)
            is JsonArray -> e.flatMap { from(it) }
            is JsonPrimitive -> {
                val s = e.contentOrNull?.trim().orEmpty()
                if (s.isEmpty()) emptyList()
                else if (s.startsWith("{") || s.startsWith("[")) {
                    val parsed = parseTagJson(s)
                    if (parsed != null && parsed !is JsonPrimitive) from(parsed)
                    else listOf(buildJsonObject { put("desc", s) })
                } else listOf(buildJsonObject { put("desc", s) })
            }
            else -> emptyList()
        }
        return from(el)
    }

    private val FOOD_TAG_OPEN = Regex("<(dish|item|log_dish)((?:\\s[^>]*)?)>", RegexOption.IGNORE_CASE)
    private val CLOSED_FOOD_TAG = Regex("<(dish|item|log_dish)>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
    private val LEGACY_FOOD_TAG = Regex("<food(\\s[^>]*)?>", RegexOption.IGNORE_CASE)

    /**
     * Rewrites food tags the strict action parser cannot use into canonical form: the tag name is
     * lower-cased, attributes on the opening tag are dropped and a missing closing tag is added when the
     * JSON body is complete (balanced braces). Uppercase `<DISH>` or `<item grams="150">` therefore still
     * open the confirmation card, and text after the JSON is kept. Unclosed or unreadable tags stay
     * untouched so the retry and warning logic still sees them.
     */
    fun normalizeFoodTags(raw: String): String {
        if (!FOOD_TAG_OPEN.containsMatchIn(raw)) return raw
        val sb = StringBuilder(raw.length + 32)
        var pos = 0
        while (pos < raw.length) {
            val m = FOOD_TAG_OPEN.find(raw, pos) ?: break
            sb.append(raw, pos, m.range.first)
            val tag = m.groupValues[1].lowercase(Locale.ROOT)
            val bodyStart = m.range.last + 1
            val rest = raw.substring(bodyStart)
            val jsonStart = rest.indexOfFirst { it == '{' || it == '[' }
            val jsonEnd = if (jsonStart >= 0) balancedEnd(rest, jsonStart) else null
            if (jsonEnd == null) {
                // Unclosed or unreadable: keep the original text so the caller can retry or warn.
                sb.append(m.value)
                pos = bodyStart
                continue
            }
            val afterBody = bodyStart + jsonEnd + 1
            val close = Regex(
                "^\\s*(?:```[a-zA-Z]*\\s*)?(</" + Regex.escape(m.groupValues[1]) + "\\s*>)",
                RegexOption.IGNORE_CASE
            ).find(raw.substring(afterBody))
            if (close != null) {
                val closeStart = afterBody + close.range.first + close.value.lastIndexOf("</")
                sb.append('<').append(tag).append('>').append(raw, bodyStart, closeStart).append("</").append(tag).append('>')
                pos = afterBody + close.range.last + 1
            } else {
                sb.append('<').append(tag).append('>').append(raw, bodyStart, afterBody).append("</").append(tag).append('>')
                pos = afterBody
            }
        }
        sb.append(raw, pos.coerceAtMost(raw.length), raw.length)
        return sb.toString()
    }

    /**
     * True when [raw] contains a food tag that the card cannot use: the legacy `<food>` tag, an unclosed
     * `<dish>`/`<item>`/`<log_dish>` (cut-off reply) or a closed tag whose JSON cannot be read.
     * Tags that [normalizeFoodTags] can repair (case, attributes, missing closing tag) do not need a retry.
     */
    fun foodTagNeedsRetry(raw: String): Boolean {
        if (LEGACY_FOOD_TAG.containsMatchIn(raw)) return true
        val normalized = normalizeFoodTags(raw)
        for (m in CLOSED_FOOD_TAG.findAll(normalized)) if (parseTagObject(m.groupValues[2]) == null) return true
        return FOOD_TAG_OPEN.containsMatchIn(CLOSED_FOOD_TAG.replace(normalized, ""))
    }

    /** True when [raw] contains any food tag syntax at all (including the legacy `<food>` tag). */
    fun hasFoodTag(raw: String): Boolean = LEGACY_FOOD_TAG.containsMatchIn(raw) || FOOD_TAG_OPEN.containsMatchIn(raw)

    /**
     * True when [raw] still contains a broken or unclosed `<dish>`/`<item>`/`<log_dish>` tag that could
     * not be repaired. The legacy `<food>` tag is excluded because it has its own note. Used for the
     * visible warning when a retry still did not produce a usable food tag.
     */
    fun hasUnreadableFoodTag(raw: String): Boolean {
        val normalized = normalizeFoodTags(raw)
        for (m in CLOSED_FOOD_TAG.findAll(normalized)) if (parseTagObject(m.groupValues[2]) == null) return true
        return FOOD_TAG_OPEN.containsMatchIn(CLOSED_FOOD_TAG.replace(normalized, ""))
    }

    private fun stripAnyTags(raw: String): String =
        raw.replace(Regex("<[a-zA-Z_][\\w-]*(?:\\s[^>]*)?>.*?(</[a-zA-Z_][\\w-]*\\s*>|$)", RegexOption.DOT_MATCHES_ALL), " ")

    /**
     * True when a reply text says that food or drink was logged (German or English). Combined with a
     * food-log user request: if no food tag came with it, the confirmation card must not be lost.
     */
    fun claimsLoggedFood(replyText: String): Boolean {
        val t = replyText.lowercase(Locale.ROOT)
        if (t.isBlank()) return false
        val deVerb = Regex("\\b(geloggt|eingetragen|erfasst|notiert|verbucht|gebucht|aufgeschrieben|hinzugef(?:ü|ue)gt)\\b")
        val enVerb = Regex("\\b(logged|tracked|recorded|entered|added|saved)\\b")
        val foodObject = Regex(
            "\\b(essen|mahlzeit|fr(?:ü|ue)hst(?:ü|ue)ck|mittag|abendessen|abend|snack|tagebuch|kalorien|kcal|protein|" +
                "kohlenhydrate|fett|n(?:ä|ae)hrwerte|portion|nahrung|lebensmittel|getr(?:ä|ae)nk|wasser|food|meal|" +
                "breakfast|lunch|dinner|diary|calories|macros?|nutrition|item|items|drink|apfel|banane|brot|" +
                "k(?:ä|ae)se|joghurt|quark|reis|nudeln|fleisch|fisch|ei|milch|kaffee|tee|saft|bier|wein|pizza|burger|" +
                "salat|obst|gem(?:ü|ue)se|apple|banana|bread|cheese|yogurt|rice|pasta|meat|egg|coffee|juice|water|"
                + "beer|wine|salad)\\b"
        )
        val de = deVerb.containsMatchIn(t) &&
            (foodObject.containsMatchIn(t) || Regex("\\b(habe|hab)\\b.{0,30}\\b(es|das|dies|ihn|sie)\\b").containsMatchIn(t))
        val en = enVerb.containsMatchIn(t) &&
            (foodObject.containsMatchIn(t) || Regex("\\b(it|that|this)\\b").containsMatchIn(t))
        return de || en
    }

    /** True when the user message reads like a food or drink log (not a question or another topic). */
    fun looksLikeFoodLogRequest(userText: String): Boolean {
        val t = userText.lowercase(Locale.ROOT)
        if (t.isBlank()) return false
        return Regex(
            "\\b(gegessen|getrunken|esse|trinke|trinken|essen|hatte|habe|hab|aß|ass|trank|gefr(?:ü|ue)hst(?:ü|ue)ckt|" +
                "fr(?:ü|ue)hst(?:ü|ue)ck|mittag|abendessen|snack|mahlzeit|portion|gramm|ml|kcal|kalorien|eiwei(?:ß|ss)|" +
                "protein|kohlenhydrate|fett|nahrung|n(?:ä|ae)hrwerte|lebensmittel|apfel|banane|brot|k(?:ä|ae)se|joghurt|" +
                "quark|reis|nudeln|fleisch|fisch|ei|milch|kaffee|tee|saft|wasser|bier|wein|pizza|burger|salat|obst|" +
                "gem(?:ü|ue)se|ate|eaten|eat|drink|drank|had|have|breakfast|lunch|dinner|meal|grams?|calories|carbs?|fat|" +
                "food|apple|banana|bread|cheese|yogurt|rice|pasta|meat|egg|coffee|juice|water|beer|wine|salad)\\b"
        ).containsMatchIn(t)
    }

    /** True when the reply claims logged food but has no food tag at all (the card would be lost). */
    fun missingFoodTagNeedsRetry(raw: String, userText: String): Boolean {
        if (hasFoodTag(raw)) return false
        if (!looksLikeFoodLogRequest(userText)) return false
        return claimsLoggedFood(stripAnyTags(raw))
    }

    /** Instruction for the corrective retry when a food tag was cut off or unreadable. */
    const val FOOD_TAG_RETRY_PROMPT: String =
        "Your previous reply was cut off or contained an incomplete or invalid food tag. " +
            "Write the reply again in the same language and keep the text short. " +
            "Every food must end with a complete, valid JSON tag: <dish>...</dish> for a composed meal or " +
            "<item>...</item> for one product. Use these exact lowercase tag names, never <food>, and close every " +
            "tag with </dish> or </item>. Do not mention this instruction."

    /** Instruction for the retry when the reply claimed logged food but contained no food tag. */
    const val MISSING_FOOD_TAG_RETRY_PROMPT: String =
        "Your previous reply said that food or drink was logged, but it contained no food tag, so nothing was saved. " +
            "Write the reply again in the same language and keep the text short. Add a complete, valid JSON tag for every " +
            "food or drink: <dish>...</dish> for a composed meal or <item>...</item> for one product, with desc, grams, " +
            "kcal100, protein100, carbs100, fat100. Use these exact lowercase tag names, never <food>, and close every " +
            "tag with </dish> or </item>. Do not mention this instruction."

    /** Instruction for the one corrective retry when an answer was cut off by the output limit. */
    const val TRUNCATED_RETRY_PROMPT: String =
        "Your previous reply was cut off. Write the complete answer again in the same language and keep it " +
            "short. Close every tag and do not mention this instruction."
}

/** Attachment prefix stored in the first line of a chat message: "📎 file.pdf" (+ optional caption on line 2). */
object Attachments {
    const val PREFIX = "\uD83D\uDCCE "

    fun prefix(name: String): String = PREFIX + name

    /** All file names attached at the top of a message (one prefixed line per attached file). */
    fun names(content: String): List<String> =
        content.lineSequence().takeWhile { it.startsWith(PREFIX) }
            .mapNotNull { it.removePrefix(PREFIX).trim().takeIf { n -> n.isNotEmpty() } }.toList()

    /** File name from the first attachment line of a message, or null when the message has no file prefix. */
    fun name(content: String): String? = names(content).firstOrNull()

    /** Message text without the leading "📎 file" lines. */
    fun caption(content: String): String {
        if (names(content).isEmpty()) return content
        return content.lineSequence().dropWhile { it.startsWith(PREFIX) }.joinToString("\n").trim()
    }

    fun build(name: String, caption: String): String = buildAll(listOf(name), caption)

    /** Message with several attached files: one "📎 name" line per file, then the caption. */
    fun buildAll(names: List<String>, caption: String): String {
        val head = names.filter { it.isNotBlank() }.joinToString("\n") { prefix(it.trim()) }
        return when {
            head.isEmpty() -> caption.trim()
            caption.isBlank() -> head
            else -> head + "\n" + caption.trim()
        }
    }
}
