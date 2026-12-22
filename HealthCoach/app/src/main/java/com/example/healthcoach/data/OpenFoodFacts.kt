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
    /** Open Food Facts stores sodium in grams and/or salt in grams; 1 g salt contains about 400 mg sodium. */
    private fun sodiumMg(n: JsonObject): Double =
        n["sodium_100g"].dbl()?.let { it * 1000.0 } ?: n["salt_100g"].dbl()?.let { it * 400.0 } ?: 0.0
    /** Returns null if the product is unknown or has no energy value. */
    suspend fun fetch(code: String): Product? {
        val clean = code.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val url = "https://world.openfoodfacts.org/api/v2/product/$clean.json?fields=product_name,brands,serving_quantity,nutriments"
        val j = try {
            Http.json(Request.Builder().url(url).header("User-Agent", "HealthCoach/1.0 (Android personal app)").build()).jsonObject
        } catch (e: IOException) {
            if (e.message?.startsWith("HTTP 404") == true) return null else throw e
        }
        if (j["status"].lng() != 1L) return null
        val p = j["product"]?.jsonObject ?: return null
        val n = p["nutriments"]?.jsonObject ?: return null
        val kcal = n["energy-kcal_100g"].dbl() ?: n["energy_100g"].dbl()?.div(4.184) ?: return null
        val name = p["product_name"].str()?.takeIf { it.isNotBlank() } ?: "Product $clean"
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

    /** Name search; returns products that have an energy value (per 100 g). Retries 429/5xx briefly. */
    suspend fun search(query: String): List<Product> {
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://world.openfoodfacts.org/cgi/search.pl?search_terms=$q&search_simple=1&action=process&json=1" +
            "&page_size=15&fields=product_name,brands,serving_quantity,nutriments"
        val req = Request.Builder().url(url).header("User-Agent", "HealthCoach/1.0 (Android personal app)").build()
        var root: JsonObject? = null
        var lastError: IOException? = null
        for (attempt in 0 until 3) {
            try {
                root = Http.json(req).jsonObject
                break
            } catch (e: IOException) {
                lastError = e
                // Open Food Facts answers with 429/5xx under load; a short pause usually recovers.
                val transient = e.message?.let { Regex("HTTP (429|5\\d\\d)").containsMatchIn(it) } == true
                if (!transient || attempt == 2) throw e
                delay(700L * (attempt + 1))
            }
        }
        val j = root ?: throw (lastError ?: IOException("Open Food Facts search failed"))
        return j["products"]?.jsonArray?.mapNotNull { e ->
            val p = e.jsonObject
            val n = p["nutriments"]?.jsonObject ?: return@mapNotNull null
            val kcal = n["energy-kcal_100g"].dbl() ?: n["energy_100g"].dbl()?.div(4.184) ?: return@mapNotNull null
            val name = p["product_name"].str()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val brand = p["brands"].str()?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
            Product(
                listOfNotNull(name, brand?.let { "($it)" }).joinToString(" ").take(60), kcal,
                n["proteins_100g"].dbl() ?: 0.0, n["carbohydrates_100g"].dbl() ?: 0.0, n["fat_100g"].dbl() ?: 0.0,
                p["serving_quantity"].dbl()?.roundToInt()?.takeIf { it > 0 },
                fiber100 = n["fiber_100g"].dbl() ?: 0.0,
                sugar100 = n["sugars_100g"].dbl() ?: 0.0, sodium100 = sodiumMg(n),
                brand = brand.orEmpty()
            )
        } ?: emptyList()
    }
}
