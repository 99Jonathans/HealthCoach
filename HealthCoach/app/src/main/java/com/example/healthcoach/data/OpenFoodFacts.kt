package com.example.healthcoach.data

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** Nutrition per 100 g from Open Food Facts. */
data class Product(
    val name: String, val kcal100: Double, val protein100: Double, val carbs100: Double, val fat100: Double,
    val servingG: Int?, val fiber100: Double = 0.0,
    /** optional secondary nutrients per 100 g: sugar in g, sodium in mg */
    val sugar100: Double = 0.0, val sodium100: Double = 0.0,
    /** brand without the "(brand)" suffix of [name], empty when unknown */
    val brand: String = "",
    /** optional Open Food Facts quality fields: Nutri-Score letter (a-e), NOVA group (1-4), allergens, serving text */
    val nutriscore: String = "", val novaGroup: Int? = null,
    val allergens: List<String> = emptyList(), val servingText: String = ""
)

object OpenFoodFacts {
    private const val UA = "HealthCoach/1.5 (Android; personal health app)"
    private const val CACHE_TTL_MS = 5 * 60_000L
    private val NONE = Any()
    private data class Entry(val value: Any, val at: Long)
    /** Small in-memory LRU cache for barcode lookups and search results (5 minutes). */
    private val cache = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > 64
    }

    /** Test seams: network, retry delay and clock. */
    internal var fetcher: suspend (Request) -> JsonObject = { Http.json(it).jsonObject }
    internal var sleeper: suspend (Long) -> Unit = { delay(it) }
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    internal fun clearCache() = synchronized(cache) { cache.clear() }
    internal fun resetHooks() {
        fetcher = { Http.json(it).jsonObject }
        sleeper = { delay(it) }
        nowMs = { System.currentTimeMillis() }
        clearCache()
    }
    private fun cached(key: String): Any? = synchronized(cache) {
        val e = cache[key] ?: return null
        if (nowMs() - e.at > CACHE_TTL_MS) { cache.remove(key); null } else e.value
    }
    private fun put(key: String, value: Any) = synchronized(cache) { cache[key] = Entry(value, nowMs()) }
    private fun isTransient(e: IOException): Boolean {
        val code = (e as? HttpError)?.code
            ?: Regex("HTTP (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        return code == 429 || (code != null && code in 500..599)
    }

    /** One request with up to [attempts] tries on 429/5xx; waits Retry-After (capped) or a growing backoff. */
    private suspend fun requestJson(req: Request, attempts: Int = 3): JsonObject {
        var last: IOException? = null
        for (attempt in 0 until attempts) {
            try {
                return fetcher(req)
            } catch (e: IOException) {
                last = e
                if (!isTransient(e) || attempt == attempts - 1) throw e
                val header = (e as? HttpError)?.retryAfterSec
                val wait = header?.let { (it * 1000L).coerceIn(100L, 5_000L) } ?: (700L * (attempt + 1))
                sleeper(wait)
            }
        }
        throw last ?: IOException("Open Food Facts request failed")
    }

    /** Open Food Facts stores sodium in grams and/or salt in grams; 1 g salt contains about 400 mg sodium. */
    private fun sodiumMg(n: JsonObject): Double =
        n["sodium_100g"].dbl()?.takeIf { it > 0.0 }?.let { it * 1000.0 }
            ?: n["salt_100g"].dbl()?.takeIf { it > 0.0 }?.let { it * 400.0 } ?: 0.0

    private fun parseDetails(p: JsonObject, fallbackName: String?): Product? {
        val n = p["nutriments"]?.jsonObject ?: return null
        val kcal = n["energy-kcal_100g"].dbl() ?: n["energy_100g"].dbl()?.div(4.184) ?: return null
        val rawName = p["product_name"].str()?.takeIf { it.isNotBlank() } ?: fallbackName ?: return null
        val brand = p["brands"].str()?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
        val grade = p["nutriscore_grade"].str()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in setOf("a", "b", "c", "d", "e") }.orEmpty()
        val nova = p["nova_group"].dbl()?.roundToInt()?.takeIf { it in 1..4 }
        val allergens = runCatching {
            p["allergens_tags"]?.jsonArray?.mapNotNull { e ->
                (e as? JsonPrimitive)?.contentOrNull?.substringAfter(':')?.trim()?.takeIf { it.isNotBlank() }
            }?.distinct()?.take(8) ?: emptyList()
        }.getOrDefault(emptyList())
        return Product(
            listOfNotNull(rawName, brand?.let { "($it)" }).joinToString(" ").take(60), kcal,
            n["proteins_100g"].dbl() ?: 0.0, n["carbohydrates_100g"].dbl() ?: 0.0, n["fat_100g"].dbl() ?: 0.0,
            p["serving_quantity"].dbl()?.roundToInt()?.takeIf { it > 0 },
            fiber100 = n["fiber_100g"].dbl() ?: 0.0,
            sugar100 = n["sugars_100g"].dbl() ?: 0.0, sodium100 = sodiumMg(n),
            brand = brand.orEmpty(), nutriscore = grade, novaGroup = nova, allergens = allergens,
            servingText = p["serving_size"].str()?.trim()?.take(30).orEmpty()
        )
    }

    private fun parseProduct(p: JsonObject): Product? = parseDetails(p, null)

    private val FIELDS = "product_name,brands,serving_quantity,serving_size,nutriments,nutriscore_grade,nova_group,allergens_tags"

    /**
     * Barcode lookup. 12-digit UPC-A codes are stored as 13-digit EAN-13 with a leading zero in
     * Open Food Facts, so both forms are tried before giving up. Returns null when unknown.
     */
    suspend fun fetch(code: String): Product? {
        val digits = code.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        val candidates = if (digits.length == 12) listOf(digits, "0$digits") else listOf(digits)
        for (clean in candidates) {
            fetchOne(clean)?.let { return it }
        }
        return null
    }

    private suspend fun fetchOne(clean: String): Product? {
        val key = "b:$clean"
        cached(key)?.let { return if (it === NONE) null else it as? Product }
        val url = "https://world.openfoodfacts.org/api/v2/product/$clean.json?fields=$FIELDS"
        val j = try {
            requestJson(Request.Builder().url(url).header("User-Agent", UA).build(), attempts = 2)
        } catch (e: IOException) {
            val codeNo = (e as? HttpError)?.code
            if (codeNo == 404 || e.message?.startsWith("HTTP 404") == true) { put(key, NONE); return null } else throw e
        }
        val p = j["product"]?.jsonObject
        if (j["status"].lng() != 1L || p == null) { put(key, NONE); return null }
        val product = parseDetails(p, "Product $clean") ?: run { put(key, NONE); return null }
        put(key, product)
        return product
    }

    /** Name search; returns products that have an energy value (per 100 g). Retries 429/5xx with backoff. */
    suspend fun search(query: String): List<Product> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val key = "s:${trimmed.lowercase(Locale.ROOT)}"
        (cached(key) as? List<*>)?.let { return it.filterIsInstance<Product>() }
        val q = java.net.URLEncoder.encode(trimmed, "UTF-8")
        val url = "https://world.openfoodfacts.org/cgi/search.pl?search_terms=$q&search_simple=1&action=process&json=1" +
            "&page_size=15&fields=$FIELDS"
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        val j = requestJson(req, attempts = 3)
        val parsed = j["products"]?.jsonArray?.mapNotNull { e ->
            runCatching { parseProduct(e.jsonObject) }.getOrNull()
        } ?: emptyList()
        // Best name match first and no duplicates: "Apfel Chips" or "Apfelmus" must not rank above the
        // plain apple just because Open Food Facts returned them first.
        val seen = HashSet<String>()
        val products = parsed
            .sortedByDescending { FoodLookup.nameScore(trimmed, it.name) }
            .filter { seen.add(FoodLookup.normalize(it.name) + "|" + FoodLookup.normalize(it.brand)) }
        put(key, products)
        return products
    }
}
