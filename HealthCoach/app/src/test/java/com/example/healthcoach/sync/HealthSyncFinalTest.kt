package com.example.healthcoach.sync

import androidx.health.connect.client.records.SleepSessionRecord
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sleep stages are summed in seconds and rounded once; unknown stages count as asleep. */
class HealthSyncFinalTest {
    @Test
    fun manyShortStagesDoNotLoseMinutes() {
        // 30 deep stages of 30 seconds each = 900 s = 15 min (old code truncated each to 0).
        val stages = List(30) { SleepSessionRecord.STAGE_TYPE_DEEP to 30L } +
            List(30) { SleepSessionRecord.STAGE_TYPE_REM to 30L } +
            List(60) { SleepSessionRecord.STAGE_TYPE_LIGHT to 30L } +
            List(10) { SleepSessionRecord.STAGE_TYPE_AWAKE to 30L }
        val m = sleepStageMinutes(stages)
        assertEquals(15L, m.deep)
        assertEquals(15L, m.rem)
        assertEquals(30L, m.light)
        assertEquals(5L, m.awake)
        assertEquals(60L, m.asleep)
    }

    @Test
    fun unknownAndGenericSleepingCountAsAsleepAndOutOfBedAsAwake() {
        val stages = listOf(
            SleepSessionRecord.STAGE_TYPE_UNKNOWN to 600L,
            SleepSessionRecord.STAGE_TYPE_SLEEPING to 1200L,
            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED to 120L,
            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED to 180L
        )
        val m = sleepStageMinutes(stages)
        assertEquals(30L, m.asleep)
        // UNKNOWN (10 min) and generic SLEEPING (20 min) both count as light sleep.
        assertEquals(30L, m.light)
        assertEquals(5L, m.awake)
        assertEquals(m.deep + m.rem + m.light, m.asleep)
        // Negative durations are ignored instead of reducing the total.
        assertEquals(0L, sleepStageMinutes(listOf(SleepSessionRecord.STAGE_TYPE_DEEP to -300L)).deep)
    }
}
