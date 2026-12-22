package com.example.healthcoach.ui

import com.example.healthcoach.data.Daily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Stale sleep must not be presented as last night's sleep. */
class SleepFreshnessTest {
    private val today = LocalDate.parse("2026-12-22")

    @Test
    fun todayAndYesterdayAreFresh() {
        assertTrue(isFreshSleep(Daily(date = "2026-12-22", sleepMin = 420), today))
        assertTrue(isFreshSleep(Daily(date = "2026-12-21", sleepMin = 420), today))
    }

    @Test
    fun olderAndInvalidDatesAreStale() {
        assertFalse(isFreshSleep(Daily(date = "2026-12-20", sleepMin = 420), today))
        assertEquals(2L, sleepAgeDays("2026-12-20", today))
        assertEquals(99L, sleepAgeDays("not-a-date", today))
        assertFalse(isFreshSleep(Daily(date = "not-a-date", sleepMin = 420), today))
    }

    @Test
    fun stageHelperDistinguishesDurationOnlySessions() {
        assertFalse(hasSleepStages(Daily(date = "2026-12-21", sleepMin = 420)))
        assertFalse(hasSleepStages(Daily(date = "2026-12-21", sleepMin = 420, awakeMin = 12)))
        assertTrue(hasSleepStages(Daily(date = "2026-12-21", sleepMin = 420, deepMin = 90, remMin = 100, lightMin = 230)))
    }
}
