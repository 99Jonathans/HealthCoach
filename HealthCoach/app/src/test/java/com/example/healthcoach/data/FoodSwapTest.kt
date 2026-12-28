package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Swapping a logged product must replace values but keep the entry's place in the diary. */
class FoodSwapTest {
    private fun entry() = Food(
        id = 7L, date = "2026-12-20", text = "Altes Produkt", kcal = 250.0, protein = 10.0,
        carbs = 30.0, fat = 8.0, meal = "lunch", fiber = 2.0, sugar = 5.0, sodium = 300.0,
        hcId = "hc-1", grams = 120, planned = true, dishId = 3L
    )

    @Test
    fun swapKeepsPlaceAndReplacesValues() {
        val r = swappedFood(
            entry(), "Neues Produkt", 500.04, 20.06, 40.0, 10.0,
            fiber = 3.0, sugar = 4.0, sodium = 100.0, grams = 80
        )
        assertEquals(7L, r.id)
        assertEquals("2026-12-20", r.date)
        assertEquals("lunch", r.meal)
        assertTrue(r.planned)
        assertEquals(3L, r.dishId)
        assertEquals("hc-1", r.hcId)
        assertEquals("Neues Produkt", r.text)
        assertEquals(500.0, r.kcal, 0.0001)
        assertEquals(20.1, r.protein, 0.0001)
        assertEquals(40.0, r.carbs, 0.0001)
        assertEquals(10.0, r.fat, 0.0001)
        assertEquals(3.0, r.fiber, 0.0001)
        assertEquals(4.0, r.sugar, 0.0001)
        assertEquals(100.0, r.sodium, 0.0001)
        assertEquals(80, r.grams)
    }

    @Test
    fun swapDefaultsKeepGramsMealAndPlanned() {
        val r = swappedFood(entry(), "Reis", 130.0, 2.7, 28.0, 0.3)
        assertEquals(120, r.grams)
        assertEquals("lunch", r.meal)
        assertTrue(r.planned)
        assertEquals(0.0, r.fiber, 0.0001)
        assertEquals(0.0, r.sugar, 0.0001)
        assertEquals(0.0, r.sodium, 0.0001)
    }

    @Test
    fun swapClampsValuesAndFallsBackForBlankNameAndBadMeal() {
        val r = swappedFood(
            entry(), "   ", -50.0, -1.0, 0.0, 0.0, fiber = -2.0, sugar = -3.0, sodium = -4.0,
            grams = 99999, meal = "brunch", planned = false
        )
        assertEquals("Altes Produkt", r.text)
        assertEquals(0.0, r.kcal, 0.0001)
        assertEquals(0.0, r.protein, 0.0001)
        assertEquals(0.0, r.fiber, 0.0001)
        assertEquals(0.0, r.sugar, 0.0001)
        assertEquals(0.0, r.sodium, 0.0001)
        assertEquals(5000, r.grams)
        assertEquals("lunch", r.meal)
        assertFalse(r.planned)
        // A valid new meal moves the entry, an explicit zero gram keeps zero.
        val moved = swappedFood(entry(), "Apfel", 52.0, 0.3, 14.0, 0.2, grams = 0, meal = "snack")
        assertEquals("snack", moved.meal)
        assertEquals(0, moved.grams)
    }
}
