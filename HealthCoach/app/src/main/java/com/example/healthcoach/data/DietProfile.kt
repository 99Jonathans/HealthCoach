package com.example.healthcoach.data

import java.util.Locale

/**
 * Optional structured diet preferences from the profile: diet type, allergies and dislikes.
 * Stored as three tokens, used by the AI prompt and by the local food suggestion cards
 * (foods that conflict are never suggested).
 */
data class DietProfile(
    val dietType: String = "",
    val allergies: List<String> = emptyList(),
    val dislikes: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = dietType.isBlank() && allergies.isEmpty() && dislikes.isEmpty()

    /** One-line summary for the AI prompt, or empty when nothing is set. */
    fun promptText(): String {
        if (isEmpty) return ""
        val parts = ArrayList<String>()
        dietTypeLabel(dietType)?.let { parts += "diet type: $it" }
        if (allergies.isNotEmpty()) parts += "allergies (strictly avoid): ${allergies.joinToString(", ")}"
        if (dislikes.isNotEmpty()) parts += "dislikes (avoid when possible): ${dislikes.joinToString(", ")}"
        return parts.joinToString("; ")
    }
}

/** Supported diet types (stored ids). */
val DIET_TYPES = listOf("", "vegetarian", "vegan", "pescatarian", "low_carb", "keto", "dairy_free", "gluten_free", "halal", "kosher")

fun dietTypeLabel(id: String): String? = when (id.trim().lowercase(Locale.ROOT)) {
    "vegetarian" -> "vegetarian"
    "vegan" -> "vegan"
    "pescatarian" -> "pescatarian"
    "low_carb" -> "low-carb"
    "keto" -> "keto"
    "dairy_free" -> "dairy-free"
    "gluten_free" -> "gluten-free"
    "halal" -> "halal"
    "kosher" -> "kosher"
    else -> null
}

object DietProfileStore {
    const val DIET_KEY = "diet_type"
    const val ALLERGIES_KEY = "diet_allergies"
    const val DISLIKES_KEY = "diet_dislikes"

    fun normalizeList(items: List<String>): List<String> =
        items.map { it.trim().take(40) }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }.take(20)

    fun parseList(raw: String?): List<String> =
        normalizeList(raw.orEmpty().split(',', ';', '\n'))

    fun joinList(items: List<String>): String = items.joinToString(", ")

    fun clean(p: DietProfile): DietProfile {
        val type = p.dietType.trim().lowercase(Locale.ROOT).takeIf { it in DIET_TYPES } ?: ""
        return DietProfile(type, normalizeList(p.allergies), normalizeList(p.dislikes))
    }

    fun load(tokens: Tokens): DietProfile = clean(
        DietProfile(
            dietType = tokens.str(DIET_KEY).orEmpty(),
            allergies = parseList(tokens.str(ALLERGIES_KEY)),
            dislikes = parseList(tokens.str(DISLIKES_KEY))
        )
    )

    fun save(tokens: Tokens, p: DietProfile) {
        val c = clean(p)
        if (c.dietType.isBlank()) tokens.remove(DIET_KEY) else tokens.put(DIET_KEY, c.dietType)
        if (c.allergies.isEmpty()) tokens.remove(ALLERGIES_KEY) else tokens.put(ALLERGIES_KEY, joinList(c.allergies))
        if (c.dislikes.isEmpty()) tokens.remove(DISLIKES_KEY) else tokens.put(DISLIKES_KEY, joinList(c.dislikes))
    }

    /** Whole food words of a name (lowercase, umlauts kept). */
    private fun words(name: String): List<String> =
        name.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** Common short terms expand to their real food words, so "ei" never matches "Reis" or "Eisbergsalat". */
    private val SHORT_TERMS: Map<String, List<String>> = mapOf(
        "ei" to listOf("ei", "eier", "eiern", "eiklar", "eiweiß", "eiweiss", "eidotter", "rührei", "spiegelei", "hühnerei", "wachtelei", "omelett", "mayonnaise"),
        "egg" to listOf("egg", "eggs", "eggwhite", "omelette", "omelet", "mayonnaise")
    )

    /** True when [name] contains [raw] as a food word: short terms only at a word start or as a real word. */
    private fun containsTerm(name: String, raw: String): Boolean {
        val k = raw.trim().lowercase(Locale.ROOT)
        if (k.length < 2) return false
        if (k.length <= 3) {
            val aliases = SHORT_TERMS[k]
            val ws = words(name)
            if (aliases != null) return aliases.any { a -> ws.any { w -> w == a || (a.length >= 4 && w.startsWith(a)) } }
            return ws.any { it == k || it.startsWith(k) }
        }
        return name.lowercase(Locale.ROOT).contains(k)
    }

    private fun containsAny(name: String, terms: List<String>): Boolean = terms.any { containsTerm(name, it) }

    /** Plant-based milk/butter products (Kokosmilch, Erdnussbutter ...) are not dairy. */
    private val PLANT_DAIRY = Regex("(kokos|hafer|mandel|reis|soja|erbs|cashew|nuss|dinkel|kartoffel|buchweizen|kakao|shea)(milch|drink|joghurt|butter|sahne|quark|eis)")

    /** Obvious conflicts from meat/fish/dairy/gluten keywords for the selected diet type. */
    private fun conflictsDiet(name: String, dietType: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        fun has(vararg terms: String) = terms.any { containsTerm(name, it) }
        val meat = has("fleisch", "meat", "steak", "huhn", "hühn", "hähn", "chicken", "pute", "turkey", "schwein", "pork", "rind", "beef", "hack", "wurst", "sausage", "speck", "bacon", "schinken", "ham", "lamm", "lamb", "enten", "duck")
        val fish = has("fisch", "fish", "lachs", "salmon", "thunfisch", "tuna", "garnele", "shrimp", "meeresfrüchte", "seafood", "forelle", "trout", "hering")
        val dairyText = n.replace(PLANT_DAIRY, " ")
        val dairy = listOf("milch", "milk", "käse", "cheese", "joghurt", "yogurt", "quark", "butter", "sahne", "cream", "rahm", "molke", "whey").any { dairyText.contains(it) }
        val gluten = has("weizen", "wheat", "brot", "bread", "nudel", "pasta", "spaghetti", "mehl", "flour", "hafer", "oats", "gerste", "barley", "couscous", "bulgur")
        return when (dietType) {
            "vegan" -> meat || fish || dairy || has("ei", "egg", "honig", "honey")
            "vegetarian" -> meat || fish
            "pescatarian" -> meat
            "dairy_free" -> dairy
            "gluten_free" -> gluten
            "keto", "low_carb" -> has("zucker", "sugar", "kuchen", "cake", "süßigkeit", "candy", "brot", "bread", "nudel", "pasta", "reis", "rice", "kartoffel", "potato")
            else -> false
        }
    }

    /** True when a food name conflicts with an allergy, dislike or the diet type. */
    fun conflicts(name: String, p: DietProfile): Boolean =
        containsAny(name, p.allergies) || containsAny(name, p.dislikes) || conflictsDiet(name, p.dietType)
}
