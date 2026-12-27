package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FoodShortcutsTest {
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

    private fun sample(phrase: String = "my shake", name: String = "Protein Shake") = FoodShortcut(
        phrase = phrase, name = name, kcal = 320.0, protein = 30.0, carbs = 35.0, fat = 8.0,
        fiber = 5.0, sugar = 6.0, sodium = 210.0, grams = 450, meal = "Breakfast"
    )

    @Test
    fun normalizePhraseIgnoresCaseSpacesAndTrailingPunctuation() {
        assertEquals("my shake", FoodShortcuts.normalizePhrase("  My   Shake! "))
        assertEquals("my shake", FoodShortcuts.normalizePhrase("MY SHAKE??"))
        assertEquals("", FoodShortcuts.normalizePhrase("   ..."))
    }

    @Test
    fun saveAndLoadRoundTripKeepsAllFieldsAndAssignsIds() {
        val saved = FoodShortcuts.upsert(tokens, sample())
        assertEquals(1, saved.size)
        assertTrue(saved[0].id > 0)
        val loaded = FoodShortcuts.load(Tokens(ctx)).single()
        assertEquals("my shake", loaded.phrase)
        assertEquals("Protein Shake", loaded.name)
        assertEquals(320.0, loaded.kcal, 0.001)
        assertEquals(30.0, loaded.protein, 0.001)
        assertEquals(35.0, loaded.carbs, 0.001)
        assertEquals(8.0, loaded.fat, 0.001)
        assertEquals(5.0, loaded.fiber, 0.001)
        assertEquals(6.0, loaded.sugar, 0.001)
        assertEquals(210.0, loaded.sodium, 0.001)
        assertEquals(450, loaded.grams)
        assertEquals("breakfast", loaded.meal)
        assertEquals(saved[0].id, loaded.id)
    }

    @Test
    fun saveNormalizesClampsDeduplicatesAndCapsTheList() {
        val many = (1..FoodShortcuts.MAX + 5).map { i -> sample("phrase $i", "Food $i") }
        FoodShortcuts.save(tokens, many + sample(" PHRASE   1 ", "Duplicate"))
        val loaded = FoodShortcuts.load(tokens)
        assertEquals(FoodShortcuts.MAX, loaded.size)
        assertEquals("phrase 1", loaded.first().phrase)
        assertEquals("Food 1", loaded.first().name)
        // Duplicate normalized phrase is ignored; invalid entries are cleaned.
        FoodShortcuts.save(
            tokens,
            listOf(
                sample("My Shake!", "Big Shake").copy(kcal = -50.0, protein = 5000.0, grams = 99999, meal = "nonsense"),
                sample("my   shake", "Other")
            )
        )
        val one = FoodShortcuts.load(tokens).single()
        assertEquals("my shake", one.phrase)
        assertEquals(0.0, one.kcal, 0.001)
        assertEquals(1000.0, one.protein, 0.001)
        assertEquals(5000, one.grams)
        assertEquals("snack", one.meal)
    }

    @Test
    fun upsertAtCapDropsOldestAndKeepsNewShortcut() {
        FoodShortcuts.save(tokens, (1..FoodShortcuts.MAX).map { i -> sample("phrase $i", "Food $i") })
        val out = FoodShortcuts.upsert(tokens, sample("new phrase", "New Food"))
        assertEquals(FoodShortcuts.MAX, out.size)
        assertTrue(out.any { it.phrase == "new phrase" })
        assertFalse(out.any { it.phrase == "phrase 1" })
        assertTrue(out.any { it.phrase == "phrase 2" })
    }

    @Test
    fun findMatchesNormalizedPhraseAndRemoveDeletesById() {
        val list = FoodShortcuts.upsert(tokens, sample())
        val hit = FoodShortcuts.find(list, "  MY   SHAKE? ")
        assertEquals("Protein Shake", hit?.name)
        assertNull(FoodShortcuts.find(list, "shake"))
        assertNull(FoodShortcuts.find(list, ""))
        val removed = FoodShortcuts.remove(tokens, list[0].id)
        assertTrue(removed.isEmpty())
        assertTrue(FoodShortcuts.load(tokens).isEmpty())
    }

    @Test
    fun corruptJsonLoadsAsEmptyAndEmptySaveClears() {
        tokens.put(FoodShortcuts.KEY, "{broken")
        assertTrue(FoodShortcuts.load(tokens).isEmpty())
        tokens.put(FoodShortcuts.KEY, "[{\"phrase\":\"x\"}]")
        assertTrue(FoodShortcuts.load(tokens).isEmpty())
        FoodShortcuts.upsert(tokens, sample())
        FoodShortcuts.save(tokens, emptyList())
        assertTrue(FoodShortcuts.load(tokens).isEmpty())
    }
}
