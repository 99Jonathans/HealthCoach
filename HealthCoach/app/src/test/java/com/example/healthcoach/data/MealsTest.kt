package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MealsTest {
    @Test
    fun templateRoundTripKeepsSugarAndSodium() {
        val foods = listOf(
            Food(date = "", text = "Oats", kcal = 300, protein = 10, carbs = 54, fat = 6, fiber = 8, sugar = 12, sodium = 450),
            Food(date = "", text = "Apple", kcal = 80, protein = 0, carbs = 20, fat = 0, fiber = 3)
        )
        val decoded = decodeItems(encodeItems(foods))
        assertEquals(2, decoded.size)
        assertEquals("Oats", decoded[0].text)
        assertEquals(8, decoded[0].fiber)
        assertEquals(12, decoded[0].sugar)
        assertEquals(450, decoded[0].sodium)
        assertEquals(3, decoded[1].fiber)
        assertEquals(0, decoded[1].sugar)
        assertEquals(0, decoded[1].sodium)
    }

    @Test
    fun templateRoundTripKeepsGrams() {
        val foods = listOf(Food(date = "", text = "Quark", kcal = 140, protein = 24, carbs = 8, fat = 1, grams = 200))
        val decoded = decodeItems(encodeItems(foods)).single()
        assertEquals(200, decoded.grams)
        assertEquals(24, decoded.protein)
        val legacy = decodeItems("Oats|300|10|54|6|8|12|450").single()
        assertEquals(0, legacy.grams)
        assertEquals(450, legacy.sodium)
    }

    @Test
    fun oldTemplateFormatStillDecodes() {
        val f = decodeItems("Oats|300|10|54|6|8").single()
        assertEquals("Oats", f.text)
        assertEquals(300, f.kcal)
        assertEquals(8, f.fiber)
        assertEquals(0, f.sugar)
        assertEquals(0, f.sodium)
    }
}
