package com.example.healthcoach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Recipe values per serving, filled by the AI from a link or pasted recipe text. */
data class RecipeDraft(
    val name: String, val servings: Int = 1,
    val kcal: Int, val protein: Int, val carbs: Int, val fat: Int, val fiber: Int = 0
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

/** Loads a recipe web page (link) and returns its readable text. */
object RecipeWeb {
    fun isUrl(s: String): Boolean = s.trim().startsWith("http://") || s.trim().startsWith("https://")

    suspend fun fetchText(url: String): String {
        val u = url.trim()
        require(isUrl(u)) { "Not a link" }
        val html = withContext(Dispatchers.IO) {
            Http.client.newCall(
                Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (Android) HealthCoach/1.0").build()
            ).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
        }
        val text = htmlToText(html)
        if (text.length < 80) error("The page has no readable recipe text")
        return text
    }
}
