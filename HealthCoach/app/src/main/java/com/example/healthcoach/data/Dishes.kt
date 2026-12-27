package com.example.healthcoach.data

import kotlin.math.roundToInt

/**
 * Dishes group the ingredients of one composed meal (e.g. "Spaghetti Bolognese" -> spaghetti, minced meat,
 * tomato sauce, parmesan). A dish is stored as one [Dish] row plus regular [Food] rows that point to it via
 * [Food.dishId]. All totals, statistics, charts, Health Connect export and backups therefore keep working
 * unchanged; only the diary groups the rows visually.
 */

/** Totals of a dish (sum of its ingredient entries). */
data class DishTotals(
    val kcal: Double = 0.0, val protein: Double = 0.0, val carbs: Double = 0.0, val fat: Double = 0.0,
    val fiber: Double = 0.0, val sugar: Double = 0.0, val sodium: Double = 0.0, val grams: Int = 0, val count: Int = 0
)

fun dishTotals(items: List<Food>): DishTotals = DishTotals(
    kcal = items.sumOf { it.kcal }.round1(), protein = items.sumOf { it.protein }.round1(), carbs = items.sumOf { it.carbs }.round1(),
    fat = items.sumOf { it.fat }.round1(), fiber = items.sumOf { it.fiber }.round1(), sugar = items.sumOf { it.sugar }.round1(),
    sodium = items.sumOf { it.sodium }.round1(), grams = items.sumOf { it.grams }, count = items.size
)

/** How far a dish is planned: 0 = eaten, 1 = all planned, 2 = some ingredients planned, some eaten. */
fun dishPlannedState(items: List<Food>): Int {
    if (items.isEmpty()) return 0
    val plannedCount = items.count { it.planned }
    return when (plannedCount) {
        0 -> 0
        items.size -> 1
        else -> 2
    }
}

/** A meal is shown as single entries and grouped dishes (dish header + its ingredients). */
sealed interface MealGroup {
    data class Single(val food: Food) : MealGroup
    data class DishGroup(val dishId: Long, val name: String, val dish: Dish?, val items: List<Food>) : MealGroup
}

/**
 * Groups the entries of one meal: food rows with the same dishId > 0 become one [MealGroup.DishGroup]
 * at the position of their first entry; food rows with dishId 0 stay single.
 */
fun groupMealEntries(entries: List<Food>, dishes: List<Dish>): List<MealGroup> {
    val byId = dishes.associateBy { it.id }
    val out = ArrayList<MealGroup>()
    val seen = HashSet<Long>()
    for (f in entries) {
        val id = f.dishId
        if (id <= 0L) { out += MealGroup.Single(f); continue }
        if (!seen.add(id)) continue
        val items = entries.filter { it.dishId == id }
        val dish = byId[id]
        val name = dish?.name?.takeIf { it.isNotBlank() } ?: items.first().text
        out += MealGroup.DishGroup(id, name, dish, items)
    }
    return out
}

/** Per-100 g values of an entry (null when the eaten grams are unknown). */
data class Per100(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

fun per100(f: Food): Per100? {
    if (f.grams <= 0) return null
    val k = 100.0 / f.grams
    fun r(v: Double) = (v * k).round1().coerceAtLeast(0.0)
    return Per100(r(f.kcal), r(f.protein), r(f.carbs), r(f.fat))
}

/** Rescales all macro values of [src] from [src.grams] to [newGrams] (returns src unchanged when weight is unknown). */
fun scaledTo(src: Food, newGrams: Int): Food {
    val g = newGrams.coerceIn(0, 5000)
    if (src.grams <= 0 || g <= 0 || g == src.grams) return src.copy(grams = g)
    val r = g.toDouble() / src.grams
    fun s(v: Double) = (v * r).round1().coerceAtLeast(0.0)
    return src.copy(
        kcal = s(src.kcal), protein = s(src.protein), carbs = s(src.carbs), fat = s(src.fat),
        fiber = s(src.fiber), sugar = s(src.sugar), sodium = s(src.sodium), grams = g
    )
}

/** Rescales a food entry by [factor] (e.g. 0.5 for half a portion); grams stay unknown when they were 0. */
fun scaleFood(f: Food, factor: Double): Food {
    if (factor <= 0.0 || factor == 1.0) return f
    fun s(v: Double) = (v * factor).round1().coerceAtLeast(0.0)
    return f.copy(
        kcal = s(f.kcal), protein = s(f.protein), carbs = s(f.carbs), fat = s(f.fat),
        fiber = s(f.fiber), sugar = s(f.sugar), sodium = s(f.sodium),
        grams = if (f.grams > 0) (f.grams * factor).roundToInt().coerceIn(1, 5000) else 0
    )
}

/** Parses "Bio Joghurt 150 g" / "Apfel 120g" into ("Bio Joghurt", 150). */
fun splitAmount(text: String): Pair<String, Int>? {
    val m = Regex("""^(.*?)\s*\(?\s*(\d{1,4})\s*(?:g|gr|gramm|grams|ml)\s*\)?\s*$""", RegexOption.IGNORE_CASE)
        .matchEntire(text.trim()) ?: return null
    val name = m.groupValues[1].trim()
    val grams = m.groupValues[2].toIntOrNull() ?: return null
    return if (name.isNotEmpty() && grams in 1..5000) name to grams else null
}

/** Suggested scale chips for a portion (½×, 1×, 1.5×, 2× in grams, sorted and unique). */
fun portionScales(grams: Int): List<Pair<String, Int>> {
    if (grams <= 0) return emptyList()
    return listOf("½×" to (grams / 2), "1×" to grams, "1.5×" to (grams * 3 / 2), "2×" to (grams * 2))
        .filter { it.second in 1..5000 }.distinctBy { it.second }
}
