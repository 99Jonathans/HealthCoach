package com.example.healthcoach.ui

import com.example.healthcoach.data.Daily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sleep goal customisation: score, debt and readiness use the user's sleep goal instead of a fixed 8 h. */
class InsightsGoalTest {
    @Test
    fun sleepDebtUsesCustomGoal() {
        val days = listOf(Daily(date = "2026-12-18", sleepMin = 420), Daily(date = "2026-12-17", sleepMin = 400))
        // 8 h goal: 60 + 80 = 140 min short
        assertEquals(140L, sleepDebtMin(days))
        // 7 h goal: 0 + 20 = 20 min short
        assertEquals(20L, sleepDebtMin(days, need = 420))
        // 9 h goal: 120 + 140 = 260 min short
        assertEquals(260L, sleepDebtMin(days, need = 540))
    }

    @Test
    fun sleepScoreDurationPartUsesCustomGoal() {
        val night = Daily(date = "2026-12-18", sleepMin = 420) // 7 h
        val with8 = sleepPoints(night, 480)
        val with7 = sleepPoints(night, 420)
        // 7 h of 8 h = 48/55 duration points; 7 h of 7 h = full 55 points
        assertEquals(with8 + 7, with7)
        assertTrue(with7 > with8)
    }

    @Test
    fun sleepScoreReachesFullDurationPointsAtGoal() {
        val night = Daily(date = "2026-12-18", sleepMin = 420) // 7 h, no stage data
        // 8 h goal: 48 + 15 + 15 = 78; 7 h goal: 55 + 15 + 15 = 85
        assertEquals(78, sleepPoints(night, 480))
        assertEquals(85, sleepPoints(night, 420))
    }
}
