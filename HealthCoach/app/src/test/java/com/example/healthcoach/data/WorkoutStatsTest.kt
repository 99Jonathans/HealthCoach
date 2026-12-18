package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WorkoutStatsTest {
    private val today = LocalDate.of(2026, 12, 18) // Friday; week starts Monday 2026-12-14

    private fun w(id: Long, date: String, name: String, min: Int, kcal: Int = 0, source: String = "manual") =
        Workout(id, date, LocalDate.parse(date).toEpochDay(), name, "Workout", min, 0.0, kcal.toDouble(), 0.0, "", source)

    @Test
    fun summarizesTotalsMonthAndWeek() {
        val list = listOf(
            w(1, "2026-12-18", "Push", 60, 400),
            w(2, "2026-12-15", "Pull", 45, 300),
            w(3, "2026-12-02", "Push", 50, 350),
            w(4, "2026-11-20", "Legs", 70, 500)
        )
        val s = workoutSummary(list, today, weekGoal = 4)
        assertEquals(4, s.totalSessions)
        assertEquals(225, s.totalMinutes)
        assertEquals(1550, s.totalKcal)
        assertEquals(3, s.thisMonthSessions)
        assertEquals(155, s.thisMonthMinutes)
        assertEquals(2, s.weekSessions)
        assertEquals(4, s.weekGoal)
        assertEquals("Push", s.topName)
    }

    @Test
    fun weekStreakCountsBackFromCurrentOrLastWeek() {
        // weeks: current (14.-20.) no workout -> streak starts at last week (7.-13.)
        val list = listOf(
            w(1, "2026-12-09", "Push", 30),
            w(2, "2026-12-02", "Push", 30),
            w(3, "2026-11-25", "Push", 30),
            w(4, "2026-11-11", "Push", 30) // gap in week of Nov 18
        )
        assertEquals(3, workoutSummary(list, today).weekStreak)
        assertEquals(0, workoutSummary(emptyList(), today).weekStreak)
        // current week with a workout counts as well
        assertEquals(4, workoutSummary(list + w(5, "2026-12-17", "Push", 30), today).weekStreak)
    }

    @Test
    fun sortsByNewestOldestLongestCaloriesAndName() {
        val a = w(1, "2026-12-10", "Beta", 30, 200)
        val b = w(2, "2026-12-12", "alpha", 90, 100)
        val c = w(3, "2026-12-11", "Gamma", 60, 500)
        val list = listOf(a, b, c)
        assertEquals(listOf(2L, 3L, 1L), sortWorkouts(list, WorkoutSort.NEWEST).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), sortWorkouts(list, WorkoutSort.OLDEST).map { it.id })
        assertEquals(listOf(2L, 3L, 1L), sortWorkouts(list, WorkoutSort.LONGEST).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), sortWorkouts(list, WorkoutSort.CALORIES).map { it.id })
        assertEquals(listOf(2L, 1L, 3L), sortWorkouts(list, WorkoutSort.NAME).map { it.id })
    }

    @Test
    fun filtersBySource() {
        val manual = w(1, "2026-12-10", "A", 30, source = "manual")
        val csv = w(2, "2026-12-11", "B", 30, source = "csv")
        assertTrue(workoutMatchesSource(manual, null))
        assertTrue(workoutMatchesSource(manual, "manual"))
        assertFalse(workoutMatchesSource(manual, "csv"))
        assertTrue(workoutMatchesSource(csv, "csv"))
    }

    @Test
    fun topNameIsNullWithoutWorkouts() {
        val s = workoutSummary(emptyList(), today)
        assertEquals(0, s.totalSessions)
        assertEquals(0, s.weekStreak)
        assertTrue(s.topName == null)
    }
}
