package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DietSuggestionsTest {
    private fun food(name: String, kcal: Int = 300, meal: String = "lunch", grams: Int = 0) =
        Food(date = "2026-12-20", text = name, kcal = kcal.toDouble(), protein = 20.0, carbs = 30.0, fat = 10.0, meal = meal, grams = grams)

    @Test
    fun allergiesAndDislikesFilterSuggestions() {
        val favs = listOf(
            CustomFood(name = "Erdnussbutter", kcal = 200.0, protein = 8.0, carbs = 6.0, fat = 16.0),
            CustomFood(name = "Skyr", kcal = 120.0, protein = 20.0, carbs = 5.0, fat = 1.0)
        )
        val diet = DietProfile(allergies = listOf("Erdnuss"), dislikes = listOf("Pilze"))
        val options = buildFoodOptions(
            favs, emptyList(), listOf(food("Pilze gebraten"), food("Skyr"), food("Erdnussbutter")), diet
        )
        assertEquals(listOf("Skyr"), options.map { it.name })
        // Without a diet profile nothing is filtered.
        val all = buildFoodOptions(favs, emptyList(), listOf(food("Pilze gebraten"), food("Skyr"), food("Erdnussbutter")))
        assertEquals(3, all.size)
    }

    @Test
    fun dietTypeFiltersLocalSuggestions() {
        val hist = listOf(food("Chicken Breast"), food("Tofu Bowl"), food("Rindfleisch"))
        val vegan = buildFoodOptions(emptyList(), emptyList(), hist, DietProfile(dietType = "vegan"))
        assertFalse(vegan.any { it.name == "Chicken Breast" || it.name == "Rindfleisch" })
        assertTrue(vegan.any { it.name == "Tofu Bowl" })
        val vegetarian = buildFoodOptions(emptyList(), emptyList(), hist, DietProfile(dietType = "vegetarian"))
        assertFalse(vegetarian.any { it.name == "Chicken Breast" || it.name == "Rindfleisch" })
        assertTrue(vegetarian.any { it.name == "Tofu Bowl" })
    }

    @Test
    fun conflictsUseRealFoodWordsNotSubstrings() {
        val vegan = DietProfile(dietType = "vegan")
        assertFalse(DietProfileStore.conflicts("Reis", vegan))
        assertFalse(DietProfileStore.conflicts("Eisbergsalat", vegan))
        assertFalse(DietProfileStore.conflicts("Kokosmilch", vegan))
        assertFalse(DietProfileStore.conflicts("Erdnussbutter", vegan))
        assertTrue(DietProfileStore.conflicts("Rührei", vegan))
        assertTrue(DietProfileStore.conflicts("Hühnchen", vegan))
        val dairyFree = DietProfile(dietType = "dairy_free")
        assertFalse(DietProfileStore.conflicts("Kokosmilch", dairyFree))
        assertFalse(DietProfileStore.conflicts("Hafermilch", dairyFree))
        assertFalse(DietProfileStore.conflicts("Erdnussbutter", dairyFree))
        assertTrue(DietProfileStore.conflicts("Milchreis", dairyFree))
        assertTrue(DietProfileStore.conflicts("Joghurt", dairyFree))
        val allergy = DietProfile(allergies = listOf("Ei"))
        assertFalse(DietProfileStore.conflicts("Reis", allergy))
        assertFalse(DietProfileStore.conflicts("Eisbergsalat", allergy))
        assertTrue(DietProfileStore.conflicts("Rührei", allergy))
        assertTrue(DietProfileStore.conflicts("Eier", allergy))
    }

    @Test
    fun habitFoodsRespectDietProfile() {
        val list = listOf(
            food("Milchreis", meal = "breakfast"), food("Haferflocken", meal = "breakfast"), food("Joghurt", meal = "breakfast")
        )
        val dairyFree = habitFoods(list, "breakfast", "2026-12-01", 5, DietProfile(dietType = "dairy_free"))
        assertEquals(listOf("Haferflocken"), dairyFree.map { it.text })
        val all = habitFoods(list, "breakfast", "2026-12-01", 5)
        assertEquals(3, all.size)
        val allergy = habitFoods(list, "breakfast", "2026-12-01", 5, DietProfile(allergies = listOf("Hafer")))
        assertEquals(listOf("Milchreis", "Joghurt"), allergy.map { it.text })
    }
}
