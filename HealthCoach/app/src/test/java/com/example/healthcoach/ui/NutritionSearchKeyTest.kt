package com.example.healthcoach.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search normalization used by the food search dialog (umlauts and accents must not hide local results). */
class NutritionSearchKeyTest {
    @Test
    fun ignoresCaseUmlautsAndAccents() {
        assertTrue(searchKey("Müsli").contains(searchKey("müs")))
        assertTrue(searchKey("Muesli").contains(searchKey("müsli")))
        assertTrue(searchKey("Café Latte").contains(searchKey("cafe")))
        assertTrue(searchKey("FRÜHSTÜCK").contains(searchKey("früh")))
        assertFalse(searchKey("Apfel").contains(searchKey("Banane")))
    }
}
