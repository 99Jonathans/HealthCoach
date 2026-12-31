package com.example.healthcoach.data

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One food candidate for the suggestion engine, based on a favorite, a recent entry or a history entry.
 * [grams] > 0 means the values belong to that weight (per-100 g scaling is possible).
 */
data class FoodOption(
    val name: String, val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
    val fiber: Double = 0.0, val sugar: Double = 0.0, val sodium: Double = 0.0, val grams: Int = 0,
    val favorite: Boolean = false, val usual: Boolean = false, val snackHistory: Boolean = false
)

/**
 * A ready-to-log suggestion. [grams] > 0 is a scaled weight; else [portions] (0.5, 1 or 2) describes
 * a portion of a food without a gram value.
 */
data class Suggestion(
    val name: String, val grams: Int, val portions: Double,
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
    val fiber: Double, val sugar: Double, val sodium: Double, val score: Double
)

/**
 * Builds the candidate list from favorites, recently logged eaten foods and the history (e.g. last 30 days).
 * Names are deduplicated (case-insensitive); recent entries win over favorites, favorites over history.
 * Planned entries are ignored.
 */
fun buildFoodOptions(
    favorites: List<CustomFood>, recent: List<Food>, history: List<Food>, diet: DietProfile = DietProfile()
): List<FoodOption> {
    val eaten = history.filter { !it.planned && it.kcal > 0.0 }
    val counts = eaten.groupingBy { foodKey(it.text) }.eachCount()
    val snackKeys = eaten.filter { (normalizeMeal(it.meal) ?: "snack") == "snack" }.map { foodKey(it.text) }.toSet()
    val favKeys = favorites.filter { it.kcal > 0.0 }.map { foodKey(it.name) }.toSet()
    val out = LinkedHashMap<String, FoodOption>()
    fun add(o: FoodOption) {
        // Allergies, dislikes and the diet type filter local suggestions (same rules as the AI prompt).
        if (o.kcal > 0.0 && o.name.isNotBlank() && !DietProfileStore.conflicts(o.name, diet)) out.putIfAbsent(foodKey(o.name), o)
    }
    recent.filter { !it.planned && it.kcal > 0.0 }.forEach { f ->
        val k = foodKey(f.text)
        add(
            FoodOption(
                name = f.text, kcal = f.kcal, protein = f.protein, carbs = f.carbs, fat = f.fat,
                fiber = f.fiber, sugar = f.sugar, sodium = f.sodium, grams = f.grams,
                favorite = k in favKeys, usual = (counts[k] ?: 0) >= 2, snackHistory = k in snackKeys
            )
        )
    }
    favorites.filter { it.kcal > 0.0 }.forEach { c ->
        val k = foodKey(c.name)
        add(
            FoodOption(
                name = c.name, kcal = c.kcal, protein = c.protein, carbs = c.carbs, fat = c.fat,
                fiber = c.fiber, favorite = true, usual = (counts[k] ?: 0) >= 2, snackHistory = k in snackKeys
            )
        )
    }
    eaten.groupBy { foodKey(it.text) }.entries.sortedByDescending { it.value.size }.forEach { (_, list) ->
        val f = list.last() // history is ordered by id, so the last entry is the newest
        val k = foodKey(f.text)
        add(
            FoodOption(
                name = f.text, kcal = f.kcal, protein = f.protein, carbs = f.carbs, fat = f.fat,
                fiber = f.fiber, sugar = f.sugar, sodium = f.sodium, grams = f.grams,
                favorite = k in favKeys, usual = list.size >= 2, snackHistory = k in snackKeys
            )
        )
    }
    return out.values.toList()
}

/**
 * Suggests foods that fit the remaining calories, protein and fiber. With [snackMode] foods that were
 * logged as snacks before get a bonus (evening snack). Returns the best [max] suggestions.
 */
fun suggestFoods(
    options: List<FoodOption>, remKcal: Double, remProtein: Double, remFiber: Double,
    snackMode: Boolean = false, max: Int = 3
): List<Suggestion> {
    if (remKcal < 80.0) return emptyList()
    val wantProtein = remProtein.coerceAtLeast(0.0)
    val wantFiber = remFiber.coerceAtLeast(0.0)
    return options.mapNotNull { fitOption(it, remKcal, wantProtein, wantFiber, snackMode) }
        .sortedByDescending { it.score }
        .take(max)
}

