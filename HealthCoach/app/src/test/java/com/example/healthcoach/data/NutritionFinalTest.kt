package com.example.healthcoach.data

import com.example.healthcoach.ui.shopCategory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Final nutrition round: per-serving recipe planning, history search, shopping categories, OFF sodium. */
class NutritionFinalTest {
    private val oldLocale = Locale.getDefault()

    @After
    fun tearDown() {
        Locale.setDefault(oldLocale)
        OpenFoodFacts.resetHooks()
        OpenFoodFacts.clearCache()
    }

    @Test
    fun recipePlanEntryStoresIngredientsPerServingAndPortionsScaleShopping() {
        Locale.setDefault(Locale.US)
        val r = SavedRecipe(
            name = "Pasta", servings = 4, kcal = 550.0, protein = 25.0, carbs = 80.0, fat = 12.0,
            fiber = 6.0, sugar = 8.0, sodium = 400.0,
            text = "Zutaten:\n400 g Pasta\n8 Eier\n4 Zwiebeln\nSalz\n\nZubereitung:\nKochen und servieren."
        )
        val one = recipePlanEntry(r, "2026-12-29", "lunch", 1.0)
        assertEquals(100, one.servingsX100)
        assertEquals(550.0, one.kcal, 0.001)
        assertEquals("100 g Pasta\n2 Eier\n1 Zwiebeln\nSalz", one.ingredients)
        assertFalse(one.ingredients.contains("Kochen"))

        val two = recipePlanEntry(r, "2026-12-29", "dinner", 2.0)
        assertEquals(200, two.servingsX100)
        assertEquals(1100.0, two.kcal, 0.001)
        assertEquals(one.ingredients, two.ingredients) // ingredients stay per serving

        val needsOne = planShoppingNeeds(listOf(one)).associate { it.name.lowercase() to it.amount }
        assertEquals("100 g", needsOne["pasta"])
        assertEquals("2", needsOne["eier"])
        assertEquals("1", needsOne["zwiebeln"])
        val needsTwo = planShoppingNeeds(listOf(two)).associate { it.name.lowercase() to it.amount }
        assertEquals("200 g", needsTwo["pasta"])
        assertEquals("4", needsTwo["eier"])
        assertEquals("2", needsTwo["zwiebeln"])
    }

    @Test
    fun singleServingRecipeKeepsFullTextForHalfPortions() {
        Locale.setDefault(Locale.US)
        val text = "2 Scheiben Brot\n1 Ei\n\nZubereitung:\nToast toasten."
        val r = SavedRecipe(name = "Toast", servings = 1, kcal = 300.0, protein = 14.0, text = text)
        val one = recipePlanEntry(r, "2026-12-29", "breakfast")
        assertEquals(text, one.ingredients)
        val half = recipePlanEntry(r, "2026-12-29", "breakfast", 0.5)
        assertEquals(50, half.servingsX100)
        assertEquals(150.0, half.kcal, 0.001)
        assertEquals(text, half.ingredients)
    }

    @Test
    fun scaledPlanIngredientsScalesPerServingAmountsToPortions() {
        Locale.setDefault(Locale.US)
        val oneServing = "100 g Pasta\n2 Eier\nSalz"
        assertEquals("200 g Pasta\n4 Eier\nSalz", scaledPlanIngredients(oneServing, 200))
        assertEquals("50 g Pasta\n1 Eier\nSalz", scaledPlanIngredients(oneServing, 50))
        assertEquals(oneServing, scaledPlanIngredients(oneServing, 100))
        assertEquals("", scaledPlanIngredients("", 200))
        // The result can be parsed and subtracted from the shopping list again.
        val parsed = parseRecipeIngredients(scaledPlanIngredients(oneServing, 300))
        assertEquals(listOf("Pasta", "Eier", "Salz"), parsed.map { it.name })
        assertEquals(listOf("300 g", "6", ""), parsed.map { it.amount })
    }

    @Test
    fun historyFoodMatchesFindsAccentInsensitiveNewestEatenFoods() {
        val history = listOf(
            Food(id = 1, date = "2026-12-20", text = "Müsli mit Milch", kcal = 350.0, protein = 12.0, carbs = 50.0, fat = 10.0),
            Food(id = 2, date = "2026-12-25", text = "Muesli Bowl", kcal = 400.0, protein = 15.0, carbs = 60.0, fat = 9.0),
            Food(id = 3, date = "2026-12-26", text = "Muesli Bowl", kcal = 420.0, protein = 16.0, carbs = 60.0, fat = 9.0),
            Food(id = 4, date = "2026-12-27", text = "Müsli geplant", kcal = 300.0, protein = 10.0, carbs = 40.0, fat = 8.0, planned = true),
            Food(id = 5, date = "2026-12-27", text = "Apfel", kcal = 80.0, protein = 0.4, carbs = 20.0, fat = 0.3)
        )
        // Newest first, one row per name (id 3 beats the older id 2), planned entries are ignored.
        assertEquals(listOf(3L, 1L), historyFoodMatches(history, "müsli").map { it.id })
        assertEquals(listOf(3L, 1L), historyFoodMatches(history, "muesli").map { it.id })
        assertEquals(listOf(5L), historyFoodMatches(history, "APFEL").map { it.id })
        assertTrue(historyFoodMatches(history, "pizza").isEmpty())
        assertTrue(historyFoodMatches(history, "  ").isEmpty())
        assertEquals(1, historyFoodMatches(history, "muesli", limit = 1).size)
        assertTrue(foodSearchKey("Müsli").contains(foodSearchKey("müs")))
        assertTrue(foodSearchKey("Muesli").contains(foodSearchKey("müsli")))
    }

