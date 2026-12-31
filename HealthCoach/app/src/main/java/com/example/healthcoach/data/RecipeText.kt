package com.example.healthcoach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request

/** Recipe values per serving, filled by the AI from a link or pasted recipe text. */
data class RecipeDraft(
    val name: String, val servings: Int = 1,
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double, val fiber: Double = 0.0
)

/** Removes HTML tags, scripts, styles and comments and collapses whitespace to plain text (max [maxChars]). */
fun htmlToText(html: String, maxChars: Int = 12_000): String {
    var s = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
    s = s.replace(Regex("(?s)<!--.*?-->"), " ")
    s = s.replace(Regex("(?i)<(br|/p|/div|/li|/h[1-6]|/tr)[^>]*>"), "\n")
    s = s.replace(Regex("<[^>]+>"), " ")
    listOf(
        "&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"",
        "&#39;" to "'", "&apos;" to "'", "&#8217;" to "'", "&ndash;" to "-", "&mdash;" to "-"
    ).forEach { (a, b) -> s = s.replace(a, b) }
    s = s.replace(Regex("[\\t\\r ]+"), " ").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    return if (s.length > maxChars) s.take(maxChars) else s
}

private fun isRecipeObject(o: JsonObject): Boolean = when (val t = o["@type"]) {
    is JsonPrimitive -> t.contentOrNull?.contains("Recipe", ignoreCase = true) == true
    is JsonArray -> t.any { (it as? JsonPrimitive)?.contentOrNull?.contains("Recipe", ignoreCase = true) == true }
    else -> false
}

private fun jsonStrings(e: JsonElement?): List<String> = when (e) {
    null -> emptyList()
    is JsonPrimitive -> listOfNotNull(e.contentOrNull?.trim()?.takeIf { it.isNotEmpty() })
    is JsonArray -> e.flatMap { jsonStrings(it) }
    is JsonObject -> listOfNotNull((e["name"] ?: e["text"]).let { (it as? JsonPrimitive)?.contentOrNull?.trim() })
    else -> emptyList()
}

private fun recipeSteps(e: JsonElement?): List<String> = when (e) {
    null -> emptyList()
    is JsonPrimitive -> e.contentOrNull.orEmpty().split(Regex("\\r?\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
    is JsonArray -> e.flatMap { item ->
        when (item) {
            is JsonPrimitive -> listOfNotNull(item.contentOrNull?.trim()?.takeIf { it.isNotEmpty() })
            is JsonObject -> if (item["itemListElement"] != null) recipeSteps(item["itemListElement"])
            else listOfNotNull((item["text"] ?: item["name"]).let { (it as? JsonPrimitive)?.contentOrNull?.trim() })
            else -> emptyList()
        }
    }
    is JsonObject -> recipeSteps(e["itemListElement"] ?: e["text"] ?: e["name"])
    else -> emptyList()
}

/**
 * Extracts a schema.org Recipe from `application/ld+json` blocks (including @graph and arrays).
 * Returns compact readable text (name, servings, ingredients, steps) or null when the page has no recipe data.
 */
fun recipeJsonLdText(html: String): String? {
    val blocks = Regex("""(?is)<script[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""")
        .findAll(html).map { it.groupValues[1].trim() }.toList()
    for (raw in blocks) {
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: continue
        val recipes = mutableListOf<JsonObject>()
        fun collect(e: JsonElement?) {
            when (e) {
                is JsonObject -> {
                    if (isRecipeObject(e)) recipes += e
                    e["@graph"]?.let { collect(it) }
                }
                is JsonArray -> e.forEach { collect(it) }
                else -> {}
            }
        }
        collect(root)
        val r = recipes.firstOrNull() ?: continue
        val name = (r["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val ingredients = jsonStrings(r["recipeIngredient"] ?: r["ingredients"])
            .flatMap { it.lines() }.map { it.trim() }.filter { it.isNotEmpty() }
        val steps = recipeSteps(r["recipeInstructions"])
        if (name.isBlank() && ingredients.isEmpty() && steps.isEmpty()) continue
        val servings = jsonStrings(r["recipeYield"]).firstOrNull()?.take(40).orEmpty()
        val sb = StringBuilder()
        if (name.isNotBlank()) sb.append("Recipe: ").append(name.take(120)).append('\n')
        if (servings.isNotBlank()) sb.append("Servings: ").append(servings).append('\n')
        if (ingredients.isNotEmpty()) {
            sb.append("Ingredients:\n")
            ingredients.take(40).forEach { sb.append("- ").append(it.take(160)).append('\n') }
        }
        if (steps.isNotEmpty()) {
            sb.append("Instructions:\n")
            steps.take(40).forEachIndexed { i, st -> sb.append(i + 1).append(". ").append(st.take(600)).append('\n') }
        }
        return sb.toString().trim()
    }
    return null
}

/** Loads a recipe web page (link) and returns its readable text. */
object RecipeWeb {
    /** Upper bound for a fetched recipe page; larger responses are rejected instead of loaded into memory. */
    const val MAX_PAGE_BYTES = 2 * 1024 * 1024

    fun isUrl(s: String): Boolean = s.trim().startsWith("http://") || s.trim().startsWith("https://")

    suspend fun fetchText(url: String): String {
        val u = url.trim()
        require(isUrl(u)) { "Not a link" }
        val html = withContext(Dispatchers.IO) {
            Http.client.newCall(
                Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (Android) HealthCoach/1.0").build()
            ).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                val body = r.body ?: return@use ""
                if (body.contentLength() > MAX_PAGE_BYTES) error("The page is too large")
                val src = body.source()
                // request() buffers at most the limit + 1 byte, so a huge chunked page cannot blow up memory.
                if (src.request(MAX_PAGE_BYTES + 1L)) error("The page is too large")
                src.readUtf8()
            }
        }
        // Prefer structured schema.org Recipe data (JSON-LD); fall back to readable page text.
        val ld = recipeJsonLdText(html)
        val text = if (ld != null && ld.length >= 40) ld else htmlToText(html)
        if (text.length < 40) error("The page has no readable recipe text")
        return text
    }
}
