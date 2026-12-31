package com.example.healthcoach.notify

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.ProactiveSuggestion
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.autopilotMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** Hourly proactive notifications: at most one per run, one per suggestion type per day, never when off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ProactiveNotifyTest {
    private lateinit var ctx: Context
    private lateinit var tokens: Tokens
    private val sent = mutableListOf<ProactiveSuggestion>()

    // 16:00 local time (hydration + macro gap window).
    private val afternoon = LocalDateTime.of(2026, 12, 23, 16, 0)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        tokens = Tokens(ctx)
        sent.clear()
        ProactiveNotify.deliver = { _, s -> sent += s }
        ProactiveNotify.permissionCheck = { true }
        ProactiveNotify.now = { afternoon }
    }

    @After
    fun tearDown() {
        ProactiveNotify.resetHooks()
    }

    /** Water goal 3000, no water logged, no food targets -> exactly the "water" suggestion at 16:00. */
    private fun seedWaterOnly() {
        tokens.put("water_goal", 3000L)
        tokens.put("t_kcal", 0L)
    }

    @Test
    fun autopilotDefaultsToSuggestAndCanBeDisabled() {
        assertEquals(1, tokens.autopilotMode())
        tokens.put("autopilot", 0L)
        assertEquals(0, tokens.autopilotMode())
        tokens.put("autopilot", 2L)
        assertEquals(2, tokens.autopilotMode())
        tokens.put("autopilot", 99L)
        assertEquals(2, tokens.autopilotMode())
    }

    @Test
    fun sendsOneSuggestionPerDayTypeAndNoDuplicates() = runBlocking {
        seedWaterOnly()
        val first = ProactiveNotify.run(ctx, afternoon)
        assertNotNull(first)
        assertEquals("water", first!!.id)
        assertEquals(1, sent.size)
        assertEquals(500, sent.single().waterMl)
        // Same suggestion is not sent again today, even though it is still relevant.
        assertNull(ProactiveNotify.run(ctx, afternoon.plusHours(1)))
        assertEquals(1, sent.size)
        assertEquals(setOf("water"), ProactiveNotify.notifiedIds(tokens, afternoon.toLocalDate()))
    }

    @Test
    fun sendsNextNewSuggestionLaterAndResetsOnNewDay() = runBlocking {
        seedWaterOnly()
        tokens.put("t_kcal", 2200L) // adds a long way to the macro target -> gap suggestion too
        val first = ProactiveNotify.run(ctx, afternoon)
        assertEquals("water", first?.id)
        val second = ProactiveNotify.run(ctx, afternoon.plusHours(1))
        assertEquals("gap", second?.id)
        assertEquals(listOf("water", "gap"), sent.map { it.id })
        // Nothing new left today.
        assertNull(ProactiveNotify.run(ctx, afternoon.plusHours(2)))
        // Next day the same suggestion may be sent again.
        val nextDay = afternoon.plusDays(1)
        val again = ProactiveNotify.run(ctx, nextDay)
        assertEquals("water", again?.id)
        assertEquals(setOf("water"), ProactiveNotify.notifiedIds(tokens, nextDay.toLocalDate()))
    }

    @Test
    fun autopilotOffAndMissingPermissionSendNothing() = runBlocking {
        seedWaterOnly()
        tokens.put("autopilot", 0L)
        assertNull(ProactiveNotify.run(ctx, afternoon))
        assertTrue(sent.isEmpty())
        tokens.put("autopilot", 2L)
        ProactiveNotify.permissionCheck = { false }
        assertNull(ProactiveNotify.run(ctx, afternoon))
        assertTrue(sent.isEmpty())
        // Without permission the "notified" marker is not set, so the next allowed run can send it.
        assertTrue(ProactiveNotify.notifiedIds(tokens, afternoon.toLocalDate()).isEmpty())
    }

    @Test
    fun noSuggestionsMeansNoNotification() = runBlocking {
        // Late evening, water goal reached, no food target, Wednesday -> nothing to suggest.
        tokens.put("water_goal", 3000L)
        runBlocking(Dispatchers.IO) {
            com.example.healthcoach.data.Repo.addWater(ctx, 3000, afternoon.toLocalDate().toString())
        }
        assertNull(ProactiveNotify.run(ctx, afternoon.withHour(22)))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun notifiedMarkerOnlyReadsMatchingDay() {
        tokens.put(ProactiveNotify.KEY, "2026-12-23|water,gap")
        assertEquals(setOf("water", "gap"), ProactiveNotify.notifiedIds(tokens, LocalDate.of(2026, 12, 23)))
        assertTrue(ProactiveNotify.notifiedIds(tokens, LocalDate.of(2026, 12, 24)).isEmpty())
        tokens.put(ProactiveNotify.KEY, "garbage")
        assertTrue(ProactiveNotify.notifiedIds(tokens, LocalDate.of(2026, 12, 23)).isEmpty())
    }

    @Test
    fun waterActionRejectsInvalidAmount() = runBlocking {
        val intent = Intent(ctx, ProactiveActionReceiver::class.java)
            .setAction(ProactiveNotify.ACTION_LOG_WATER)
            .putExtra(ProactiveNotify.EXTRA_ML, 0)
        ProactiveActionReceiver().onReceive(ctx, intent)
        val total = runBlocking(Dispatchers.IO) { AppDb.get(ctx).dao().waterTotalNow(afternoon.toLocalDate().toString()) }
        assertEquals(0, total)
    }

    @Test
    fun readinessWarningUsesPlannedRoutinesNotCompletedWorkouts() = runBlocking {
        val day = afternoon.toLocalDate()
        val dao = AppDb.get(ctx).dao()
        dao.restoreDaily(listOf(
            com.example.healthcoach.data.Daily(date = day.toString(), sleepMin = 200),
            com.example.healthcoach.data.Daily(date = day.minusDays(1).toString(), sleepMin = 200),
            com.example.healthcoach.data.Daily(date = day.minusDays(2).toString(), sleepMin = 200)
        ))
        com.example.healthcoach.data.Repo.addWater(ctx, 3000, day.toString())
        tokens.put("water_goal", 3000L)
        tokens.put("t_kcal", 0L)
        dao.upsertWorkouts(listOf(com.example.healthcoach.data.Workout(
            id = 1, date = day.toString(), startTs = 1, name = "Push day", type = "Strength", durationMin = 45,
            distanceKm = 0.0, kcal = 300.0, avgHr = 0.0, description = "", source = "manual"
        )))
        // A completed workout is not a plan: without a planned routine no readiness warning fires.
        val noPlan = ProactiveNotify.buildSuggestions(ctx, afternoon)
        assertTrue(noPlan.none { it.id == "readiness" })

        // A routine planned for today triggers the readiness warning with its name.
        val routineId = dao.addRoutine(com.example.healthcoach.data.Routine(name = "Pull day", createdTs = 1, items = "Row: 60x10"))
        com.example.healthcoach.data.RoutinePlanner.saveSchedule(tokens, mapOf(routineId to setOf(day.dayOfWeek.value)))
        val withPlan = ProactiveNotify.buildSuggestions(ctx, afternoon)
        val readiness = withPlan.firstOrNull { it.id == "readiness" }
        assertNotNull(readiness)
        assertTrue(readiness!!.text.contains("Pull day"))
    }

    @Test
    fun stalledLiftSendsPlateauSuggestionOncePerDay() = runBlocking {
        val day = afternoon.toLocalDate()
        tokens.put("water_goal", 3000L)
        tokens.put("t_kcal", 0L)
        // Water goal reached and no food target: only the stalled lift remains at 10:00.
        runBlocking(Dispatchers.IO) { com.example.healthcoach.data.Repo.addWater(ctx, 3000, day.toString()) }
        val dao = AppDb.get(ctx).dao()
        dao.upsertWorkouts((1..3).map { i ->
            com.example.healthcoach.data.Workout(
                id = i.toLong(), date = day.minusDays((4 - i).toLong() * 3).toString(), startTs = i.toLong(),
                name = "Push day", type = "Strength", durationMin = 45, distanceKm = 0.0, kcal = 250.0,
                avgHr = 0.0, description = "Bench Press: 80x8, 80x8", source = "manual"
            )
        })
        val morning = afternoon.withHour(10)
        val stall = ProactiveNotify.buildSuggestions(ctx, morning).firstOrNull { it.id == "stall" }
        assertNotNull(stall)
        assertTrue(stall!!.text.contains("Bench Press"))
        assertEquals("stall", ProactiveNotify.run(ctx, morning)?.id)
        assertEquals(1, sent.size)
        // The same plateau hint is not sent twice on one day.
        assertNull(ProactiveNotify.run(ctx, morning.plusHours(1)))
        assertEquals(setOf("stall"), ProactiveNotify.notifiedIds(tokens, day))
    }

    @Test
    fun notificationIdsAreStableAndDistinct() {
        val ids = listOf("readiness", "water", "gap", "sleep", "weekly", "stall").map { ProactiveNotify.notificationId(it) }
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(ProactiveNotify.notificationId("water"), ProactiveNotify.notificationId("water"))
    }
}
