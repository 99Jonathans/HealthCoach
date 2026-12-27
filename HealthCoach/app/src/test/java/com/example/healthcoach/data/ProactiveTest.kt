package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.Targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ProactiveTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val wed = LocalDate.now() // readiness() uses the real current date for training load

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    private fun ts(d: LocalDate) = d.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun lowReadinessWithWorkoutHydrationAndMacroGapAreSuggested() {
        // Three short nights -> low readiness; a long workout today; low water and food intake at 16:00.
        val days = listOf(wed, wed.minusDays(1), wed.minusDays(2)).map { Daily(date = it.toString(), sleepMin = 240) }
        val workouts = listOf(Workout(1L, wed.toString(), ts(wed), "Push day", "WeightTraining", 120, 0.0, 0.0, 0.0, "", "manual"))
        val food = listOf(
            Food(date = wed.toString(), text = "Oats", kcal = 300.0, protein = 10.0, carbs = 50.0, fat = 5.0, meal = "breakfast")
        )
        val out = buildProactiveSuggestions(
            ctx, days, workouts, food, waterToday = 500, waterGoal = 3000,
            targets = Targets(kcal = 2200, protein = 150, carbs = 250, fat = 70), hour = 16, today = wed
        )
        val ids = out.map { it.id }
        assertTrue(ids.contains("readiness"))
        assertTrue(ids.contains("water"))
        assertTrue(ids.contains("gap"))
        assertTrue(out.size <= 3)
        val water = out.first { it.id == "water" }
        assertEquals("water", water.kind)
        assertEquals(500, water.waterMl)
        assertTrue(water.text.contains("2500"))
        assertTrue(out.first { it.id == "readiness" }.prompt.contains("Push day"))
        assertTrue(out.first { it.id == "gap" }.prompt.contains("1900 kcal"))
    }

    @Test
    fun autopilotOffProducesNoSuggestions() {
        val out = buildProactiveSuggestions(
            ctx, emptyList(), emptyList(), emptyList(), waterToday = 0, waterGoal = 3000,
            targets = Targets(kcal = 2000), hour = 16, today = wed, autopilot = 0
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun waterSuggestionIsSkippedWhenGoalIsReachedAndLateHours() {
        val out = buildProactiveSuggestions(
            ctx, emptyList(), emptyList(), emptyList(), waterToday = 3000, waterGoal = 3000,
            targets = Targets(kcal = 2000), hour = 22, today = wed
        )
        assertFalse(out.any { it.id == "water" || it.id == "gap" })
    }

    @Test
    fun sundayEveningOffersWeeklyReview() {
        val sunday = LocalDate.of(2026, 12, 20)
        val out = buildProactiveSuggestions(
            ctx, emptyList(), emptyList(), emptyList(), waterToday = 3000, waterGoal = 3000,
            targets = Targets(kcal = 0), hour = 19, today = sunday
        )
        assertEquals(listOf("weekly"), out.map { it.id })
        assertTrue(out.single().prompt.contains("weekly review"))
    }

    @Test
    fun noApiOrDbWritesFromSuggestions() = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val before = dao.allFood().size + dao.allWater().size + dao.allWorkoutsList().size
        buildProactiveSuggestions(
            ctx, listOf(Daily(date = wed.toString(), sleepMin = 240)), emptyList(), emptyList(),
            waterToday = 0, waterGoal = 3000, targets = Targets(kcal = 2000), hour = 16, today = wed
        )
        assertEquals(0, before)
        assertEquals(0, dao.allFood().size + dao.allWater().size + dao.allWorkoutsList().size)
    }
}
