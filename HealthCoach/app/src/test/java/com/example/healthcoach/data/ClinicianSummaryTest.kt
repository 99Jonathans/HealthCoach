package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.Targets
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ClinicianSummaryTest {
    private lateinit var ctx: Context
    private val from = LocalDate.of(2026, 12, 18)
    private val to = LocalDate.of(2026, 12, 24)
    private val generatedAt = LocalDate.of(2026, 12, 24).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        Tokens(ctx).put("water_goal", 2500L)
    }

    /** Same localized date format the summary uses (e.g. Dec 18, 2026 or 18.12.2026). */
    private fun fmtDate(iso: String): String =
        LocalDate.parse(iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))

    private fun body(date: String, kg: Double) = Body(
        ts = LocalDate.parse(date).atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        weightKg = kg, fatPct = null, muscleKg = null
    )

    @Test
    fun summaryContainsGoalsAveragesTrendsTrainingAndFlags() {
        val daily = listOf(
            Daily(date = "2026-12-23", steps = 9000, sleepMin = 450, deepMin = 90, remMin = 100),
            Daily(date = "2026-12-24", steps = 0, sleepMin = 0)
        )
        val body = listOf(body("2026-12-18", 80.0), body("2026-12-24", 78.5))
        val workout = Workout(
            id = 1, date = "2026-12-22", startTs = 1L, name = "Push", type = "Strength", durationMin = 45,
            distanceKm = 0.0, kcal = 250.0, avgHr = 0.0, description = "Bench Press: 80x8, 80x7", source = "manual"
        )
        val sets = mapOf(1L to listOf(
            WorkoutSet(1, 1, "Bench Press", 0, 0, 80.0, 8),
            WorkoutSet(2, 1, "Bench Press", 0, 1, 80.0, 7)
        ))
        val food = listOf(
            Food(id = 1, date = "2026-12-24", text = "Oats", kcal = 400.0, protein = 25.0, carbs = 50.0, fat = 10.0, meal = "breakfast"),
            Food(id = 2, date = "2026-12-24", text = "Planned cake", kcal = 500.0, protein = 5.0, carbs = 60.0, fat = 20.0, meal = "snack", planned = true)
        )
        val water = listOf(WaterEntry(id = 1, date = "2026-12-24", amountMl = 2000, ts = 1L))

        val text = buildClinicianSummary(
            ctx = ctx, profile = "Alex, 38, office work", targets = Targets(kcal = 2000, protein = 150),
            weightGoalKg = 75.0, daily = daily, body = body, workouts = listOf(workout), setsByWorkout = sets,
            food = food, water = water, painNotes = listOf("Left shoulder pain after bench press (2026-12-22)"),
            from = from, to = to, generatedAtMs = generatedAt
        )

        assertTrue(text.contains("Health Coach"))
        assertTrue(text.contains("Alex, 38, office work"))
        assertTrue(text.contains("${fmtDate("2026-12-18")} to ${fmtDate("2026-12-24")}"))
        assertTrue(text.contains("Calories: 2000 kcal per day"))
        assertTrue(text.contains("Protein: 150 g per day"))
        assertTrue(text.contains("Water: 2500 ml per day"))
        assertTrue(text.contains("Weight goal: 75 kg"))
        assertTrue(text.contains("Calories: 400 kcal (1 of 7 days logged)"))
        assertTrue(text.contains("Protein: 25 g (1 of 7 days logged)"))
        assertTrue(text.contains("Water: 2000 ml (1 of 7 days logged)"))
        assertTrue(text.contains("Sleep: 7 h 30 min (1 of 7 nights logged)"))
        assertTrue(text.contains("Steps: 9000 per day (1 of 7 days logged)"))
        assertTrue(text.contains("Weight change: -1.5 kg (80 kg on ${fmtDate("2026-12-18")} to 78.5 kg on ${fmtDate("2026-12-24")})"))
        assertTrue(text.contains("1 sessions, 45 minutes"))
        assertTrue(text.contains("Structured volume: 1200 kg"))
        assertTrue(text.contains("Left shoulder pain"))
        assertTrue(text.contains("Core data is present"))
        assertTrue(text.contains("not a diagnosis"))
        assertFalse(text.contains("Planned cake"))
        assertFalse(text.contains("null"))
    }

    @Test
    fun summaryHandlesMissingDataAndSingleWeight() {
        val text = buildClinicianSummary(
            ctx = ctx, profile = "", targets = Targets(), weightGoalKg = null,
            daily = emptyList(), body = listOf(body("2026-12-20", 81.2)), workouts = emptyList(), setsByWorkout = emptyMap(),
            food = emptyList(), water = emptyList(), painNotes = emptyList(), from = from, to = to, generatedAtMs = generatedAt
        )
        assertTrue(text.contains("Profile: not set"))
        assertTrue(text.contains("Water: 2500 ml per day"))
        assertTrue(text.contains("No nutrition, water, sleep or step data"))
        assertTrue(text.contains("Latest weight: 81.2 kg on ${fmtDate("2026-12-20")}"))
        assertTrue(text.contains("No workouts in this period"))
        assertTrue(text.contains("None reported"))
        assertTrue(text.contains("No entries:"))
        assertTrue(text.contains("food"))
        assertTrue(text.contains("weight"))
        assertTrue(text.contains("workouts"))
        assertFalse(text.contains("null"))
    }

    @Test
    fun summaryKeepsOnlyTheNewestEightPainNotes() {
        val text = buildClinicianSummary(
            ctx = ctx, profile = "", targets = Targets(), weightGoalKg = null,
            daily = emptyList(), body = emptyList(), workouts = emptyList(), setsByWorkout = emptyMap(),
            food = emptyList(), water = emptyList(),
            painNotes = (1..10).map { "Pain %02d".format(it) },
            from = from, to = to, generatedAtMs = generatedAt
        )
        assertTrue(text.contains("Pain 10"))
        assertFalse(text.contains("Pain 01"))
        assertFalse(text.contains("Pain 02"))
        assertTrue(text.contains("Pain 03"))
    }

    @Test
    fun summaryExcludesRowsOutsidePeriod() {
        val text = buildClinicianSummary(
            ctx = ctx, profile = "Sam", targets = Targets(kcal = 1800), weightGoalKg = null,
            daily = listOf(Daily(date = "2026-12-01", sleepMin = 480, steps = 12000)),
            body = listOf(body("2026-12-01", 90.0), body("2026-12-02", 89.0)),
            workouts = listOf(
                Workout(1, "2026-12-01", 1L, "Old", "Strength", 60, 0.0, 0.0, 0.0, "", "manual"),
                Workout(2, "2026-12-23", 2L, "New", "Strength", 30, 0.0, 0.0, 0.0, "", "manual")
            ),
            setsByWorkout = emptyMap(),
            food = listOf(Food(id = 1, date = "2026-12-01", text = "Old meal", kcal = 900.0, protein = 50.0, carbs = 0.0, fat = 0.0)),
            water = emptyList(), painNotes = emptyList(), from = from, to = to, generatedAtMs = generatedAt
        )
        assertTrue(text.contains("1 sessions, 30 minutes"))
        assertTrue(text.contains("No weight entries in this period"))
        assertTrue(text.contains("No entries:"))
        assertFalse(text.contains("90 kg"))
        assertFalse(text.contains("Old meal"))
    }
}
