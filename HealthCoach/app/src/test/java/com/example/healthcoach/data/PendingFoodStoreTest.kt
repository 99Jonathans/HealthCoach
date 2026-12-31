package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The pending AI food queue must survive JSON round-trips and fail safely on bad data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PendingFoodStoreTest {
    private lateinit var ctx: Context
    private lateinit var tokens: Tokens

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        tokens = Tokens(ctx)
    }

    private fun sample(desc: String = "Oats", dishName: String = "", dishKey: String = "") = FoodMatch(
        query = LookupQuery(
            desc = desc, brand = "Migros", store = "Migros", grams = 80, estKcal = 300.0, estProtein = 10.0,
            estCarbs = 54.0, estFat = 6.0, estPer100 = Per100Estimate(375.0, 12.5, 67.5, 7.5)
        ),
        date = "2026-12-23", meal = "breakfast", planned = true,
        chosen = LookupCandidate(
            name = desc, brand = "Migros", store = "Migros", source = LOOKUP_SOURCE_CACHE, sourceLabel = "web",
            kcal100 = 375.0, protein100 = 12.5, carbs100 = 67.5, fat100 = 7.5, fiber100 = 8.0, sugar100 = 1.0,
            sodium100 = 5.0, servingG = 80, score = 12.5, detail = "migros.ch"
        ),
        alternatives = listOf(
            LookupCandidate(name = "Other", source = LOOKUP_SOURCE_OFF, sourceLabel = "Open Food Facts", kcal100 = 350.0, protein100 = 10.0, carbs100 = 60.0, fat100 = 5.0)
        ),
        grams = 80, kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, fiber = 6.0, sugar = 1.0, sodium = 4.0,
        dishName = dishName, dishKey = dishKey, aiNote = "checked", aiCorrected = true
    )

    @Test
    fun saveAndLoadRoundTripKeepsAllFields() {
        val items = listOf(sample(), sample("Banana", dishName = "Bowl", dishKey = "dish_0_2026-12-23_breakfast"))
        PendingFoodStore.save(tokens, items)
        val loaded = PendingFoodStore.load(Tokens(ctx))
        assertEquals(2, loaded.size)
        val first = loaded[0]
        assertEquals("Oats", first.query.desc)
        assertEquals("Migros", first.query.brand)
        assertEquals(375.0, first.query.estPer100!!.kcal, 0.001)
        assertEquals("2026-12-23", first.date)
        assertEquals("breakfast", first.meal)
        assertTrue(first.planned)
        assertEquals("Oats (Migros)", first.displayName)
        assertEquals("web", first.chosen.sourceLabel)
        assertEquals(8.0, first.chosen.fiber100, 0.001)
        assertEquals(12.5, first.chosen.score, 0.001)
        assertEquals(1, first.alternatives.size)
        assertEquals("Open Food Facts", first.alternatives[0].sourceLabel)
        assertEquals(80, first.grams)
        assertEquals(300.0, first.kcal, 0.001)
        assertEquals(54.0, first.carbs, 0.001)
        assertEquals(6.0, first.fiber, 0.001)
        assertEquals(1.0, first.sugar, 0.001)
        assertEquals(4.0, first.sodium, 0.001)
        assertEquals("checked", first.aiNote)
        assertTrue(first.aiCorrected)
        val second = loaded[1]
        assertEquals("Bowl", second.dishName)
        assertEquals("dish_0_2026-12-23_breakfast", second.dishKey)
        assertTrue(second.isDishItem)
        assertNull(first.dishKey.ifBlank { null })
    }

    @Test
    fun appendKeepsExistingItemsAndCapsTheQueue() {
        PendingFoodStore.save(tokens, listOf(sample("Oats")))
        PendingFoodStore.append(tokens, listOf(sample("Apple")))
        assertEquals(listOf("Oats", "Apple"), PendingFoodStore.load(tokens).map { it.query.desc })
        PendingFoodStore.append(tokens, emptyList())
        assertEquals(2, PendingFoodStore.load(tokens).size)
        val many = (1..PendingFoodStore.MAX + 5).map { sample("Item $it") }
        PendingFoodStore.save(tokens, many)
        val capped = PendingFoodStore.load(tokens)
        assertEquals(PendingFoodStore.MAX, capped.size)
        assertEquals("Item 6", capped.first().query.desc)
    }

    @Test
    fun clearAndCorruptDataReturnEmptySafely() {
        PendingFoodStore.save(tokens, listOf(sample()))
        PendingFoodStore.clear(tokens)
        assertTrue(PendingFoodStore.load(tokens).isEmpty())
        // Corrupt or partially written JSON never crashes; bad rows are skipped.
        tokens.put(PendingFoodStore.KEY, "{not json")
        assertTrue(PendingFoodStore.load(tokens).isEmpty())
        tokens.put(PendingFoodStore.KEY, "[{\"query\":{\"desc\":\"x\"}}]")
        assertTrue(PendingFoodStore.load(tokens).isEmpty())
        PendingFoodStore.save(tokens, emptyList())
        assertTrue(PendingFoodStore.load(tokens).isEmpty())
    }

    @Test
    fun loadKeepsLegacyItemsWithoutAiCheckFields() {
        val legacy = """[{"query":{"desc":"Oats","grams":80},"date":"2026-12-23","meal":"breakfast","planned":false,
            "chosen":{"name":"Oats","source":"off","sourceLabel":"Open Food Facts","kcal100":375,"protein100":12.5,"carbs100":67.5,"fat100":7.5},
            "alternatives":[],"grams":80,"kcal":300,"protein":10,"carbs":54,"fat":6}]"""
        tokens.put(PendingFoodStore.KEY, legacy)
        val item = PendingFoodStore.load(tokens).single()
        assertEquals("Oats", item.query.desc)
        assertEquals(300.0, item.kcal, 0.001)
        assertEquals("", item.aiNote)
        assertTrue(!item.aiCorrected)
    }
}
