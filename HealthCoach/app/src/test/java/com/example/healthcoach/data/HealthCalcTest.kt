package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthCalcTest {
    @Test
    fun computesBmi() {
        assertEquals(22.5, bmi(73.0, 180)!!, 0.05)
        assertEquals(27.25, bmi(82.5, 174)!!, 0.01)
    }

    @Test
    fun bmiIsNullForMissingOrInvalidValues() {
        assertNull(bmi(null, 180))
        assertNull(bmi(80.0, null))
        assertNull(bmi(80.0, 50))
        assertNull(bmi(80.0, 300))
        assertNull(bmi(0.0, 180))
        assertNull(bmi(-5.0, 180))
    }

    @Test
    fun bmiCategoriesUseWhoCutoffs() {
        assertEquals(BmiCategory.UNDERWEIGHT, bmiCategory(18.4))
        assertEquals(BmiCategory.NORMAL, bmiCategory(18.5))
        assertEquals(BmiCategory.NORMAL, bmiCategory(24.9))
        assertEquals(BmiCategory.OVERWEIGHT, bmiCategory(25.0))
        assertEquals(BmiCategory.OBESE, bmiCategory(30.0))
    }

    @Test
    fun healthyWeightRangeUsesBmi18Point5To24Point9() {
        val r = healthyWeightRange(180)!!
        assertEquals(59.9, r.start, 0.05)
        assertEquals(80.7, r.endInclusive, 0.05)
        assertNull(healthyWeightRange(null))
        assertNull(healthyWeightRange(90))
    }
}
