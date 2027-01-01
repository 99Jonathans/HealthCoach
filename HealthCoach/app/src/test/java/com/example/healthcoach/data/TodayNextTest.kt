package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TodayNextTest {
    @Test
    fun targetsAndFirstMealComeFirst() {
        assertEquals(
            TodayNextKind.SET_TARGETS,
            todayNextAction(9, false, 0.0, 0, 0.0, 0, 0, 0, 2000, false, 0).kind
        )
        val meal = todayNextAction(12, true, 0.0, 2000, 0.0, 150, 0, 1000, 2000, true, 0, "Push")
        assertEquals(TodayNextKind.LOG_FOOD, meal.kind)
        assertEquals(150, meal.proteinGap)
        // Before 11:00 an empty diary is not pushed.
        assertEquals(
            TodayNextKind.TRAIN,
            todayNextAction(9, true, 0.0, 2000, 0.0, 150, 0, 1000, 2000, true, 0, "Push").kind
        )
    }

    @Test
    fun waterAndPlannedRoutineRules() {
        val water = todayNextAction(12, true, 600.0, 2000, 50.0, 150, 1, 500, 2000, true, 0, "Push")
        assertEquals(TodayNextKind.DRINK_WATER, water.kind)
        assertEquals(250, water.waterMl)
        val train = todayNextAction(10, true, 300.0, 2000, 30.0, 150, 1, 1200, 2000, true, 0, "Push")
        assertEquals(TodayNextKind.TRAIN, train.kind)
        assertEquals("Push", train.routineName)
        // A completed session or no planned routine never triggers TRAIN.
        assertEquals(
            TodayNextKind.DRINK_WATER,
            todayNextAction(14, true, 900.0, 2000, 90.0, 150, 3, 600, 2000, true, 1, "Push").kind
        )
    }

    @Test
    fun proteinGapAndOnTrack() {
        val protein = todayNextAction(16, true, 1200.0, 2000, 80.0, 160, 3, 1800, 2000, false, 0)
        assertEquals(TodayNextKind.PROTEIN, protein.kind)
        assertEquals(80, protein.proteinGap)
        // Water top-up still wins in the afternoon when only a little is missing.
        assertEquals(
            TodayNextKind.DRINK_WATER,
            todayNextAction(15, true, 1200.0, 2000, 150.0, 160, 3, 1000, 2000, false, 0).kind
        )
        assertEquals(
            TodayNextKind.ON_TRACK,
            todayNextAction(20, true, 1900.0, 2000, 160.0, 160, 3, 2000, 2000, false, 0).kind
        )
    }

    @Test
    fun noWaterOrProteinNudgeLateInTheEvening() {
        // 23:00 with little water and a protein gap: wind down instead of pushing another glass or shake.
        assertEquals(
            TodayNextKind.ON_TRACK,
            todayNextAction(23, true, 1200.0, 2000, 80.0, 160, 3, 400, 2000, false, 0).kind
        )
        assertEquals(
            TodayNextKind.ON_TRACK,
            todayNextAction(22, true, 1900.0, 2000, 160.0, 160, 3, 400, 2000, true, 0, "Push").kind
        )
        // At 21:00 a water top-up is still suggested.
        assertEquals(
            TodayNextKind.DRINK_WATER,
            todayNextAction(21, true, 1900.0, 2000, 160.0, 160, 3, 500, 2000, false, 0).kind
        )
        // An empty diary still gets the first-meal hint, even late.
        assertEquals(
            TodayNextKind.LOG_FOOD,
            todayNextAction(23, true, 0.0, 2000, 0.0, 160, 0, 500, 2000, false, 0).kind
        )
    }
}
