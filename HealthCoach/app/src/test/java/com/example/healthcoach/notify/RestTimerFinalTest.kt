package com.example.healthcoach.notify

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A rest timer that expired while the app process was dead must not leave a stale notification or state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RestTimerFinalTest {
    private lateinit var ctx: Context
    private fun prefs() = ctx.getSharedPreferences("rest_timer_state", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        RestTimer.skip(ctx)
        prefs().edit().clear().commit()
    }

    @After
    fun tearDown() {
        RestTimer.skip(ctx)
        prefs().edit().clear().commit()
    }

    @Test
    fun expiredRunningTimerIsClearedOnRestore() {
        prefs().edit()
            .putInt("total", 90)
            .putInt("remaining", 30)
            .putBoolean("running", true)
            .putLong("endAt", System.currentTimeMillis() - 5_000L)
            .commit()
        RestTimer.restore(ctx)
        assertNull(RestTimer.state.value)
        assertTrue(prefs().all.isEmpty())
    }

    @Test
    fun pausedTimerIsRestoredWithoutRunning() {
        prefs().edit()
            .putInt("total", 90)
            .putInt("remaining", 45)
            .putBoolean("running", false)
            .commit()
        RestTimer.restore(ctx)
        val s = RestTimer.state.value
        assertEquals(90, s?.totalSec)
        assertEquals(45, s?.remainingSec)
        assertEquals(false, s?.running)
    }

    @Test
    fun emptyOrZeroPausedStateIsDropped() {
        prefs().edit().putInt("total", 60).putInt("remaining", 0).putBoolean("running", false).commit()
        RestTimer.restore(ctx)
        assertNull(RestTimer.state.value)
        assertTrue(prefs().all.isEmpty())
    }
}
