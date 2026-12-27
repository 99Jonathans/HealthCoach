package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
class MinimumDayTest {
    private lateinit var tokens: Tokens
    private val day = LocalDate.of(2026, 12, 24)

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        tokens = Tokens(ctx)
    }

    private fun ts(d: LocalDate) = d.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun food(d: LocalDate, planned: Boolean = false) =
        Food(date = d.toString(), text = "Meal", kcal = 400.0, protein = 25.0, carbs = 40.0, fat = 10.0, planned = planned)
    private fun water(d: LocalDate, ml: Int) = WaterEntry(date = d.toString(), amountMl = ml, ts = ts(d))
    private fun workout(d: LocalDate, minutes: Int) = Workout(
        id = 1L, date = d.toString(), startTs = ts(d), name = "Walk", type = "Workout",
        durationMin = minutes, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
    )
    private fun daily(d: LocalDate, sleepMin: Long, steps: Long) = Daily(date = d.toString(), steps = steps, sleepMin = sleepMin)

    @Test
    fun storeDefaultsToThreeActionsAndCanBeTurnedOff() {
        assertEquals(listOf(MinAction.MEAL, MinAction.WATER_HALF, MinAction.MOVE_10), MinimumDayStore.load(tokens).toList())

        MinimumDayStore.save(tokens, emptySet())
        assertTrue(MinimumDayStore.load(tokens).isEmpty())

        MinimumDayStore.save(tokens, setOf(MinAction.SLEEP_6, MinAction.MEAL))
        assertEquals(listOf(MinAction.MEAL, MinAction.SLEEP_6), MinimumDayStore.load(tokens).toList())
    }

    @Test
    fun storeDropsUnknownNames() {
        tokens.put(MinimumDayStore.KEY, "MEAL,UNKNOWN,WATER_HALF")
        assertEquals(listOf(MinAction.MEAL, MinAction.WATER_HALF), MinimumDayStore.load(tokens).toList())
        tokens.put(MinimumDayStore.KEY, "NOT_AN_ACTION")
        assertTrue(MinimumDayStore.load(tokens).isEmpty())
    }

    @Test
    fun evaluateChecksAllFourActionsAndBoundaries() {
        val all = MinAction.values().toSet()
        val enough = evaluateMinimumDay(
            day, all, listOf(food(day)), listOf(water(day, 1000), water(day, 500)), 3000,
            listOf(workout(day, 5), workout(day, 5)), listOf(daily(day, sleepMin = 360, steps = 100))
        )
        assertEquals(listOf(MinAction.MEAL, MinAction.WATER_HALF, MinAction.MOVE_10, MinAction.SLEEP_6), enough.map { it.action })
        assertTrue(enough.all { it.done })

        // Just below each boundary; other days must not leak in.
        val other = day.minusDays(1)
        val tooLittle = evaluateMinimumDay(
            day, all, listOf(food(other)), listOf(water(day, 1499), water(other, 3000)), 3000,
            listOf(workout(day, 9)), listOf(daily(day, sleepMin = 359, steps = 2999))
        )
        assertFalse(tooLittle.first { it.action == MinAction.MEAL }.done)
        assertFalse(tooLittle.first { it.action == MinAction.WATER_HALF }.done)
        assertFalse(tooLittle.first { it.action == MinAction.MOVE_10 }.done)
        assertFalse(tooLittle.first { it.action == MinAction.SLEEP_6 }.done)
    }

    @Test
    fun moveSupportsStepsOnlyAndSleepCapsAtTwelveHours() {
        val actions = setOf(MinAction.MOVE_10, MinAction.SLEEP_6)
        val out = evaluateMinimumDay(
            day, actions, emptyList(), emptyList(), 3000, emptyList(),
            listOf(daily(day, sleepMin = 900, steps = 3000))
        )
        assertTrue(out.first { it.action == MinAction.MOVE_10 }.done)
        assertTrue(out.first { it.action == MinAction.SLEEP_6 }.done)

        val low = evaluateMinimumDay(
            day, actions, emptyList(), emptyList(), 3000, emptyList(),
            listOf(daily(day, sleepMin = 359, steps = 2999))
        )
        assertFalse(low.first { it.action == MinAction.MOVE_10 }.done)
        assertFalse(low.first { it.action == MinAction.SLEEP_6 }.done)
    }

    @Test
    fun plannedFoodDoesNotCountAndEmptyActionsProduceNothing() {
        val actions = setOf(MinAction.MEAL)
        assertFalse(isKeptMinimumDay(day, actions, listOf(food(day, planned = true)), emptyList(), 3000, emptyList(), emptyList()))
        assertTrue(isKeptMinimumDay(day, actions, listOf(food(day)), emptyList(), 3000, emptyList(), emptyList()))
        assertTrue(evaluateMinimumDay(day, emptySet(), listOf(food(day)), emptyList(), 3000, emptyList(), emptyList()).isEmpty())
        assertFalse(isKeptMinimumDay(day, emptySet(), listOf(food(day)), emptyList(), 3000, emptyList(), emptyList()))
    }

    @Test
    fun keptDaysCountsOnlyCompleteDaysInTheRequestedWindow() {
        val actions = setOf(MinAction.MEAL, MinAction.WATER_HALF)
        val food = listOf(food(day), food(day.minusDays(2)), food(day.minusDays(1), planned = true))
        val water = listOf(water(day, 1500), water(day.minusDays(2), 1500), water(day.minusDays(1), 1500))
        // Today kept, day-2 kept, yesterday only planned food -> not kept.
        assertEquals(2, keptMinimumDays(day, 7, actions, food, water, 3000, emptyList(), emptyList()))
        assertEquals(1, keptMinimumDays(day, 2, actions, food, water, 3000, emptyList(), emptyList()))
        assertEquals(0, keptMinimumDays(day, 7, emptySet(), food, water, 3000, emptyList(), emptyList()))
        assertEquals(0, keptMinimumDays(day, 0, actions, food, water, 3000, emptyList(), emptyList()))
    }
}
