package com.example.healthcoach

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.notify.Reminders
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks that an enabled reminder is really registered with Android's AlarmManager (visible in
 * `dumpsys alarm`), not only stored in Tokens. After a reboot the same reschedule path runs from
 * BootReceiver; the emulator boot check verifies that WorkManager jobs and the app process survive it.
 */
@RunWith(AndroidJUnit4::class)
class ReminderAlarmInstrumentedTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Tokens(ctx).clear()
        Tokens(ctx).put("onboarded", 1L)
        Tokens(ctx).put("rem_water", 1L)
        Tokens(ctx).put("rem_ws", 540L)
        Tokens(ctx).put("rem_we", 1320L)
        Tokens(ctx).put("rem_wi", 2L)
    }

    @After
    fun tearDown() {
        // Disable all reminders, cancel their alarms and remove the health worker again.
        Tokens(ctx).clear()
        Reminders.reschedule(ctx)
    }

    private fun shell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    @Test
    fun waterReminderIsRegisteredWithAlarmManager() {
        Reminders.reschedule(ctx)
        assertTrue(Reminders.isArmed(ctx, "rem_water"))
        val dump = shell("dumpsys alarm")
        assertTrue("No alarm for the app in dumpsys alarm", dump.contains(ctx.packageName))
        assertTrue("Reminder alarm action missing in dumpsys alarm", dump.contains(Reminders.ACTION_ALARM))
        // A second reschedule must leave the slot armed and still registered with AlarmManager.
        Reminders.reschedule(ctx)
        assertTrue(Reminders.isArmed(ctx, "rem_water"))
        assertTrue(shell("dumpsys alarm").contains(Reminders.ACTION_ALARM))
    }
}
