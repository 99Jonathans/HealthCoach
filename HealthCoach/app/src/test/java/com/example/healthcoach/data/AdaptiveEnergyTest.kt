package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AdaptiveEnergyTest {
    private val zone = ZoneId.systemDefault()
    private val to = LocalDate.of(2026, 12, 28)
    private val from = to.minusDays(27)

    private fun body(date: LocalDate, kg: Double) = Body(
        ts = date.atTime(8, 0).atZone(zone).toInstant().toEpochMilli(), weightKg = kg, fatPct = null, muscleKg = null
    )

    private fun food(date: LocalDate, kcal: Double, planned: Boolean = false) =
        Food(date = date.toString(), text = "Meal", kcal = kcal, protein = 0.0, carbs = 0.0, fat = 0.0, planned = planned)

    @Test
    fun stableWeightMeansTdeeEqualsAverageIntake() {
        val days = (0..13).map { from.plusDays(it.toLong()) }
        val foods = days.map { food(it, 2000.0) }
        val weights = listOf(body(days.first(), 80.0), body(days[7], 80.0), body(days.last(), 80.0))
        val a = adaptiveEnergy(weights, foods, from, to)!!
        assertEquals(2000, a.avgIntakeKcal)
        assertEquals(2000, a.tdeeKcal)
        assertEquals(0.0, a.perWeekKg, 0.001)
        assertEquals(14, a.loggedDays)
    }

    @Test
    fun losingWeightRaisesEstimatedExpenditureAboveIntake() {
        // Eating 2000 kcal while losing 0.5 kg per week: 0.5 kg ≈ 3850 kcal/week ≈ 550 kcal/day extra.
        val days = (0..13).map { from.plusDays(it.toLong()) }
        val foods = days.map { food(it, 2000.0) }
        val weights = (0..13 step 2).map { i -> body(from.plusDays(i.toLong()), 85.0 - i * 0.0714) }
        val a = adaptiveEnergy(weights, foods, from, to)!!
        assertEquals(2000, a.avgIntakeKcal)
        assertEquals(-0.5, a.perWeekKg, 0.05)
        assertEquals(2550.0, a.tdeeKcal.toDouble(), 40.0)
    }

    @Test
    fun plannedFoodAndTooFewDaysAreIgnored() {
        val days = (0..13).map { from.plusDays(it.toLong()) }
        val foods = days.take(7).map { food(it, 1800.0) }
        val weights = listOf(body(days.first(), 80.0), body(days[7], 79.5), body(days.last(), 79.0))
        assertNull("only 7 logged days", adaptiveEnergy(weights, foods, from, to))
        val enough = foods + listOf(food(days[8], 9999.0, planned = true), food(days[9], 1800.0))
        val a = adaptiveEnergy(weights, enough, from, to)!!
        assertEquals(1800, a.avgIntakeKcal) // planned 9999 kcal does not count
        assertNull("too few weight entries", adaptiveEnergy(weights.take(2), enough, from, to))
    }
}
