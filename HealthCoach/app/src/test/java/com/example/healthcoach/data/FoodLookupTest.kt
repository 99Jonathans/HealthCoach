package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodLookupTest {
    private fun candidate(
        name: String, brand: String = "", store: String = "", source: String = LOOKUP_SOURCE_OFF,
        kcal: Double = 100.0, protein: Double = 10.0, carbs: Double = 10.0, fat: Double = 3.0
    ) = LookupCandidate(
        name = name, brand = brand, store = store, source = source, kcal100 = kcal,
        protein100 = protein, carbs100 = carbs, fat100 = fat
    )

    @Test
    fun canonicalStoreRecognisesSwissRetailers() {
        assertEquals("Migros", FoodLookup.canonicalStore("Migros Bio Joghurt Natur"))
        assertEquals("Coop", FoodLookup.canonicalStore("COOP Prix Garantie Reis"))
        assertEquals("Denner", FoodLookup.canonicalStore("denner.ch"))
        assertEquals("", FoodLookup.canonicalStore("Bio Joghurt Natur"))
        assertEquals("Migros", FoodLookup.canonicalStore("migros.ch"))
        assertEquals("migros.ch", FoodLookup.retailerDomain("Migros"))
    }

    @Test
    fun nameScoreRewardsExactAndCompoundMatches() {
        val exact = FoodLookup.nameScore("Bio Joghurt Natur", "Bio Joghurt Natur")
        val compound = FoodLookup.nameScore("Joghurt", "Biojoghurt Natur 3.5%")
        val unrelated = FoodLookup.nameScore("Bio Joghurt Natur", "Vollkornbrot")
        assertTrue(exact > 0.85)
        assertTrue("compound=$compound", compound > 0.4)
        assertTrue(unrelated < 0.05)
    }

    @Test
    fun rankingPrefersGoodProductMatchesOverEstimate() {
        val q = LookupQuery("Bio Joghurt Natur", brand = "Migros", grams = 150, estKcal = 110, estProtein = 7, estCarbs = 8, estFat = 4)
        val history = candidate("Bio Joghurt Natur", source = LOOKUP_SOURCE_HISTORY, kcal = 63.0, protein = 4.0, carbs = 5.0, fat = 3.5)
        val offOther = candidate("Joghurt Natur", brand = "Andere Marke", kcal = 60.0)
        val offMigros = candidate("Bio Joghurt Natur 3.5%", brand = "Migros", store = "Migros", kcal = 64.0)
        val est = FoodLookup.estimateCandidate(q)!!
        val ranked = FoodLookup.rankCandidates(q, listOf(offOther, est, offMigros, history))
        assertTrue(ranked.first().name.startsWith("Bio Joghurt Natur"))
        assertTrue(ranked.first().source == LOOKUP_SOURCE_HISTORY || ranked.first().source == LOOKUP_SOURCE_OFF)
        assertTrue(ranked.drop(1).any { it.source == LOOKUP_SOURCE_HISTORY && it.name == "Bio Joghurt Natur" })
        // Good matches come first, then the estimate, then weak hits as alternatives.
        assertEquals(LOOKUP_SOURCE_ESTIMATE, ranked[2].source)
        assertEquals("Joghurt Natur", ranked.last().name)
        assertTrue(ranked.indexOfFirst { it.source == LOOKUP_SOURCE_ESTIMATE } < ranked.indexOfFirst { it.name == "Joghurt Natur" })
    }

    @Test
    fun weakProductHitsDoNotReplaceGoodEstimate() {
        val q = LookupQuery("Bio Joghurt Natur", brand = "Migros", grams = 150, estPer100 = Per100Estimate(64.0, 4.0, 4.7, 3.5))
        val est = FoodLookup.estimateCandidate(q)!!
        val weakOtherBrand = candidate("Joghurt Natur", brand = "Andere Marke", kcal = 70.0)
        val unrelated = candidate("Vollkornbrot", brand = "Migros", store = "Migros", kcal = 250.0)
        val ranked = FoodLookup.rankCandidates(q, listOf(weakOtherBrand, unrelated, est))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, ranked.first().source)
        assertEquals("Bio Joghurt Natur", ranked.first().name)
        // The estimate keeps its good per-100 g values.
        assertEquals(64.0, ranked.first().kcal100, 0.01)
        // Weak hits remain selectable as alternatives behind the estimate.
        assertTrue(ranked.drop(1).any { it.name == "Joghurt Natur" })
    }

    @Test
    fun onlyWellMatchingProductsReplaceEstimate() {
        val q = LookupQuery("Bio Joghurt Natur", brand = "Migros", grams = 150, estPer100 = Per100Estimate(64.0, 4.0, 4.7, 3.5))
        val est = FoodLookup.estimateCandidate(q)!!
        val partial = candidate("Bio Joghurt", brand = "Migros", store = "Migros", kcal = 60.0)
        val otherName = candidate("Bio Joghurt Vanille", brand = "Migros", store = "Migros", kcal = 85.0)
        val wrongBrand = candidate("Bio Joghurt Natur", brand = "Coop", store = "Coop", kcal = 62.0)
        val wrongStore = candidate("Bio Joghurt Natur", store = "Coop", source = LOOKUP_SOURCE_WEB, kcal = 62.0)
        val weak = FoodLookup.rankCandidates(q, listOf(partial, otherName, wrongBrand, wrongStore, est))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, weak.first().source)
        val good = candidate("Bio Joghurt Natur 3.5%", brand = "Migros", store = "Migros", kcal = 64.0, protein = 4.0, carbs = 4.7, fat = 3.5)
        val ranked = FoodLookup.rankCandidates(q, listOf(partial, otherName, wrongBrand, wrongStore, good, est))
        assertEquals(LOOKUP_SOURCE_OFF, ranked.first().source)
        assertEquals("Bio Joghurt Natur 3.5%", ranked.first().name)
        assertTrue(ranked.any { it.source == LOOKUP_SOURCE_ESTIMATE })
        assertTrue(ranked.indexOfFirst { it.source == LOOKUP_SOURCE_ESTIMATE } < ranked.indexOfFirst { it.name == "Bio Joghurt" })
    }

    @Test
    fun strongMatchNeedsAllWordsAndRejectsWeakWebPages() {
        val q = LookupQuery("Hähnchenbrust", brand = "Coop", grams = 150)
        assertTrue(FoodLookup.isStrongMatch(q, candidate("Hähnchenbrust Nature", store = "Coop", source = LOOKUP_SOURCE_WEB, kcal = 165.0)))
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Rezepte mit Hähnchen", source = LOOKUP_SOURCE_WEB, kcal = 150.0)))
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Hähnchenbrust", store = "Migros", source = LOOKUP_SOURCE_WEB, kcal = 165.0)))
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Hähnchenbrust", brand = "Migros", kcal = 165.0)))
        // Compound fragments alone are not a good match ("Apfel" must not match "Apfelmus").
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Apfel", grams = 150), candidate("Apfelmus", kcal = 250.0)))
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Apfel", grams = 150), candidate("Bio Apfel", brand = "Coop", kcal = 52.0)))
        // Cooking state in the query is respected: a plain "Reis" product is not cooked rice.
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Reis (gekocht)", grams = 200), candidate("Reis", kcal = 350.0)))
    }

    @Test
    fun partialNameWithoutBrandDoesNotDisplaceEstimate() {
        val q = LookupQuery("Joghurt Natur", grams = 150, estPer100 = Per100Estimate(61.0, 3.5, 4.7, 3.3))
        val est = FoodLookup.estimateCandidate(q)!!
        val partial = candidate("Joghurt", brand = "Migros", store = "Migros", kcal = 60.0)
        val good = candidate("Bio Joghurt Natur 3.5%", brand = "Migros", store = "Migros", kcal = 63.0)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, FoodLookup.rankCandidates(q, listOf(partial, est)).first().source)
        assertEquals(LOOKUP_SOURCE_OFF, FoodLookup.rankCandidates(q, listOf(partial, good, est)).first().source)
    }

    @Test
    fun compoundNamesMatchSpacedAndJoinedProductNames() {
        val spelledOut = LookupQuery("Vollkorn Brot", grams = 80, estPer100 = Per100Estimate(230.0, 8.0, 42.0, 1.5))
        val joined = candidate("Vollkornbrot", brand = "Coop", store = "Coop", kcal = 220.0)
        assertTrue(FoodLookup.isStrongMatch(spelledOut, joined))
        val est = FoodLookup.estimateCandidate(spelledOut)!!
        val ranked = FoodLookup.rankCandidates(spelledOut, listOf(est, joined))
        assertEquals(LOOKUP_SOURCE_OFF, ranked.first().source)
        assertEquals("Vollkornbrot", ranked.first().name)
        // Joined query word and spaced candidate name match as well.
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Vollkornbrot", grams = 80), candidate("Vollkorn Brot", kcal = 220.0)))

        val compound = LookupQuery("Biojoghurt", grams = 150, estPer100 = Per100Estimate(64.0, 4.0, 4.7, 3.5))
        assertTrue(FoodLookup.isStrongMatch(compound, candidate("Joghurt", kcal = 61.0)))
        assertTrue(FoodLookup.isStrongMatch(compound, candidate("Bio Joghurt Natur", kcal = 63.0)))
        assertTrue(FoodLookup.isStrongMatch(compound, candidate("Biojoghurt Natur 3.5%", kcal = 64.0)))

        // The other direction stays strict: a simple word must not match a longer compound.
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Joghurt", grams = 150), candidate("Biojoghurt", kcal = 64.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Brot", grams = 80), candidate("Vollkornbrot", kcal = 220.0)))
        // Prefix compounds are not base words: "Hähnchen" is not the head of "Hähnchenbrust".
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Hähnchenbrust", grams = 150), candidate("Hähnchen", kcal = 165.0)))
        // A weak hit still stays behind the AI estimate.
        val weak = candidate("Brot", brand = "Andere Marke", kcal = 260.0)
        val weakRanked = FoodLookup.rankCandidates(spelledOut, listOf(est, weak))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, weakRanked.first().source)
        assertTrue(weakRanked.drop(1).any { it.name == "Brot" })
    }

    @Test
    fun longWebTitlesAreShortenedForDisplay() {
        val longTitle = "Bio Joghurt Natur 3.5% 150g – Migros Online Shop mit vielen weiteren Produkten und Aktionen"
        val web = candidate(longTitle, source = LOOKUP_SOURCE_WEB, kcal = 63.0)
        val shown = web.displayName
        assertTrue("shown=$shown", shown.length <= 60)
        assertTrue("shown=$shown", shown.endsWith("…"))
        assertTrue("shown=$shown", shown.startsWith("Bio Joghurt Natur 3.5%"))
        // The full title stays on the candidate so matching still sees every word.
        assertEquals(longTitle, web.name)
        // Short titles and local products stay unchanged.
        val short = candidate("Bio Joghurt Natur", source = LOOKUP_SOURCE_WEB, kcal = 63.0)
        assertEquals("Bio Joghurt Natur", short.displayName)
        assertEquals(longTitle, candidate(longTitle, source = LOOKUP_SOURCE_OFF, kcal = 63.0).displayName)
    }

    @Test
    fun estimateIsOnlyReturnedWhenNothingRealExists() {
        val q = LookupQuery("Mystery Bar", grams = 50, estKcal = 200, estProtein = 10, estCarbs = 20, estFat = 8)
        val ranked = FoodLookup.rankCandidates(q, listOf(FoodLookup.estimateCandidate(q)!!))
        assertEquals(1, ranked.size)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, ranked.first().source)
        assertEquals(400.0, ranked.first().kcal100, 0.01)
    }

    @Test
    fun historyConvertsToPer100g() {
        val f = Food(date = "2026-12-20", text = "Oats", kcal = 150, protein = 5, carbs = 27, fat = 3, grams = 50)
        val c = FoodLookup.fromHistory(f)!!
        assertEquals(300.0, c.kcal100, 0.01)
        assertEquals(10.0, c.protein100, 0.01)
        assertEquals(54.0, c.carbs100, 0.01)
        assertEquals(6.0, c.fat100, 0.01)
        // Unknown weight cannot be scaled -> no candidate.
        assertNull(FoodLookup.fromHistory(f.copy(grams = 0)))
        assertNull(FoodLookup.fromHistory(f.copy(planned = true)))
    }

    @Test
    fun recalcScalesToPortionAndKeepsAlternatives() {
        val a = candidate("A", kcal = 200.0, protein = 20.0, carbs = 10.0, fat = 8.0)
        val b = candidate("B", brand = "Coop")
        val q = LookupQuery("A", grams = 100)
        val base = FoodMatch(query = q, date = "2026-12-20", meal = "lunch", planned = false, chosen = a, alternatives = listOf(b), grams = 150, kcal = 0, protein = 0, carbs = 0, fat = 0)
        assertEquals(0, base.chosenIndex)
        assertEquals(2, base.all.size)
        // Switch to the alternative: it becomes the chosen product, the old one moves to the alternatives.
        val m = FoodLookup.select(base, b)
        assertEquals(150, m.grams)
        assertEquals("B (Coop)", m.displayName)
        assertEquals(150, m.kcal)
        assertEquals(15, m.protein)
        assertEquals(0, m.chosenIndex)
        assertEquals(2, m.all.size)
        // Switching back works and keeps both products selectable.
        val back = FoodLookup.select(m, a)
        assertEquals("A", back.displayName)
        assertEquals(300, back.kcal)
        assertEquals(2, back.all.size)
    }

    @Test
    fun parseNutritionFromGermanPage() {
        val text = """
            Migros Bio Joghurt Natur
            Nährwerte pro 100 g
            Brennwert 260 kJ / 62 kcal
            Fett 3.5 g
            davon gesättigte Fettsäuren 2.3 g
            Kohlenhydrate 4.8 g
            davon Zucker 4.8 g
            Ballaststoffe 0 g
            Eiweiss 3.4 g
            Salz 0.14 g
        """.trimIndent()
        val n = FoodLookup.parseNutritionFromText(text)
        assertNotNull(n)
        assertEquals(62.0, n!!.kcal100, 0.01)
        assertEquals(3.5, n.fat100, 0.01)
        assertEquals(4.8, n.carbs100, 0.01)
        assertEquals(3.4, n.protein100, 0.01)
        assertEquals(4.8, n.sugar100, 0.01)
        assertEquals(56.0, n.sodium100, 0.5)
    }

    @Test
    fun parseNutritionRejectsMissingOrImplausibleData() {
        assertNull(FoodLookup.parseNutritionFromText("Kein Produkt, nur Text."))
        // 900 kcal but only 1 g fat/carbs/protein is not plausible.
        assertNull(FoodLookup.parseNutritionFromText("Energie 900 kcal Fett 1 g Kohlenhydrate 1 g Eiweiss 1 g"))
        // kJ only is converted.
        val n = FoodLookup.parseNutritionFromText("Energy 1046 kJ Fat 10 g Carbohydrates 20 g Protein 15 g")
        assertNotNull(n)
        assertEquals(250.0, n!!.kcal100, 1.0)
    }

    @Test
    fun per100EstimateIsUsedAndChecked() {
        // Per-100 g estimate takes priority over legacy portion values and is scaled to the portion.
        val q = LookupQuery("Apfel", grams = 150, estPer100 = Per100Estimate(52.0, 0.3, 14.0, 0.2))
        val c = FoodLookup.estimateCandidate(q)!!
        assertEquals(LOOKUP_SOURCE_ESTIMATE, c.source)
        assertEquals(52.0, c.kcal100, 0.01)
        assertEquals(14.0, c.carbs100, 0.01)
        val ranked = FoodLookup.rankCandidates(q, listOf(c))
        val base = FoodMatch(query = q, date = "2026-12-20", meal = "snack", planned = false, chosen = ranked.first(), alternatives = emptyList(), grams = 150, kcal = 0, protein = 0, carbs = 0, fat = 0)
        val scaled = FoodLookup.recalc(base, 150, base.chosen)
        assertEquals(78, scaled.kcal)
        assertEquals(21, scaled.carbs)
        // Broken energy (0 kcal) is repaired from the macros.
        val broken = LookupQuery("Test", grams = 100, estPer100 = Per100Estimate(0.0, 10.0, 20.0, 5.0))
        val fixed = FoodLookup.estimateCandidate(broken)!!
        assertEquals(165.0, fixed.kcal100, 0.01)
    }

    @Test
    fun withEstimateReplacesValuesAndRescalesToPortion() {
        val q = LookupQuery("Hähnchenbrust", grams = 150, estKcal = 200, estProtein = 20, estCarbs = 0, estFat = 5)
        val chosen = FoodLookup.estimateCandidate(q)!!
        val m = FoodMatch(query = q, date = "2026-12-20", meal = "dinner", planned = false, chosen = chosen, alternatives = emptyList(), grams = 150, kcal = 0, protein = 0, carbs = 0, fat = 0)
        val refined = FoodLookup.withEstimate(m, Per100Estimate(165.0, 31.0, 0.0, 3.6))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, refined.chosen.source)
        assertEquals(248, refined.kcal)
        assertEquals(47, refined.protein)
        assertEquals(0, refined.carbs)
        assertEquals(5, refined.fat)
        assertEquals(165.0, refined.chosen.kcal100, 0.01)
    }

    @Test
    fun isEncryptedSanityForLookupConstants() {
        assertFalse(LOOKUP_SOURCE_CACHE == LOOKUP_SOURCE_OFF)
        assertEquals("Migros", FoodLookup.canonicalStore("Bio Joghurt Migros"))
    }
}
