package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Fast AI nutrition review before the confirmation card (replaces the old estimate-only pass). */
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
    fun reviewChecksAllItemsRefinesEstimatesAndKeepsRealProducts() = runBlocking {
        val est = estimateMatch("Apfel", 150)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, est.chosen.source)
        assertEquals(78.0, est.kcal, 0.001)
        val real = realMatch("Banane", 120)
        var payloadSeen: JsonObject? = null
        val out = coach.reviewNutrition(listOf(est, real), "Ich hatte einen Apfel und eine Banane") { payload ->
            payloadSeen = payload
            """{"items":[{"id":0,"ok":true,"issue":"","fix":{"kcal100":54,"protein100":0.3,"carbs100":13.8,"fat100":0.2}},{"id":1,"ok":true,"issue":""}]}"""
        }
        val payload = payloadSeen!!
        assertEquals("test-model", payload["model"]?.jsonPrimitive?.content)
        assertEquals(0.0, payload["temperature"]?.jsonPrimitive?.doubleOrNull ?: 1.0, 0.001)
        val messages = payload["messages"]!!.jsonArray.map { it.jsonObject }
        val system = messages[0]["content"]!!.jsonPrimitive.content
        assertTrue(system.contains("precise nutrition calculator"))
        assertTrue(system.contains("REFERENCE VALUES per 100 g"))
        assertTrue(system.contains("\"ok\""))
        val user = messages[1]["content"]!!.jsonPrimitive.content
        assertTrue(user.contains("Ich hatte einen Apfel und eine Banane"))
        // Every item of the card is reviewed quickly in one request: the estimate and the real product.
        assertTrue(user.contains("\"food\":\"Apfel\""))
        assertTrue(user.contains("\"source\":\"estimate\""))
        assertTrue(user.contains("\"food\":\"Banane\""))
        assertTrue(user.contains("\"source\":\"off\""))
        assertTrue(user.contains("\"grams\":150") && user.contains("\"grams\":120"))
        // The estimate is refined with the reviewed per-100 g values scaled to its portion: 54 * 1.5 = 81 kcal.
        assertEquals(81.0, out[0].kcal, 0.001)
        assertEquals(150, out[0].grams)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, out[0].chosen.source)
        assertEquals(54.0, out[0].chosen.kcal100, 0.01)
        assertEquals("", out[0].aiNote)
        // Tracked with one decimal: 13.8 g * 1.5 = 20.7 g carbs.
        assertEquals(20.7, out[0].carbs, 0.001)
        // A plausible real product stays untouched.
        assertEquals(real, out[1])
        assertEquals("", out[1].aiNote)
        assertFalse(out[1].aiCorrected)
    }

    @Test
    fun reviewCorrectsRealProductOnlyOnProblemWithFix() = runBlocking {
        // A wrong looked-up product (apple chips for a plain apple) is flagged by the review.
        val chips = LookupCandidate(
            name = "Apfel Chips", source = LOOKUP_SOURCE_OFF, kcal100 = 356.0, protein100 = 2.4, carbs100 = 80.0, fat100 = 3.3
        )
        val q = LookupQuery("Apfel", grams = 150)
        val real = FoodLookup.recalc(
            FoodMatch(
                query = q, date = today, meal = "snack", planned = false, chosen = chips, alternatives = emptyList(),
                grams = 150, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            ),
            150, chips
        )
        // A flagged product with corrected values becomes an AI estimate; the original stays selectable.
        val other = coach.reviewNutrition(listOf(real), "Apfel") {
            """{"items":[{"id":0,"ok":false,"issue":"Chips statt Apfel","fix":{"kcal100":52,"protein100":0.3,"carbs100":14,"fat100":0.2}}]}"""
        }.single()
        assertEquals(78.0, other.kcal, 0.001)
        assertEquals("Chips statt Apfel", other.aiNote)
        assertTrue(other.aiCorrected)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, other.chosen.source)
        assertEquals("Apfel", other.chosen.name)
        assertTrue(other.alternatives.any { it.source == LOOKUP_SOURCE_OFF && it.name == "Apfel Chips" })
        // Problem without corrected values: only a warning note, values and product stay.
        val noteOnly = coach.reviewNutrition(listOf(real), "Apfel") {
            """{"items":[{"id":0,"ok":false,"issue":"Werte wirken zu hoch"}]}"""
        }.single()
        assertEquals(real.kcal, noteOnly.kcal, 0.001)
        assertEquals(LOOKUP_SOURCE_OFF, noteOnly.chosen.source)
        assertEquals("Werte wirken zu hoch", noteOnly.aiNote)
        assertFalse(noteOnly.aiCorrected)
        // A plausible product with a fix is never changed.
        val okOut = coach.reviewNutrition(listOf(real), "Apfel") {
            """{"items":[{"id":0,"ok":true,"fix":{"kcal100":52,"protein100":0.3,"carbs100":14,"fat100":0.2}}]}"""
        }.single()
        assertEquals(real, okOut)
    }

    @Test
    fun reviewNotesImplausibleEstimateAndKeepsPreviousValuesWithoutFix() = runBlocking {
        val est = estimateMatch("Apfel", 150)
        // Estimate flagged with a fix: the reviewed values win and the issue is shown as a note.
        val withFix = coach.reviewNutrition(listOf(est), "Apfel") {
            """{"items":[{"id":0,"ok":false,"issue":"Wert zu hoch","fix":{"kcal100":52,"protein100":0.3,"carbs100":14,"fat100":0.2}}]}"""
        }.single()
        assertEquals(78.0, withFix.kcal, 0.001)
        assertEquals("Wert zu hoch", withFix.aiNote)
        assertFalse(withFix.aiCorrected)
        // Estimate flagged without fix: old estimate stays and the note is visible.
        val noFix = coach.reviewNutrition(listOf(est), "Apfel") {
            """{"items":[{"id":0,"ok":false,"issue":"Portion prüfen"}]}"""
        }.single()
        assertEquals(est.kcal, noFix.kcal, 0.001)
        assertEquals("Portion prüfen", noFix.aiNote)
        // Missing issue text falls back to the generic localized note.
        val generic = coach.reviewNutrition(listOf(est), "Apfel") {
            """{"items":[{"id":0,"ok":false}]}"""
        }.single()
        assertEquals(ctx.getString(R.string.items_ai_check_generic), generic.aiNote)
    }

    @Test
    fun reviewKeepsItemsOnFailedOrGarbageAnswers() = runBlocking {
        val a = estimateMatch("Apfel", 150)
        val b = realMatch("Banane", 120)
        val failed = coach.reviewNutrition(listOf(a, b), "Obst") { throw IOException("HTTP 500: boom") }
        assertEquals(listOf(a, b), failed)
        val garbage = coach.reviewNutrition(listOf(a, b), "Obst") { "sorry, I cannot help" }
        assertEquals(listOf(a, b), garbage)
        val zeros = coach.reviewNutrition(listOf(a), "Obst") {
            """{"items":[{"id":0,"ok":true,"fix":{"kcal100":0,"protein100":0,"carbs100":0,"fat100":0}}]}"""
        }
        assertEquals(a.kcal, zeros[0].kcal, 0.001)
        assertFalse(zeros[0].aiCorrected)
        // A partial answer leaves the missing row unchanged.
        val partial = coach.reviewNutrition(listOf(a, b), "Obst") {
            """{"items":[{"id":1,"ok":false,"issue":"zu viel Zucker"}]}"""
        }
        assertEquals(a, partial[0])
        assertEquals("zu viel Zucker", partial[1].aiNote)
        assertEquals(b.kcal, partial[1].kcal, 0.001)
    }

    @Test
    fun reviewSkipsWithoutKeyOrItems() = runBlocking {
        var called = false
        val est = estimateMatch("Apfel", 150)
        val keyless = Coach(ctx, AiSettings("", "https://example.invalid/v1", "test-model"))
        val out = keyless.reviewNutrition(listOf(est), "Apfel") { called = true; "{}" }
        assertEquals(listOf(est), out)
        assertTrue(!called)
        assertTrue(coach.reviewNutrition(emptyList(), "Apfel") { called = true; "{}" }.isEmpty())
        assertTrue(!called)
    }
}
