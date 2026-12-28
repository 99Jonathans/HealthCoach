package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Daily wellbeing check-in: storage in Tokens and local sleep/training correlations. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WellbeingTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun storeRoundTripReplacesSameDayAndClampsValues() {
        val t = Tokens(ctx)
        assertTrue(WellbeingStore.load(t).isEmpty())
        WellbeingStore.save(t, 4, 3, 2, LocalDate.of(2026, 12, 20), 111L)
        WellbeingStore.save(t, 2, 4, 5, LocalDate.of(2026, 12, 21), 222L)
        val loaded = WellbeingStore.load(t)
        assertEquals(2, loaded.size)
        assertEquals(WellbeingEntry("2026-12-20", 4, 3, 2, 111L), loaded.first())
        // Saving the same day again replaces the row; values are clamped to 1..5.
        val replaced = WellbeingStore.save(t, 9, 0, 3, LocalDate.of(2026, 12, 21), 333L)
        assertEquals(2, replaced.size)
        assertEquals(WellbeingEntry("2026-12-21", 5, 1, 3, 333L), replaced.last())
        // Remove one day.
        val afterRemove = WellbeingStore.remove(t, "2026-12-20")
        assertEquals(1, afterRemove.size)
        assertEquals("2026-12-21", afterRemove.single().date)
        assertEquals(1, WellbeingStore.load(t).size)
    }

    @Test
    fun corruptEntriesAreSkipped() {
        Tokens(ctx).put(
            WellbeingStore.KEY,
            "[{\"date\":\"2026-12-20\",\"energy\":4,\"mood\":3,\"stress\":2}," +
                "{\"date\":\"bad\",\"energy\":4,\"mood\":3,\"stress\":2}," +
                "{\"date\":\"2026-12-21\",\"energy\":9,\"mood\":3,\"stress\":2}," +
                "{\"date\":\"2026-12-22\",\"energy\":4,\"mood\":3}," +
                "not-json]"
        )
        val list = WellbeingStore.load(Tokens(ctx))
        assertEquals(1, list.size)
        assertEquals("2026-12-20", list.single().date)
        Tokens(ctx).put(WellbeingStore.KEY, "not json at all")
        assertTrue(WellbeingStore.load(Tokens(ctx)).isEmpty())
    }

    @Test
    fun sleepEnergyInsightComparesHighAndLowEnergyDays() {
        val today = LocalDate.of(2026, 12, 28)
        val entries = listOf(
            WellbeingEntry("2026-12-20", 5, 4, 2), WellbeingEntry("2026-12-21", 2, 2, 4),
            WellbeingEntry("2026-12-22", 4, 4, 2), WellbeingEntry("2026-12-23", 1, 2, 5),
            WellbeingEntry("2026-12-24", 3, 3, 3), WellbeingEntry("2026-12-25", 3, 3, 3)
        )
        val daily = listOf(
            Daily(date = "2026-12-20", sleepMin = 480), Daily(date = "2026-12-22", sleepMin = 480),
            Daily(date = "2026-12-21", sleepMin = 420), Daily(date = "2026-12-23", sleepMin = 420)
        )
        val insight = wellbeingInsight(entries, daily, emptyList(), today)
        assertEquals(WellbeingInsight.SleepEnergy(60), insight)
        // Too few check-ins: no claim yet.
        assertNull(wellbeingInsight(entries.take(5), daily, emptyList(), today))
        // Without enough sleep nights in both groups: no sleep insight.
        assertNull(wellbeingInsight(entries, daily.take(1), emptyList(), today))
    }

    @Test
    fun trainingMoodInsightComparesTrainingAndRestDays() {
        val today = LocalDate.of(2026, 12, 28)
        val entries = listOf(
            WellbeingEntry("2026-12-20", 3, 4, 2), WellbeingEntry("2026-12-21", 3, 3, 3),
            WellbeingEntry("2026-12-22", 3, 4, 2), WellbeingEntry("2026-12-23", 3, 3, 3),
            WellbeingEntry("2026-12-24", 3, 4, 2), WellbeingEntry("2026-12-25", 3, 3, 3)
        )
        val workouts = listOf(
            Workout(id = 1L, date = "2026-12-20", startTs = 1L, name = "Push", type = "WeightTraining", durationMin = 45, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"),
            Workout(id = 2L, date = "2026-12-22", startTs = 2L, name = "Pull", type = "WeightTraining", durationMin = 45, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"),
            Workout(id = 3L, date = "2026-12-24", startTs = 3L, name = "Legs", type = "WeightTraining", durationMin = 45, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual")
        )
        assertEquals(WellbeingInsight.TrainingMood(10), wellbeingInsight(entries, emptyList(), workouts, today))
        // A workout from long ago does not count.
        val oldWorkouts = workouts.map { it.copy(date = "2026-10-01") }
        assertNull(wellbeingInsight(entries, emptyList(), oldWorkouts, today))
    }
}
