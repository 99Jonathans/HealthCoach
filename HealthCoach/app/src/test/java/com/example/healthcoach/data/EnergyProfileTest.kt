package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyProfileTest {
    @Test
    fun mifflinStJeorMaleAndFemale() {
        // Male 30 y, 180 cm, 80 kg: 800 + 1125 - 150 + 5 = 1780
        assertEquals(1780, EnergyProfile.bmr("m", 30, 180, 80.0))
        // Female 30 y, 165 cm, 60 kg: 600 + 1031.25 - 150 - 161 = 1320.25 -> 1320
        assertEquals(1320, EnergyProfile.bmr("f", 30, 165, 60.0))
    }

    @Test
    fun tdeeUsesActivityFactor() {
        val b = EnergyProfile.bmr("m", 30, 180, 80.0)
        assertEquals(2136, EnergyProfile.tdee(b, ActivityLevel.SEDENTARY)) // 1780 * 1.2
        assertEquals(2759, EnergyProfile.tdee(b, ActivityLevel.MODERATE)) // 1780 * 1.55
        assertEquals(3382, EnergyProfile.tdee(b, ActivityLevel.VERY_ACTIVE)) // 1780 * 1.9
        assertEquals(ActivityLevel.MODERATE, ActivityLevel.fromIndex(99))
        assertEquals(ActivityLevel.LIGHT, ActivityLevel.fromIndex(1))
    }

    @Test
    fun femaleLoseSuggestionHasAllTargets() {
        val r = EnergyProfile.suggest(EnergyInput("f", 30, 165, 60.0, ActivityLevel.SEDENTARY, EnergyGoal.LOSE))!!
        assertEquals(1320, r.bmr)
        assertEquals(1584, r.tdee)
        assertEquals(1284, r.kcal) // 1584 - 300
        assertEquals(108, r.protein) // 1.8 * 60
        assertEquals(36, r.fat) // 1284 * 0.25 / 9 = 35.67
        assertEquals(132, r.carbs) // (1284 - 432 - 324) / 4 = 132
        assertEquals(30, r.fiber)
    }

    @Test
    fun gainSuggestionAddsCalories() {
        val maintain = EnergyProfile.suggest(EnergyInput("m", 25, 190, 100.0, ActivityLevel.VERY_ACTIVE, EnergyGoal.MAINTAIN))!!
        val gain = EnergyProfile.suggest(EnergyInput("m", 25, 190, 100.0, ActivityLevel.VERY_ACTIVE, EnergyGoal.GAIN))!!
        assertEquals(200, gain.kcal - maintain.kcal)
        assertEquals(maintain.tdee + 200, gain.kcal)
        assertEquals(180, gain.protein) // 1.8 * 100
        assertTrue(gain.carbs >= maintain.carbs)
        assertTrue(gain.fat >= maintain.fat)
    }

    @Test
    fun caloriesNeverBelowMinimum() {
        // Teenager, light weight, lose goal: TDEE - 300 would be ~1080 -> clamped to 1200
        val r = EnergyProfile.suggest(EnergyInput("f", 15, 150, 45.0, ActivityLevel.SEDENTARY, EnergyGoal.LOSE))!!
        assertEquals(EnergyProfile.MIN_KCAL, r.kcal)
    }

    @Test
    fun invalidInputsReturnNull() {
        assertNull(EnergyProfile.suggest(EnergyInput("x", 30, 180, 80.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 13, 180, 80.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 100, 180, 80.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 30, 119, 80.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 30, 231, 80.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 30, 180, 29.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 30, 180, 351.0)))
        assertNull(EnergyProfile.suggest(EnergyInput("m", 30, 180, Double.NaN)))
    }

    @Test
    fun validatorsAndBirthYearHelpers() {
        assertTrue(EnergyProfile.validAge(14))
        assertTrue(EnergyProfile.validAge(99))
        assertFalse(EnergyProfile.validAge(0))
        assertTrue(EnergyProfile.validHeight(120))
        assertTrue(EnergyProfile.validWeight(350.0))
        assertFalse(EnergyProfile.validWeight(Double.POSITIVE_INFINITY))
        assertTrue(EnergyProfile.validSex("m") && EnergyProfile.validSex("f"))
        assertFalse(EnergyProfile.validSex("w"))
        assertEquals(30, EnergyProfile.ageFromBirthYear(1996, 2026))
        assertNull(EnergyProfile.ageFromBirthYear(0, 2026))
        assertNull(EnergyProfile.ageFromBirthYear(2027, 2026))
        assertEquals(1996L, EnergyProfile.birthYearFromAge(30, 2026))
    }
}
