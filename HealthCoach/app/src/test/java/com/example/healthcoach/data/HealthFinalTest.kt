package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Final health fixes: NaN safety, derived body values, macro cap and capped goal ETA. */
class HealthFinalTest {
    @Test
    fun bmiRejectsNonFiniteValues() {
        assertNull(bmi(Double.NaN, 180))
        assertNull(bmi(Double.POSITIVE_INFINITY, 180))
        assertNotNull(bmi(73.0, 180))
    }

    @Test
    fun waistToHeightRatioAndCategories() {
        assertEquals(0.5, waistToHeightRatio(90.0, 180)!!, 0.0001)
        assertNull(waistToHeightRatio(null, 180))
        assertNull(waistToHeightRatio(90.0, null))
        assertNull(waistToHeightRatio(Double.NaN, 180))
        assertNull(waistToHeightRatio(10.0, 180))
        assertNull(waistToHeightRatio(90.0, 50))
        assertEquals(WhtrCategory.LOW, whtrCategory(0.39))
        assertEquals(WhtrCategory.HEALTHY, whtrCategory(0.40))
        assertEquals(WhtrCategory.HEALTHY, whtrCategory(0.49))
        assertEquals(WhtrCategory.INCREASED, whtrCategory(0.55))
        assertEquals(WhtrCategory.HIGH, whtrCategory(0.60))
    }

    @Test
    fun leanBodyMassFromWeightAndFat() {
        assertEquals(65.6, leanBodyMassKg(80.0, 18.0)!!, 0.001)
        assertNull(leanBodyMassKg(80.0, null))
        assertNull(leanBodyMassKg(null, 18.0))
        assertNull(leanBodyMassKg(80.0, 0.0))
        assertNull(leanBodyMassKg(80.0, 90.0))
        assertNull(leanBodyMassKg(Double.NaN, 18.0))
        assertEquals(6.0, leanBodyMassKg(20.0, 70.0)!!, 0.001)
    }

    @Test
    fun macrosNeverExceedCaloriesForHeavyUsers() {
        // 160 kg, lose goal: protein is capped at 300 g and must not push the macro sum over the target.
        val r = EnergyProfile.suggest(EnergyInput("m", 40, 180, 160.0, ActivityLevel.SEDENTARY, EnergyGoal.LOSE))!!
        assertTrue(r.kcal >= EnergyProfile.MIN_KCAL)
        assertEquals(288, r.protein)
        assertTrue(r.protein * 4 + r.carbs * 4 + r.fat * 9 <= r.kcal)
        assertTrue(r.protein > 0 && r.fat >= 0 && r.carbs >= 0)
        // Normal case keeps the classic 1.8 g/kg protein and 25 % fat.
        val normal = EnergyProfile.suggest(EnergyInput("f", 30, 165, 60.0, ActivityLevel.SEDENTARY, EnergyGoal.LOSE))!!
        assertEquals(108, normal.protein)
        assertEquals(36, normal.fat)
        assertTrue(normal.protein * 4 + normal.carbs * 4 + normal.fat * 9 <= normal.kcal)
    }

    @Test
    fun goalEtaIsHiddenWhenItWouldTakeMoreThanTwoYears() {
        val day = 86_400_000L
        val now = 1_800_000_000_000L
        // Losing 0.1 kg per week from 100 kg towards 60 kg would take over 20 years.
        val body = listOf(Body(now - 30 * day, 100.43, null, null), Body(now, 100.0, null, null))
        val t = weightTrend(body, 60.0, now)!!
        assertTrue(t.perWeekKg < 0)
        assertNull(t.daysToGoal)
        // A reachable goal within two years still shows an ETA.
        val reachable = listOf(Body(now - 14 * day, 82.0, null, null), Body(now, 80.0, null, null))
        assertEquals(28, weightTrend(reachable, 76.0, now)!!.daysToGoal)
    }
}
