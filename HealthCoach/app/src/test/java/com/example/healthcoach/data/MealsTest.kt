package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MealsTest {
    @Test
    fun templateRoundTripKeepsSugarAndSodium() {
        val foods = listOf(
            Food(date = "", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, fiber = 8.0, sugar = 12.0, sodium = 450.0),
            Food(date = "", text = "Apple", kcal = 80.0, protein = 0.0, carbs = 20.0, fat = 0.0, fiber = 3.0)
        )
        val decoded = decodeItems(encodeItems(foods))
        assertEquals(2, decoded.size)
        assertEquals("Oats", decoded[0].text)
        assertEquals(8.0, decoded[0].fiber, 0.001)
        assertEquals(12.0, decoded[0].sugar, 0.001)
        assertEquals(450.0, decoded[0].sodium, 0.001)
        assertEquals(3.0, decoded[1].fiber, 0.001)
        assertEquals(0.0, decoded[1].sugar, 0.001)
        assertEquals(0.0, decoded[1].sodium, 0.001)
    }

    @Test
    fun templateRoundTripKeepsGrams() {
        val foods = listOf(Food(date = "", text = "Quark", kcal = 140.0, protein = 24.0, carbs = 8.0, fat = 1.0, grams = 200))
        val decoded = decodeItems(encodeItems(foods)).single()
        assertEquals(200, decoded.grams)
        assertEquals(24.0, decoded.protein, 0.001)
        val legacy = decodeItems("Oats|300|10|54|6|8|12|450").single()
        assertEquals(0, legacy.grams)
        assertEquals(450.0, legacy.sodium, 0.001)
    }

    @Test
    fun oldTemplateFormatStillDecodes() {
        val f = decodeItems("Oats|300|10|54|6|8").single()
        assertEquals("Oats", f.text)
        assertEquals(300.0, f.kcal, 0.001)
        assertEquals(8.0, f.fiber, 0.001)
        assertEquals(0.0, f.sugar, 0.001)
        assertEquals(0.0, f.sodium, 0.001)
    }
}
