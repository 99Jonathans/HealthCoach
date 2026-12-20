package com.example.healthcoach.data

import com.example.healthcoach.Targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AdaptiveTargetsTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private fun body(vararg pts: Pair<Int, Double>) = pts.map { (daysAgo, kg) -> Body(now - daysAgo * day, kg, null, null) }

    @Test
    fun stalledWeightLossSuggestsLessCalories() {
        val body = body(30 to 82.4, 20 to 82.2, 10 to 82.1, 0 to 82.0)
        val a = suggestTargetAdjustment(body, 75.0, 2500, 12, 2500, now)
        assertNotNull(a)
        assertEquals(2350, a!!.newKcal)
        assertEquals(-150, a.deltaKcal)
        assertEquals(TargetAdjustmentReason.SLOW_LOSS, a.reason)
    }

    @Test
    fun tooFastLossSuggestsMoreCalories() {
        val body = body(28 to 84.5, 14 to 82.5, 7 to 81.5, 0 to 80.0) // -1.125 kg/week
        val a = suggestTargetAdjustment(body, 75.0, 2500, 14, 2500, now)!!
        assertEquals(2650, a.newKcal)
        assertEquals(150, a.deltaKcal)
        assertEquals(TargetAdjustmentReason.TOO_FAST_LOSS, a.reason)
    }

    @Test
    fun stalledWeightGainSuggestsMoreCalories() {
        val body = body(28 to 82.0, 21 to 82.02, 14 to 82.05, 0 to 82.1)
        val a = suggestTargetAdjustment(body, 90.0, 2600, 14, 2600, now)!!
        assertEquals(2750, a.newKcal)
        assertEquals(TargetAdjustmentReason.NO_GAIN, a.reason)
    }

    @Test
    fun tooFastGainSuggestsLessCalories() {
        val body = body(14 to 80.0, 10 to 80.3, 5 to 80.7, 0 to 81.5) // +0.75 kg/week
        val a = suggestTargetAdjustment(body, 90.0, 2600, 14, 2600, now)!!
        assertEquals(2450, a.newKcal)
        assertEquals(TargetAdjustmentReason.TOO_FAST_GAIN, a.reason)
    }

    @Test
    fun onTrackTrendSuggestsNothing() {
        val body = body(28 to 84.0, 21 to 83.5, 14 to 83.0, 0 to 82.0) // -0.5 kg/week toward 75 kg
        assertNull(suggestTargetAdjustment(body, 75.0, 2500, 14, 2500, now))
        // already at goal
        assertNull(suggestTargetAdjustment(body, 82.0, 2500, 14, 2500, now))
    }

    @Test
    fun needsGoalEnoughLogsWeightsAndIntakeNearTarget() {
        val stalled = body(30 to 82.4, 20 to 82.2, 10 to 82.1, 0 to 82.0)
        assertNull(suggestTargetAdjustment(stalled, null, 2500, 14, 2500, now))
        assertNull(suggestTargetAdjustment(stalled, 75.0, null, 14, 2500, now))
        assertNull(suggestTargetAdjustment(stalled, 75.0, 2500, 9, 2500, now))
        assertNull(suggestTargetAdjustment(stalled, 75.0, 2000, 14, 2500, now)) // intake far from target
        assertNull(suggestTargetAdjustment(stalled.take(3), 75.0, 2500, 14, 2500, now)) // only 3 weights
        assertNull(suggestTargetAdjustment(body(30 to 82.4, 0 to 82.0), 75.0, 2500, 14, 2500, now))
        assertNull(suggestTargetAdjustment(body(10 to 82.4, 8 to 82.3, 6 to 82.2, 0 to 82.0), 75.0, 2500, 14, 2500, now)) // <14 days span
        assertNull(suggestTargetAdjustment(stalled, 75.0, 2500, 14, 1000, now)) // target too low
        assertNull(suggestTargetAdjustment(body(60 to 90.0, 40 to 89.0, 38 to 88.0, 36 to 87.0), 75.0, 2500, 14, 2500, now)) // all too old
    }

    @Test
    fun trainingDayRaisesProteinTargetWithinBounds() {
        val t = Targets(kcal = 2500, protein = 170, carbs = 280, fat = 80)
        val train = t.forTrainingDay(true)
        assertEquals(190, train.protein)
        assertEquals(2500, train.kcal)
        assertEquals(280, train.carbs)
        assertEquals(t, t.forTrainingDay(false))
        assertEquals(400, Targets(protein = 390).forTrainingDay(true).protein)
        assertEquals(0, Targets(protein = 0).forTrainingDay(true).protein)
    }
}
