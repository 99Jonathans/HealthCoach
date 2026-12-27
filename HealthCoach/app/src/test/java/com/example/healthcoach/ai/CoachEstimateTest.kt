package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AiSettings
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.FoodLookup
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LOOKUP_SOURCE_OFF
import com.example.healthcoach.data.LookupCandidate
import com.example.healthcoach.data.LookupQuery
import com.example.healthcoach.data.Per100Estimate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachEstimateTest {
    private lateinit var ctx: Context
    private lateinit var coach: Coach
    private val today = "2026-12-22"

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        coach = Coach(ctx, AiSettings("test-key", "https://example.invalid/v1", "test-model"))
    }

    private fun estimateMatch(text: String, grams: Int): FoodMatch {
        val q = LookupQuery(text, grams = grams, estPer100 = Per100Estimate(52.0, 0.3, 14.0, 0.2))
        val chosen = FoodLookup.estimateCandidate(q, "Estimate")!!
        val zero = FoodMatch(query = q, date = today, meal = "snack", planned = false, chosen = chosen, alternatives = emptyList(), grams = grams, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        return FoodLookup.recalc(zero, grams, chosen)
    }

    private fun realMatch(text: String, grams: Int): FoodMatch {
        val chosen = LookupCandidate(
            name = text, source = LOOKUP_SOURCE_OFF, kcal100 = 89.0, protein100 = 1.1, carbs100 = 23.0, fat100 = 0.3
        )
        val q = LookupQuery(text, grams = grams)
        val zero = FoodMatch(query = q, date = today, meal = "snack", planned = false, chosen = chosen, alternatives = emptyList(), grams = grams, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        return FoodLookup.recalc(zero, grams, chosen)
    }

    @Test
    fun estimatePassRefinesEstimateItemsOnly() = runBlocking {
        val est = estimateMatch("Apfel", 150)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, est.chosen.source)
        assertEquals(78.0, est.kcal, 0.001)
        val real = realMatch("Banane", 120)
        var payloadSeen: JsonObject? = null
        val out = coach.refineEstimates(listOf(est, real), "Ich hatte einen Apfel") { payload ->
            payloadSeen = payload
            """{"items":[{"id":0,"food":"Apfel","kcal100":54,"protein100":0.3,"carbs100":13.8,"fat100":0.2}]}"""
        }
        val payload = payloadSeen!!
        assertEquals("test-model", payload["model"]?.jsonPrimitive?.content)
        assertEquals(0.1, payload["temperature"]?.jsonPrimitive?.doubleOrNull ?: 0.0, 0.001)
        val messages = payload["messages"]!!.jsonArray.map { it.jsonObject }
        assertTrue(messages[0]["content"]!!.jsonPrimitive.content.contains("precise nutrition calculator"))
        assertTrue(messages[0]["content"]!!.jsonPrimitive.content.contains("REFERENCE VALUES per 100 g"))
        val user = messages[1]["content"]!!.jsonPrimitive.content
        assertTrue(user.contains("Ich hatte einen Apfel"))
        assertTrue(user.contains("\"food\":\"Apfel\""))
        assertTrue(user.contains("\"grams\":150"))
        assertTrue(!user.contains("Banane"))
        // The estimate item is replaced by the refined per-100 g values scaled to its portion: 54 * 1.5 = 81 kcal.
        assertEquals(81.0, out[0].kcal, 0.001)
        assertEquals(150, out[0].grams)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, out[0].chosen.source)
        assertEquals(54.0, out[0].chosen.kcal100, 0.01)
        // Tracked with one decimal: 13.8 g * 1.5 = 20.7 g carbs.
        assertEquals(20.7, out[0].carbs, 0.001)
        // Real product matches are never touched by the estimate pass.
        assertEquals(real, out[1])
    }

    @Test
    fun estimatePassKeepsOldEstimateForMissingOrFailedRows() = runBlocking {
        val a = estimateMatch("Apfel", 150)
        val b = estimateMatch("Birne", 200)
        // Only id 0 is answered; id 1 keeps its previous estimate.
        val partial = coach.refineEstimates(listOf(a, b), "Obst") {
            """{"items":[{"id":0,"kcal100":54,"protein100":0.3,"carbs100":13.8,"fat100":0.2}]}"""
        }
        assertEquals(81.0, partial[0].kcal, 0.001)
        assertEquals(b.kcal, partial[1].kcal, 0.001)
        // A failed call keeps both old estimates.
        val failed = coach.refineEstimates(listOf(a, b), "Obst") { throw IOException("HTTP 500: boom") }
        assertEquals(a, failed[0])
        assertEquals(b, failed[1])
        // Garbage answers and all-zero rows change nothing.
        val garbage = coach.refineEstimates(listOf(a, b), "Obst") { "sorry, I cannot help" }
        assertEquals(a, garbage[0])
        assertEquals(b, garbage[1])
        val zeros = coach.refineEstimates(listOf(a), "Obst") { """{"items":[{"id":0,"kcal100":0,"protein100":0,"carbs100":0,"fat100":0}]}""" }
        assertEquals(a, zeros[0])
    }

    @Test
    fun estimatePassSkipsWhenThereAreNoEstimates() = runBlocking {
        val real = realMatch("Banane", 120)
        var called = false
        val out = coach.refineEstimates(listOf(real), "Banane") { called = true; "{}" }
        assertEquals(listOf(real), out)
        assertTrue(!called)
        // Without a key the pass never runs either.
        val keyless = Coach(ctx, AiSettings("", "https://example.invalid/v1", "test-model"))
        val est = estimateMatch("Apfel", 150)
        val out2 = keyless.refineEstimates(listOf(est), "Apfel") { called = true; "{}" }
        assertEquals(listOf(est), out2)
        assertTrue(!called)
    }
}
