package com.example.healthcoach.data

import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Reduces a multi-serving plan entry to one portion (e.g. x2 values -> one serving). Entries with
 * half or one portion stay as they are, so batch cooking a normal entry keeps its portion size.
 */
internal fun onePortion(entry: PlanEntry): PlanEntry {
    val raw = entry.servingsX100
    if (raw <= 0) return entry.copy(servingsX100 = 100)
    if (raw <= 100) return entry
    val servings = raw
    val r = 100.0 / servings
    fun s(v: Double) = (v * r).round1()
    return entry.copy(
        servingsX100 = 100, kcal = s(entry.kcal), protein = s(entry.protein), carbs = s(entry.carbs),
        fat = s(entry.fat), fiber = s(entry.fiber), sugar = s(entry.sugar), sodium = s(entry.sodium),
        grams = (entry.grams * r).roundToInt()
    )
}

/**
 * Splits a batch-cooked planned meal into planned leftovers on the following days.
 * The original entry stays in the plan (to be marked as eaten); the returned entries carry empty
 * [PlanEntry.ingredients] so adding them to the shopping list never doubles the ingredients.
 */
fun leftoverEntries(
    entry: PlanEntry,
    portions: Int,
    leftoverLabel: String,
    startOffset: Int = 1
): List<PlanEntry> {
    if (portions < 2) return emptyList()
    val count = portions.coerceIn(2, 8)
    val base = runCatching { LocalDate.parse(entry.date) }.getOrNull() ?: return emptyList()
    val offset = startOffset.coerceAtLeast(1)
    val label = leftoverLabel.trim()
    val one = onePortion(entry)
    return (0 until count - 1).map { i ->
        one.copy(
            id = 0,
            date = base.plusDays((offset + i).toLong()).toString(),
            name = "$label ${i + 2}/$count: ${entry.name}".trim(),
            ingredients = ""
        )
    }
}

private data class ParsedQty(
    val value: Double,
    val unitText: String,
    val group: String,
    val factor: Double
) {
    val base: Double get() = value * factor
}

private fun unitInfo(raw: String): Pair<String, Double> {
    val key = raw.trim().lowercase(Locale.ROOT).trimEnd('.')
    return when (key) {
        "", "stk", "stück", "stueck", "st", "pc", "pcs", "piece", "pieces", "x" -> "" to 1.0
        "g", "gram", "grams", "gr" -> "mass" to 1.0
        "kg", "kilogram", "kilograms", "kilo" -> "mass" to 1000.0
        "ml", "milliliter", "milliliters", "millilitre", "millilitres" -> "volume" to 1.0
        "l", "liter", "liters", "litre", "litres" -> "volume" to 1000.0
        "el", "tbsp", "tablespoon", "tablespoons", "esslöffel", "essloeffel" -> "tbsp" to 1.0
        "tl", "tsp", "teaspoon", "teaspoons", "teelöffel", "teeloeffel" -> "tsp" to 1.0
        else -> "raw:$key" to 1.0
    }
}

private fun parseQty(raw: String): ParsedQty? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val m = Regex("""^(\d+(?:[.,]\d+)?)\s*([A-Za-zÄÖÜäöüß.]*)$""").matchEntire(text) ?: return null
    val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    if (value < 0.0) return null
    val unitText = m.groupValues[2].trim()
    val (group, factor) = unitInfo(unitText)
    return ParsedQty(value, unitText, group, factor)
}

private fun formatQty(value: Double, unitText: String): String {
    val rounded = Math.round(value * 100.0) / 100.0
    val loc = Locale.getDefault()
    val number = if (kotlin.math.abs(rounded - rounded.toLong().toDouble()) < 1e-9) rounded.toLong().toString()
    else String.format(loc, "%.2f", rounded).trimEnd('0').trimEnd('.', ',')
    return listOf(number, unitText).filter { it.isNotBlank() }.joinToString(" ")
}

/** Scales a parsed shopping amount (e.g. "200 g" x 0.5 -> "100 g"); unknown formats stay unchanged. */
internal fun scaleIngredientAmount(amount: String, factor: Double): String {
    if (amount.isBlank() || factor == 1.0) return amount
    val q = parseQty(amount) ?: return amount
    return formatQty(q.base * factor / q.factor, q.unitText)
}

/** Adds two shopping amounts when their units are compatible (g/kg, ml/l, counts); null otherwise. */
internal fun mergeShoppingAmount(a: String, b: String): String? {
    val x = parseQty(a) ?: return null
    val y = parseQty(b) ?: return null
    if (x.group != y.group) return null
    return formatQty((x.base + y.base) / x.factor, x.unitText)
}

private fun nameTokens(s: String): List<String> =
    s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").split(Regex("\\s+")).filter { it.isNotBlank() }

private fun containsTokenRun(haystack: List<String>, needle: List<String>): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    for (i in 0..haystack.size - needle.size) {
        if (haystack.subList(i, i + needle.size) == needle) return true
    }
    return false
}

private fun namesMatch(itemName: String, ingredientName: String): Boolean {
    val a = nameTokens(itemName)
    val b = nameTokens(ingredientName)
    if (a.isEmpty() || b.isEmpty()) return false
    return a == b || containsTokenRun(a, b) || containsTokenRun(b, a)
}

/**
 * Subtracts the ingredients of a cooked recipe from the open shopping items. Matching items with a
 * numeric amount in a compatible unit keep the remainder (kg/l are converted while calculating and
 * the item keeps its own unit); fully used or non-combinable matches are marked as done. Items that do
 * not match an ingredient stay unchanged.
 */
fun subtractUsedShopping(shopping: List<ShoppingItem>, ingredients: String): List<ShoppingItem> {
    val parsed = parseRecipeIngredients(ingredients)
    if (parsed.isEmpty() || shopping.isEmpty()) return shopping
    val out = shopping.toMutableList()
    for (ing in parsed) {
        val idx = out.indexOfFirst { !it.done && namesMatch(it.name, ing.name) }
        if (idx < 0) continue
        val item = out[idx]
        val have = parseQty(item.amount)
        val used = parseQty(ing.amount)
        if (have == null || used == null || have.group != used.group) {
            out[idx] = item.copy(done = true)
            continue
        }
        val remaining = have.base - used.base
        out[idx] = if (remaining <= 1e-9) {
            item.copy(done = true)
        } else {
            item.copy(amount = formatQty(remaining / have.factor, have.unitText))
        }
    }
    return out
}
