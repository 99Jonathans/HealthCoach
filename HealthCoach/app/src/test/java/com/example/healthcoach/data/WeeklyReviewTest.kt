package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Tests for the offline weekly review: metrics, action rules, ordering and edge cases. */
class WeeklyReviewTest {
    private val today: LocalDate = LocalDate.of(2026, 12, 21) // Monday

    private fun d(daysAgo: Int): LocalDate = today.minusDays(daysAgo.toLong())

    private fun foodEntry(date: LocalDate, kcal: Int, protein: Int, planned: Boolean = false) = Food(
        date = date.toString(), text = "Meal", kcal = kcal.toDouble(), protein = protein.toDouble(), carbs = 0.0, fat = 0.0, planned = planned
    )

    private fun workoutEntry(date: LocalDate, minutes: Int = 45) = Workout(
        id = date.toEpochDay(), date = date.toString(), startTs = date.toEpochDay() * 86_400_000L,
        name = "Gym", type = "WeightTraining", durationMin = minutes, distanceKm = 0.0, kcal = 0.0,
        avgHr = 0.0, description = "", source = "manual"
    )

    private fun waterEntry(date: LocalDate, ml: Int) = WaterEntry(date = date.toString(), amountMl = ml, ts = 0L)

    private fun bodyEntry(date: LocalDate, kg: Double) = Body(
        ts = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        weightKg = kg, fatPct = null, muscleKg = null
    )

    private fun dailyEntry(date: LocalDate, sleepMin: Long) = Daily(date = date.toString(), sleepMin = sleepMin)

    private fun review(
        foods: List<Food> = emptyList(), waters: List<WaterEntry> = emptyList(), workoutList: List<Workout> = emptyList(),
        dailyList: List<Daily> = emptyList(), bodyList: List<Body> = emptyList(),
        targetKcal: Int = 2000, targetProtein: Int = 120, waterGoalMl: Int = 3000,
        workoutGoal: Int = 4, sleepGoalMin: Long = 480
    ) = buildWeeklyReview(today, foods, waters, workoutList, dailyList, bodyList, targetKcal, targetProtein, waterGoalMl, workoutGoal, sleepGoalMin)

