package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeightTrendTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test
    fun losingWeightCalculatesWeeklyRateAndGoalEta() {
        // 82.0 -> 80.0 kg over 14 days = -1.0 kg/week; goal 76 kg is 4 kg away -> 28 days
        val body = listOf(
            Body(now, 80.0, null, null),
            Body(now - 7 * day, 81.0, null, null),
            Body(now - 14 * day, 82.0, null, null)
        )
        val t = weightTrend(body, 76.0, now)!!
        assertEquals(-1.0, t.perWeekKg, 0.001)
        assertEquals(28, t.daysToGoal)
    }

    @Test
    fun movingAwayFromGoalHasNoEta() {
        val body = listOf(
            Body(now - 10 * day, 80.0, null, null),
            Body(now, 82.0, null, null)
        )
        val t = weightTrend(body, 76.0, now)!!
        assertEquals(1.4, t.perWeekKg, 0.001)
        assertNull(t.daysToGoal)
    }

    @Test
    fun goalReachedHasNoEta() {
        val body = listOf(
            Body(now - 10 * day, 81.0, null, null),
            Body(now, 79.9, null, null)
        )
        val t = weightTrend(body, 80.0, now)!!
        assertNull(t.daysToGoal)
    }

    @Test
    fun needsTwoMeasurementsOverAtLeastThreeDays() {
        assertNull(weightTrend(emptyList(), 80.0, now))
        assertNull(weightTrend(listOf(Body(now, 80.0, null, null)), 80.0, now))
        assertNull(weightTrend(listOf(Body(now - day, 80.0, null, null), Body(now, 79.5, null, null)), 75.0, now))
        // old measurement outside the 30-day window is ignored
        val old = listOf(Body(now - 45 * day, 90.0, null, null), Body(now, 80.0, null, null))
        assertNull(weightTrend(old, 75.0, now))
    }

    @Test
    fun entriesWithoutWeightAreIgnored() {
        val body = listOf(
            Body(now - 14 * day, 82.0, 20.0, null),
            Body(now - 7 * day, null, 19.5, null),
            Body(now, 80.0, 19.0, null)
        )
        val t = weightTrend(body, null, now)!!
        assertEquals(-1.0, t.perWeekKg, 0.001)
        assertNull(t.daysToGoal)
    }
}
