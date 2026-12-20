package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSuggestionsTest {
    @Test
    fun buildFoodOptionsDeduplicatesAndFlagsFavoriteUsualSnack() {
        val favorites = listOf(CustomFood(name = "Quark", kcal = 70, protein = 12, carbs = 4, fat = 0))
        val recent = listOf(Food(date = "2026-12-18", text = "quark", kcal = 140, protein = 24, carbs = 8, fat = 1, meal = "snack", grams = 200))
        val history = listOf(
            Food(date = "2026-12-17", text = "Quark", kcal = 140, protein = 24, carbs = 8, fat = 1, meal = "dinner", grams = 200),
            Food(date = "2026-12-16", text = "Quark", kcal = 140, protein = 24, carbs = 8, fat = 1, meal = "breakfast", grams = 200),
            Food(date = "2026-12-14", text = "Quark", kcal = 140, protein = 24, carbs = 8, fat = 1, meal = "snack", grams = 200),
            Food(date = "2026-12-15", text = "Ghost", kcal = 500, protein = 10, carbs = 10, fat = 10, meal = "snack", planned = true)
        )
        val options = buildFoodOptions(favorites, recent, history)
        val quark = options.single { it.name == "quark" }
        assertEquals(140, quark.kcal)
        assertEquals(200, quark.grams)
        assertTrue(quark.favorite)
        assertTrue(quark.usual) // 4 eaten entries
        assertTrue(quark.snackHistory)
        assertFalse(options.any { it.name == "Ghost" }) // planned only is ignored
        assertEquals(1, options.count { it.name.equals("quark", ignoreCase = true) })
    }

    @Test
    fun suggestFoodsScalesGramsToFitCaloriesAndProtein() {
        val quark = FoodOption(name = "Quark", kcal = 140, protein = 24, carbs = 8, fat = 1, grams = 200)
        // 300 kcal open, 30 g protein open: protein allows 250 g, calories would allow ~428 g
        val s = suggestFoods(listOf(quark), remKcal = 300, remProtein = 30, remFiber = 0).single()
        assertEquals(250, s.grams)
        assertEquals(175, s.kcal)
        assertEquals(30, s.protein)
        assertEquals(1.0, s.portions, 0.001)
    }

    @Test
    fun suggestFoodsNeverExceedsOpenCaloriesByMuch() {
        val oats = FoodOption(name = "Oats", kcal = 380, protein = 13, carbs = 60, fat = 7, grams = 100)
        val s = suggestFoods(listOf(oats), remKcal = 300, remProtein = 0, remFiber = 0).single()
        assertEquals(80, s.grams)
        assertEquals(304, s.kcal)
        assertTrue(s.kcal <= 330)
    }

    @Test
    fun suggestFoodsUsesPortionsWithoutGramsAndNeedsEnoughCalories() {
        val apple = FoodOption(name = "Apple", kcal = 80, protein = 0, carbs = 20, fat = 0)
        assertEquals(2.0, suggestFoods(listOf(apple), remKcal = 200, remProtein = 0, remFiber = 0).single().portions, 0.001)
        val one = suggestFoods(listOf(apple), remKcal = 100, remProtein = 0, remFiber = 0).single()
        assertEquals(1.0, one.portions, 0.001)
        assertEquals(0, one.grams)
        assertEquals(80, one.kcal)
        assertTrue(suggestFoods(listOf(apple), remKcal = 79, remProtein = 0, remFiber = 0).isEmpty())
    }

    @Test
    fun snackModePrefersFoodsThatWereSnacksBefore() {
        val plain = FoodOption(name = "Toast", kcal = 100, protein = 10, carbs = 10, fat = 3, fiber = 4)
        val snack = FoodOption(name = "Cottage cheese", kcal = 100, protein = 10, carbs = 10, fat = 3, fiber = 4, snackHistory = true)
        val normal = suggestFoods(listOf(plain, snack), remKcal = 200, remProtein = 20, remFiber = 8, snackMode = false)
        assertEquals("Toast", normal.first().name)
        val evening = suggestFoods(listOf(plain, snack), remKcal = 200, remProtein = 20, remFiber = 8, snackMode = true)
        assertEquals("Cottage cheese", evening.first().name)
        assertTrue(evening.first().score > normal.first().score)
    }

    @Test
    fun habitFoodsReturnsMostFrequentFoodsForTheMealInRange() {
        val food = listOf(
            Food(id = 1, date = "2026-12-18", text = "Oats", kcal = 300, protein = 10, carbs = 50, fat = 6, meal = "breakfast"),
            Food(id = 2, date = "2026-12-17", text = "Oats", kcal = 320, protein = 11, carbs = 52, fat = 6, meal = "breakfast"),
            Food(id = 3, date = "2026-12-16", text = "oats", kcal = 310, protein = 10, carbs = 51, fat = 6, meal = "breakfast"),
            Food(id = 4, date = "2026-12-15", text = "Banana", kcal = 100, protein = 1, carbs = 23, fat = 0, meal = "breakfast"),
            Food(id = 5, date = "2026-12-14", text = "Eggs", kcal = 150, protein = 12, carbs = 1, fat = 10, meal = "lunch"),
            Food(id = 6, date = "2026-12-13", text = "Pancake", kcal = 400, protein = 8, carbs = 60, fat = 12, meal = "breakfast", planned = true),
            Food(id = 7, date = "2026-11-01", text = "Old toast", kcal = 200, protein = 6, carbs = 30, fat = 5, meal = "breakfast")
        )
        val usual = habitFoods(food, "Breakfast", "2026-12-01", 2)
        assertEquals(listOf("oats", "Banana"), usual.map { it.text })
        assertEquals(310, usual[0].kcal) // newest values win
        assertEquals(1, habitFoods(food, "breakfast", "2026-12-01", 1).size)
        assertTrue(habitFoods(food, "dinner", "2026-12-01").isEmpty())
    }
}
