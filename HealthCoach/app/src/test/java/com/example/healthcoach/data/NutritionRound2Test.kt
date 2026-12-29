package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Round 2 nutrition fixes: meal names, plan-derived shopping, recipe steps, sugar/sodium, fasting input. */
class NutritionRound2Test {

    @Test
    fun normalizeMealUnderstandsGermanAndEnglish() {
        assertEquals("breakfast", normalizeMeal("Frühstück"))
        assertEquals("breakfast", normalizeMeal("Fruehstueck"))
        assertEquals("breakfast", normalizeMeal("Breakfast"))
        assertEquals("lunch", normalizeMeal("Mittagessen"))
        assertEquals("lunch", normalizeMeal("Mittag"))
        assertEquals("dinner", normalizeMeal("Abendessen"))
        assertEquals("dinner", normalizeMeal("Dinner"))
        assertEquals("dinner", normalizeMeal("Supper"))
        assertEquals("snack", normalizeMeal("Zwischenmahlzeit"))
        assertEquals("snack", normalizeMeal("Snack"))
        assertNull(normalizeMeal("unknown"))
    }

    @Test
    fun planShoppingScalesHalfPortionsAndMergesRepeatedIngredients() {
        val plan = listOf(
            PlanEntry(date = "2026-12-28", meal = "lunch", name = "Pasta", servingsX100 = 50, kcal = 300.0, protein = 10.0, carbs = 50.0, fat = 8.0, ingredients = "200 g Nudeln\n1 Zwiebel"),
            PlanEntry(date = "2026-12-29", meal = "lunch", name = "Pasta", servingsX100 = 100, kcal = 600.0, protein = 20.0, carbs = 100.0, fat = 16.0, ingredients = "100 g Nudeln\n2 Tomaten")
        )
        val needs = planShoppingNeeds(plan).associate { it.name.lowercase() to it.amount }
        // 200 g x 0.5 + 100 g = 200 g; repeated ingredients are merged, not doubled into two lines.
        assertEquals("200 g", needs["nudeln"])
        assertEquals("0.5", needs["zwiebel"])
        assertEquals("2", needs["tomaten"])
        assertEquals(3, needs.size)
        assertTrue(planShoppingNeeds(emptyList()).isEmpty())
    }

    @Test
    fun scaleIngredientAmountScalesNumbersAndKeepsUnknownFormats() {
        assertEquals("100 g", scaleIngredientAmount("200 g", 0.5))
        assertEquals("250 ml", scaleIngredientAmount("500 ml", 0.5))
        assertEquals("1", scaleIngredientAmount("2", 0.5))
        assertEquals("1500 g", scaleIngredientAmount("500 g", 3.0))
        assertEquals("nach Geschmack", scaleIngredientAmount("nach Geschmack", 0.5))
        assertEquals("200 g", scaleIngredientAmount("200 g", 1.0))
    }

    @Test
    fun recipeTextKeepsStepsAndParsesOnlyIngredients() {
        val text = "Zutaten:\n- 200 g Nudeln\n- 1 Dose Tomaten\n\nZubereitung:\n1. Nudeln kochen.\n2. Sauce erhitzen und mischen."
        val ings = parseRecipeIngredients(text)
        assertEquals(listOf("Nudeln", "Tomaten"), ings.map { it.name })
        val steps = recipeStepsText(text)
        assertTrue(steps.startsWith("Zubereitung:"))
        assertTrue(steps.contains("Nudeln kochen"))
        assertTrue(hasStepHeading(steps))
        assertFalse(hasStepHeading("1. Nudeln kochen"))
        assertTrue(recipeStepsText("200 g Nudeln\n1 Zwiebel").isEmpty())
    }

    @Test
    fun savedRecipeCarriesSugarAndSodium() {
        val r = SavedRecipe(name = "Kuchen", kcal = 400.0, protein = 8.0, carbs = 50.0, fat = 18.0, fiber = 2.0, sugar = 25.0, sodium = 210.0)
        val loaded = recipesGet(recipesPut(listOf(r))).single()
        assertEquals(25.0, loaded.sugar, 0.001)
        assertEquals(210.0, loaded.sodium, 0.001)
        val half = r.scaled(0.5)
        assertEquals(12.5, half.sugar, 0.001)
        assertEquals(105.0, half.sodium, 0.001)
    }

    @Test
    fun onePortionScalesSugarAndSodiumToo() {
        val entry = PlanEntry(
            date = "2026-12-28", meal = "lunch", name = "Eintopf", servingsX100 = 200,
            kcal = 800.0, protein = 40.0, carbs = 80.0, fat = 20.0, fiber = 10.0, sugar = 12.0, sodium = 1600.0
        )
        val one = onePortion(entry)
        assertEquals(6.0, one.sugar, 0.001)
        assertEquals(800.0, one.sodium, 0.001)
    }

    @Test
    fun shoppingAmountsUseLocalDecimalComma() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1,5 kg", mergeShoppingAmount("1 kg", "500 g"))
            Locale.setDefault(Locale.US)
            assertEquals("1.5 kg", mergeShoppingAmount("1 kg", "500 g"))
        } finally {
            Locale.setDefault(old)
        }
    }

    @Test
    fun fastDateTimeParsesIsoGermanAndRejectsInvalidInput() {
        val zone = ZoneId.of("Europe/Berlin")
        val a = parseFastDateTime("2026-12-27", "20:00", zone)
        val b = parseFastDateTime("27.12.2026", "20:00", zone)
        assertNotNull(a)
        assertEquals(a, b)
        assertEquals(0, (b!! - a!!))
        assertEquals(parseFastDateTime("27.12.26", "20:00", zone), a)
        assertNotNull(parseFastDateTime("2026-12-28", "8:30", zone))
        assertNull(parseFastDateTime("2026-12-28", "25:00", zone))
        assertNull(parseFastDateTime("32.12.2026", "10:00", zone))
        assertNull(parseFastDateTime("morgen", "10:00", zone))
        val next = parseFastDateTime("2026-12-28", "12:00", zone)!!
        assertTrue(next > a)
    }
}
