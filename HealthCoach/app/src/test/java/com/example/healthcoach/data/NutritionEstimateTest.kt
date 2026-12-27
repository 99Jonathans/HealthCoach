package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NutritionEstimateTest {
    @Test
    fun sanitizeRecomputesMissingOrUnderReportedEnergy() {
        // No energy given: 26 g protein + 17 g fat = 257 kcal per 100 g.
        val missing = NutritionEstimate.sanitizePer100(0.0, 26.0, 0.0, 17.0)!!
        assertEquals(257.0, missing.kcal, 0.01)
        assertEquals(26.0, missing.protein, 0.01)
        assertEquals(17.0, missing.fat, 0.01)
        // Clearly too low energy is corrected from the macros.
        assertEquals(257.0, NutritionEstimate.sanitizePer100(100.0, 26.0, 0.0, 17.0)!!.kcal, 0.01)
        // Physically impossible high energy on solid food is corrected too.
        assertEquals(257.0, NutritionEstimate.sanitizePer100(700.0, 26.0, 0.0, 17.0)!!.kcal, 0.01)
        // Plausible stated energy is kept (small differences from fiber/rounding).
        assertEquals(263.0, NutritionEstimate.sanitizePer100(263.0, 26.0, 0.0, 17.0)!!.kcal, 0.01)
    }

    @Test
    fun sanitizeKeepsAlcoholEnergyInDrinks() {
        // Beer: 43 kcal but only 4.1 g macros (alcohol). Must not be reduced to the macro energy.
        val beer = NutritionEstimate.sanitizePer100(43.0, 0.5, 3.6, 0.0)!!
        assertEquals(43.0, beer.kcal, 0.01)
        // Wine: 85 kcal with 2.7 g macros.
        val wine = NutritionEstimate.sanitizePer100(85.0, 0.1, 2.6, 0.0)!!
        assertEquals(85.0, wine.kcal, 0.01)
        // Spirits: energy without macros.
        val spirit = NutritionEstimate.sanitizePer100(250.0, 0.0, 0.0, 0.0)!!
        assertEquals(250.0, spirit.kcal, 0.01)
    }

    @Test
    fun sanitizeClampsAndScalesImpossibleMacroMass() {
        assertNull(NutritionEstimate.sanitizePer100(0.0, 0.0, 0.0, 0.0))
        assertNull(NutritionEstimate.sanitizePer100(Double.NaN, 1.0, 1.0, 1.0))
        val scaled = NutritionEstimate.sanitizePer100(400.0, 60.0, 60.0, 0.0)!!
        assertEquals(50.0, scaled.protein, 0.01)
        assertEquals(50.0, scaled.carbs, 0.01)
        assertEquals(400.0, scaled.kcal, 0.01)
        // Energy is capped at 900 kcal/100 g first, then repaired from the macros (170 kcal).
        val clamped = NutritionEstimate.sanitizePer100(5000.0, 10.0, 10.0, 10.0)!!
        assertEquals(170.0, clamped.kcal, 0.01)
    }

    @Test
    fun fromPortionConvertsToPer100g() {
        // 200 g chicken breast with 330 kcal, 62 g protein, 7 g fat -> 165 kcal, 31 g protein, 3.5 g fat per 100 g.
        val per = NutritionEstimate.fromPortion(200, 330.0, 62.0, 0.0, 7.0)!!
        assertEquals(165.0, per.kcal, 0.01)
        assertEquals(31.0, per.protein, 0.01)
        assertEquals(0.0, per.carbs, 0.01)
        assertEquals(3.5, per.fat, 0.01)
        assertNull(NutritionEstimate.fromPortion(150, 0.0, 0.0, 0.0, 0.0))
        // Missing grams are treated as a 100 g portion.
        val noGrams = NutritionEstimate.fromPortion(0, 52.0, 0.0, 14.0, 0.0)!!
        assertEquals(52.0, noGrams.kcal, 0.01)
    }

    @Test
    fun combineFillsMissingMacrosFromFallback() {
        val primary = Per100Estimate(158.0, 0.0, 0.0, 0.0)
        val fallback = Per100Estimate(160.0, 6.0, 31.0, 1.0)
        val merged = NutritionEstimate.combine(primary, fallback)!!
        assertEquals(158.0, merged.kcal, 0.01)
        assertEquals(6.0, merged.protein, 0.01)
        assertEquals(31.0, merged.carbs, 0.01)
        assertEquals(1.0, merged.fat, 0.01)
        // Values present in the primary source win.
        val kept = NutritionEstimate.combine(Per100Estimate(165.0, 31.0, 0.0, 3.6), fallback)!!
        assertEquals(31.0, kept.protein, 0.01)
        assertNull(NutritionEstimate.combine(null, null))
        assertNotNull(NutritionEstimate.combine(primary, null))
    }

    @Test
    fun fixKcalRepairsRecipeEnergy() {
        // 20 g protein + 30 g carbs + 10 g fat = 290 kcal.
        assertEquals(290.0, NutritionEstimate.fixKcal(100.0, 20.0, 30.0, 10.0), 0.001)
        assertEquals(290.0, NutritionEstimate.fixKcal(0.0, 20.0, 30.0, 10.0), 0.001)
        assertEquals(300.0, NutritionEstimate.fixKcal(300.0, 20.0, 30.0, 10.0), 0.001)
        assertEquals(0.0, NutritionEstimate.fixKcal(0.0, 0.0, 0.0, 0.0), 0.001)
        assertEquals(120.0, NutritionEstimate.fixKcal(120.0, 0.0, 0.0, 0.0), 0.001)
    }

    @Test
    fun portionKcalRoundsCorrectly() {
        assertEquals(78.0, NutritionEstimate.portionKcal(52.0, 150), 0.001)
        assertEquals(0.0, NutritionEstimate.portionKcal(-5.0, 100), 0.001)
    }
}
