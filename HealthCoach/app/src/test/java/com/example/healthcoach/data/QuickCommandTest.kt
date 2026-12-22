package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickCommandTest {
    @Test
    fun waterCommandsRouteLocally() {
        assertEquals(250, QuickCommand.parse("250 ml water").amount)
        assertEquals("water", QuickCommand.parse("250 ml water").route)
        assertEquals(300, QuickCommand.parse("water 300").amount)
        assertEquals(500, QuickCommand.parse("+500ml").amount)
        assertEquals(250, QuickCommand.parse("250").amount)
        assertEquals("water", QuickCommand.parse("250").route)
        assertEquals("water", QuickCommand.parse("Wasser 400 ml".replace("Wasser", "water")).route)
    }

    @Test
    fun weightCommandsRouteLocally() {
        val a = QuickCommand.parse("weight 82.5")
        assertEquals("weight", a.route); assertEquals(82.5, a.kgValue, 0.001)
        val b = QuickCommand.parse("82,5 kg")
        assertEquals("weight", b.route); assertEquals(82.5, b.kgValue, 0.001)
        val c = QuickCommand.parse("82.5")
        assertEquals("weight", c.route); assertEquals(82.5, c.kgValue, 0.001)
    }

    @Test
    fun freeTextAndIntentsGoToCoach() {
        assertEquals("coach", QuickCommand.parse("2 eggs").route)
        assertEquals("coach", QuickCommand.parse("250 g yoghurt").route)
        assertEquals("coach", QuickCommand.parse("bench 80x8").route)
        assertEquals("bench 80x8", QuickCommand.parse("bench 80x8").prompt)
        val plan = QuickCommand.parse("plan tomorrow")
        assertEquals("coach", plan.route)
        assertTrue(plan.prompt.contains("tomorrow"))
        assertTrue(QuickCommand.parse("weekly review").prompt.contains("weekly review"))
        assertTrue(QuickCommand.parse("").route == "empty")
    }
}
