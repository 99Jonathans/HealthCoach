package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.Targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Finalization round for Today: review ratios, adaptive targets/energy, proactive plan source, focus, wellbeing, PDF and consistency. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TodayFinalTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun food(d: LocalDate, kcal: Int = 2000, protein: Int = 130, planned: Boolean = false) = Food(
        date = d.toString(), text = "Meal", kcal = kcal.toDouble(), protein = protein.toDouble(),
        carbs = 0.0, fat = 0.0, planned = planned
    )
    private fun water(d: LocalDate, ml: Int = 3000) = WaterEntry(date = d.toString(), amountMl = ml, ts = 1L)
    private fun daily(d: LocalDate, sleepMin: Long = 480) = Daily(date = d.toString(), sleepMin = sleepMin)

    @Test
    fun weeklyReviewUsesRatiosAndCountsWaterOnlyWeeksAsData() {
        val today = LocalDate.of(2026, 12, 21)
        val days = (0..2).map { today.minusDays(it.toLong()) }
        // 3 logged days with protein hit on every day: no PROTEIN action (before: 3 <= 3 fired).
        val good = buildWeeklyReview(
            today, days.map { food(it) }, days.map { water(it) }, emptyList(), days.map { daily(it) }, emptyList(),
            2000, 120, 3000, 0, 480
        )
        assertTrue(good.hasData)
        assertEquals(3, good.proteinHitDays)
        assertFalse(ReviewActionType.PROTEIN in good.actions)
        assertFalse(ReviewActionType.HYDRATE in good.actions)

        // 3 logged days, protein missed on two: PROTEIN is still suggested.
        val bad = buildWeeklyReview(
            today,
            listOf(food(days[0]), food(days[1], protein = 50), food(days[2], protein = 50)),
            days.map { water(it) }, emptyList(), days.map { daily(it) }, emptyList(),
            2000, 120, 3000, 0, 480
        )
        assertTrue(ReviewActionType.PROTEIN in bad.actions)

        // Water-only week: counts as data and does not suggest HYDRATE when the goal was met every day.
        val waterOnly = buildWeeklyReview(
            today, emptyList(), (0..4).map { water(today.minusDays(it.toLong())) }, emptyList(), emptyList(), emptyList(),
            0, 0, 3000, 0, 480
        )
        assertTrue(waterOnly.hasData)
        assertEquals(5, waterOnly.waterGoalDays)
        assertFalse(ReviewActionType.HYDRATE in waterOnly.actions)

        // Low water ratio on days with logged water does suggest HYDRATE.
        val lowWater = buildWeeklyReview(
            today,
            (0..4).map { food(today.minusDays(it.toLong())) },
            listOf(water(today, 3000), water(today.minusDays(1), 500)),
            emptyList(), emptyList(), emptyList(),
            2000, 120, 3000, 0, 480
        )
        assertTrue(ReviewActionType.HYDRATE in lowWater.actions)

        // Weight-only week also counts as data.
        val weightOnly = buildWeeklyReview(
            today, emptyList(), emptyList(), emptyList(), emptyList(),
            listOf(Body(today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), 80.0, null, null)),
            0, 0, 0, 0, 480
        )
        assertTrue(weightOnly.hasData)
    }

    @Test
    fun averageIntakeUsesOnlyCompletedDaysBeforeTodayAndSkipsPlanned() {
        val list = listOf(
            Food(date = "2026-12-29", text = "Today", kcal = 300.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-28", text = "A", kcal = 1800.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-28", text = "B", kcal = 200.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-27", text = "C", kcal = 2200.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-28", text = "Planned", kcal = 9000.0, protein = 0.0, carbs = 0.0, fat = 0.0, planned = true),
            Food(date = "2026-12-16", text = "Too old", kcal = 5000.0, protein = 0.0, carbs = 0.0, fat = 0.0),
            Food(date = "2026-12-30", text = "Future", kcal = 5000.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        )
        val (avg, days) = averageIntakeCompletedDays(list, "2026-12-17", "2026-12-29")
        assertEquals(2100, avg) // (2000 + 2200) / 2
        assertEquals(2, days)
        assertEquals(null to 0, averageIntakeCompletedDays(listOf(list[0]), "2026-12-17", "2026-12-29"))
    }

    @Test
    fun adaptiveTargetsNeedsDistinctDaysAndAveragesSameDayWeights() {
        val dayMs = 86_400_000L
        val now = 1_800_000_000_000L
        fun body(vararg pts: Pair<Int, Double>) = pts.map { (daysAgo, kg) -> Body(now - daysAgo * dayMs, kg, null, null) }

        // Four readings on only three distinct days: not enough.
        assertNull(suggestTargetAdjustment(body(30 to 82.4, 30 to 82.6, 20 to 82.2, 0 to 82.0), 75.0, 2500, 14, 2500, now))

        // Four distinct days with duplicate same-day readings: assessed as a slow loss.
        val duplicates = body(30 to 82.4, 20 to 82.2, 10 to 82.1, 10 to 82.1, 0 to 82.0, 0 to 82.0)
        val a = suggestTargetAdjustment(duplicates, 75.0, 2500, 14, 2500, now)
        assertNotNull(a)
        assertEquals(TargetAdjustmentReason.SLOW_LOSS, a!!.reason)
        assertEquals(-150, a.deltaKcal)

        // Only points inside the last 35 days count.
        assertNull(suggestTargetAdjustment(body(60 to 90.0, 40 to 89.0, 38 to 88.0, 36 to 87.0), 75.0, 2500, 14, 2500, now))
    }

    @Test
    fun adaptiveEnergyRequiresIntakeInsideWeightSpanAndDistinctWeighDays() {
        val zone = ZoneId.systemDefault()
        val to = LocalDate.of(2026, 12, 28)
        val from = to.minusDays(27)
        fun body(d: LocalDate, kg: Double) = Body(
            ts = d.atTime(8, 0).atZone(zone).toInstant().toEpochMilli(), weightKg = kg, fatPct = null, muscleKg = null
        )
        fun dayFood(d: LocalDate, kcal: Double) = Food(
            date = d.toString(), text = "Meal", kcal = kcal, protein = 0.0, carbs = 0.0, fat = 0.0
        )

        // 8 intake days at the start, weight only in the last 10 days: no overlap -> no estimate.
        val earlyFood = (0..7).map { dayFood(from.plusDays(it.toLong()), 2000.0) }
        val lateWeights = (0..5).map { body(to.minusDays((10 - it * 2).toLong()), 80.0) }
        assertNull(adaptiveEnergy(lateWeights, earlyFood, from, to))

        // Duplicate weigh-ins on only two distinct days do not satisfy the three-day minimum.
        val twoDays = listOf(body(from, 80.0), body(from, 80.1), body(to, 80.0), body(to, 79.9))
        val allFood = (0..13).map { dayFood(from.plusDays(it.toLong()), 2000.0) }
        assertNull(adaptiveEnergy(twoDays, allFood, from, to))

        // Duplicate readings on three distinct days are averaged: stable weight -> TDEE equals intake.
        val dups = listOf(
            body(from, 80.0), body(from, 81.0), body(from.plusDays(7), 80.0),
            body(from.plusDays(14), 80.0), body(from.plusDays(14), 81.0)
        )
        val energy = adaptiveEnergy(dups, allFood, from, to)!!
        assertEquals(2000, energy.avgIntakeKcal)
        assertEquals(2000, energy.tdeeKcal)
        assertEquals(3, energy.weightEntries)
        assertEquals(15, energy.days)
    }

    @Test
    fun proactiveReadinessUsesPlannedRoutinesInsteadOfCompletedWorkouts() {
        val today = LocalDate.now()
        val days = listOf(daily(today, 200), daily(today.minusDays(1), 200), daily(today.minusDays(2), 200))
        val completed = listOf(
            Workout(1L, today.toString(), System.currentTimeMillis(), "Push day", "WeightTraining", 120, 0.0, 0.0, 0.0, "", "manual")
        )
        val targets = Targets(kcal = 0)
        val planned = buildProactiveSuggestions(
            ctx, days, completed, emptyList(), waterToday = 3000, waterGoal = 3000, targets = targets,
            hour = 16, today = today, plannedToday = listOf("Pull day")
        )
        val r = planned.firstOrNull { it.id == "readiness" }
        assertNotNull(r)
        assertTrue(r!!.text.contains("Pull day"))

        // Completed workouts are not a plan: an empty plan list suppresses the readiness warning.
        val doneOnly = buildProactiveSuggestions(
            ctx, days, completed, emptyList(), waterToday = 3000, waterGoal = 3000, targets = targets,
            hour = 16, today = today, plannedToday = emptyList()
        )
        assertFalse(doneOnly.any { it.id == "readiness" })
    }

    @Test
    fun weeklyFocusKeepsWorkoutGoalsAboveSeven() {
        val today = LocalDate.of(2026, 12, 24)
        val items = proposeWeeklyFocus(
            today, emptyList(), emptyList(), emptyList(), emptyList(), Targets(kcal = 0), 0, 480, 10, 0
        )
        assertEquals(FocusItem(FocusKind.WORKOUTS, 10), items.first())
        val high = proposeWeeklyFocus(
            today, emptyList(), listOf(
                Workout(1L, today.toString(), 1L, "Push", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(2L, today.minusDays(1).toString(), 2L, "Pull", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(3L, today.minusDays(2).toString(), 3L, "Legs", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(4L, today.minusDays(3).toString(), 4L, "Push", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(5L, today.minusDays(4).toString(), 5L, "Pull", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(6L, today.minusDays(5).toString(), 6L, "Legs", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(7L, today.minusDays(6).toString(), 7L, "Push", "Workout", 30, 0.0, 0.0, 0.0, "", "manual"),
                Workout(8L, today.minusDays(0).toString(), 8L, "Pull", "Workout", 30, 0.0, 0.0, 0.0, "", "manual")
            ),
            emptyList(), emptyList(), Targets(kcal = 0), 0, 480, 10, 0
        )
        // 8 workouts in 7 days: a goal of 10 is still open (before the cap at 7 it was marked done early).
        assertEquals(FocusItem(FocusKind.WORKOUTS, 10), high.first())
    }

    @Test
    fun wellbeingStoreKeepsNewestDuplicateEntry() {
        val tokens = Tokens(ctx)
        tokens.put(
            WellbeingStore.KEY,
            "[{\"date\":\"2026-12-20\",\"energy\":1,\"mood\":1,\"stress\":5,\"ts\":100}," +
                "{\"date\":\"2026-12-20\",\"energy\":5,\"mood\":4,\"stress\":2,\"ts\":200}]"
        )
        val loaded = WellbeingStore.load(tokens)
        assertEquals(1, loaded.size)
        assertEquals(5, loaded.single().energy)
        assertEquals(200L, loaded.single().ts)
    }

    @Test
    fun clinicianSummaryUsesParsedWorkoutVolumeForPoundWorkouts() {
        Tokens(ctx).put("water_goal", 2500L)
        val from = LocalDate.of(2026, 12, 18)
        val to = LocalDate.of(2026, 12, 24)
        val workout = Workout(
            1, "2026-12-22", 1L, "Push", "Strength", 45, 0.0, 0.0, 0.0,
            "Bench Press: 100x5; total volume 1000 lb", "manual"
        )
        val text = buildClinicianSummary(
            ctx = ctx, profile = "", targets = Targets(), weightGoalKg = null, daily = emptyList(), body = emptyList(),
            workouts = listOf(workout), setsByWorkout = emptyMap(), food = emptyList(), water = emptyList(),
            painNotes = emptyList(), from = from, to = to, generatedAtMs = 0L
        )
        // 1000 lb = 454 kg (previously 100 x 5 = 500 was reported as kg).
        assertTrue(text.contains("Structured volume: 454 kg"))
    }

    @Test
    fun clinicianPdfContinuationTitleFitsContentWidth() {
        val longTitle = "Health Coach — " + "very long doctor summary title ".repeat(6).trim()
        val cont = ClinicianPdf.pdfContinuationTitle(longTitle)
        assertTrue(cont.isNotEmpty())
        assertTrue("continuation title too wide: $cont", ClinicianPdf.estimateWidth(cont, 9.5f) <= 515f - 4f)
        val body = buildString { repeat(250) { appendLine("Row ${it + 1}: " + "data ".repeat(8)) } }
        val bytes = ClinicianPdf.buildPdf(longTitle, body) { p, t -> "Page $p of $t" }
        val text = String(bytes, Charsets.ISO_8859_1)
        val count = Regex("/Count (\\d+)").find(text)?.groupValues?.get(1)?.toInt() ?: 0
        assertTrue("expected several pages, got $count", count >= 2)
        assertTrue(text.trimEnd().endsWith("%%EOF"))
    }

    @Test
    fun consistencyDaysMarksMinimumDaysOrLoggedFood() {
        val today = LocalDate.of(2026, 12, 24)
        val logged = listOf(Food(date = today.toString(), text = "Meal", kcal = 400.0, protein = 20.0, carbs = 0.0, fat = 0.0))
        val halfWater = listOf(WaterEntry(date = today.minusDays(1).toString(), amountMl = 1000, ts = 1L))
        // No minimum-day plan: only the logged food day counts.
        assertEquals(
            listOf(false, false, false, true),
            consistencyDays(today, 4, emptySet(), logged, halfWater, 2000, emptyList(), emptyList())
        )
        // With the water minimum selected, yesterday (half the water goal) counts too.
        assertEquals(
            listOf(false, false, true, true),
            consistencyDays(today, 4, setOf(MinAction.WATER_HALF), logged, halfWater, 2000, emptyList(), emptyList())
        )
        assertTrue(consistencyDays(today, 0, setOf(MinAction.MEAL), logged, halfWater, 2000, emptyList(), emptyList()).isEmpty())
    }
}
