package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

class MealPlanTest {
    @Test
    fun weekStartsOnMonday() {
        val sunday = LocalDate.of(2026, 12, 20)
        assertEquals(LocalDate.of(2026, 12, 14), weekStart(sunday))
        assertEquals(DayOfWeek.MONDAY, weekStart(sunday).dayOfWeek)
        assertEquals(LocalDate.of(2026, 12, 14), weekStart(LocalDate.of(2026, 12, 14)))
        assertEquals(LocalDate.of(2026, 12, 21), weekStart(LocalDate.of(2026, 12, 21)))
    }

    @Test
    fun parsesIngredientsAndSkipsSteps() {
        val text = "Zutaten:\n200 g Mehl\n2 Eier\n1 EL Öl\nSalz\n\nZubereitung:\nMehl und Eier mischen.\nIn der Pfanne goldbraun braten."
        val list = parseRecipeIngredients(text)
        assertEquals(4, list.size)
        assertEquals(Ingredient("Mehl", "200 g"), list[0])
        assertEquals(Ingredient("Eier", "2"), list[1])
        assertEquals(Ingredient("Öl", "1 EL"), list[2])
        assertEquals(Ingredient("Salz", ""), list[3])
        assertTrue(list.none { it.name.contains("mischen", true) || it.name.contains("braten", true) })
    }

    @Test
    fun parsesEnglishRecipeWithoutHeading() {
        val text = "- 150 g rolled oats\n- 250 ml milk\n- 1 banana\n\nInstructions:\nCook the oats for 5 min."
        val list = parseRecipeIngredients(text)
        assertEquals(3, list.size)
        assertEquals("Rolled oats", list[0].name)
        assertEquals("150 g", list[0].amount)
        assertEquals("250 ml", list[1].amount)
        assertEquals("banana", list[2].name.lowercase())
    }

    @Test
    fun parseHandlesEmptyAndOddInput() {
        assertTrue(parseRecipeIngredients("").isEmpty())
        assertTrue(parseRecipeIngredients("   \n\n---\n").isEmpty())
        // Long instruction sentence without amount is not an ingredient.
        assertTrue(parseRecipeIngredients("Preheat the oven to 180 degrees and place the tray in the middle of the oven.").isEmpty())
    }

    @Test
    fun shoppingTextListsOpenAndDoneItems() {
        val items = listOf(
            ShoppingItem(id = 1, name = "Mehl", amount = "200 g", done = false),
            ShoppingItem(id = 2, name = "Eier", done = true)
        )
        val text = shoppingText(items)
        assertEquals("☐ 200 g Mehl\n☑ Eier", text)
        assertEquals("", shoppingText(emptyList()))
        assertFalse(text.contains("null"))
    }

    @Test
    fun servingsLabelShowsFractionsAndWholeNumbers() {
        assertEquals("0.5", servingsLabel(50, Locale.US))
        assertEquals("1", servingsLabel(100, Locale.US))
        assertEquals("2", servingsLabel(200, Locale.US))
        assertEquals("1.5", servingsLabel(150, Locale.US))
    }
}
