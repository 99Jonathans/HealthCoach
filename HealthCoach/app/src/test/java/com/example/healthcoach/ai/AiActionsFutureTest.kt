package com.example.healthcoach.ai

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class AiActionsFutureTest {
    private val today = LocalDate.of(2026, 12, 20)

    @Test
    fun futureDatesStayClampedByDefault() {
        assertEquals(today, AiActions.resolveDate("2026-12-25", today))
        assertEquals(today, AiActions.resolveDate("tomorrow", today))
    }

    @Test
    fun plannedFoodAllowsUpToThirtyDaysAhead() {
        assertEquals(LocalDate.of(2026, 12, 21), AiActions.resolveDate("tomorrow", today, maxFutureDays = 30))
        assertEquals(LocalDate.of(2026, 12, 21), AiActions.resolveDate("morgen", today, maxFutureDays = 30))
        assertEquals(LocalDate.of(2026, 12, 22), AiActions.resolveDate("übermorgen", today, maxFutureDays = 30))
        assertEquals(LocalDate.of(2027, 1, 19), AiActions.resolveDate("2027-01-19", today, maxFutureDays = 30))
    }

    @Test
    fun plannedFoodBeyondThirtyDaysFallsBackToToday() {
        assertEquals(today, AiActions.resolveDate("2027-03-01", today, maxFutureDays = 30))
    }

    @Test
    fun pastDatesStillWorkWithFutureWindow() {
        assertEquals(LocalDate.of(2026, 12, 19), AiActions.resolveDate("yesterday", today, maxFutureDays = 30))
    }
}
