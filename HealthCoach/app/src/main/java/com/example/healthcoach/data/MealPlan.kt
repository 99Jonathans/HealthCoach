package com.example.healthcoach.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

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
        val plain = line.trimEnd(':', '.').lowercase()
        if (prepHeadings.any { plain == it || plain.startsWith("$it ") || plain.startsWith("$it:") }) break
        if (ingredientHeadings.any { plain == it || plain.startsWith("$it:") }) continue
        if (line.length > 90) continue
        if (line.contains(':') && line.substringBefore(':').length < 24) continue // sub-heading like "Für die Sauce:"
        val lower = line.lowercase()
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
                if (name.length in 2..60 && name.any { it.isLetter() }) Ingredient(name = name.replaceFirstChar { it.uppercase() }, amount = amount) else null
            }
            trailing != null -> {
                val rawName = trailing.groupValues[1].trim().trimEnd('–', '-', ',').trim()
                val amount = trailing.groupValues[2].trim()
                if (rawName.length in 2..60 && rawName.any { it.isLetter() })
                    Ingredient(name = rawName.replaceFirstChar { it.uppercase() }, amount = amount) else null
            }
            else -> {
                if (line.length in 2..40 && line.split(' ').size <= 6) Ingredient(name = line.replaceFirstChar { it.uppercase() }) else null
            }
        } ?: continue
        val key = ing.name.lowercase()
        if (key !in out) out[key] = ing
        if (out.size >= max) break
    }
    return out.values.toList()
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

/** Display label for a planned portion, e.g. "½ Portion" / "2 Portionen" (servingsX100 = 50 / 200). */
fun servingsLabel(servingsX100: Int, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val x = servingsX100 / 100.0
    return if (x == x.toLong().toDouble()) {
        val n = x.toLong()
        if (n == 1L) "1" else n.toString()
    } else "%,.1f".format(locale, x).trimEnd('0').trimEnd(',', '.')
}