    @Test
    fun emptyDataHasNoReviewAndNoActions() {
        val r = review()
        assertFalse(r.hasData)
        assertEquals(7, r.days)
        assertEquals(0, r.loggedDays)
        assertNull(r.avgKcal)
        assertNull(r.avgProtein)
        assertEquals(0, r.proteinHitDays)
        assertEquals(0, r.workoutCount)
        assertNull(r.avgSleepMin)
        assertNull(r.weightChangeKg)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun strongWeekIsOnTrackWithoutActions() {
        val foods = (0..6).map { foodEntry(d(it), 2000, 130) }
        val waters = (0..6).map { waterEntry(d(it), 3000) }
        val workoutList = (0..6).filter { it % 2 == 0 }.map { workoutEntry(d(it), 45) } // 4 sessions, 180 min
        val dailyList = (0..6).map { dailyEntry(d(it), 480) }
        val bodyList = listOf(bodyEntry(d(6), 82.0), bodyEntry(d(3), 82.0), bodyEntry(d(0), 81.2))
        val r = review(foods, waters, workoutList, dailyList, bodyList)
        assertTrue(r.hasData)
        assertEquals(7, r.loggedDays)
        assertEquals(2000, r.avgKcal)
        assertEquals(130, r.avgProtein)
        assertEquals(7, r.proteinHitDays)
        assertEquals(4, r.workoutCount)
        assertEquals(180, r.workoutMinutes)
        assertEquals(480L, r.avgSleepMin)
        assertEquals(-0.8, r.weightChangeKg!!, 0.0001)
        assertEquals(7, r.waterGoalDays)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun proteinPlanAndTrainingAreCappedAtThree() {
        val foods = (0..2).map { foodEntry(d(it), 2000, 50) } // 3 logged days, protein missed
        val dailyList = (0..2).map { dailyEntry(d(it), 420) } // sleep debt
        val r = review(foods, dailyList = dailyList, workoutGoal = 3)
        assertEquals(3, r.loggedDays)
        assertEquals(0, r.proteinHitDays)
        assertEquals(listOf(ReviewActionType.PROTEIN, ReviewActionType.PLAN_MEALS, ReviewActionType.TRAIN), r.actions)
    }

    @Test
    fun allTriggersStillReturnAtMostThreeInPriorityOrder() {
        val foods = (0..3).map { foodEntry(d(it), 900, 40) } // 4 days, low kcal and protein
        val dailyList = (0..3).map { i -> dailyEntry(d(i), 360) }
        val r = review(foods, dailyList = dailyList, workoutGoal = 3)
        assertEquals(4, r.loggedDays)
        assertEquals(3, r.actions.size)
        assertEquals(listOf(ReviewActionType.PROTEIN, ReviewActionType.PLAN_MEALS, ReviewActionType.TRAIN), r.actions)
    }

    @Test
    fun highConsistencyWithLowCaloriesSuggestsTargetReview() {
        val foods = (0..4).map { foodEntry(d(it), 1000, 130) } // 5 days, kcal far below target
        val workoutList = (0..3).map { workoutEntry(d(it), 45) } // goal 4 met
        val dailyList = (0..4).map { dailyEntry(d(it), 480) }
        val waters = (0..4).map { waterEntry(d(it), 3200) }
        val r = review(foods, waters, workoutList, dailyList, workoutGoal = 4)
        assertEquals(5, r.loggedDays)
        assertEquals(listOf(ReviewActionType.ADJUST_TARGETS), r.actions)
    }

    @Test
    fun tooCaloriesHighAlsoSuggestsTargetReview() {
        val foods = (0..4).map { foodEntry(d(it), 2500, 130) } // > 115% of 2000
        val workoutList = (0..3).map { workoutEntry(d(it)) }
        val dailyList = (0..4).map { dailyEntry(d(it), 480) }
        val waters = (0..4).map { waterEntry(d(it), 3200) }
        val r = review(foods, waters, workoutList, dailyList)
        assertTrue(ReviewActionType.ADJUST_TARGETS in r.actions)
    }

    @Test
    fun sleepDebtIsDetected() {
        val foods = (0..6).map { foodEntry(d(it), 2000, 130) }
        val waters = (0..6).map { waterEntry(d(it), 3000) }
        val workoutList = (0..3).map { workoutEntry(d(it)) }
        val dailyList = (0..6).map { dailyEntry(d(it), 400) } // 80 min under the 480 goal
        val r = review(foods, waters, workoutList, dailyList)
        assertEquals(400L, r.avgSleepMin)
        assertEquals(listOf(ReviewActionType.SLEEP), r.actions)
    }

    @Test
    fun lowWaterSuggestsHydrationCheck() {
        val foods = (0..4).map { foodEntry(d(it), 2000, 130) }
        val waters = (0..4).map { waterEntry(d(it), 1000) }
        val workoutList = (0..3).map { workoutEntry(d(it)) }
        val dailyList = (0..4).map { dailyEntry(d(it), 480) }
        val r = review(foods, waters, workoutList, dailyList)
        assertEquals(0, r.waterGoalDays)
        assertEquals(listOf(ReviewActionType.HYDRATE), r.actions)
    }

    @Test
    fun weightChangeUsesOnlyLastSevenDaysAndNeedsTwoValues() {
        val bodyList = listOf(bodyEntry(d(10), 90.0), bodyEntry(d(6), 82.0), bodyEntry(d(3), 82.4), bodyEntry(d(0), 81.6))
        val r = review(foods = (0..6).map { foodEntry(d(it), 2000, 130) }, bodyList = bodyList)
        assertEquals(-0.4, r.weightChangeKg!!, 0.0001)

        val single = review(foods = listOf(foodEntry(d(0), 2000, 130)), bodyList = listOf(bodyEntry(d(0), 81.6)))
        assertNull(single.weightChangeKg)
    }

    @Test
    fun plannedEntriesAndOutOfRangeDaysAreIgnored() {
        val foods = listOf(
            foodEntry(d(0), 1500, 100),
            foodEntry(d(1), 2600, 200, planned = true),
            foodEntry(d(2), 2600, 200, planned = true),
            foodEntry(d(7), 3000, 300), // 8 days ago: outside the window
            foodEntry(today.plusDays(1), 3000, 300) // future: outside the window
        )
        val r = review(foods)
        assertEquals(1, r.loggedDays)
        assertEquals(1500, r.avgKcal)
        assertEquals(100, r.avgProtein)
        assertEquals(0, r.proteinHitDays)
    }

    @Test
    fun missingTargetsNeverInventTargetActions() {
        val r = review(
            foods = (0..5).map { foodEntry(d(it), 500, 10) }, waters = emptyList(), workoutList = emptyList(),
            dailyList = emptyList(), targetKcal = 0, targetProtein = 0, waterGoalMl = 0, workoutGoal = 0, sleepGoalMin = 480
        )
        assertFalse(r.proteinTargetSet)
        assertFalse(r.kcalTargetSet)
        assertEquals(0, r.proteinHitDays)
        assertFalse(ReviewActionType.PROTEIN in r.actions)
        assertFalse(ReviewActionType.ADJUST_TARGETS in r.actions)
        assertFalse(ReviewActionType.TRAIN in r.actions)
        assertFalse(ReviewActionType.HYDRATE in r.actions)
        assertFalse(ReviewActionType.SLEEP in r.actions)
    }

    @Test
    fun workoutsOnlyStillCountAsData() {
        val r = review(workoutList = listOf(workoutEntry(d(1), 60), workoutEntry(d(0), 30)), workoutGoal = 3)
        assertTrue(r.hasData)
        assertEquals(2, r.workoutCount)
        assertEquals(90, r.workoutMinutes)
        assertEquals(0, r.loggedDays)
        assertEquals(listOf(ReviewActionType.PLAN_MEALS, ReviewActionType.TRAIN), r.actions)
    }
}
