package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportFilterTest {
    private val reports = listOf(
        Report(id = 1, weekStart = "2026-12-18", createdTs = 300, text = "Daily", kind = "daily"),
        Report(id = 2, weekStart = "2026-12-12", createdTs = 100, text = "Weekly", kind = "weekly"),
        Report(id = 3, weekStart = "2026-12-01", createdTs = 200, text = "Monthly", kind = "monthly"),
        Report(id = 4, weekStart = "2026-12-05", createdTs = 150, text = "Weekly 2", kind = "weekly")
    )

    @Test
    fun filtersByKind() {
        assertEquals(listOf(2L, 4L), filterReports(reports, "weekly").map { it.id })
        assertEquals(listOf(1L), filterReports(reports, "daily").map { it.id })
        assertEquals(4, filterReports(reports, null).size)
        assertEquals(0, filterReports(reports, "unknown").size)
    }

    @Test
    fun sortsByCreatedTime() {
        assertEquals(listOf(1L, 3L, 4L, 2L), sortReports(reports, ReportSort.NEWEST).map { it.id })
        assertEquals(listOf(2L, 4L, 3L, 1L), sortReports(reports, ReportSort.OLDEST).map { it.id })
    }

    @Test
    fun kindLabelKeysOnlyForKnownKinds() {
        assertEquals("weekly", reportKindLabelKey("weekly"))
        assertEquals("monthly", reportKindLabelKey("monthly"))
        assertEquals("daily", reportKindLabelKey("daily"))
        assertEquals(null, reportKindLabelKey("other"))
    }
}
