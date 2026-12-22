package com.example.healthcoach.data

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import java.io.IOException
import kotlin.math.roundToInt

/** Nutrition per 100 g from Open Food Facts. */
data class Product(
    val name: String, val kcal100: Double, val protein100: Double, val carbs100: Double, val fat100: Double,
    val servingG: Int?, val fiber100: Double = 0.0,
    /** optional secondary nutrients per 100 g: sugar in g, sodium in mg */
    val sugar100: Double = 0.0, val sodium100: Double = 0.0,
    /** brand without the "(brand)" suffix of [name], empty when unknown */
    val brand: String = ""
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
        n["sodium_100g"].dbl()?.let { it * 1000.0 } ?: n["salt_100g"].dbl()?.let { it * 400.0 } ?: 0.0

    private fun parseProduct(p: JsonObject): Product? {
        val n = p["nutriments"]?.jsonObject ?: return null
        val kcal = n["energy-kcal_100g"].dbl() ?: n["energy_100g"].dbl()?.div(4.184) ?: return null
        val name = p["product_name"].str()?.takeIf { it.isNotBlank() } ?: return null
        val brand = p["brands"].str()?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
        return Product(
            listOfNotNull(name, brand?.let { "($it)" }).joinToString(" ").take(60), kcal,
            n["proteins_100g"].dbl() ?: 0.0, n["carbohydrates_100g"].dbl() ?: 0.0, n["fat_100g"].dbl() ?: 0.0,
            p["serving_quantity"].dbl()?.roundToInt()?.takeIf { it > 0 },
            fiber100 = n["fiber_100g"].dbl() ?: 0.0,
            sugar100 = n["sugars_100g"].dbl() ?: 0.0, sodium100 = sodiumMg(n),
            brand = brand.orEmpty()
        )
    }

    /** Returns null if the product is unknown or has no energy value. */
    suspend fun fetch(code: String): Product? {
        val clean = code.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val key = "b:$clean"
        cached(key)?.let { return if (it === NONE) null else it as? Product }
        val url = "https://world.openfoodfacts.org/api/v2/product/$clean.json?fields=product_name,brands,serving_quantity,nutriments"
        val j = try {
            requestJson(Request.Builder().url(url).header("User-Agent", UA).build(), attempts = 2)
        } catch (e: IOException) {
            val codeNo = (e as? HttpError)?.code
            if (codeNo == 404 || e.message?.startsWith("HTTP 404") == true) { put(key, NONE); return null } else throw e
        }
        val p = j["product"]?.jsonObject
        val n = p?.get("nutriments")?.jsonObject
        if (j["status"].lng() != 1L || p == null || n == null) { put(key, NONE); return null }
        val kcal = n["energy-kcal_100g"].dbl() ?: n["energy_100g"].dbl()?.div(4.184)
        if (kcal == null) { put(key, NONE); return null }
        val name = p["product_name"].str()?.takeIf { it.isNotBlank() } ?: "Product $clean"
        val brand = p["brands"].str()?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
        val product = Product(
            listOfNotNull(name, brand?.let { "($it)" }).joinToString(" ").take(60), kcal,
            n["proteins_100g"].dbl() ?: 0.0, n["carbohydrates_100g"].dbl() ?: 0.0, n["fat_100g"].dbl() ?: 0.0,
            p["serving_quantity"].dbl()?.roundToInt()?.takeIf { it > 0 },
            fiber100 = n["fiber_100g"].dbl() ?: 0.0,
            sugar100 = n["sugars_100g"].dbl() ?: 0.0, sodium100 = sodiumMg(n),
            brand = brand.orEmpty()
        )
        put(key, product)
        return product
    }

    /** Name search; returns products that have an energy value (per 100 g). Retries 429/5xx with backoff. */
    suspend fun search(query: String): List<Product> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val key = "s:${trimmed.lowercase()}"
        (cached(key) as? List<*>)?.let { return it.filterIsInstance<Product>() }
        val q = java.net.URLEncoder.encode(trimmed, "UTF-8")
        val url = "https://world.openfoodfacts.org/cgi/search.pl?search_terms=$q&search_simple=1&action=process&json=1" +
            "&page_size=15&fields=product_name,brands,serving_quantity,nutriments"
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        val j = requestJson(req, attempts = 3)
        val products = j["products"]?.jsonArray?.mapNotNull { e ->
            runCatching { parseProduct(e.jsonObject) }.getOrNull()
        } ?: emptyList()
        put(key, products)
        return products
    }
}
