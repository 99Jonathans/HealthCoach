package com.example.healthcoach.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalTime

/** Bedtime reminder: default 22:30, custom time, notifications, pause gate and alarm rescheduling. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SleepReminderTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private lateinit var t: Tokens

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ctx = app
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        t = Tokens(ctx)
    }

    private fun minuteDiff(a: Int, b: Int): Int {
        val d = Math.floorMod(a - b, 1440)
        return minOf(d, 1440 - d)
    }

    @Test
    fun defaultTimeIs2230AndCustomTimeIsUsed() {
        val standard = Reminders.nextDelay(t, "rem_sleep")
        val landed = LocalTime.now().plusNanos(standard * 1_000_000L).let { it.hour * 60 + it.minute }
        assertTrue("landed=$landed", minuteDiff(landed, 1350) <= 1)
        assertTrue("delay=$standard", standard > 0 && standard <= 24 * 3600_000L)

        t.put("rem_st", 1260L) // 21:00
        val custom = Reminders.nextDelay(t, "rem_sleep")
        val landedCustom = LocalTime.now().plusNanos(custom * 1_000_000L).let { it.hour * 60 + it.minute }
        assertTrue("landed=$landedCustom", minuteDiff(landedCustom, 1260) <= 1)
    }

    @Test
    fun slotIsEnabledOnlyByItsOwnSwitch() {
        assertFalse(Reminders.isEnabled(t, "rem_sleep"))
        t.put("rem_sleep", 1L)
        assertTrue(Reminders.isEnabled(t, "rem_sleep"))
        // Other reminder switches do not turn the sleep reminder on.
        t.put("rem_sleep", 0L)
        t.put("rem_workout", 1L); t.put("rem_evening", 1L); t.put("rem_water", 1L); t.put("rem_planned", 1L); t.put("rem_meals", 1L)
        assertFalse(Reminders.isEnabled(t, "rem_sleep"))
        assertTrue("rem_sleep" in Reminders.SLOTS)
    }

    @Test
    fun notificationIdAndGateKindAreStable() {
        assertEquals(81, Reminders.notificationId("sleep", "rem_sleep"))
        assertTrue(ReminderControls.isReminderKind("sleep"))
        assertTrue(ReminderControls.allow(t, "sleep", java.time.ZonedDateTime.now().withHour(12)))
    }

    @Test
    fun firePostsSleepNotificationWithTitleAndText() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        t.put("rem_sleep", 1L)
        Reminders.fire(ctx, "sleep", "rem_sleep")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(nm).allNotifications
        val n = posted.firstOrNull { it.extras.getString(Notification.EXTRA_TITLE) == ctx.getString(R.string.notify_sleep_title) }
        assertTrue("no sleep notification in ${posted.size} notifications", n != null)
        assertEquals(ctx.getString(R.string.notify_sleep_text), n!!.extras.getString(Notification.EXTRA_TEXT))
        // The next bedtime alarm is armed after firing.
        assertTrue(Reminders.isArmed(ctx, "rem_sleep"))
        assertEquals(1, ReminderControls.sentToday(t))
    }

    @Test
    fun fireDoesNothingWhenDisabled() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Reminders.fire(ctx, "sleep", "rem_sleep")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        assertFalse(Reminders.isArmed(ctx, "rem_sleep"))
    }

    @Test
    fun pauseBlocksSleepNotificationButKeepsAlarmChain() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        t.put("rem_sleep", 1L)
        ReminderControls.pauseUntilTomorrow(ctx)
        Reminders.fire(ctx, "sleep", "rem_sleep")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        assertTrue(Reminders.isArmed(ctx, "rem_sleep"))
        assertEquals(0, ReminderControls.sentToday(t))
    }

    @Test
    fun rescheduleArmsAndDisarmsSleepSlot() {
        t.put("rem_sleep", 1L)
        Reminders.reschedule(ctx)
        assertTrue(Reminders.isArmed(ctx, "rem_sleep"))
        t.put("rem_sleep", 0L)
        Reminders.reschedule(ctx)
        assertFalse(Reminders.isArmed(ctx, "rem_sleep"))
    }
}
