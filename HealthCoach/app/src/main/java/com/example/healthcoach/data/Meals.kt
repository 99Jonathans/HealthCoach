package com.example.healthcoach.data

import java.util.Locale

import android.content.Context
import com.example.healthcoach.R
import java.time.LocalTime

val MEALS = listOf("breakfast", "lunch", "dinner", "snack")

fun mealLabel(ctx: Context, m: String): String = ctx.getString(
    when (m) {
        "breakfast" -> R.string.meal_breakfast
        "lunch" -> R.string.meal_lunch
        "dinner" -> R.string.meal_dinner
        else -> R.string.meal_snacks
    }
)

fun mealEmoji(m: String) = when (m) {
    "breakfast" -> "\uD83C\uDF73"
    "lunch" -> "\uD83E\uDD57"
    "dinner" -> "\uD83C\uDF5D"
    else -> "\uD83C\uDF4E"
}

/** Maps free text ("Breakfast", "lunch", "supper", ...) to one of [MEALS], or null. */
fun normalizeMeal(s: String?): String? {
    val t = s?.trim()?.lowercase(Locale.ROOT) ?: return null
    return when {
        t.startsWith("break") || t.startsWith("früh") || t.startsWith("frueh") ||
            t.startsWith("morgenessen") || t.startsWith("morgenmahl") -> "breakfast"
        t.startsWith("lunch") || t.startsWith("mittag") -> "lunch"
        t.startsWith("din") || t.startsWith("supper") || t.startsWith("abend") || t.startsWith("nachtessen") ||
            t.startsWith("vesper") -> "dinner"
        t.startsWith("snack") || t.startsWith("zwischen") || t.startsWith("jause") || t.startsWith("imbiss") -> "snack"
        else -> null
    }
}

/** Meal that fits the time of day: breakfast until 10:30, lunch until 15:00, dinner until 21:00, else snack. */
fun suggestedMeal(now: LocalTime = LocalTime.now()): String = when {
    now.hour < 10 || (now.hour == 10 && now.minute < 30) -> "breakfast"
    now.hour < 15 -> "lunch"
    now.hour < 21 -> "dinner"
    else -> "snack"
}

/** Template items are stored as lines "name|kcal|protein|carbs|fat|fiber|sugar|sodium|grams|dish|planned" (older templates end earlier). */
fun encodeItems(l: List<Food>, dishNames: Map<Long, String> = emptyMap()): String = l.joinToString("\n") {
    listOf(
        it.text.replace('|', '/').replace('\n', ' '), it.kcal.pnum(), it.protein.pnum(), it.carbs.pnum(), it.fat.pnum(),
        it.fiber.pnum(), it.sugar.pnum(), it.sodium.pnum(), it.grams,
        it.dishId.takeIf { d -> d > 0 }?.let { d -> dishNames[d].orEmpty() }?.replace('|', ' ').orEmpty(),
        if (it.planned) 1 else 0
    ).joinToString("|")
}

fun decodeItems(s: String): List<Food> = decodeTemplate(s).map { it.first }

/** Template lines -> (food, dish name); the dish name is "" for standalone entries. */
fun decodeTemplate(s: String): List<Pair<Food, String>> = s.lines().mapNotNull { line ->
    val p = line.split('|')
    if (p.size < 5) null else Food(
        date = "", text = p[0], kcal = p[1].toDoubleOrNull() ?: 0.0, protein = p[2].toDoubleOrNull() ?: 0.0,
        carbs = p[3].toDoubleOrNull() ?: 0.0, fat = p[4].toDoubleOrNull() ?: 0.0, fiber = p.getOrNull(5)?.toDoubleOrNull() ?: 0.0,
        sugar = p.getOrNull(6)?.toDoubleOrNull() ?: 0.0, sodium = p.getOrNull(7)?.toDoubleOrNull() ?: 0.0,
        grams = p.getOrNull(8)?.toIntOrNull() ?: 0, planned = p.getOrNull(10)?.trim() == "1"
    ) to (p.getOrNull(9)?.trim().orEmpty())
}
