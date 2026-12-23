package com.example.healthcoach.sync

import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Test

/** Partial Health Connect syncs must never overwrite stored daily values with zeros. */
class HealthSyncMergeTest {
    @Test
    fun newDayUsesPatchValues() {
        val d = mergeDaily(
            null,
            DayPatch(
                "2026-12-20", kcalBurned = 2100.0, avgHr = 62, minHr = 48, maxHr = 120, steps = 5000,
                sleep = SleepPatch(asleep = 420, deep = 90, rem = 100, light = 220, awake = 10),
                vitals = VitalsPatch(hrv = 55.0, spo2 = 97.0, resp = 14.0, rhr = 56)
            )
        )
        assertEquals("2026-12-20", d.date)
        assertEquals(5000L, d.steps)
        assertEquals(2100.0, d.kcalBurned, 0.001)
        assertEquals(420L, d.sleepMin)
        assertEquals(90L, d.deepMin)
        assertEquals(55.0, d.hrvMs, 0.001)
        assertEquals(56L, d.restingHr)
    }

    @Test
    fun failedSourcesKeepStoredValues() {
        val old = Daily(
            "2026-12-20", steps = 8000, kcalBurned = 2300.0, avgHr = 70, minHr = 50, maxHr = 130,
            sleepMin = 450, deepMin = 80, remMin = 90, lightMin = 270, awakeMin = 10,
            hrvMs = 60.0, spo2 = 98.0, respRate = 15.0, restingHr = 58
        )
        // All sources failed / were not read: every stored value must survive.
        val d = mergeDaily(old, DayPatch("2026-12-20"))
        assertEquals(old, d)
    }

    @Test
    fun successfulZeroOverwritesOldValue() {
        val old = Daily("2026-12-20", steps = 8000, sleepMin = 450, hrvMs = 60.0)
        val d = mergeDaily(
            old,
            DayPatch(
                "2026-12-20", steps = 0, sleep = SleepPatch(0, 0, 0, 0, 0),
                vitals = VitalsPatch(hrv = 0.0)
            )
        )
        assertEquals(0L, d.steps)
        assertEquals(0L, d.sleepMin)
        assertEquals(0.0, d.hrvMs, 0.001)
    }

    @Test
    fun staleHealthConnectWorkoutsAreRemovedButManualOnesStay() {
        fun w(id: Long, date: String, source: String) = Workout(
            id = id, date = date, startTs = id * 1000, name = "Run", type = "Run", durationMin = 30,
            distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = source
        )
        val existing = listOf(
            w(-1L, "2026-12-22", "health_connect"), // still in Health Connect
            w(-2L, "2026-12-22", "health_connect"), // deleted in Health Connect -> stale
            w(-3L, "2026-12-01", "health_connect"), // older than the sync range -> untouched
            w(42L, "2026-12-22", "manual"),          // manual row -> never removed
            w(43L, "2026-12-22", "csv")              // imported row -> never removed
        )
        val stale = staleHealthConnectWorkoutIds(existing, setOf(-1L), "2026-12-22")
        assertEquals(listOf(-2L), stale)
    }

    @Test
    fun partialVitalsOnlyReplaceReadMetrics() {
        val old = Daily("2026-12-20", hrvMs = 60.0, spo2 = 98.0, restingHr = 58)
        val d = mergeDaily(old, DayPatch("2026-12-20", vitals = VitalsPatch(hrv = 52.0, rhr = 55L)))
        assertEquals(52.0, d.hrvMs, 0.001)
        assertEquals(98.0, d.spo2, 0.001)
        assertEquals(55L, d.restingHr)
    }
}
