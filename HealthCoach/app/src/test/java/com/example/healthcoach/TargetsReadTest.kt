package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.DEFAULT_FAST_GOAL_MIN
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.fastGoalMinutes
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Shared settings readers: defaults, clamping and parity between UI, coach and notifications. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TargetsReadTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun targetsAndFastGoalUseOneSetOfDefaultsAndRanges() {
        val t = Tokens(ctx)
        val d = t.readTargets()
        assertEquals(0, d.kcal)
        assertEquals(30, d.fiber)
        assertEquals(50, d.sugar)
        assertEquals(2300, d.sodium)
        t.put("t_kcal", 2400L)
        t.put("t_protein", 160L)
        t.put("t_carbs", 280L)
        t.put("t_fat", 80L)
        t.put("t_fiber", 0L)
        t.put("t_sugar", 999L)
        t.put("t_sodium", 100L)
        val r = t.readTargets()
        assertEquals(2400, r.kcal)
        assertEquals(160, r.protein)
        assertEquals(280, r.carbs)
        assertEquals(80, r.fat)
        assertEquals(30, r.fiber)
        assertEquals(50, r.sugar)
        assertEquals(2300, r.sodium)
        t.put("t_fiber", 25L)
        t.put("t_sugar", 40L)
        t.put("t_sodium", 2000L)
        assertEquals(25, t.readTargets().fiber)
        assertEquals(40, t.readTargets().sugar)
        assertEquals(2000, t.readTargets().sodium)

        assertEquals(DEFAULT_FAST_GOAL_MIN, fastGoalMinutes(ctx))
        t.put("fast_goal", 1080L)
        assertEquals(1080, fastGoalMinutes(ctx))
        t.put("fast_goal", 9999L)
        assertEquals(DEFAULT_FAST_GOAL_MIN, fastGoalMinutes(ctx))
    }
}
