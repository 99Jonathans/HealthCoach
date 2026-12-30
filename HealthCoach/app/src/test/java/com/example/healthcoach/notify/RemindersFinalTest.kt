package com.example.healthcoach.notify

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/** Reminder previews use the passed clock value instead of the real wall clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RemindersFinalTest {
    private lateinit var ctx: Context
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = ZonedDateTime.of(2026, 12, 29, 10, 0, 0, 0, zone)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun nextFireAtUsesPassedNowForFixedTimeSlot() {
        val t = Tokens(ctx)
        t.put("rem_meals", 1L)
        t.put("rem_m1", 720L) // 12:00
        val at = Reminders.nextFireAt(t, "rem_m1", now)
        assertNotNull(at)
        assertEquals(ZonedDateTime.of(2026, 12, 29, 12, 0, 0, 0, zone), at)
        // Past the time -> tomorrow at the same clock time.
        val evening = ZonedDateTime.of(2026, 12, 29, 13, 0, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2026, 12, 30, 12, 0, 0, 0, zone), Reminders.nextFireAt(t, "rem_m1", evening))
    }

    @Test
    fun waterGridPreviewFollowsPassedNow() {
        val t = Tokens(ctx)
        t.put("rem_water", 1L)
        t.put("rem_ws", 540L) // 09:00
        t.put("rem_we", 1260L) // 21:00
        t.put("rem_wi", 2L) // every 2 hours
        val at = Reminders.nextFireAt(t, "rem_water", now)
        // Grid times are 09, 11, 13, ...; after 10:00 the next is 11:00.
        assertEquals(ZonedDateTime.of(2026, 12, 29, 11, 0, 0, 0, zone), at)
    }

    @Test
    fun skippedDayUsesPassedClockForTomorrow() {
        val t = Tokens(ctx)
        t.put("rem_meals", 1L)
        t.put("rem_m1", 720L)
        t.put("rem_skip_rem_m1", "2026-12-29")
        val at = Reminders.nextFireAt(t, "rem_m1", now)
        assertEquals(ZonedDateTime.of(2026, 12, 30, 12, 0, 0, 0, zone), at)
        // On the next day the skip no longer applies.
        val nextDay = ZonedDateTime.of(2026, 12, 30, 10, 0, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2026, 12, 30, 12, 0, 0, 0, zone), Reminders.nextFireAt(t, "rem_m1", nextDay))
    }
}
