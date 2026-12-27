package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeftoversTest {
    private fun entry(date: String = "2026-12-24", ingredients: String = "200 g Chicken breast\n100 g Rice") = PlanEntry(
        id = 7L, date = date, meal = "dinner", name = "Chicken bowl", servingsX100 = 100,
        kcal = 520.0, protein = 42.0, carbs = 55.0, fat = 14.0, fiber = 6.0, grams = 450,
        recipe = "Chicken bowl", ingredients = ingredients
    )

    @Test
    fun leftoverEntriesSpreadPortionsOverFollowingDays() {
        val out = leftoverEntries(entry(), portions = 4, leftoverLabel = "Leftovers")
        assertEquals(3, out.size)
        assertEquals(listOf("2026-12-25", "2026-12-26", "2026-12-27"), out.map { it.date })
        assertEquals(
            listOf("Leftovers 2/4: Chicken bowl", "Leftovers 3/4: Chicken bowl", "Leftovers 4/4: Chicken bowl"),
            out.map { it.name }
        )
        out.forEach {
            assertEquals(0L, it.id)
            assertEquals("dinner", it.meal)
            assertEquals(520.0, it.kcal, 0.001)
            assertEquals(42.0, it.protein, 0.001)
            assertEquals(55.0, it.carbs, 0.001)
            assertEquals(14.0, it.fat, 0.001)
            assertEquals(6.0, it.fiber, 0.001)
            assertEquals(450, it.grams)
            assertEquals(100, it.servingsX100)
            assertEquals("Chicken bowl", it.recipe)
            // Shopping list uses ingredients; leftovers must not add the recipe again.
            assertEquals("", it.ingredients)
        }
    }

    @Test
    fun leftoverEntriesClampPortionsAndHandleBadInput() {
        assertTrue(leftoverEntries(entry(), 1, "Rest").isEmpty())
        assertTrue(leftoverEntries(entry(), 0, "Rest").isEmpty())
        assertTrue(leftoverEntries(entry(date = "not-a-date"), 3, "Rest").isEmpty())
        val max = leftoverEntries(entry(), 12, "Rest")
        assertEquals(7, max.size)
        assertEquals("Rest 8/8: Chicken bowl", max.last().name)
        assertEquals("2026-12-31", max.last().date)
        val shifted = leftoverEntries(entry(), 2, "Rest", startOffset = 3)
        assertEquals(1, shifted.size)
        assertEquals("Rest 2/2: Chicken bowl", shifted.single().name)
        assertEquals("2026-12-27", shifted.single().date)
    }

    @Test
    fun subtractsPartialAmountsAndKeepsUnit() {
        val shopping = listOf(
            ShoppingItem(id = 1, name = "Chicken breast", amount = "1000 g"),
            ShoppingItem(id = 2, name = "Rice", amount = "500 g"),
            ShoppingItem(id = 3, name = "Olive oil", amount = "100 ml"),
            ShoppingItem(id = 4, name = "Garlic", amount = ""),
            ShoppingItem(id = 5, name = "Bananas", amount = "3")
        )
        val ingredients = "200 g Chicken breast\n2 EL Olive oil\n2 Garlic\n1 kg Rice"
        val out = subtractUsedShopping(shopping, ingredients)
        assertEquals("800 g", out.first { it.id == 1L }.amount)
        assertFalse(out.first { it.id == 1L }.done)
        // 500 g - 1 kg is fully used (converted to the same base unit).
        assertTrue(out.first { it.id == 2L }.done)
        // Volume (ml) and spoons (EL) cannot be combined: the matched item is marked done.
        assertTrue(out.first { it.id == 3L }.done)
        // Matched item without an amount is marked done.
        assertTrue(out.first { it.id == 4L }.done)
        // Non-matching items stay exactly as they were.
        assertEquals(shopping.first { it.id == 5L }, out.first { it.id == 5L })
        assertEquals(5, out.size)
    }

    @Test
    fun convertsKilogramsAndLitresUsingShoppingUnit() {
        val shopping = listOf(
            ShoppingItem(id = 1, name = "Rice", amount = "2 kg"),
            ShoppingItem(id = 2, name = "Milk", amount = "1 l")
        )
        val out = subtractUsedShopping(shopping, "500 g Rice\n250 ml Milk")
        assertEquals("1.5 kg", out.first { it.id == 1L }.amount)
        assertFalse(out.first { it.id == 1L }.done)
        assertEquals("0.75 l", out.first { it.id == 2L }.amount)
        assertFalse(out.first { it.id == 2L }.done)
    }

    @Test
    fun matchesWholeWordsOnlyAndHandlesUnknownAmounts() {
        val shopping = listOf(
            ShoppingItem(id = 1, name = "Eggplant", amount = "2"),
            ShoppingItem(id = 2, name = "Chicken breast", amount = "500 g"),
            ShoppingItem(id = 3, name = "Salt", amount = "some")
        )
        val out = subtractUsedShopping(shopping, "2 Egg\n200 g Chicken\n1 pinch Salt")
        // "Egg" must not match "Eggplant" (token match, not substring).
        assertEquals(shopping.first { it.id == 1L }, out.first { it.id == 1L })
        // Shopping item starts with the ingredient name tokens: 500 g - 200 g.
        assertEquals("300 g", out.first { it.id == 2L }.amount)
        // Unknown amount on the shopping item marks the matched item done.
        assertTrue(out.first { it.id == 3L }.done)
    }

    @Test
    fun emptyIngredientsLeaveShoppingUntouched() {
        val shopping = listOf(ShoppingItem(id = 1, name = "Rice", amount = "500 g"))
        assertEquals(shopping, subtractUsedShopping(shopping, ""))
        assertEquals(shopping, subtractUsedShopping(shopping, "Zutaten:\nReis kochen und servieren."))
    }
}
