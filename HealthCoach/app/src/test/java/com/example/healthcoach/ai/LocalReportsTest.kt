package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.LocalReports
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LocalReportsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.of(2026, 12, 24)
    private val zone = ZoneId.systemDefault()

    private fun ts(daysAgo: Int): Long =
        today.minusDays(daysAgo.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun date(daysAgo: Int): String = today.minusDays(daysAgo.toLong()).toString()

    private fun workout(id: Long, daysAgo: Int, minutes: Int) = Workout(
        id, date(daysAgo), ts(daysAgo), "Session $id", "Strength", minutes, 0.0, 0.0, 0.0, "", "manual"
    )

    private fun baseStats() = LocalReports.build(
        kind = LocalReports.WEEKLY,
        daily = listOf(
            Daily(date = date(0), sleepMin = 420, steps = 8000),
            Daily(date = date(1), sleepMin = 480, steps = 10000),
            Daily(date = date(7), sleepMin = 400, steps = 5000),
            Daily(date = date(8), sleepMin = 420, steps = 7000),
            Daily(date = date(14), sleepMin = 999, steps = 99999)
        ),
        workouts = listOf(
            workout(1, 1, 30), workout(2, 5, 40), workout(3, 7, 25), workout(4, 14, 99)
        ),
        food = listOf(
            Food(date = date(0), text = "Current A", kcal = 2000.0, protein = 150.0, carbs = 200.0, fat = 60.0, meal = "lunch"),
            Food(date = date(1), text = "Current B", kcal = 1800.0, protein = 120.0, carbs = 180.0, fat = 55.0, meal = "lunch"),
            Food(date = date(3), text = "Planned", kcal = 999.0, protein = 0.0, carbs = 0.0, fat = 0.0, meal = "dinner", planned = true),
            Food(date = date(6), text = "Current boundary", kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0, meal = "snack"),
            Food(date = date(7), text = "Previous", kcal = 1600.0, protein = 100.0, carbs = 160.0, fat = 50.0, meal = "lunch"),
            Food(date = date(14), text = "Too old", kcal = 999.0, protein = 999.0, carbs = 0.0, fat = 0.0, meal = "snack")
        ),
        water = listOf(
            WaterEntry(date = date(0), amountMl = 2000, ts = ts(0)),
            WaterEntry(date = date(1), amountMl = 4000, ts = ts(1)),
            WaterEntry(date = date(7), amountMl = 1500, ts = ts(7)),
            WaterEntry(date = date(14), amountMl = 9999, ts = ts(14))
        ),
        body = listOf(
            Body(ts(80), 85.0, 22.0, null),
            Body(ts(90), 100.0, 30.0, null),
            Body(ts(7), 83.0, 21.0, null),
            Body(ts(2), 82.0, 20.0, null),
            Body(ts(0), 81.0, 20.0, null)
        ),
        targets = Targets(kcal = 2200, protein = 140, carbs = 250, fat = 70),
        waterGoalMl = 3000,
        sleepGoalMin = 480,
        workoutGoal = 3,
        today = today,
        weightGoalKg = 78.0,
        zone = zone
    )

    @Test
    fun weeklyFactsUseLast7DaysAndPrevious7Days() {
        val facts = baseStats()
        val cur = facts.current
        val prev = facts.previous
        assertEquals(LocalReports.WEEKLY, facts.kind)
        assertEquals(date(6), cur.from.toString())
        assertEquals(date(0), cur.to.toString())
        assertEquals(date(13), prev.from.toString())
        assertEquals(date(7), prev.to.toString())

        assertEquals(3, cur.loggedDays) // day 6 has a 0 kcal eaten row, so it is logged
        assertEquals(1267, cur.avgKcal) // (2000 + 1800 + 0) / 3
        assertEquals(90, cur.avgProtein) // (150 + 120 + 0) / 3
        assertEquals(1, cur.proteinGoalDays)
        assertEquals(2, cur.waterLoggedDays)
        assertEquals(3000, cur.avgWaterMl)
        assertEquals(1, cur.waterGoalDays)
        assertEquals(2, cur.sleepNights)
        assertEquals(450L, cur.avgSleepMin)
        assertEquals(2, cur.stepDays)
        assertEquals(9000L, cur.avgSteps)
        assertEquals(2, cur.workoutCount)
        assertEquals(70, cur.workoutMinutes)
        assertEquals(2, cur.weightReadings)
        assertEquals(82.0, cur.weightFirstKg!!, 0.001)
        assertEquals(81.0, cur.weightLastKg!!, 0.001)
        assertEquals(-1.0, cur.weightChangeKg!!, 0.001)

        assertEquals(1, prev.loggedDays)
        assertEquals(1600, prev.avgKcal)
        assertEquals(100, prev.avgProtein)
        assertEquals(0, prev.proteinGoalDays)
        assertEquals(1, prev.waterLoggedDays)
        assertEquals(1500, prev.avgWaterMl)
        assertEquals(0, prev.waterGoalDays)
        assertEquals(2, prev.sleepNights)
        assertEquals(410L, prev.avgSleepMin)
        assertEquals(2, prev.stepDays)
        assertEquals(6000L, prev.avgSteps)
        assertEquals(1, prev.workoutCount)
        assertEquals(25, prev.workoutMinutes)
        assertEquals(1, prev.weightReadings)
        assertNull(prev.weightChangeKg)

        assertEquals(4, facts.bodyReadings)
        assertEquals(85.0, facts.bodyFirstKg!!, 0.001)
        assertEquals(81.0, facts.bodyLastKg!!, 0.001)
        assertEquals(-4.0, facts.bodyChangeKg!!, 0.001)
        assertEquals(date(89), facts.bodyContextFrom.toString())
        assertEquals(date(0), facts.bodyContextTo.toString())

        val text = LocalReports.render(ctx, facts)
        assertTrue(text.startsWith(ctx.getString(R.string.report_facts_title)))
        assertTrue(text.contains("WEEKLY REPORT FACTS: last 7 days ${date(6)} to ${date(0)}"))
        assertTrue(text.contains("CURRENT PERIOD (${date(6)}..${date(0)})"))
        assertTrue(text.contains("Food logged: 3 of 7 days"))
        assertTrue(text.contains("Average calories: 1267 kcal/day"))
        assertTrue(text.contains("Average protein: 90 g/day"))
        assertTrue(text.contains("Protein goal reached: 1 of 3 logged days"))
        assertTrue(text.contains("Water: average 3000 ml/day over 2 days (goal 3000 ml)"))
        assertTrue(text.contains("Sleep: average 7h30 over 2 nights (goal 8h00)"))
        assertTrue(text.contains("Steps: average 9000/day over 2 days"))
        assertTrue(text.contains("Workouts: 2 sessions, 70 min"))
        assertTrue(text.contains("Weight: 82.0 kg first, 81.0 kg last, change -1.0 kg over 2 entries"))
        assertTrue(text.contains("PREVIOUS PERIOD (${date(13)}..${date(7)})"))
        assertTrue(text.contains("Sleep: average 6h50 over 2 nights (goal 8h00)"))
        assertTrue(text.contains("Average calories: 1267 vs 1600 kcal/day (change -333 kcal/day)"))
        assertTrue(text.contains("Average water: 3000 vs 1500 ml/day (change +1500 ml/day)"))
        assertTrue(text.contains("Average sleep: 7h30 vs 6h50 (change +40 min/night)"))
        assertTrue(text.contains("Workouts: 2 vs 1 sessions, 70 vs 25 min (change +1 sessions, +45 min)"))
        assertTrue(text.contains("WEIGHT CONTEXT (last 90 days: ${date(89)} to ${date(0)})"))
        assertTrue(text.contains("Weight: 85.0 kg first (${date(80)}) to 81.0 kg last (${date(0)}), change -4.0 kg over 4 entries"))
        assertTrue(text.contains("No missing fields among the fixed metrics."))
        assertFalse(text.contains("Too old"))
        assertFalse(text.contains("Planned"))
    }

    @Test
    fun monthlyFactsUseExact30DayHalvesAnd90DayWeightContext() {
        val facts = LocalReports.build(
            kind = LocalReports.MONTHLY,
            daily = emptyList(),
            workouts = listOf(
                workout(1, 60, 90), // outside all report periods
                workout(2, 59, 30), // previous period first day
                workout(3, 30, 20), // previous period last day
                workout(4, 29, 10), // current period first day
                workout(5, 0, 5)     // current period last day
            ),
            food = listOf(
                Food(date = date(30), text = "Prev boundary", kcal = 100.0, protein = 10.0, carbs = 0.0, fat = 0.0, meal = "lunch"),
                Food(date = date(29), text = "Cur boundary", kcal = 200.0, protein = 20.0, carbs = 0.0, fat = 0.0, meal = "lunch")
            ),
            water = emptyList(),
            body = listOf(Body(ts(89), 90.0, null, null), Body(ts(90), 99.0, null, null)),
            targets = Targets(kcal = 0, protein = 0, carbs = 0, fat = 0),
            waterGoalMl = 3000,
            sleepGoalMin = 480,
            workoutGoal = 3,
            today = today,
            zone = zone
        )
        assertEquals(LocalReports.MONTHLY, facts.kind)
        assertEquals(date(29), facts.current.from.toString())
        assertEquals(date(0), facts.current.to.toString())
        assertEquals(date(59), facts.previous.from.toString())
        assertEquals(date(30), facts.previous.to.toString())
        assertEquals(2, facts.current.workoutCount)
        assertEquals(15, facts.current.workoutMinutes)
        assertEquals(1, facts.current.loggedDays)
        assertEquals(200, facts.current.avgKcal)
        assertEquals(2, facts.previous.workoutCount)
        assertEquals(50, facts.previous.workoutMinutes)
        assertEquals(1, facts.previous.loggedDays)
        assertEquals(100, facts.previous.avgKcal)
        assertEquals(1, facts.bodyReadings) // day 90 is outside the 90-day context
        assertEquals(90.0, facts.bodyFirstKg!!, 0.001)

        val text = LocalReports.render(ctx, facts)
        assertTrue(text.contains("MONTHLY REPORT FACTS: last 30 days ${date(29)} to ${date(0)}"))
        assertTrue(text.contains("Workouts: 2 vs 2 sessions, 15 vs 50 min (change 0 sessions, -35 min)"))
        assertTrue(text.contains("Average calories: 200 vs 100 kcal/day (change +100 kcal/day)"))
        assertTrue(text.contains("No calorie or protein target is set."))
        assertFalse(text.contains("The previous period has no data; comparisons are not possible."))
    }

    @Test
    fun missingDataIsExplicitAndRenderStillWorks() {
        val facts = LocalReports.build(
            kind = LocalReports.WEEKLY,
            daily = emptyList(), workouts = emptyList(), food = emptyList(), water = emptyList(), body = emptyList(),
            targets = Targets(kcal = 0, protein = 0, carbs = 0, fat = 0),
            waterGoalMl = 3000, sleepGoalMin = 480, workoutGoal = 3,
            today = today, zone = zone
        )
        val text = LocalReports.render(ctx, facts)
        assertTrue(text.contains("Food logged: 0 of 7 days"))
        assertTrue(text.contains("Average calories: no data"))
        assertTrue(text.contains("Average protein: no data"))
        assertTrue(text.contains("Protein goal reached: no protein target set"))
        assertTrue(text.contains("Water: no data"))
        assertTrue(text.contains("Sleep: no data"))
        assertTrue(text.contains("Steps: no data"))
        assertTrue(text.contains("Weight: no data"))
        assertTrue(text.contains("Weight: no data in the last 90 days"))
        assertTrue(text.contains("MISSING DATA"))
        assertTrue(text.contains("No food was logged in the current period."))
        assertTrue(text.contains("No water was logged in the current period."))
        assertTrue(text.contains("No sleep data exists for the current period."))
        assertTrue(text.contains("No steps data exists for the current period."))
        assertTrue(text.contains("No workouts were logged in the current period."))
        assertTrue(text.contains("No weight entries exist for the current period."))
        assertTrue(text.contains("The previous period has no data; comparisons are not possible."))
        assertTrue(text.contains("Workouts: 0 vs 0 sessions, 0 vs 0 min (change 0 sessions, 0 min)"))
    }
}
