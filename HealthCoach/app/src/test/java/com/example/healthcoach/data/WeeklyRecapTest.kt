package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeeklyRecapTest {
    private val today = LocalDate.of(2026, 12, 18)

    @Test
    fun summarizesLastSevenDays() {
        val food = listOf(
            Food(date = "2026-12-18", text = "Oats", kcal = 500.0, protein = 120.0, carbs = 50.0, fat = 10.0),
            Food(date = "2026-12-18", text = "Shake", kcal = 300.0, protein = 60.0, carbs = 5.0, fat = 2.0),
            Food(date = "2026-12-17", text = "Pasta", kcal = 900.0, protein = 70.0, carbs = 120.0, fat = 20.0),
            // 7 days before today: outside the 7-day window (12..18)
            Food(date = "2026-12-11", text = "Old", kcal = 2000.0, protein = 200.0, carbs = 0.0, fat = 0.0)
        )
        val water = listOf(
            WaterEntry(date = "2026-12-18", amountMl = 2000, ts = 1),
            WaterEntry(date = "2026-12-18", amountMl = 1000, ts = 2),
            WaterEntry(date = "2026-12-17", amountMl = 2500, ts = 3),
            WaterEntry(date = "2026-12-10", amountMl = 5000, ts = 4)
        )
        val workouts = listOf(
            Workout(1, "2026-12-18", 0, "Push", "Workout", 45, 0.0, 0.0, 0.0, "", "manual"),
            Workout(2, "2026-12-15", 0, "Pull", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
            Workout(3, "2026-12-01", 0, "Old", "Workout", 90, 0.0, 0.0, 0.0, "", "manual")
        )
        val daily = listOf(
            Daily(date = "2026-12-18", sleepMin = 420),
            Daily(date = "2026-12-17", sleepMin = 360),
            Daily(date = "2026-12-16", sleepMin = 0),
            Daily(date = "2026-12-01", sleepMin = 600)
        )
        val r = weeklyRecap(today, food, water, workouts, daily, proteinTarget = 160, waterGoal = 3000)
        assertEquals(7, r.days)
        assertEquals(2, r.loggedDays)
        assertEquals(850, r.avgKcal) // (800 + 900) / 2 logged days
        assertTrue(r.proteinTargetSet)
        assertEquals(1, r.proteinHitDays) // 18th = 180 g, 17th = 70 g
        assertEquals(2, r.workoutCount)
        assertEquals(75, r.workoutMinutes)
        assertEquals(390L, r.avgSleepMin)
        assertEquals(1, r.waterGoalDays) // only the 18th reaches 3000 ml
        assertTrue(r.hasAnyData)
    }

    @Test
    fun emptyWeekHasNoNumbers() {
        val r = weeklyRecap(today, emptyList(), emptyList(), emptyList(), emptyList(), proteinTarget = 0, waterGoal = 3000)
        assertFalse(r.hasAnyData)
        assertEquals(0, r.loggedDays)
        assertNull(r.avgKcal)
        assertNull(r.avgSleepMin)
        assertFalse(r.proteinTargetSet)
        assertEquals(0, r.proteinHitDays)
        assertEquals(0, r.waterGoalDays)
    }

    @Test
    fun futureDaysAreIgnoredAndTodayCounts() {
        val future = weeklyRecap(
            today,
            listOf(Food(date = "2026-12-19", text = "Future", kcal = 999.0, protein = 99.0, carbs = 0.0, fat = 0.0)),
            emptyList(), emptyList(), emptyList(), 100, 3000
        )
        assertFalse(future.hasAnyData)

        val r = weeklyRecap(
            today,
            listOf(Food(date = "2026-12-18", text = "Today", kcal = 400.0, protein = 100.0, carbs = 0.0, fat = 0.0)),
            emptyList(), emptyList(), emptyList(), 100, 3000
        )
        assertEquals(1, r.loggedDays)
        assertEquals(400, r.avgKcal)
        assertEquals(1, r.proteinHitDays)
    }
}
