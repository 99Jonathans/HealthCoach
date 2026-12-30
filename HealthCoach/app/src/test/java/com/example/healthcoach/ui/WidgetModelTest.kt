package com.example.healthcoach.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Widget readiness helper: newest fresh sleep night wins, regardless of list order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WidgetModelTest {
    private val today = LocalDate.parse("2026-12-29")

    @Test
    fun latestFreshSleepPicksNewestNightFromAscendingList() {
        val ascending = listOf(
            Daily("2026-12-26", sleepMin = 400),
            Daily("2026-12-27", sleepMin = 430),
            Daily("2026-12-28", sleepMin = 420),
            Daily("2026-12-29", sleepMin = 0)
        )
        val pick = latestFreshSleep(ascending, today)
        assertEquals("2026-12-28", pick?.date)
        assertEquals(420L, pick?.sleepMin)
    }

    @Test
    fun latestFreshSleepIsNullWhenSleepIsStale() {
        val old = listOf(Daily("2026-12-20", sleepMin = 420), Daily("2026-12-29", sleepMin = 0))
        assertNull(latestFreshSleep(old, today))
        assertNull(latestFreshSleep(emptyList(), today))
    }

    @Test
    fun sleepPlanMovesBedtimeEarlierWithDebt() {
        val noDebt = sleepPlan(avgWakeMin = 390, sleepGoalMin = 480, debtMin = 0)
        assertEquals(1350, noDebt.bedMin) // 22:30
        assertEquals(390, noDebt.wakeMin) // 06:30
        assertEquals(0, noDebt.extraMin)
        assertEquals(1320, sleepPlan(390, 480, 90).bedMin) // 22:00
        assertEquals(30, sleepPlan(390, 480, 90).extraMin)
        assertEquals(1305, sleepPlan(390, 480, 130).bedMin) // 21:45
        assertEquals(45, sleepPlan(390, 480, 130).extraMin)
        // Wraps around midnight: wake 01:00, 8 h goal -> 17:00 the day before.
        assertEquals(1020, sleepPlan(60, 480, 0).bedMin)
    }

    @Test
    fun readinessMatchesHistoryForNewestNightAndAcceptsAscendingInput() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val desc = listOf(
            Daily("2026-12-29", hrvMs = 50.0), // newer partial day must not shift the baseline
            Daily("2026-12-28", sleepMin = 420, deepMin = 80, remMin = 100, lightMin = 240, awakeMin = 10, restingHr = 56),
            Daily("2026-12-27", sleepMin = 450, deepMin = 90, remMin = 100, lightMin = 260, restingHr = 54),
            Daily("2026-12-26", sleepMin = 400, restingHr = 57),
            Daily("2026-12-25", sleepMin = 460, restingHr = 55),
            Daily("2026-12-24", sleepMin = 430, restingHr = 58)
        )
        val workouts = listOf(
            Workout(id = 1, date = "2026-12-28", startTs = 1, name = "Lift", type = "Lift", durationMin = 45, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"),
            Workout(id = 2, date = "2026-12-27", startTs = 2, name = "Run", type = "Run", durationMin = 30, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"),
            Workout(id = 3, date = "2026-12-29", startTs = 3, name = "Long", type = "Run", durationMin = 600, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual")
        )
        val r = readiness(ctx, desc, workouts, 480)
        assertNotNull(r)
        val history = readinessHistory(ctx, desc, workouts, 480)
        assertEquals(history.last().second, r!!.score)
        // Ascending input (as returned by dao.dailySince) gives the exact same score.
        val asc = readiness(ctx, desc.reversed(), workouts, 480)!!
        assertEquals(r.score, asc.score)
    }
}
