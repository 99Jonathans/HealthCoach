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
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RemindersTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun waterWindowNormalAndAcrossMidnight() {
        assertTrue(Reminders.inWaterWindow(540, 540, 1260))
        assertTrue(Reminders.inWaterWindow(900, 540, 1260))
        assertTrue(Reminders.inWaterWindow(1260, 540, 1260))
        assertFalse(Reminders.inWaterWindow(539, 540, 1260))
        assertFalse(Reminders.inWaterWindow(1261, 540, 1260))
        // Window from 22:00 to 02:00 wraps around midnight.
        assertTrue(Reminders.inWaterWindow(1320, 1320, 120))
        assertTrue(Reminders.inWaterWindow(1439, 1320, 120))
        assertTrue(Reminders.inWaterWindow(0, 1320, 120))
        assertTrue(Reminders.inWaterWindow(120, 1320, 120))
        assertFalse(Reminders.inWaterWindow(600, 1320, 120))
        assertFalse(Reminders.inWaterWindow(1319, 1320, 120))
    }

    @Test
    fun weekdayBitsMondayFirst() {
        assertEquals(1, Reminders.weekdayBit(1))
        assertEquals(2, Reminders.weekdayBit(2))
        assertEquals(4, Reminders.weekdayBit(3))
        assertEquals(8, Reminders.weekdayBit(4))
        assertEquals(16, Reminders.weekdayBit(5))
        assertEquals(32, Reminders.weekdayBit(6))
        assertEquals(64, Reminders.weekdayBit(7))
        // Default Mon-Fri mask is 31.
        assertEquals(31L, (1..5).fold(0L) { acc, d -> acc or Reminders.weekdayBit(d).toLong() })
    }

    @Test
    fun delayToIsAlwaysInTheNearFuture() {
        val nowMin = LocalTime.now().let { it.hour * 60 + it.minute }
        val target = (nowMin + 5) % 1440
        val d = Reminders.delayTo(target)
        assertTrue("delay=$d", d in 240_000L..330_000L)
        // The delay points to the target minute (allow one minute of boundary tolerance).
        val landed = LocalTime.now().plusNanos(d * 1_000_000L).let { it.hour * 60 + it.minute }
        assertTrue("landed=$landed target=$target", Math.floorMod(landed - target, 1440) <= 1 || Math.floorMod(target - landed, 1440) <= 1)
        // A minute far in the past schedules for tomorrow (positive, <= 24 h).
        val past = (nowMin + 1440 - 60) % 1440
        val d2 = Reminders.delayTo(past)
        assertTrue("delay=$d2", d2 in 60_000L..(24 * 3600_000L))
    }

    @Test
    fun nextWaterDelayStaysInsideInterval() {
        val t = Tokens(ctx)
        t.put("rem_ws", 540L); t.put("rem_we", 1260L); t.put("rem_wi", 2L)
        val d = Reminders.nextWaterDelay(t)
        assertTrue("delay=$d", d > 0 && d <= 24 * 3600_000L)
        // Inside the window the next reminder is at most one interval away.
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        if (now in 540..1260) assertTrue("delay=$d", d <= 120 * 60_000L + 2_000L)

        t.put("rem_ws", 1320L); t.put("rem_we", 120L); t.put("rem_wi", 1L)
        val wrap = Reminders.nextWaterDelay(t)
        assertTrue("delay=$wrap", wrap > 0 && wrap <= 24 * 3600_000L)
        if (now >= 1320 || now <= 120) assertTrue("delay=$wrap", wrap <= 60 * 60_000L + 2_000L)
        // Before the evening window starts, the reminder waits for the window start.
        if (now in 121 until 1320) {
            val expected = (1320 - now) * 60_000L - LocalTime.now().second * 1000L
            assertTrue("delay=$wrap expected~$expected", Math.abs(wrap - expected) <= 120_000L)
        }
    }

    @Test
    fun tokensHasFindsStoredLongSetting() {
        val t = Tokens(ctx)
        assertFalse(t.has("rem_wd"))
        t.put("rem_wd", 94L)
        assertTrue(t.has("rem_wd"))
        assertEquals(94L, t.long("rem_wd"))
    }

    @Test
    fun tomorrowDelayPointsToTomorrowAtTargetMinute() {
        val target = 600
        val d = Reminders.tomorrowDelay(target)
        // Always in the future and less than 48 h away (tomorrow at the target minute).
        assertTrue("delay=$d", d in 60_000L..(48 * 3600_000L))
        val landed = LocalTime.now().plusNanos(d * 1_000_000L).let { it.hour * 60 + it.minute }
        assertTrue("landed=$landed", landed == target || Math.floorMod(landed - target, 1440) <= 1 || Math.floorMod(target - landed, 1440) <= 1)
    }

    @Test
    fun notificationIdsAreStablePerKind() {
        assertEquals(77, Reminders.notificationId("water", "rem_water"))
        assertEquals(78, Reminders.notificationId("evening", "rem_evening"))
        assertEquals(79, Reminders.notificationId("planned", "rem_planned"))
        assertEquals(80, Reminders.notificationId("workout", "rem_workout"))
        assertEquals("rem_m1".hashCode(), Reminders.notificationId("meal", "rem_m1"))
        assertEquals("rem_m2".hashCode(), Reminders.notificationId("meal", "rem_m2"))
    }

    @Test
    fun ensureArmedReArmsMissingAlarmOnlyForEnabledSlots() {
        val t = Tokens(ctx)
        t.put("rem_water", 1L)
        assertFalse(Reminders.isArmed(ctx, "rem_water"))
        assertEquals(1, Reminders.ensureArmed(ctx))
        assertTrue(Reminders.isArmed(ctx, "rem_water"))
        assertEquals(0, Reminders.ensureArmed(ctx))
        // Disabled slots stay untouched.
        assertFalse(Reminders.isArmed(ctx, "rem_planned"))
        assertEquals(0, Reminders.ensureArmed(ctx))
    }

    @Test
    fun fireSchedulesNextAlarmEvenWhenNoNotificationIsShown() = runBlocking {
        val t = Tokens(ctx)
        t.put("rem_planned", 1L)
        // No planned food and no notification permission: no notification is shown...
        Reminders.fire(ctx, "planned", "rem_planned")
        // ...but the next alarm is armed, so the reminder chain never dies.
        assertTrue(Reminders.isArmed(ctx, "rem_planned"))
    }

    @Test
    fun fireDoesNothingForDisabledSlot() = runBlocking {
        Reminders.fire(ctx, "water", "rem_water")
        assertFalse(Reminders.isArmed(ctx, "rem_water"))
    }

    @Test
    fun intOrFallsBackForMissingOrZero() {
        val t = Tokens(ctx)
        assertEquals(1020, t.intOr("rem_pt", 1020))
        t.put("rem_pt", 0L)
        assertEquals(1020, t.intOr("rem_pt", 1020))
        t.put("rem_pt", 600L)
        assertEquals(600, t.intOr("rem_pt", 1020))
    }
}
