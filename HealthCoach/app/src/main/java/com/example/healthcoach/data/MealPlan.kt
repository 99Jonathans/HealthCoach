package com.example.healthcoach.data

import java.util.Locale

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** Monday of the week that contains [d]. */
fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** One parsed recipe ingredient for the shopping list. [amount] may be empty ("Salz"). */
data class Ingredient(val name: String, val amount: String = "")

private val prepHeadings = listOf(
    "zubereitung", "anleitung", "instructions", "preparation", "method", "steps", "directions"
)
private val ingredientHeadings = listOf("zutaten", "ingredients", "ingrédients", "ingredients for")
private val stepWords = listOf(
    "min", "backofen", "anbraten", "mischen", "servieren", "kochen", "braten", "schneiden", "rühren", "ruehren",
    "erhitzen", "aufkochen", "dünsten", "duensten", "waschen", "schälen", "schaelen", "wiegen", "geben", "stellen",
    "preheat", "oven", "boil", "fry", "bake", "mix", "serve", "chop", "heat", "stir", "cook", "season", "drain"
)
private val quantityRegex = Regex("""^((?:\d+(?:[.,]\d+)?(?:\s*[-–/]\s*\d+(?:[.,]\d+)?)?|[½¼¾⅓⅔])\s*(?:[A-Za-zÄÖÜäöüß.]{1,12})?)\s+(.+)$""")
private val bulletRegex = Regex("""^[-–•*·]\s*|^\d+[.)]\s*""")

/**
 * Pulls ingredient lines out of a saved recipe text (AI/link/manual). Lines before the preparation heading
 * that start with an amount are preferred; short plain lines are kept as ingredients without an amount.
 * Steps, long sentences and empty lines are ignored. Deterministic and safe for odd input.
 */
fun parseRecipeIngredients(text: String, max: Int = 24): List<Ingredient> {
    if (text.isBlank()) return emptyList()
    val out = LinkedHashMap<String, Ingredient>()
    for (raw in text.lines()) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) continue
        val line = trimmed.replace(bulletRegex, "").trim()
        if (line.isEmpty() || line.none { it.isLetter() }) continue
        val plain = line.trimEnd(':', '.').lowercase(Locale.ROOT)
        if (prepHeadings.any { plain == it || plain.startsWith("$it ") || plain.startsWith("$it:") }) break
        if (ingredientHeadings.any { plain == it || plain.startsWith("$it:") }) continue
        if (line.length > 90) continue
        if (line.contains(':') && line.substringBefore(':').length < 24) continue // sub-heading like "Für die Sauce:"
        val lower = line.lowercase(Locale.ROOT)
        val startsWithQty = quantityRegex.matches(line)
        // Old saved dishes read "Name (150 g) – 250 kcal": the amount after the name is accepted too.
        val trailing = Regex("""^(.+?)\s*\((\d+(?:[.,]\d+)?\s*(?:g|gr|gramm|ml|kg|l|stk|st|stück|stueck)?)\)\s*(?:[–-].*)?$""", RegexOption.IGNORE_CASE)
            .matchEntire(line)
        if (!startsWithQty && trailing == null && stepWords.any { w -> lower.split(' ', ',', '.').contains(w) }) continue
        val m = quantityRegex.matchEntire(line)
        val ing = when {
            m != null -> {
                val amount = m.groupValues[1].trim()
                // Trailing calorie notes ("– 250 kcal") are not part of the ingredient name.
                val name = m.groupValues[2].trim().trimStart('-', '–').trim()
                    .replace(Regex("""\s*[–-]\s*\d+(?:[.,]\d+)?\s*kcal.*$""", RegexOption.IGNORE_CASE), "").trim()
                if (name.length in 2..60 && name.any { it.isLetter() }) Ingredient(name = name.replaceFirstChar { it.uppercase(Locale.ROOT) }, amount = amount) else null
            }
            trailing != null -> {
                val rawName = trailing.groupValues[1].trim().trimEnd('–', '-', ',').trim()
                val amount = trailing.groupValues[2].trim()
                if (rawName.length in 2..60 && rawName.any { it.isLetter() })
                    Ingredient(name = rawName.replaceFirstChar { it.uppercase(Locale.ROOT) }, amount = amount) else null
            }
            else -> {
                if (line.length in 2..40 && line.split(' ').size <= 6) Ingredient(name = line.replaceFirstChar { it.uppercase(Locale.ROOT) }) else null
            }
        } ?: continue
        val key = ing.name.lowercase(Locale.ROOT)
        if (key !in out) out[key] = ing
        if (out.size >= max) break
    }
    return out.values.toList()
}

/** Returns the preparation/steps part of a recipe text (from the preparation heading to the end), or "". */
fun recipeStepsText(text: String): String {
    if (text.isBlank()) return ""
    val lines = text.lines()
    for ((idx, raw) in lines.withIndex()) {
        val plain = raw.trim().trimEnd(':', '.').lowercase(Locale.ROOT)
        if (prepHeadings.any { plain == it || plain.startsWith("$it ") || plain.startsWith("$it:") }) {
            return lines.drop(idx).joinToString("\n").trim()
        }
    }
    return ""
}

