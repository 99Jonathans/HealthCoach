package com.example.healthcoach.notify

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ReminderControlsTest {
    private lateinit var ctx: Context
    private lateinit var t: Tokens

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        t = Tokens(ctx)
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): ZonedDateTime =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.systemDefault())

    @Test
    fun defaultsAreQuietOffWindowAndCapEight() {
        assertFalse(ReminderControls.isPaused(t, at(2026, 12, 24, 12).toInstant().toEpochMilli()))
        assertFalse(ReminderControls.quietEnabled(t))
        assertEquals(1320, ReminderControls.quietStart(t))
        assertEquals(420, ReminderControls.quietEnd(t))
        assertEquals(8, ReminderControls.dailyCap(t))
        assertEquals(0, ReminderControls.sentToday(t, at(2026, 12, 24, 12)))
        assertTrue(ReminderControls.allow(t, "meal", at(2026, 12, 24, 23)))
    }

    @Test
    fun pauseUntilTomorrowEndsAtLocalMidnightAndResumeClearsIt() {
        val zone = ZoneId.systemDefault()
        val now = at(2026, 12, 24, 15, 30)
        val midnight = ZonedDateTime.of(2026, 12, 25, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        ReminderControls.pauseUntilTomorrow(ctx, now.toInstant().toEpochMilli())
        assertEquals(midnight, t.long(ReminderControls.PAUSE_UNTIL))
        assertTrue(ReminderControls.isPaused(t, now.toInstant().toEpochMilli()))
        assertTrue(ReminderControls.isPaused(t, midnight - 1))
        assertFalse(ReminderControls.isPaused(t, midnight))
        assertFalse(ReminderControls.allow(t, "meal", at(2026, 12, 24, 23, 59)))
        assertTrue(ReminderControls.allow(t, "meal", at(2026, 12, 25, 0, 1)))
        ReminderControls.resumeNow(ctx)
        assertEquals(0L, t.long(ReminderControls.PAUSE_UNTIL))
        assertFalse(ReminderControls.isPaused(t, now.toInstant().toEpochMilli()))
        assertTrue(ReminderControls.allow(t, "meal", at(2026, 12, 24, 23, 59)))
    }

    @Test
    fun quietHoursHandleSameDayAndMidnightCrossing() {
        assertTrue(ReminderControls.inQuietHours(23 * 60, 1320, 420))
        assertTrue(ReminderControls.inQuietHours(0, 1320, 420))
        assertTrue(ReminderControls.inQuietHours(419, 1320, 420))
        assertFalse(ReminderControls.inQuietHours(420, 1320, 420))
        assertFalse(ReminderControls.inQuietHours(12 * 60, 1320, 420))
        assertFalse(ReminderControls.inQuietHours(1319, 1320, 420))
        assertTrue(ReminderControls.inQuietHours(1320, 1320, 420))
        assertTrue(ReminderControls.inQuietHours(13 * 60, 780, 840))
        assertFalse(ReminderControls.inQuietHours(840, 780, 840))
        assertFalse(ReminderControls.inQuietHours(600, 600, 600))
        // Values outside the day are clamped into range (23:59 until 00:00; the end minute is exclusive).
        assertFalse(ReminderControls.inQuietHours(0, 2000, -10))
        assertTrue(ReminderControls.inQuietHours(1439, 2000, -10))
        ReminderControls.setQuietWindow(t, 2000, -5)
        assertEquals(1439, ReminderControls.quietStart(t))
        assertEquals(0, ReminderControls.quietEnd(t))
    }

    @Test
    fun quietHoursBlockOnlyWhenEnabled() {
        ReminderControls.setQuietWindow(t, 1320, 420)
        assertTrue(ReminderControls.allow(t, "water", at(2026, 12, 24, 23, 30)))
        ReminderControls.setQuietEnabled(t, true)
        assertTrue(ReminderControls.quietEnabled(t))
        assertFalse(ReminderControls.allow(t, "water", at(2026, 12, 24, 23, 30)))
        assertFalse(ReminderControls.allow(t, "evening", at(2026, 12, 25, 6, 59)))
        assertTrue(ReminderControls.allow(t, "meal", at(2026, 12, 25, 7, 0)))
        assertTrue(ReminderControls.allow(t, "meal", at(2026, 12, 25, 12, 0)))
        ReminderControls.setQuietEnabled(ctx, false)
        assertTrue(ReminderControls.allow(t, "water", at(2026, 12, 24, 23, 30)))
    }

    @Test
    fun dailyCapCountsPerDayAndResetsOnNewDay() {
        ReminderControls.setDailyCap(t, 2)
        val day1 = at(2026, 12, 24, 10)
        assertTrue(ReminderControls.allow(t, "meal", day1))
        ReminderControls.record(t, day1)
        assertEquals(1, ReminderControls.sentToday(t, day1))
        assertTrue(ReminderControls.allow(t, "water", day1))
        ReminderControls.record(t, day1)
        assertEquals(2, ReminderControls.sentToday(t, day1))
        assertEquals("2026-12-24", t.str(ReminderControls.SENT_DATE))
        assertFalse(ReminderControls.allow(t, "evening", day1))
        assertFalse(ReminderControls.allow(t, "planned", day1))
        // A new day starts with a fresh counter.
        val day2 = at(2026, 12, 25, 10)
        assertTrue(ReminderControls.allow(t, "meal", day2))
        ReminderControls.record(t, day2)
        assertEquals(1, ReminderControls.sentToday(t, day2))
        assertEquals("2026-12-25", t.str(ReminderControls.SENT_DATE))
        assertEquals(1, t.long(ReminderControls.SENT_COUNT).toInt())
    }

    @Test
    fun dailyCapZeroTurnsCapOffAndInvalidValuesClamp() {
        ReminderControls.setDailyCap(t, 0)
        assertEquals(0, ReminderControls.dailyCap(t))
        val day = at(2026, 12, 24, 10)
        repeat(30) { ReminderControls.record(t, day) }
        assertEquals(30, ReminderControls.sentToday(t, day))
        assertTrue(ReminderControls.allow(t, "water", day))

        ReminderControls.setDailyCap(t, 1)
        assertEquals(2, ReminderControls.dailyCap(t))
        ReminderControls.setDailyCap(t, 99)
        assertEquals(20, ReminderControls.dailyCap(t))
        ReminderControls.setDailyCap(t, 6)
        assertEquals(6, ReminderControls.dailyCap(t))
        t.put(ReminderControls.DAILY_CAP, 1L)
        assertEquals(8, ReminderControls.dailyCap(t))
        t.put(ReminderControls.DAILY_CAP, 21L)
        assertEquals(8, ReminderControls.dailyCap(t))
    }

    @Test
    fun nonReminderKindsBypassPauseQuietAndCap() {
        ReminderControls.setQuietEnabled(t, true)
        ReminderControls.setQuietWindow(t, 0, 1439)
        ReminderControls.pauseUntilTomorrow(ctx)
        ReminderControls.setDailyCap(t, 2)
        val day = at(2026, 12, 24, 10)
        repeat(5) { ReminderControls.record(t, day) }
        assertFalse(ReminderControls.allow(t, "meal", day))
        assertFalse(ReminderControls.allow(t, "workout", day))
        assertTrue(ReminderControls.allow(t, "fast", day))
        assertTrue(ReminderControls.allow(t, "rest", day))
        assertTrue(ReminderControls.allow(t, "fasting_goal", day))
    }

    @Test
    fun pausedReminderStillSchedulesNextAlarmAndRecordsNothing() = runBlocking {
        t.put("rem_meals", 1L)
        ReminderControls.pauseUntilTomorrow(ctx)
        Reminders.fire(ctx, "meal", "rem_m1")
        assertTrue(Reminders.isArmed(ctx, "rem_m1"))
        assertEquals(0, ReminderControls.sentToday(t))
    }
}
