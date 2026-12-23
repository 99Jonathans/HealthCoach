package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FastingStatsTest {
    private val now = 1_800_000_000_000L
    private val h = 3_600_000L
    private val day = 24 * h

    @Test
    fun averagesCompletedFastsInWindow() {
        val fasts = listOf(
            Fast(startTs = now - 20 * day, endTs = now - 20 * day + 16 * h, goalMin = 960),
            Fast(startTs = now - 10 * day, endTs = now - 10 * day + 14 * h, goalMin = 960),
            Fast(startTs = now - 2 * day, endTs = now - 2 * day + 18 * h, goalMin = 1080)
        )
        val s = fastStats(fasts, now)
        assertEquals(3, s.completed)
        assertEquals(960, s.avgMin) // (960 + 840 + 1080) / 3
        assertEquals(1080, s.longestMin)
        assertEquals(2, s.goalHits)
        assertEquals(30, s.windowDays)
    }

    @Test
    fun runningOldFutureAndEmptyFastsAreIgnored() {
        val fasts = listOf(
            Fast(startTs = now - 2 * day, endTs = null, goalMin = 960),
            Fast(startTs = now - 40 * day, endTs = now - 39 * day, goalMin = 960),
            Fast(startTs = now - 5 * day, endTs = now + h, goalMin = 960),
            Fast(startTs = now - 5 * day, endTs = now - 5 * day, goalMin = 960)
        )
        val s = fastStats(fasts, now)
        assertEquals(0, s.completed)
        assertEquals(0, s.avgMin)
        assertEquals(0, s.longestMin)
        assertEquals(0, s.goalHits)
    }

    @Test
    fun fastGoalTextShowsHoursOrHoursAndMinutes() {
        assertEquals("16", fastGoalText(960))
        assertEquals("12", fastGoalText(720))
        assertEquals("14:30", fastGoalText(870))
        assertEquals("16:30", fastGoalText(990))
    }

    @Test
    fun emptyListIsSafe() {
        val s = fastStats(emptyList(), now)
        assertEquals(0, s.completed)
        assertEquals(0, s.avgMin)
    }
}
