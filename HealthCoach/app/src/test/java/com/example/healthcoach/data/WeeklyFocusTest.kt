package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.Targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class WeeklyFocusTest {
    private lateinit var tokens: Tokens
    private val thu = LocalDate.of(2026, 12, 24) // Thursday
    private val targets = Targets(kcal = 2200, protein = 150, carbs = 250, fat = 70)

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        tokens = Tokens(ctx)
    }

    private fun ts(d: LocalDate) = d.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun food(d: LocalDate, protein: Int, kcal: Int = 2000, planned: Boolean = false) =
        Food(date = d.toString(), text = "Meal", kcal = kcal.toDouble(), protein = protein.toDouble(), carbs = 0.0, fat = 0.0, planned = planned)
    private fun water(d: LocalDate, ml: Int) = WaterEntry(date = d.toString(), amountMl = ml, ts = ts(d))
    private fun workout(id: Long, d: LocalDate, minutes: Int = 30) = Workout(
        id = id, date = d.toString(), startTs = ts(d), name = "Push", type = "Workout",
        durationMin = minutes, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
    )
    private fun daily(d: LocalDate, sleepMin: Long = 480, steps: Long = 10_000) =
        Daily(date = d.toString(), steps = steps, sleepMin = sleepMin)

    private fun week(offsetFromToday: Long) = thu.plusDays(offsetFromToday)

    @Test
    fun proposePicksTrainingAndProteinWhenGoalsAreOpen() {
        val out = proposeWeeklyFocus(
            today = thu, daily = emptyList(), workouts = emptyList(), food = emptyList(), water = emptyList(),
            targets = targets, waterGoal = 3000, sleepGoal = 480, workoutGoal = 3, stepGoal = 10_000
        )
        assertEquals(listOf(FocusItem(FocusKind.WORKOUTS, 3), FocusItem(FocusKind.PROTEIN_DAYS, 5)), out)
    }

    @Test
    fun proposeSkipsGoalsAlreadyMetAndPlannedFoodDoesNotCount() {
        val days = (-6L..0L).map { week(it) }
        val workouts = listOf(workout(1, week(-2)), workout(2, week(-1)), workout(3, thu))
        // 7 planned meals with high protein must not count as protein days.
        val planned = days.map { food(it, protein = 200, planned = true) }
        val water = days.map { water(it, 3000) }
        val daily = days.map { daily(it, sleepMin = 480, steps = 10_000) }
        val out = proposeWeeklyFocus(
            today = thu, daily = daily, workouts = workouts, food = planned, water = water,
            targets = targets, waterGoal = 3000, sleepGoal = 480, workoutGoal = 3, stepGoal = 10_000
        )
        assertEquals(listOf(FocusItem(FocusKind.PROTEIN_DAYS, 5)), out)
    }

    @Test
    fun proposeReturnsNothingWhenAllGoalsAreMet() {
        val days = (-6L..0L).map { week(it) }
        val out = proposeWeeklyFocus(
            today = thu, daily = days.map { daily(it) }, workouts = listOf(workout(1, week(-2)), workout(2, week(-1)), workout(3, thu)),
            food = days.map { food(it, 150) }, water = days.map { water(it, 3000) },
            targets = targets, waterGoal = 3000, sleepGoal = 480, workoutGoal = 3, stepGoal = 10_000
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun proposeOnlyUsesLastSevenDays() {
        val old = listOf(week(-9), week(-8), week(-7), week(-10))
        val out = proposeWeeklyFocus(
            today = thu, daily = (-6L..0L).map { daily(week(it)) },
            workouts = old.mapIndexed { i, d -> workout((i + 1).toLong(), d) },
            food = emptyList(), water = emptyList(),
            targets = targets.copy(protein = 0), waterGoal = 0, sleepGoal = 480, workoutGoal = 3, stepGoal = 0
        )
        // Old workouts do not satisfy the weekly goal; sleep is met, so only training remains.
        assertEquals(listOf(FocusItem(FocusKind.WORKOUTS, 3)), out)
    }

    @Test
    fun evaluateCountsOnlyTheFocusWeekThroughTheGivenDay() {
        val ws = LocalDate.of(2026, 12, 21) // Monday
        val focus = WeeklyFocus(ws.toString(), listOf(FocusItem(FocusKind.WORKOUTS, 2), FocusItem(FocusKind.PROTEIN_DAYS, 2)))
        val workouts = listOf(
            workout(1, ws.minusDays(1)), // Sunday before the week: ignored
            workout(2, ws), workout(3, ws.plusDays(1)), workout(4, ws.plusDays(2))
        )
        val food = listOf(
            food(ws, 150),
            food(ws.plusDays(1), 100), food(ws.plusDays(1), 50),
            food(ws.plusDays(2), 200, planned = true), // planned: ignored
            food(ws.plusDays(3), 150)
        )
        val out = evaluateWeeklyFocus(
            focus, ws.plusDays(3), emptyList(), workouts, food, emptyList(), targets, 3000, 480, 10_000
        )
        assertEquals(2, out.size)
        assertEquals(FocusResult(FocusItem(FocusKind.WORKOUTS, 2), 3, true), out[0])
        assertEquals(FocusResult(FocusItem(FocusKind.PROTEIN_DAYS, 2), 3, true), out[1])
    }

    @Test
    fun evaluateCapsAtSundayAndHandlesDataOutsideTheWeek() {
        val ws = LocalDate.of(2026, 12, 21)
        val focus = WeeklyFocus(ws.toString(), listOf(FocusItem(FocusKind.WORKOUTS, 3)))
        val workouts = listOf(workout(1, ws), workout(2, ws.plusDays(6)), workout(3, ws.plusDays(7)))
        // Caller asks through the next week: only Monday..Sunday of the focus week count.
        val capped = evaluateWeeklyFocus(focus, ws.plusDays(12), emptyList(), workouts, emptyList(), emptyList(), targets, 0, 480, 0)
        assertEquals(FocusResult(FocusItem(FocusKind.WORKOUTS, 3), 2, false), capped.single())

        val before = evaluateWeeklyFocus(focus, ws.minusDays(1), emptyList(), workouts, emptyList(), emptyList(), targets, 0, 480, 0)
        assertEquals(FocusResult(FocusItem(FocusKind.WORKOUTS, 3), 0, false), before.single())
    }

    @Test
    fun evaluateHandlesWaterSleepAndSteps() {
        val ws = LocalDate.of(2026, 12, 21)
        val focus = WeeklyFocus(
            ws.toString(),
            listOf(
                FocusItem(FocusKind.WATER_DAYS, 2), FocusItem(FocusKind.SLEEP_NIGHTS, 2),
                FocusItem(FocusKind.STEPS_DAYS, 2)
            )
        )
        val water = listOf(
            water(ws, 2000), water(ws, 1000),
            water(ws.plusDays(1), 2999),
            water(ws.plusDays(2), 3000)
        )
        val daily = listOf(
            daily(ws, sleepMin = 480, steps = 10_000),
            daily(ws.plusDays(1), sleepMin = 479, steps = 9999),
            daily(ws.plusDays(2), sleepMin = 600, steps = 12_000)
        )
        val out = evaluateWeeklyFocus(
            focus, ws.plusDays(3), daily, emptyList(), emptyList(), water, targets, 3000, 480, 10_000
        )
        assertEquals(
            listOf(
                FocusResult(FocusItem(FocusKind.WATER_DAYS, 2), 2, true),
                FocusResult(FocusItem(FocusKind.SLEEP_NIGHTS, 2), 2, true),
                FocusResult(FocusItem(FocusKind.STEPS_DAYS, 2), 2, true)
            ),
            out
        )
    }

    @Test
    fun storeRoundTripsCompactJsonAndCapsAtTwoItems() {
        val focus = WeeklyFocus(
            "2026-12-21",
            listOf(FocusItem(FocusKind.WORKOUTS, 3), FocusItem(FocusKind.PROTEIN_DAYS, 5), FocusItem(FocusKind.WATER_DAYS, 5))
        )
        WeeklyFocusStore.saveCurrent(tokens, focus)
        val raw = tokens.str(WeeklyFocusStore.CURRENT).orEmpty()
        assertTrue(raw.startsWith("{"))
        assertFalse(raw.contains("\n"))
        assertEquals(
            WeeklyFocus("2026-12-21", listOf(FocusItem(FocusKind.WORKOUTS, 3), FocusItem(FocusKind.PROTEIN_DAYS, 5))),
            WeeklyFocusStore.loadCurrent(tokens)
        )

        val previous = WeeklyFocus("2026-12-14", listOf(FocusItem(FocusKind.SLEEP_NIGHTS, 4)))
        WeeklyFocusStore.savePrevious(tokens, previous)
        assertEquals(previous, WeeklyFocusStore.loadPrevious(tokens))
    }

    @Test
    fun storeIgnoresBrokenJsonAndUnknownKinds() {
        tokens.put(WeeklyFocusStore.CURRENT, "not json")
        assertNull(WeeklyFocusStore.loadCurrent(tokens))
        tokens.put(WeeklyFocusStore.PREVIOUS, "{\"weekStart\":\"bad\",\"items\":[]}")
        assertNull(WeeklyFocusStore.loadPrevious(tokens))
        tokens.put(
            WeeklyFocusStore.CURRENT,
            "{\"weekStart\":\"2026-12-21\",\"items\":[{\"kind\":\"UNKNOWN\",\"target\":3},{\"kind\":\"WORKOUTS\",\"target\":2},{\"kind\":\"WORKOUTS\",\"target\":4}]}"
        )
        assertEquals(WeeklyFocus("2026-12-21", listOf(FocusItem(FocusKind.WORKOUTS, 2))), WeeklyFocusStore.loadCurrent(tokens))
    }

    @Test
    fun saveForNewWeekArchivesOldFocusAndRolloverMovesIt() {
        val old = WeeklyFocus("2026-12-14", listOf(FocusItem(FocusKind.WORKOUTS, 3)))
        val newer = WeeklyFocus("2026-12-21", listOf(FocusItem(FocusKind.PROTEIN_DAYS, 5)))
        WeeklyFocusStore.saveCurrent(tokens, old)
        WeeklyFocusStore.saveCurrent(tokens, newer)
        assertEquals(newer, WeeklyFocusStore.loadCurrent(tokens))
        assertEquals(old, WeeklyFocusStore.loadPrevious(tokens))

        // New calendar week starts (Monday 2026-12-28): the current focus becomes the previous one.
        val review = WeeklyFocusStore.rollover(tokens, LocalDate.of(2026, 12, 28))
        assertEquals(newer, review)
        assertNull(WeeklyFocusStore.loadCurrent(tokens))
        assertEquals(newer, WeeklyFocusStore.loadPrevious(tokens))

        // Repeated rollover in the same week keeps the previous focus.
        assertEquals(newer, WeeklyFocusStore.rollover(tokens, LocalDate.of(2026, 12, 30)))
        assertTrue(WeekyFocusHelper.sameWeek(newer, review))
    }

    @Test
    fun savingAnOlderWeekDoesNotReplaceANewerOne() {
        val newer = WeeklyFocus("2026-12-21", listOf(FocusItem(FocusKind.WATER_DAYS, 5)))
        val older = WeeklyFocus("2026-12-14", listOf(FocusItem(FocusKind.STEPS_DAYS, 5)))
        WeeklyFocusStore.saveCurrent(tokens, newer)
        WeeklyFocusStore.saveCurrent(tokens, older)
        assertEquals(newer, WeeklyFocusStore.loadCurrent(tokens))
        assertNull(WeeklyFocusStore.loadPrevious(tokens))
    }

    private object WeekyFocusHelper {
        fun sameWeek(a: WeeklyFocus, b: WeeklyFocus?) = b != null && a.weekStart == b.weekStart
    }
}