private fun fitOption(o: FoodOption, remKcal: Double, remProtein: Double, remFiber: Double, snackMode: Boolean): Suggestion? {
    if (o.kcal <= 0.0) return null
    val grams: Int
    val portions: Double
    val kcal: Double; val protein: Double; val carbs: Double; val fat: Double
    val fiber: Double; val sugar: Double; val sodium: Double
    if (o.grams > 0) {
        val kcalPer100 = o.kcal * 100.0 / o.grams
        if (kcalPer100 <= 0.0) return null
        var g = remKcal * 100.0 / kcalPer100
        if (remProtein > 0.0 && o.protein > 0.0) {
            val proteinG = remProtein * o.grams.toDouble() / o.protein
            if (proteinG < g) g = proteinG
        }
        g = g.coerceIn(10.0, 500.0)
        var gi = ((g / 5.0).roundToInt() * 5).coerceAtLeast(10)
        while (gi > 10 && o.kcal * gi / o.grams > remKcal * 1.10) gi -= 5
        grams = gi
        portions = 1.0
        val f = grams.toDouble() / o.grams
        fun s(v: Double) = (v * f).round1()
        kcal = s(o.kcal); protein = s(o.protein); carbs = s(o.carbs); fat = s(o.fat)
        fiber = s(o.fiber); sugar = s(o.sugar); sodium = s(o.sodium)
    } else {
        grams = 0
        val fitting = listOf(0.5, 1.0, 2.0).filter { o.kcal * it <= remKcal * 1.05 }
        portions = fitting.maxByOrNull { o.kcal * it } ?: 0.5
        if (o.kcal * portions > remKcal * 1.10) return null
        kcal = (o.kcal * portions).round1(); protein = (o.protein * portions).round1()
        carbs = (o.carbs * portions).round1(); fat = (o.fat * portions).round1()
        fiber = (o.fiber * portions).round1(); sugar = (o.sugar * portions).round1()
        sodium = (o.sodium * portions).round1()
    }
    if (kcal <= 0.0) return null
    val kcalFit = if (kcal <= remKcal) 0.55 + 0.45 * (kcal / remKcal) else 0.4 * (remKcal / kcal)
    val proteinFit = if (remProtein > 0.0) min(protein, remProtein) / remProtein else 0.0
    val fiberFit = if (remFiber > 0.0) min(fiber, remFiber) / remFiber else 0.0
    val bonus = (if (o.usual) 0.06 else 0.0) + (if (o.favorite) 0.04 else 0.0) +
        (if (snackMode && o.snackHistory) 0.08 else 0.0)
    val score = kcalFit * 0.45 + proteinFit * 0.38 + fiberFit * 0.12 + bonus
    // Suggestions keep one decimal place like the logged food values.
    return Suggestion(
        o.name, grams, portions, kcal.round1(), protein.round1(), carbs.round1(), fat.round1(),
        fiber.round1(), sugar.round1(), sodium.round1(), score
    )
}

private val COMBINING_MARKS = Regex("\\p{Mn}+")

/** Lower-case text without accents, with German umlauts spelled out so "müsli" finds "Muesli" and "müsli". */
fun foodSearchKey(s: String): String {
    val spelled = s.trim().lowercase(java.util.Locale.ROOT)
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    return java.text.Normalizer.normalize(spelled, java.text.Normalizer.Form.NFD).replace(COMBINING_MARKS, "")
}

/**
 * Relevance of a food name for an already normalized search key [queryKey]: 0 exact name, 1 name starts
 * with the query, 2 a word starts with it, 3 contains it elsewhere. Smaller is better.
 */
fun foodSearchRank(name: String, queryKey: String): Int {
    if (queryKey.isBlank()) return 0
    val k = foodSearchKey(name)
    return when {
        k == queryKey -> 0
        k.startsWith(queryKey) -> 1
        k.split(Regex("\\s+")).any { it.startsWith(queryKey) } -> 2
        k.contains(queryKey) -> 3
        else -> 4
    }
}

/**
 * Eaten foods from the history whose name contains [query] (accent/umlaut-insensitive), best name match
 * first (exact before prefix, word start and substring), then newest first; one row per food name.
 * Used by the food search to make the full local history searchable.
 */
fun historyFoodMatches(history: List<Food>, query: String, limit: Int = 8): List<Food> {
    val q = foodSearchKey(query)
    if (q.isBlank()) return emptyList()
    return history.asSequence()
        .filter { !it.planned && it.kcal > 0.0 && foodSearchKey(it.text).contains(q) }
        .sortedWith(compareBy<Food> { foodSearchRank(it.text, q) }.thenByDescending { it.date }.thenByDescending { it.id })
        .distinctBy { foodKey(it.text) }
        .take(limit)
        .toList()
}

/**
 * Foods the user usually logs for [meal]: eaten entries since [fromDate] (inclusive), most frequent first,
 * newest values per name. Used for time-of-day quick add suggestions and the widget "usual" button.
 */
fun habitFoods(
    food: List<Food>, meal: String, fromDate: String, max: Int = 5, diet: DietProfile = DietProfile()
): List<Food> {
    val target = normalizeMeal(meal) ?: "snack"
    val inRange = food.filter {
        it.date >= fromDate && !it.planned && it.kcal > 0.0 && (normalizeMeal(it.meal) ?: "snack") == target &&
            !DietProfileStore.conflicts(it.text, diet)
    }
    return inRange.groupBy { foodKey(it.text) }
        .map { (_, list) -> list.last() to list.size }
        .sortedWith(compareByDescending<Pair<Food, Int>> { it.second }.thenByDescending { it.first.id })
        .take(max)
        .map { it.first }
}