    @Test
    fun historyFoodMatchesRanksExactNameBeforeLongerSimilarNames() {
        val history = listOf(
            Food(id = 10, date = "2026-12-27", text = "Apfelkuchen", kcal = 250.0, protein = 3.0, carbs = 35.0, fat = 10.0),
            Food(id = 11, date = "2026-12-20", text = "Apfel", kcal = 80.0, protein = 0.4, carbs = 20.0, fat = 0.3),
            Food(id = 12, date = "2026-12-26", text = "Bioapfelkuchen", kcal = 260.0, protein = 3.0, carbs = 36.0, fat = 10.0),
            Food(id = 13, date = "2026-12-25", text = "Bio Apfel", kcal = 82.0, protein = 0.4, carbs = 20.0, fat = 0.3)
        )
        // Exact name first, then names starting with the query, then a word start, then other substrings.
        assertEquals(listOf(11L, 10L, 13L, 12L), historyFoodMatches(history, "Apfel").map { it.id })
        assertEquals(0, foodSearchRank("Apfel", "apfel"))
        assertEquals(1, foodSearchRank("Apfelkuchen", "apfel"))
        assertEquals(2, foodSearchRank("Bio Apfel", "apfel"))
        assertEquals(3, foodSearchRank("Bioapfelkuchen", "apfel"))
    }

    @Test
    fun shopCategoryUnderstandsEnglishAndGermanNamesInAnyLocale() {
        Locale.setDefault(Locale("tr"))
        assertEquals(0, shopCategory("Fresh Spinach"))
        assertEquals(0, shopCategory("Apfel"))
        assertEquals(1, shopCategory("Greek yogurt"))
        assertEquals(1, shopCategory("Joghurt"))
        assertEquals(2, shopCategory("Chicken breast"))
        assertEquals(2, shopCategory("CHICKEN"))
        assertEquals(3, shopCategory("Whole grain bread"))
        assertEquals(4, shopCategory("Whole wheat pasta"))
        assertEquals(4, shopCategory("Reis"))
        assertEquals(5, shopCategory("Kitchen towel"))
    }

    @Test
    fun openFoodFactsFallsBackToSaltWhenReportedSodiumIsZero() = runBlocking {
        OpenFoodFacts.clearCache()
        OpenFoodFacts.sleeper = { }
        OpenFoodFacts.fetcher = {
            Json.parseToJsonElement(
                """{"status":1,"product":{"product_name":"Brot","nutriments":{"energy-kcal_100g":250,"proteins_100g":8,"carbohydrates_100g":45,"fat_100g":4,"sodium_100g":0,"salt_100g":1.0}}}"""
            ).jsonObject
        }
        val p = OpenFoodFacts.fetch("4012345678901")
        assertNotNull(p)
        assertEquals(400.0, p!!.sodium100, 0.01) // 1 g salt -> 400 mg sodium
    }

    @Test
    fun fractionalAndRangeAmountsScaleAndSearchDoesNotOverMatch() {
        Locale.setDefault(Locale.US)
        assertEquals("0.25 TL", scaleIngredientAmount("½ TL", 0.5))
        assertEquals("0.25 TL", scaleIngredientAmount("1/2 TL", 0.5))
        assertEquals("1-2 Prisen", scaleIngredientAmount("2-4 Prisen", 0.5))
        assertEquals("1 TL", mergeShoppingAmount("½ TL", "1/2 TL"))
        val used = ShoppingItem(name = "Salz", amount = "1 TL", fromPlan = true)
        assertEquals("0.5 TL", subtractUsedShopping(listOf(used), "½ TL Salz").single().amount)
        assertEquals(
            "1.5 TL Salz\n1.5 TL Zucker\n6-12 Prisen Pfeffer",
            scaledPlanIngredients("½ TL Salz\n1/2 TL Zucker\n2-4 Prisen Pfeffer", 300)
        )
        assertEquals(
            "0.25 TL Salz\n0.25 TL Zucker",
            recipeIngredientsForOneServing("Zutaten:\n½ TL Salz\n1/2 TL Zucker", 2)
        )
        // "Oel" must not match "Cola" or "Schokolade" through a blanket vowel replacement.
        assertEquals("muesli", foodSearchKey("Müsli"))
        assertEquals("muesli", foodSearchKey("Muesli"))
        val history = listOf(Food(id = 1, date = "2026-12-20", text = "Cola", kcal = 140.0, protein = 0.0, carbs = 35.0, fat = 0.0))
        assertTrue(historyFoodMatches(history, "Oel").isEmpty())
    }
}
