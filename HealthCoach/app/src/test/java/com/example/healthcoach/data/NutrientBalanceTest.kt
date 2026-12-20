package com.example.healthcoach.data

import com.example.healthcoach.Targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class NutrientBalanceTest {
    private val today = LocalDate.of(2026, 12, 18)
    private val targets = Targets(kcal = 2200, protein = 160, carbs = 250, fat = 80, fiber = 30, sugar = 50, sodium = 2300)

    @Test
    fun averagesCurrentWindowCountsGoalHitsAndComparesPreviousWindow() {
        val food = listOf(
            Food(date = "2026-12-18", text = "A", kcal = 2000, protein = 150, carbs = 200, fat = 60, meal = "dinner", fiber = 30, sugar = 40, sodium = 2000),
            Food(date = "2026-12-17", text = "B", kcal = 1000, protein = 50, carbs = 100, fat = 30, meal = "dinner", fiber = 10, sugar = 80, sodium = 3000),
            Food(date = "2026-12-18", text = "Planned", kcal = 5000, protein = 300, carbs = 600, fat = 200, meal = "snack", planned = true),
            Food(date = "2026-12-11", text = "Prev", kcal = 1800, protein = 120, carbs = 180, fat = 50, meal = "lunch", fiber = 20),
            Food(date = "2026-12-04", text = "Too old", kcal = 9000, protein = 900, carbs = 900, fat = 900, meal = "lunch", fiber = 90)
        )
        val b = nutrientBalance(today, food, targets, days = 7)
        assertEquals(7, b.days)
        assertEquals(2, b.loggedDays)
        assertEquals(1500, b.avgKcal) // (2000 + 1000) / 2
        assertEquals(100, b.avgProtein)
        assertEquals(150, b.avgCarbs)
        assertEquals(45, b.avgFat)
        assertEquals(20, b.avgFiber)
        assertEquals(60, b.avgSugar)
        assertEquals(2500, b.avgSodium)
        assertEquals(0, b.hitProteinDays) // neither day reaches 160 g
        assertEquals(1, b.hitFiberDays) // only the 18th reaches 30 g
        assertEquals(1, b.lowSugarDays) // only the 18th stays within 50 g
        assertEquals(1, b.lowSodiumDays) // only the 18th stays within 2300 mg
        assertEquals(1, b.prevLoggedDays)
        assertEquals(1800, b.prevAvgKcal)
        assertEquals(120, b.prevAvgProtein)
        assertEquals(180, b.prevAvgCarbs)
        assertEquals(50, b.prevAvgFat)
        assertEquals(20, b.prevAvgFiber)
    }

    @Test
    fun noEntriesMeansNoNumbers() {
        val b = nutrientBalance(today, emptyList(), targets, days = 14)
        assertEquals(14, b.days)
        assertEquals(0, b.loggedDays)
        assertNull(b.avgKcal)
        assertNull(b.avgProtein)
        assertNull(b.avgCarbs)
        assertNull(b.avgFat)
        assertNull(b.avgFiber)
        assertNull(b.avgSugar)
        assertNull(b.avgSodium)
        assertEquals(0, b.hitProteinDays)
        assertEquals(0, b.prevLoggedDays)
        assertNull(b.prevAvgKcal)
        assertNull(b.prevAvgProtein)
    }

    @Test
    fun unsetTargetsGiveNoHitDays() {
        val food = listOf(Food(date = "2026-12-18", text = "A", kcal = 2000, protein = 150, carbs = 200, fat = 60, fiber = 30, sugar = 40, sodium = 2000))
        val b = nutrientBalance(today, food, Targets(kcal = 2000, protein = 0, carbs = 0, fat = 0, fiber = 0, sugar = 0, sodium = 0), days = 7)
        assertEquals(1, b.loggedDays)
        assertEquals(0, b.hitProteinDays)
        assertEquals(0, b.hitFiberDays)
        assertEquals(0, b.lowSugarDays)
        assertEquals(0, b.lowSodiumDays)
    }
}
