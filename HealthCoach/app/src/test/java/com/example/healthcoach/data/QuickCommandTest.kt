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
        assertEquals("water", QuickCommand.parse("Wasser 400 ml").route)
        assertEquals(400, QuickCommand.parse("Wasser 400 ml").amount)
    }

    @Test
    fun weightCommandsRouteLocally() {
        val a = QuickCommand.parse("weight 82.5")
        assertEquals("weight", a.route); assertEquals(82.5, a.kgValue, 0.001)
        val b = QuickCommand.parse("82,5 kg")
        assertEquals("weight", b.route); assertEquals(82.5, b.kgValue, 0.001)
        val c = QuickCommand.parse("82.5")
        assertEquals("weight", c.route); assertEquals(82.5, c.kgValue, 0.001)
        val d = QuickCommand.parse("Gewicht 82,5")
        assertEquals("weight", d.route); assertEquals(82.5, d.kgValue, 0.001)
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
        // A full sentence is still a coach question, not a local report command.
        assertEquals("coach", QuickCommand.parse("weekly review please").route)
        assertEquals("coach", QuickCommand.parse("monthly report for me").route)
        assertTrue(QuickCommand.parse("").route == "empty")
    }

    @Test
    fun reviewCommandsRouteToStoredReports() {
        assertEquals("weekly_report", QuickCommand.parse("weekly review").route)
        assertEquals("weekly_report", QuickCommand.parse("Weekly Review!").route)
        assertEquals("weekly_report", QuickCommand.parse("  Weekly   review ? ").route)
        assertEquals("weekly_report", QuickCommand.parse("weekly report").route)
        assertEquals("weekly_report", QuickCommand.parse("wochenrückblick").route)
        assertEquals("weekly_report", QuickCommand.parse("Wochenbericht").route)
        assertEquals("weekly_report", QuickCommand.parse("wochenrueckblick").route)
        assertEquals("monthly_report", QuickCommand.parse("monthly review").route)
        assertEquals("monthly_report", QuickCommand.parse("monthly report").route)
        assertEquals("monthly_report", QuickCommand.parse("Monatsbericht").route)
        assertEquals("monthly_report", QuickCommand.parse("monatsrückblick").route)
        assertEquals("monthly_report", QuickCommand.parse("Monatsreport.").route)
    }

    @Test
    fun undoAndFastingCommandsRouteLocally() {
        assertEquals("undo", QuickCommand.parse("undo").route)
        assertEquals("undo", QuickCommand.parse("Undo last").route)
        assertEquals("undo", QuickCommand.parse("Rückgängig").route)
        assertEquals("undo", QuickCommand.parse("rueckgaengig").route)
        assertEquals("fast_start", QuickCommand.parse("fast start").route)
        assertEquals("fast_start", QuickCommand.parse("Fasten starten").route)
        assertEquals("fast_end", QuickCommand.parse("end fast").route)
        assertEquals("fast_end", QuickCommand.parse("fasten beenden").route)
    }

    @Test
    fun shortcutPhrasesRouteLocallyWithIdAndName() {
        val shortcuts = listOf(
            FoodShortcut(id = 7, phrase = "My Shake", name = "Protein Shake", kcal = 320.0, protein = 30.0, grams = 450, meal = "breakfast"),
            FoodShortcut(id = 8, phrase = "usual breakfast", name = "Oats", kcal = 350.0, protein = 15.0)
        )
        val a = QuickCommand.parse("my shake", shortcuts = shortcuts)
        assertEquals("shortcut", a.route)
        assertEquals(7L, a.shortcutId)
        assertEquals("Protein Shake", a.shortcutName)
        val b = QuickCommand.parse("  MY   SHAKE! ", shortcuts = shortcuts)
        assertEquals("shortcut", b.route)
        assertEquals(7L, b.shortcutId)
        val c = QuickCommand.parse("Usual Breakfast?", shortcuts = shortcuts)
        assertEquals("shortcut", c.route)
        assertEquals(8L, c.shortcutId)
        // Without matching shortcuts the same text still goes to the coach.
        assertEquals("coach", QuickCommand.parse("my shake", shortcuts = emptyList()).route)
        assertEquals("coach", QuickCommand.parse("my shakes", shortcuts = shortcuts).route)
    }

    @Test
    fun offlineDataQuestionsRouteToLocalQuery() {
        listOf(
            "When did I last eat pizza?",
            "When did I last drink water?",
            "Wann habe ich zuletzt Pizza gegessen?",
            "How is my bench press trending?",
            "Wie entwickelt sich mein Bankdrücken?",
            "Water today",
            "How much water today?",
            "Wasser heute",
            "workouts this week",
            "How many workouts this week?",
            "Training diese Woche",
            "What did I eat yesterday?",
            "Was habe ich gestern gegessen?",
            "What did I eat today?",
            "How many calories did I eat today?",
            "Wie viele Kalorien habe ich heute gegessen?",
            "Was habe ich heute gegessen?",
            "What was my last workout?",
            "Wann war mein letztes Training?"
        ).forEach { q ->
            val parsed = QuickCommand.parse(q)
            assertEquals("local_query", parsed.route)
            assertEquals(q, parsed.prompt)
        }
        // Normal questions and commands stay with the coach / existing routes.
        assertEquals("coach", QuickCommand.parse("How are you today?").route)
        assertEquals("coach", QuickCommand.parse("What should I eat for dinner?").route)
        assertEquals("coach", QuickCommand.parse("bench 80x8").route)
        assertEquals("water", QuickCommand.parse("Water 300").route)
        // Questions about targets or plans are not local reports.
        assertEquals("coach", QuickCommand.parse("How many calories should I eat today?").route)
        assertEquals("coach", QuickCommand.parse("How many calories are left today?").route)
        assertEquals("coach", QuickCommand.parse("Wie viele Kalorien brauche ich heute?").route)
        assertEquals("coach", QuickCommand.parse("My last workout was too easy, what should I do?").route)
    }
}
