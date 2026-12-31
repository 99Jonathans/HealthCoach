package com.example.healthcoach.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class OpenFoodFactsTest {
    @After
    fun tearDown() { OpenFoodFacts.resetHooks() }

    private fun productJson(name: String, kcal: Double = 370.0): JsonObject = Json.parseToJsonElement(
        """{"status":1,"product":{"product_name":"$name","brands":"Coop, Other","serving_quantity":40,
        "nutriments":{"energy-kcal_100g":$kcal,"proteins_100g":12,"carbohydrates_100g":60,"fat_100g":6,"fiber_100g":8,"sugars_100g":5,"salt_100g":0.5}}}"""
    ).jsonObject

    @Test
    fun searchRetries429WithRetryAfterAndThenSucceeds() = runBlocking {
        var calls = 0
        val waits = mutableListOf<Long>()
        OpenFoodFacts.sleeper = { waits += it }
        OpenFoodFacts.fetcher = {
            calls++
            if (calls == 1) throw HttpError(429, "slow down", retryAfterSec = 2)
            Json.parseToJsonElement("""{"products":[{"product_name":"Oats","nutriments":{"energy-kcal_100g":370,"proteins_100g":12,"carbohydrates_100g":60,"fat_100g":6}}]}""").jsonObject
        }
        val res = OpenFoodFacts.search("oats")
        assertEquals(2, calls)
        assertEquals(listOf(2000L), waits)
        assertEquals("Oats", res.single().name)
        assertEquals(370.0, res.single().kcal100, 0.001)
    }

    @Test
    fun searchGivesUpAfterThreeServerErrorsWithBackoff() = runBlocking {
        var calls = 0
        val waits = mutableListOf<Long>()
        OpenFoodFacts.sleeper = { waits += it }
        OpenFoodFacts.fetcher = { calls++; throw IOException("HTTP 503: down") }
        try {
            OpenFoodFacts.search("quark")
            fail("expected failure")
        } catch (e: IOException) {
            assertTrue(e.message!!.startsWith("HTTP 503"))
        }
        assertEquals(3, calls)
        assertEquals(listOf(700L, 1400L), waits)
    }

    @Test
    fun fetchRetriesOnceAndCaches() = runBlocking {
        var calls = 0
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            calls++
            if (calls == 1) throw HttpError(429, "busy", retryAfterSec = 60)
            productJson("Haferflocken")
        }
        val p = OpenFoodFacts.fetch("7612345678901")
        assertNotNull(p)
        assertEquals("Haferflocken (Coop)", p!!.name)
        assertEquals(200.0, p.sodium100, 0.01) // salt 0.5 g -> 200 mg sodium
        assertEquals(40, p.servingG)
        // Second call is served from the cache (no network, no sleep).
        assertEquals(p, OpenFoodFacts.fetch("7612 345 678 901"))
        assertEquals(2, calls)
    }

    @Test
    fun fetchUnknownReturnsNullAndIsCached() = runBlocking {
        var calls = 0
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            calls++
            throw HttpError(404, "not found")
        }
        assertNull(OpenFoodFacts.fetch("4000000000000"))
        assertNull(OpenFoodFacts.fetch("4000000000000"))
        assertEquals(1, calls)
    }

    @Test
    fun searchResultsAreCachedByQuery() = runBlocking {
        var calls = 0
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            calls++
            Json.parseToJsonElement("""{"products":[{"product_name":"Skyr","nutriments":{"energy-kcal_100g":63,"proteins_100g":11}}]}""").jsonObject
        }
        assertEquals(1, OpenFoodFacts.search("Skyr").size)
        assertEquals(1, OpenFoodFacts.search(" skyr ").size)
        assertEquals(1, calls)
        assertTrue(OpenFoodFacts.search("other").isNotEmpty())
        assertEquals(2, calls)
    }

    @Test
    fun upcATriesEan13WithLeadingZero() = runBlocking {
        val requested = mutableListOf<String>()
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = { req ->
            requested += req.url.toString()
            if (req.url.encodedPath.contains("/0012345678905")) productJson("UPC Produkt")
            else throw HttpError(404, "not found")
        }
        val p = OpenFoodFacts.fetch("012345678905")
        assertNotNull(p)
        assertEquals("UPC Produkt (Coop)", p!!.name)
        assertEquals(2, requested.size)
        assertTrue(requested[1].contains("/0012345678905"))
    }

    @Test
    fun readsQualityFieldsFromOpenFoodFacts() = runBlocking {
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            Json.parseToJsonElement(
                """{"status":1,"product":{"product_name":"Joghurt","serving_size":"1 Becher (150 g)","nutriscore_grade":"b","nova_group":2,"allergens_tags":["en:milk"],"nutriments":{"energy-kcal_100g":60,"proteins_100g":4}}}"""
            ).jsonObject
        }
        val p = OpenFoodFacts.fetch("7612345678901")!!
        assertEquals("b", p.nutriscore)
        assertEquals(2, p.novaGroup)
        assertEquals(listOf("milk"), p.allergens)
        assertEquals("1 Becher (150 g)", p.servingText)
    }

    @Test
    fun cacheExpiresAfterTtl() = runBlocking {
        var calls = 0
        var now = 1_000_000L
        OpenFoodFacts.nowMs = { now }
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            calls++
            Json.parseToJsonElement("""{"products":[{"product_name":"Milk","nutriments":{"energy-kcal_100g":64}}]}""").jsonObject
        }
        OpenFoodFacts.search("milk")
        now += 6 * 60_000L
        OpenFoodFacts.search("milk")
        assertEquals(2, calls)
    }

    @Test
    fun searchRanksBestNameMatchFirstAndDropsDuplicates() = runBlocking {
        OpenFoodFacts.clearCache()
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            Json.parseToJsonElement(
                """{"products":[
                {"product_name":"Apfel Chips","nutriments":{"energy-kcal_100g":356,"proteins_100g":2.4}},
                {"product_name":"Apfelmus","nutriments":{"energy-kcal_100g":250,"proteins_100g":0.2}},
                {"product_name":"Apfel","nutriments":{"energy-kcal_100g":52,"proteins_100g":0.3}},
                {"product_name":"Apfel","nutriments":{"energy-kcal_100g":52,"proteins_100g":0.3}}
                ]}"""
            ).jsonObject
        }
        val res = OpenFoodFacts.search("Apfel")
        assertEquals("Apfel", res.first().name)
        assertEquals(3, res.size)
        assertEquals("Apfel Chips", res[1].name)
        assertEquals("Apfelmus", res[2].name)
    }
}
