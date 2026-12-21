package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DishesTest {
    private fun food(id: Long, name: String, kcal: Int, dishId: Long = 0, grams: Int = 100, planned: Boolean = false) =
        Food(id = id, date = "2026-12-21", text = name, kcal = kcal, protein = 10, carbs = 20, fat = 5, meal = "lunch", grams = grams, planned = planned, dishId = dishId)

    @Test
    fun dishTotalsSumsAllIngredients() {
        val t = dishTotals(
            listOf(
                food(1, "Spaghetti", 430, 5, 120),
                food(2, "Sauce", 110, 5, 150)
            )
        )
        assertEquals(540, t.kcal)
        assertEquals(20, t.protein)
        assertEquals(40, t.carbs)
        assertEquals(10, t.fat)
        assertEquals(270, t.grams)
        assertEquals(2, t.count)
        assertEquals(DishTotals(), dishTotals(emptyList()))
    }

    @Test
    fun groupMealEntriesKeepsOrderAndGroupsDishes() {
        val dishes = listOf(Dish(id = 5, date = "2026-12-21", meal = "lunch", name = "Spaghetti Bolognese"))
        val entries = listOf(
            food(1, "Apfel", 80),
            food(2, "Spaghetti", 430, dishId = 5),
            food(3, "Sauce", 110, dishId = 5),
            food(4, "Wasser", 0)
        )
        val groups = groupMealEntries(entries, dishes)
        assertEquals(3, groups.size)
        assertTrue(groups[0] is MealGroup.Single)
        val dish = groups[1] as MealGroup.DishGroup
        assertEquals(5L, dish.dishId)
        assertEquals("Spaghetti Bolognese", dish.name)
        assertEquals(2, dish.items.size)
        assertEquals(540, dishTotals(dish.items).kcal)
        assertTrue(groups[2] is MealGroup.Single)
    }

    @Test
    fun groupFallsBackToFirstItemNameWhenDishRowIsMissing() {
        val entries = listOf(food(1, "Reis", 260, dishId = 9), food(2, "Huhn", 220, dishId = 9))
        val g = groupMealEntries(entries, emptyList()).single() as MealGroup.DishGroup
        assertEquals("Reis", g.name)
        assertNull(g.dish)
        assertEquals(2, g.items.size)
    }

    @Test
    fun scaledToRescalesMacrosOnlyWithKnownWeight() {
        val f = food(1, "Joghurt", 110, grams = 150).copy(protein = 9, carbs = 8, fat = 4, fiber = 0, sugar = 8, sodium = 60)
        val doubled = scaledTo(f, 300)
        assertEquals(220, doubled.kcal)
        assertEquals(18, doubled.protein)
        assertEquals(16, doubled.carbs)
        assertEquals(8, doubled.fat)
        assertEquals(16, doubled.sugar)
        assertEquals(120, doubled.sodium)
        assertEquals(300, doubled.grams)
        // Half portion
        assertEquals(55, scaledTo(f, 75).kcal)
        // Unknown original weight: values stay, only grams change.
        val noWeight = food(2, "Kuchen", 300, grams = 0)
        assertEquals(noWeight.kcal, scaledTo(noWeight, 120).kcal)
        assertEquals(120, scaledTo(noWeight, 120).grams)
        // Zero / negative grams are clamped to 0.
        assertEquals(0, scaledTo(f, -5).grams)
    }

    @Test
    fun per100NeedsGrams() {
        val f = food(1, "Magerquark", 120, grams = 200).copy(protein = 24, carbs = 8, fat = 1)
        val p = per100(f)!!
        assertEquals(60, p.kcal)
        assertEquals(12, p.protein)
        assertEquals(4, p.carbs)
        assertEquals(1, p.fat)
        assertNull(per100(f.copy(grams = 0)))
    }

    @Test
    fun splitAmountReadsTrailingWeight() {
        assertEquals("Bio Joghurt Natur" to 150, splitAmount("Bio Joghurt Natur 150 g"))
        assertEquals("Apfel" to 120, splitAmount("Apfel 120g"))
        assertEquals("Reis" to 250, splitAmount("Reis (250 ml)"))
        assertNull(splitAmount("Bio Joghurt Natur"))
        assertNull(splitAmount("150 g"))
    }

    @Test
    fun templateEncodingKeepsDishNames() {
        val items = listOf(food(1, "Reis", 260, dishId = 3, grams = 200), food(2, "Apfel", 80, grams = 100))
        val encoded = encodeItems(items, mapOf(3L to "Bowl"))
        val decoded = decodeTemplate(encoded)
        assertEquals(2, decoded.size)
        assertEquals("Bowl", decoded[0].second)
        assertEquals("", decoded[1].second)
        assertEquals("Reis", decoded[0].first.text)
        assertEquals(200, decoded[0].first.grams)
        // Templates saved before dishes existed still decode (no dish name).
        assertEquals("", decodeTemplate("Oats|300|10|54|6|8").single().second)
        assertEquals("Oats", decodeItems("Oats|300|10|54|6|8").single().text)
    }

    @Test
    fun portionScalesAreUniqueAndPlausible() {
        val scales = portionScales(200)
        assertEquals(listOf(100, 200, 300, 400), scales.map { it.second })
        assertEquals(listOf("½×", "1×", "1.5×", "2×"), scales.map { it.first })
        assertTrue(portionScales(0).isEmpty())
        // 1 g: half is 0 and must be dropped; 1× and 1.5× round to the same gram value.
        assertEquals(listOf(1, 2), portionScales(1).map { it.second })
    }
}
