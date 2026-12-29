package com.example.healthcoach.sync

import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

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
    fun sleepKeepsOnlyTheOriginWithMostSleepPerNight() {
        val zone = ZoneId.of("UTC")
        fun ms(date: String, hour: Int, min: Int = 0) =
            LocalDate.parse(date).atTime(hour, min).atZone(zone).toInstant().toEpochMilli()
        val samples = listOf(
            SleepSample("watch", ms("2026-12-22", 7), 420, 90, 100, 220, 10),
            SleepSample("phone", ms("2026-12-22", 7, 30), 380, 0, 0, 0, 20),
            SleepSample("phone", ms("2026-12-21", 7), 400, 0, 0, 0, 15),
            SleepSample("watch", ms("2026-12-23", 6), 450, 100, 110, 230, 10),
            SleepSample("watch", ms("2026-12-23", 7), 30, 0, 0, 30, 0)
        )
        val map = sleepByDayFromSamples(samples, zone)
        assertEquals(3, map.size)
        // Phone and watch recorded the same night: only the origin with more asleep time is kept.
        assertEquals(SleepPatch(420L, 90L, 100L, 220L, 10L), map[LocalDate.parse("2026-12-22")])
        assertEquals(400L, map[LocalDate.parse("2026-12-21")]!!.asleep)
        // A short second session/nap of the same origin is ignored; only the main sleep counts.
        assertEquals(450L, map[LocalDate.parse("2026-12-23")]!!.asleep)
    }

    @Test
    fun overlappingSessionsDoNotDoubleCountAndNapsAreIgnored() {
        val zone = ZoneId.of("UTC")
        fun ms(date: String, hour: Int, min: Int = 0) =
            LocalDate.parse(date).atTime(hour, min).atZone(zone).toInstant().toEpochMilli()
        val nightStart = ms("2026-12-23", 23)
        val samples = listOf(
            SleepSample("watch", ms("2026-12-24", 7), 420, 90, 100, 220, 10, startMs = nightStart),
            // Same recording again, starting 5 minutes later and overlapping the first one.
            SleepSample("watch", ms("2026-12-24", 7, 5), 415, 88, 98, 219, 10, startMs = nightStart + 5 * 60_000L),
            // Afternoon nap on the same day: shorter, must not be added to the night.
            SleepSample("watch", ms("2026-12-24", 15), 45, 0, 0, 45, 0, startMs = ms("2026-12-24", 14))
        )
        val map = sleepByDayFromSamples(samples, zone)
        assertEquals(420L, map[LocalDate.parse("2026-12-24")]!!.asleep)
        val times = sleepTimesFromSamples(samples, zone)
        assertEquals((23 * 60) to (7 * 60), times[LocalDate.parse("2026-12-24")])
    }

    @Test
    fun duplicateHcSessionsWithinFiveMinutesAreSkipped() {
        val kept = listOf(HcSession(1_000_000L, "Run", "Morning Run"))
        assertTrue(isDuplicateHcSession(HcSession(1_060_000L, "Run", ""), kept))
        assertTrue(isDuplicateHcSession(HcSession(1_200_000L, "Workout", "morning run"), kept))
        assertFalse(isDuplicateHcSession(HcSession(1_200_000L, "Ride", "Evening"), kept))
        // Duplicates are spotted in both directions (earlier or later start within 5 minutes).
        assertTrue(isDuplicateHcSession(HcSession(900_000L, "Run", "Morning Run"), kept))
        assertFalse(isDuplicateHcSession(HcSession(600_000L, "Run", "Morning Run"), kept))
        // Same type outside the 5-minute window is a separate session.
        assertFalse(isDuplicateHcSession(HcSession(1_400_000L, "Run", ""), kept))
    }

    @Test
    fun staleHealthConnectBodyRowsRespectRangeSourceAndReadFlags() {
        val existing = listOf(
            Body(1_000, 82.0, null, null, source = "health_connect"),   // deleted in HC -> stale
            Body(2_000, 82.0, null, null, source = "health_connect"),   // still in HC
            Body(3_000, null, 18.0, null, source = "health_connect"),   // fat-only, but fat not read -> keep
            Body(4_000, 82.0, null, null, source = "manual"),           // manual -> keep
            Body(5_000, 82.0, 18.0, null, source = "health_connect"),   // weight gone, fat unread -> keep
            Body(500, 82.0, null, null, source = "health_connect")      // before the sync window -> keep
        )
        assertEquals(
            listOf(1_000L),
            staleHealthConnectBodyTs(existing, setOf(2_000L), fromMs = 900L, weightRead = true, fatRead = false)
        )
        assertEquals(
            listOf(1_000L, 3_000L, 5_000L),
            staleHealthConnectBodyTs(existing, setOf(2_000L), fromMs = 900L, weightRead = true, fatRead = true)
        )
        // A failed weight read never removes weight rows.
        assertTrue(staleHealthConnectBodyTs(existing, emptySet(), 900L, weightRead = false, fatRead = false).isEmpty())
        assertEquals(
            listOf(3_000L),
            staleHealthConnectBodyTs(existing, setOf(2_000L), fromMs = 900L, weightRead = false, fatRead = true)
        )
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
