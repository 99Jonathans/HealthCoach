package com.example.healthcoach.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AiActionsTest {
    private val today = LocalDate.of(2026, 12, 20)

    @Test
    fun resolvesIsoAndGermanDates() {
        assertEquals(LocalDate.of(2026, 12, 18), AiActions.resolveDate("2026-12-18", today))
        assertEquals(LocalDate.of(2026, 12, 18), AiActions.resolveDate("18.12.2026", today))
        assertEquals(LocalDate.of(2026, 12, 18), AiActions.resolveDate("18.12.", today))
    }

    @Test
    fun resolvesRelativeWords() {
        assertEquals(today, AiActions.resolveDate("today", today))
        assertEquals(today, AiActions.resolveDate("heute", today))
        assertEquals(today.minusDays(1), AiActions.resolveDate("yesterday", today))
        assertEquals(today.minusDays(1), AiActions.resolveDate("gestern", today))
        assertEquals(today.minusDays(2), AiActions.resolveDate("vorgestern", today))
    }

    @Test
    fun blankOrInvalidFallsBackToDefault() {
        val default = today.minusDays(3)
        assertEquals(default, AiActions.resolveDate(null, today, default))
        assertEquals(default, AiActions.resolveDate("  ", today, default))
        assertEquals(default, AiActions.resolveDate("irgendwann", today, default))
    }

    @Test
    fun futureDatesAreClampedToToday() {
        assertEquals(today, AiActions.resolveDate("2027-01-05", today))
        assertEquals(today, AiActions.resolveDate("25.12.2026", today))
    }

    @Test
    fun attachmentNameAndCaptionRoundTrip() {
        val content = Attachments.build("plan.pdf", "Was steht drin?")
        assertEquals("plan.pdf", Attachments.name(content))
        assertEquals("Was steht drin?", Attachments.caption(content))
        val only = Attachments.build("blutwerte.pdf", "  ")
        assertEquals("blutwerte.pdf", Attachments.name(only))
        assertEquals("", Attachments.caption(only))
        assertNull(Attachments.name("Normale Nachricht"))
        assertEquals("Normale Nachricht", Attachments.caption("Normale Nachricht"))
    }
}