/** True when [text] already starts with a preparation heading ("Zubereitung", "Instructions", ...). */
fun hasStepHeading(text: String): Boolean {
    val first = text.trim().lineSequence().firstOrNull()?.trim()?.trimEnd(':', '.').orEmpty().lowercase(Locale.ROOT)
    return prepHeadings.any { first == it || first.startsWith("$it ") || first.startsWith("$it:") }
}

/** One shopping-list need derived from the meal plan. */
data class ShoppingNeed(val name: String, val amount: String)

/**
 * Shopping list needs for the given plan entries: ingredient amounts are scaled by the entry's portions
 * (servingsX100; 50 = half), repeated ingredients merge when their units are compatible, and entries
 * without ingredient text contribute nothing. Deleted plan entries simply are not in the list anymore.
 */
fun planShoppingNeeds(plan: List<PlanEntry>, maxIngredients: Int = 24): List<ShoppingNeed> {
    val needs = LinkedHashMap<String, ShoppingNeed>()
    for (p in plan) {
        if (p.ingredients.isBlank()) continue
        val factor = p.servingsX100.coerceAtLeast(1) / 100.0
        for (ing in parseRecipeIngredients(p.ingredients, max = maxIngredients)) {
            val name = ing.name.trim()
            if (name.isBlank()) continue
            val amount = scaleIngredientAmount(ing.amount.trim(), factor)
            val key = name.lowercase(Locale.ROOT)
            val cur = needs[key]
            if (cur == null) needs[key] = ShoppingNeed(name, amount)
            else if (amount.isNotBlank()) {
                val merged = if (cur.amount.isBlank()) amount else mergeShoppingAmount(cur.amount, amount)
                if (merged != null) needs[key] = ShoppingNeed(cur.name, merged)
            }
        }
    }
    return needs.values.toList()
}

/** Plain-text shopping list for sharing/copying: one check box line per item. */
fun shoppingText(items: List<ShoppingItem>): String {
    if (items.isEmpty()) return ""
    val open = items.filter { !it.done }
    val done = items.filter { it.done }
    fun line(s: ShoppingItem) = buildString {
        append(if (s.done) "☑ " else "☐ ")
        if (s.amount.isNotBlank()) append(s.amount.trim()).append(' ')
        append(s.name.trim())
    }
    return (open + done).joinToString("\n") { line(it) }
}

/**
 * Scales a saved recipe's ingredient text down to one serving (amounts divided by [servings]).
 * Preparation steps are dropped; `servings <= 1` keeps the full text unchanged.
 */
fun recipeIngredientsForOneServing(text: String, servings: Int): String {
    if (text.isBlank()) return ""
    val s = servings.coerceAtLeast(1)
    if (s == 1) return text.trim()
    return parseRecipeIngredients(text).joinToString("\n") { ing ->
        listOf(scaleIngredientAmount(ing.amount, 1.0 / s), ing.name).filter { it.isNotBlank() }.joinToString(" ")
    }
}

/**
 * Scales a per-serving plan ingredient text to the portions of a plan entry (servingsX100; 100 = 1 portion).
 * Used for batch cooking: the shopping list holds the ingredients for all planned portions.
 */
fun scaledPlanIngredients(ingredients: String, servingsX100: Int): String {
    if (ingredients.isBlank()) return ""
    val factor = servingsX100.coerceAtLeast(1) / 100.0
    if (factor == 1.0) return ingredients.trim()
    return parseRecipeIngredients(ingredients).joinToString("\n") { ing ->
        listOf(scaleIngredientAmount(ing.amount, factor), ing.name).filter { it.isNotBlank() }.joinToString(" ")
    }
}

/**
 * Builds a plan entry for [portions] servings of a saved recipe. The macro values are scaled to the
 * portions while the ingredient text is stored per serving, so later portion changes scale the
 * shopping list correctly (a 4-serving recipe shows one serving of ingredients for one portion).
 */
fun recipePlanEntry(r: SavedRecipe, date: String, meal: String, portions: Double = 1.0): PlanEntry {
    val s = r.scaled(portions)
    return PlanEntry(
        date = date, meal = normalizeMeal(meal) ?: meal, name = r.name,
        servingsX100 = (portions * 100).roundToInt().coerceAtLeast(1), kcal = s.kcal, protein = s.protein,
        carbs = s.carbs, fat = s.fat, fiber = s.fiber, sugar = s.sugar, sodium = s.sodium,
        recipe = r.name, ingredients = recipeIngredientsForOneServing(r.text, r.servings)
    )
}

/** Display label for a planned portion, e.g. "½ Portion" / "2 Portionen" (servingsX100 = 50 / 200). */
fun servingsLabel(servingsX100: Int, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val x = servingsX100 / 100.0
    return if (x == x.toLong().toDouble()) {
        val n = x.toLong()
        if (n == 1L) "1" else n.toString()
    } else "%,.1f".format(locale, x).trimEnd('0').trimEnd(',', '.')
}
