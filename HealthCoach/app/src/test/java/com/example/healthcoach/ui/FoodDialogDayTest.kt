package com.example.healthcoach.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The open food/dish detail dialogs must follow midnight without being reopened. */
class FoodDialogDayTest {
    private val beforeMidnight = LocalDate.parse("2027-01-01")
    private val afterMidnight = LocalDate.parse("2027-01-02")

    @Test
    fun dishAgainTodayAndYesterdayFollowMidnight() {
        assertEquals(LocalDate.parse("2027-01-01"), dishAgainDate(beforeMidnight, 0))
        assertEquals(LocalDate.parse("2026-12-31"), dishAgainDate(beforeMidnight, -1))
        assertEquals(LocalDate.parse("2027-01-02"), dishAgainDate(afterMidnight, 0))
        assertEquals(LocalDate.parse("2027-01-01"), dishAgainDate(afterMidnight, -1))
    }

    @Test
    fun mealPlanFollowsTodayOnlyWhenTodayWasSelected() {
        assertEquals("2027-01-02", mealPlanDayAfterRollover("2027-01-01", "2027-01-01", "2027-01-02"))
        assertEquals("2026-12-30", mealPlanDayAfterRollover("2026-12-30", "2027-01-01", "2027-01-02"))
        assertEquals("2027-01-04", mealPlanDayAfterRollover("2027-01-04", "2027-01-01", "2027-01-02"))
    }

    @Test
    fun foodMoveDateIsClampedToTheCurrentDay() {
        val picked = LocalDate.parse("2027-01-05")
        assertEquals(afterMidnight, foodMoveDate(picked, afterMidnight))
        assertEquals(LocalDate.parse("2026-12-30"), foodMoveDate(LocalDate.parse("2026-12-30"), afterMidnight))
        // Moving the window backwards (time zone change) also stays inside the valid range.
        assertEquals(beforeMidnight, foodMoveDate(afterMidnight, beforeMidnight))
    }
}
