package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NutritionStatsTest {
    private val today = LocalDate.of(2026, 12, 18)

    @Test
    fun summarizesAveragesBestDayAndTopMeal() {
        val food = listOf(
            Food(date = "2026-12-18", text = "Oats", kcal = 400.0, protein = 25.0, carbs = 60.0, fat = 8.0, meal = "breakfast"),
            Food(date = "2026-12-18", text = "Chicken", kcal = 600.0, protein = 60.0, carbs = 10.0, fat = 12.0, meal = "lunch"),
            Food(date = "2026-12-17", text = "Pasta", kcal = 900.0, protein = 35.0, carbs = 120.0, fat = 20.0, meal = "dinner"),
            Food(date = "2026-12-16", text = "Shake", kcal = 300.0, protein = 40.0, carbs = 20.0, fat = 4.0, meal = "snack"),
            // outside the 7-day window (12..18)
            Food(date = "2026-12-10", text = "Old", kcal = 5000.0, protein = 300.0, carbs = 0.0, fat = 0.0, meal = "dinner")
        )
        val water = listOf(
            WaterEntry(date = "2026-12-18", amountMl = 2000, ts = 1),
            WaterEntry(date = "2026-12-18", amountMl = 1000, ts = 2),
            WaterEntry(date = "2026-12-17", amountMl = 1500, ts = 3),
            WaterEntry(date = "2026-12-10", amountMl = 5000, ts = 4)
        )
        val s = nutritionStats(today, food, water, proteinTarget = 80, days = 7)
        assertEquals(7, s.days)
        assertEquals(3, s.loggedDays)
        assertEquals(733, s.avgKcal) // (1000 + 900 + 300) / 3 = 733.3
        assertEquals(53, s.avgProtein) // 160 / 3
        assertEquals(70, s.avgCarbs) // 210 / 3
        assertEquals(15, s.avgFat) // 44 / 3 = 14.67
        assertEquals(2250, s.avgWaterMl) // (3000 + 1500) / 2
        assertTrue(s.proteinTargetSet)
        assertEquals(1, s.proteinHitDays) // only the 18th reaches 80 g (85 g)
        // Today is still in progress, so the best/worst completed day comes from the previous days.
        assertEquals("2026-12-17", s.highKcalDay?.date)
        assertEquals(900, s.highKcalDay?.kcal)
        assertEquals("2026-12-16", s.lowKcalDay?.date)
        assertEquals(300, s.lowKcalDay?.kcal)
        assertEquals("dinner", s.topMeal?.meal) // dinner 900 kcal, lunch 600, breakfast 400, snack 300
        assertTrue(s.hasAnyData)
    }

    @Test
    fun bestStreakCountsConsecutiveLoggedDays() {
        val food = listOf(
            Food(date = "2026-12-18", text = "A", kcal = 100.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-17", text = "B", kcal = 100.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-16", text = "C", kcal = 100.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-14", text = "D", kcal = 100.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-13", text = "E", kcal = 100.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        )
        val s = nutritionStats(today, food, emptyList(), proteinTarget = 0, days = 7)
        assertEquals(3, s.bestStreak)
        assertFalse(s.proteinTargetSet)
        assertEquals(0, s.proteinHitDays)
        assertNull(s.avgWaterMl)
    }

    @Test
    fun emptyRangeHasNoNumbers() {
        val s = nutritionStats(today, emptyList(), emptyList(), proteinTarget = 100, days = 30)
        assertFalse(s.hasAnyData)
        assertEquals(30, s.days)
        assertEquals(0, s.loggedDays)
        assertNull(s.avgKcal)
        assertNull(s.avgProtein)
        assertNull(s.highKcalDay)
        assertNull(s.lowKcalDay)
        assertNull(s.topMeal)
        assertEquals(0, s.bestStreak)
    }

    @Test
    fun futureEntriesAreIgnored() {
        val s = nutritionStats(
            today,
            listOf(Food(date = "2026-12-19", text = "Future", kcal = 900.0, protein = 90.0, carbs = 0.0, fat = 0.0)),
            listOf(WaterEntry(date = "2026-12-19", amountMl = 9000, ts = 1)),
            proteinTarget = 50,
            days = 7
        )
        assertFalse(s.hasAnyData)
        assertEquals(0, s.loggedDays)
        assertEquals(0, s.proteinHitDays)
    }
}
