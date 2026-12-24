package com.example.healthcoach.data

import kotlinx.serialization.json.*
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Personal one-phrase food shortcut, e.g. "my shake" -> oats + milk with the usual portion.
 * Saved in the encrypted token store and logged locally without an AI call.
 */
data class FoodShortcut(
    val id: Long = 0,
    val phrase: String,
    val name: String,
    val kcal: Int = 0,
    val protein: Int = 0,
    val carbs: Int = 0,
    val fat: Int = 0,
    val fiber: Int = 0,
    val sugar: Int = 0,
    val sodium: Int = 0,
    val grams: Int = 0,
    val meal: String = "snack"
)

object FoodShortcuts {
    const val KEY = "food_shortcuts"
    const val MAX = 20

    /** Lower-case, single spaces, no trailing punctuation: "  My   Shake! " -> "my shake". */
    fun normalizePhrase(input: String): String =
        input.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trimEnd('?', '!', '.').trim()

    /** Loads shortcuts; corrupt or partial JSON is skipped instead of crashing. */
    fun load(tokens: Tokens): List<FoodShortcut> = runCatching {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        Json.parseToJsonElement(raw).jsonArray.mapNotNull { e -> runCatching { fromJson(e.jsonObject) }.getOrNull() }
            .filter { it.phrase.isNotBlank() && it.name.isNotBlank() }
            .take(MAX)
    }.getOrDefault(emptyList())

    /** Saves shortcuts with stable ids, unique normalized phrases, clean ranges and the cap of [MAX]. */
    fun save(tokens: Tokens, items: List<FoodShortcut>) {
        var nextId = (items.maxOfOrNull { it.id } ?: 0L).coerceAtLeast(0L) + 1L
        val seen = HashSet<String>()
        val clean = ArrayList<FoodShortcut>()
        for (raw in items) {
            val phrase = normalizePhrase(raw.phrase).take(40)
            val name = raw.name.trim().replace(Regex("\\s+"), " ").take(80)
            if (phrase.isBlank() || name.isBlank() || !seen.add(phrase)) continue
            val id = if (raw.id > 0L) raw.id else nextId++
            clean += raw.copy(
                id = id, phrase = phrase, name = name,
                kcal = raw.kcal.coerceIn(0, 10000), protein = raw.protein.coerceIn(0, 1000),
                carbs = raw.carbs.coerceIn(0, 2000), fat = raw.fat.coerceIn(0, 1000),
                fiber = raw.fiber.coerceIn(0, 1000), sugar = raw.sugar.coerceIn(0, 1000),
                sodium = raw.sodium.coerceIn(0, 30000), grams = raw.grams.coerceIn(0, 5000),
                meal = normalizeMeal(raw.meal) ?: "snack"
            )
            if (clean.size >= MAX) break
        }
        tokens.put(KEY, buildJsonArray {
            clean.forEach { add(toJson(it)) }
        }.toString())
    }

    /** Adds or replaces the shortcut with the same normalized phrase; a new entry at the cap drops the oldest. */
    fun upsert(tokens: Tokens, shortcut: FoodShortcut): List<FoodShortcut> {
        val phrase = normalizePhrase(shortcut.phrase)
        val current = load(tokens)
        val existing = current.firstOrNull { it.phrase == phrase }
        val kept = current.filterNot { it.phrase == phrase }
        val room = if (existing == null && kept.size >= MAX) kept.drop(kept.size - MAX + 1) else kept
        save(tokens, room + shortcut.copy(id = existing?.id ?: 0L))
        return load(tokens)
    }

    fun remove(tokens: Tokens, id: Long): List<FoodShortcut> {
        save(tokens, load(tokens).filterNot { it.id == id })
        return load(tokens)
    }

    /** Exact normalized phrase match (case, repeated spaces and trailing punctuation ignored). */
    fun find(shortcuts: List<FoodShortcut>, input: String): FoodShortcut? {
        val key = normalizePhrase(input)
        if (key.isBlank()) return null
        return shortcuts.firstOrNull { normalizePhrase(it.phrase) == key }
    }

    private fun JsonObject.s(k: String): String = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
    private fun JsonObject.i(k: String): Int = (this[k]?.jsonPrimitive?.doubleOrNull ?: 0.0).roundToInt()
    private fun JsonObject.l(k: String): Long = this[k]?.jsonPrimitive?.longOrNull ?: 0L

    private fun toJson(s: FoodShortcut) = buildJsonObject {
        put("id", s.id); put("phrase", s.phrase); put("name", s.name)
        put("kcal", s.kcal); put("protein", s.protein); put("carbs", s.carbs); put("fat", s.fat)
        put("fiber", s.fiber); put("sugar", s.sugar); put("sodium", s.sodium); put("grams", s.grams)
        put("meal", s.meal)
    }

    private fun fromJson(o: JsonObject) = FoodShortcut(
        id = o.l("id"), phrase = o.s("phrase"), name = o.s("name"), kcal = o.i("kcal"),
        protein = o.i("protein"), carbs = o.i("carbs"), fat = o.i("fat"), fiber = o.i("fiber"),
        sugar = o.i("sugar"), sodium = o.i("sodium"), grams = o.i("grams"), meal = o.s("meal")
    )
}
