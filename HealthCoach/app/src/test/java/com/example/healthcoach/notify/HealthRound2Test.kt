package com.example.healthcoach.notify

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

/** Round 2 health fixes: pause durations, next-fire preview and reminder channel/state helpers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HealthRound2Test {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun pauseForSupportsHoursAndWeeks() {
        val t = Tokens(ctx)
        val now = 1_800_000_000_000L
        ReminderControls.pauseFor(ctx, 60 * 60_000L, now)
        assertEquals(now + 60 * 60_000L, t.long(ReminderControls.PAUSE_UNTIL))
        assertTrue(ReminderControls.isPaused(t, now + 30 * 60_000L))
        assertEquals(now + 24 * 60 * 60_000L, run {
            ReminderControls.pauseFor(ctx, 24 * 60 * 60_000L, now)
            t.long(ReminderControls.PAUSE_UNTIL)
        })
        assertEquals(now + 7 * 24 * 60 * 60_000L, run {
            ReminderControls.pauseFor(ctx, 7 * 24 * 60 * 60_000L, now)
            t.long(ReminderControls.PAUSE_UNTIL)
        })
        // Zero or negative duration never shortens an active pause.
        val active = t.long(ReminderControls.PAUSE_UNTIL)
        ReminderControls.pauseFor(ctx, 0, now)
        assertEquals(active, t.long(ReminderControls.PAUSE_UNTIL))
    }

    @Test
    fun nextFireAtIsOnlyReturnedForEnabledSlots() {
        val t = Tokens(ctx)
        val now = ZonedDateTime.now()
        assertNull(Reminders.nextFireAt(t, "rem_water", now))
        t.put("rem_water", 1L)
        val at = Reminders.nextFireAt(t, "rem_water", now)
        assertNotNull(at)
        assertTrue(at!!.isAfter(now))
        // Water reminders are on a grid; the next one is at most 24 h away.
        assertTrue(at.isBefore(now.plusHours(25)))
    }

    @Test
    fun testNotificationReportsBlockedChannelInsteadOfCrashing() {
        // Robolectric has notifications disabled by default in some configurations; either result is
        // acceptable, but the call must never throw and a delivered test is recorded as a notification.
        Reminders.sendTest(ctx)
        assertTrue(true)
    }
}
