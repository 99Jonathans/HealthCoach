package com.example.healthcoach.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NutritionMathTest {
    @Test fun emptyMacrosGiveZeroPercent() {
        assertEquals(Triple(0, 0, 0), macroPercentages(0, 0, 0))
        assertEquals(Triple(0, 0, 0), macroPercentages(-5, 0, -1))
    }

    @Test fun percentagesUseFourFourNineCalories() {
        // 100 g protein = 400 kcal, 100 g carbs = 400 kcal, 100 g fat = 900 kcal -> 23.5 / 23.5 / 52.9
        assertEquals(Triple(24, 24, 52), macroPercentages(100, 100, 100))
    }

    @Test fun percentagesAlwaysAddUpToHundred() {
        val (p, c, f) = macroPercentages(150, 220, 70)
        assertEquals(100, p + c + f)
        assertEquals(28, p) // 600 of 2110 kcal = 28.4 %
    }

    @Test fun onlyOneMacroIsHundredPercent() {
        assertEquals(Triple(100, 0, 0), macroPercentages(50, 0, 0))
        assertEquals(Triple(0, 0, 100), macroPercentages(0, 0, 20))
    }
}
