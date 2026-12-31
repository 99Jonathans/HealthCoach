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
        kcal: Double = 100.0, protein: Double = 10.0, carbs: Double = 10.0, fat: Double = 3.0,
        sourceLabel: String = ""
    ) = LookupCandidate(
        name = name, brand = brand, store = store, source = source, sourceLabel = sourceLabel, kcal100 = kcal,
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
        val q = LookupQuery("Bio Joghurt Natur", brand = "Migros", grams = 150, estKcal = 110.0, estProtein = 7.0, estCarbs = 8.0, estFat = 4.0)
        val history = candidate("Bio Joghurt Natur", source = LOOKUP_SOURCE_HISTORY, kcal = 63.0, protein = 4.0, carbs = 5.0, fat = 3.5)
        val offOther = candidate("Joghurt Natur", brand = "Andere Marke", kcal = 60.0)
        val offMigros = candidate("Bio Joghurt Natur 3.5%", brand = "Migros", store = "Migros", kcal = 64.0)
        val est = FoodLookup.estimateCandidate(q, "Estimate")!!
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
        val est = FoodLookup.estimateCandidate(q, "Estimate")!!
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
        val est = FoodLookup.estimateCandidate(q, "Estimate")!!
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
        val est = FoodLookup.estimateCandidate(q, "Estimate")!!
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
        val est = FoodLookup.estimateCandidate(spelledOut, "Estimate")!!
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
        // A remembered web product also keeps its title shortened in the card.
        val cachedWeb = candidate(longTitle, source = LOOKUP_SOURCE_CACHE, kcal = 63.0).copy(sourceLabel = LOOKUP_SOURCE_WEB)
        assertTrue("shown=${cachedWeb.displayName}", cachedWeb.displayName.length <= 60)
        assertTrue("shown=${cachedWeb.displayName}", cachedWeb.displayName.endsWith("…"))
        val cachedOff = candidate(longTitle, source = LOOKUP_SOURCE_CACHE, kcal = 63.0).copy(sourceLabel = LOOKUP_SOURCE_OFF)
        assertEquals(longTitle, cachedOff.displayName)
    }

    @Test
    fun offHitsWithExtraProductWordsStayWeak() {
        // Real Open Food Facts hits that only share the query word but name another product.
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Tomate", grams = 100), candidate("sauce tomate cuisinée", brand = "Solis", kcal = 68.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Tomate", grams = 100), candidate("Atún con tomate", brand = "BOLTON FOOD S.L.", kcal = 155.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Apfel", grams = 150), candidate("Himbeere Apfel", brand = "alpro", kcal = 58.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Apfel", grams = 150), candidate("Apfel Chips", brand = "Rossmann", kcal = 356.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Apfel", grams = 150), candidate("Bio Apfel Essig", brand = "Acentino", kcal = 16.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Banane", grams = 120), candidate("DANONE ASSIL BANANE", brand = "Danone", kcal = 95.0)))
        assertFalse(FoodLookup.isStrongMatch(LookupQuery("Biojoghurt", grams = 150), candidate("BioJoghurt Himbeere", brand = "Söbbeke", kcal = 92.0)))
        // Neutral qualifiers, numbers, brand words and joined compounds still match.
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Apfel", grams = 150), candidate("Bio Apfel", brand = "Coop", kcal = 52.0)))
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Biojoghurt", grams = 150), candidate("Biojoghurt Natur 3.5%", kcal = 64.0)))
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Vollkornbrot", grams = 80), candidate("Vollkornbrot 500g", kcal = 211.0)))
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Vollkornbrot", grams = 80), candidate("Vollkornbrot BIO", brand = "Casino", kcal = 200.0)))
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Magerquark", grams = 150), candidate("Naturaplan Magerquark", brand = "Naturaplan", kcal = 62.0)))
        // Weak packaged products stay behind the AI estimate.
        val q = LookupQuery("Apfel", grams = 150, estPer100 = Per100Estimate(52.0, 0.3, 14.0, 0.2))
        val est = FoodLookup.estimateCandidate(q, "Estimate")!!
        val ranked = FoodLookup.rankCandidates(q, listOf(est, candidate("Himbeere Apfel", brand = "alpro", kcal = 58.0), candidate("Bio Apfel", brand = "Coop", kcal = 52.0)))
        assertEquals(LOOKUP_SOURCE_OFF, ranked.first().source)
        assertEquals("Bio Apfel", ranked.first().name)
        val weakOnly = FoodLookup.rankCandidates(q, listOf(est, candidate("Himbeere Apfel", brand = "alpro", kcal = 58.0)))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, weakOnly.first().source)
        assertTrue(weakOnly.drop(1).any { it.name == "Himbeere Apfel" })
    }

    @Test
    fun webFallbackDropsShopAndRejectsOtherShopPages() {
        val coop = LookupQuery("Magerquark", brand = "Coop", store = "Coop", grams = 150, estPer100 = Per100Estimate(66.0, 12.0, 4.0, 0.2))
        assertEquals("Magerquark Coop", FoodLookup.webSearchTerms(coop))
        assertEquals("Magerquark", FoodLookup.webFallbackTerms(coop))
        val brandOnly = LookupQuery("Activia Natur", brand = "Danone", store = "Migros", grams = 150)
        assertEquals("Activia Natur Danone Migros", FoodLookup.webSearchTerms(brandOnly))
        assertEquals("Activia Natur Danone", FoodLookup.webFallbackTerms(brandOnly))
        // Independent nutrition pages without a shop are fine for a shop query ...
        val generic = candidate("Magerquark Nährwerte", source = LOOKUP_SOURCE_WEB, kcal = 66.0)
        assertTrue(FoodLookup.isStrongMatch(coop, generic))
        // ... but a page that names another known shop is not.
        val otherShop = candidate("Magerquark Migros", source = LOOKUP_SOURCE_WEB, kcal = 65.0)
        assertFalse(FoodLookup.isStrongMatch(coop, otherShop))
        assertTrue(FoodLookup.isStrongMatch(coop, candidate("Coop Magerquark", source = LOOKUP_SOURCE_WEB, kcal = 62.0)))
        // A brand-only query for a retailer brand must not accept another retailer's page either.
        val coopBrand = LookupQuery("Magerquark", brand = "Coop", grams = 150)
        assertFalse(FoodLookup.isStrongMatch(coopBrand, otherShop))
        assertTrue(FoodLookup.isStrongMatch(coopBrand, generic))
    }

    @Test
    fun parseNutritionIgnoresPer100KcalColumnHeader() {
        // naehrwertrechner.de lists "je 100 g" and "je 100 kcal" columns side by side.
        val text = """
            Vollkornbrot Nährwerte
            Nährstoff je 100 g je 100 kcal Normwert
            Energie (kcal) 210 kcal (≈ 11 % NW ) 11 % Alternative finden 100 kcal 1.950 kcal
            Fett 1 g (≈ 2 % NW ) 2 % Alternative finden 0,48 g 63 g
            Eiweiß 7 g (≈ 14 % NW ) 14 % Alternative finden 3 g 52 g
            Kohlenhydrate 38 g (≈ 16 % NW ) 16 % Alternative finden 18 g 238 g
            Ballaststoffe 10 g (≈ 30 % NW ) 30 % Alternative finden 5 g 33 g
        """.trimIndent()
        val n = FoodLookup.parseNutritionFromText(text)
        assertNotNull(n)
        assertEquals(210.0, n!!.kcal100, 0.01)
        assertEquals(1.0, n.fat100, 0.01)
        assertEquals(7.0, n.protein100, 0.01)
        assertEquals(38.0, n.carbs100, 0.01)
        // A genuine 100 kcal value is still accepted.
        val hundred = FoodLookup.parseNutritionFromText("Brennwert 100 kcal Fett 3 g Kohlenhydrate 10 g Eiweiß 10 g")
        assertNotNull(hundred)
        assertEquals(100.0, hundred!!.kcal100, 0.01)
        // Without a usable kcal value the kJ value is used.
        val kj = FoodLookup.parseNutritionFromText("Nährwerte je 100 kcal Energie 885 kJ Fett 1 g Kohlenhydrate 38 g Eiweiß 7 g")
        assertNotNull(kj)
        assertEquals(211.5, kj!!.kcal100, 0.5)
    }

    @Test
    fun estimateIsOnlyReturnedWhenNothingRealExists() {
        val q = LookupQuery("Mystery Bar", grams = 50, estKcal = 200.0, estProtein = 10.0, estCarbs = 20.0, estFat = 8.0)
        val ranked = FoodLookup.rankCandidates(q, listOf(FoodLookup.estimateCandidate(q, "Estimate")!!))
        assertEquals(1, ranked.size)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, ranked.first().source)
        assertEquals(400.0, ranked.first().kcal100, 0.01)
    }

    @Test
    fun historyConvertsToPer100g() {
        val f = Food(date = "2026-12-20", text = "Oats", kcal = 150.0, protein = 5.0, carbs = 27.0, fat = 3.0, grams = 50)
        val c = FoodLookup.fromHistory(f, "History")!!
        assertEquals(300.0, c.kcal100, 0.01)
        assertEquals(10.0, c.protein100, 0.01)
        assertEquals(54.0, c.carbs100, 0.01)
        assertEquals(6.0, c.fat100, 0.01)
        // Unknown weight cannot be scaled -> no candidate.
        assertNull(FoodLookup.fromHistory(f.copy(grams = 0), "History"))
        assertNull(FoodLookup.fromHistory(f.copy(planned = true), "History"))
    }

    @Test
    fun recalcScalesToPortionAndKeepsAlternatives() {
        val a = candidate("A", kcal = 200.0, protein = 20.0, carbs = 10.0, fat = 8.0)
        val b = candidate("B", brand = "Coop")
        val q = LookupQuery("A", grams = 100)
        val base = FoodMatch(query = q, date = "2026-12-20", meal = "lunch", planned = false, chosen = a, alternatives = listOf(b), grams = 150, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        assertEquals(0, base.chosenIndex)
        assertEquals(2, base.all.size)
        // Switch to the alternative: it becomes the chosen product, the old one moves to the alternatives.
        val m = FoodLookup.select(base, b)
        assertEquals(150, m.grams)
        assertEquals("B (Coop)", m.displayName)
        assertEquals(150.0, m.kcal, 0.001)
        assertEquals(15.0, m.protein, 0.001)
        assertEquals(0, m.chosenIndex)
        assertEquals(2, m.all.size)
        // Switching back works and keeps both products selectable.
        val back = FoodLookup.select(m, a)
        assertEquals("A", back.displayName)
        assertEquals(300.0, back.kcal, 0.001)
        assertEquals(2, back.all.size)
        // With three candidates "other product" reaches every one (estimate, history, web ...).
        val third = candidate("C", kcal = 50.0)
        var cur = FoodMatch(query = q, date = "2026-12-20", meal = "lunch", planned = false, chosen = a, alternatives = listOf(b, third), grams = 100, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        val seen = mutableListOf(cur.chosen.name)
        repeat(2) {
            cur = FoodLookup.select(cur, cur.all[(cur.chosenIndex + 1) % cur.all.size])
            seen += cur.chosen.name
        }
        assertEquals(listOf("A", "B", "C"), seen)
        assertEquals(3, cur.all.size)
        cur = FoodLookup.select(cur, cur.all[(cur.chosenIndex + 1) % cur.all.size])
        assertEquals("A", cur.chosen.name)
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
        val c = FoodLookup.estimateCandidate(q, "Estimate")!!
        assertEquals(LOOKUP_SOURCE_ESTIMATE, c.source)
        assertEquals(52.0, c.kcal100, 0.01)
        assertEquals(14.0, c.carbs100, 0.01)
        val ranked = FoodLookup.rankCandidates(q, listOf(c))
        val base = FoodMatch(query = q, date = "2026-12-20", meal = "snack", planned = false, chosen = ranked.first(), alternatives = emptyList(), grams = 150, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        val scaled = FoodLookup.recalc(base, 150, base.chosen)
        assertEquals(78.0, scaled.kcal, 0.001)
        assertEquals(21.0, scaled.carbs, 0.001)
        // Broken energy (0 kcal) is repaired from the macros.
        val broken = LookupQuery("Test", grams = 100, estPer100 = Per100Estimate(0.0, 10.0, 20.0, 5.0))
        val fixed = FoodLookup.estimateCandidate(broken, "Estimate")!!
        assertEquals(165.0, fixed.kcal100, 0.01)
    }

    @Test
    fun withEstimateReplacesValuesAndRescalesToPortion() {
        val q = LookupQuery("Hähnchenbrust", grams = 150, estKcal = 200.0, estProtein = 20.0, estCarbs = 0.0, estFat = 5.0)
        val chosen = FoodLookup.estimateCandidate(q, "Estimate")!!
        val m = FoodMatch(query = q, date = "2026-12-20", meal = "dinner", planned = false, chosen = chosen, alternatives = emptyList(), grams = 150, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        val refined = FoodLookup.withEstimate(m, Per100Estimate(165.0, 31.0, 0.0, 3.6))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, refined.chosen.source)
        assertEquals(247.5, refined.kcal, 0.001)
        assertEquals(46.5, refined.protein, 0.001)
        assertEquals(0.0, refined.carbs, 0.001)
        assertEquals(5.4, refined.fat, 0.001)
        assertEquals(165.0, refined.chosen.kcal100, 0.01)
    }

    @Test
    fun parseNutritionReadsValueBeforeLabelPagesWithoutBorrowingAdjacentValues() {
        // Layout of naehrwerte-vergleich.de: prose with "value label" order before a table with "label value" rows.
        val proseAndTable = """
            Nährwerte Haferflocken: 381 kcal pro 100 g (trocken)
            Haferflocken liefern pro 100 g (trocken) 13,5 g Eiweiß, 7,5 g Fett und 59,5 g Kohlenhydrate.
            Kalorien 381 kcal
            Eiweiß 13,5 g
            Fett 7,5 g
            davon gesättigte Fettsäuren 0,9 g
            Kohlenhydrate 59,5 g
            davon Zucker 1 g
            Ballaststoffe 10,5 g
            Salz 0 g
            Vergleich: 364 kcal
        """.trimIndent()
        val n = FoodLookup.parseNutritionFromText(proseAndTable)
        assertNotNull(n)
        assertEquals(381.0, n!!.kcal100, 0.01)
        assertEquals(13.5, n.protein100, 0.01)
        assertEquals(59.5, n.carbs100, 0.01)
        assertEquals(7.5, n.fat100, 0.01)
        assertEquals(10.5, n.fiber100, 0.01)
        assertEquals(1.0, n.sugar100, 0.01)

        // Layout of mein-ernaehrungsberater.com: portion kcal in prose first, table rows with value before label.
        val portionAndRows = """
            Eine Portion Haferflocken wiegt rund 50 g und hat etwa 174 kcal, je 100 g sind es 348 kcal.
            Nährwerte
            Energie 348 kcal
            53 g Kohlenhydrate
            13 g Eiweiß
            6,7 g Fett
            Ballaststoffe 11 g
        """.trimIndent()
        val m = FoodLookup.parseNutritionFromText(portionAndRows)
        assertNotNull(m)
        assertEquals(348.0, m!!.kcal100, 0.01)
        assertEquals(13.0, m.protein100, 0.01)
        assertEquals(53.0, m.carbs100, 0.01)
        assertEquals(6.7, m.fat100, 0.01)
        assertEquals(11.0, m.fiber100, 0.01)
    }

    @Test
    fun isEncryptedSanityForLookupConstants() {
        assertFalse(LOOKUP_SOURCE_CACHE == LOOKUP_SOURCE_OFF)
        assertEquals("Migros", FoodLookup.canonicalStore("Bio Joghurt Migros"))
    }

    @Test
    fun webLookupIsOnlyUsedForBrandedOrStoreProducts() {
        // Generic foods (fruit, vegetables, homemade dishes) are estimated by the AI, not scraped from web pages.
        assertFalse(FoodLookup.wantsWebLookup(LookupQuery("Apfel", grams = 150)))
        assertFalse(FoodLookup.wantsWebLookup(LookupQuery("Spaghetti Bolognese", grams = 400)))
        assertFalse(FoodLookup.wantsWebLookup(LookupQuery("Haferflocken", grams = 60)))
        // Packaged products with a brand or a named shop still get the web page lookup.
        assertTrue(FoodLookup.wantsWebLookup(LookupQuery("Bio Joghurt Natur", brand = "Migros", grams = 150)))
        assertTrue(FoodLookup.wantsWebLookup(LookupQuery("Magerquark", store = "Coop", grams = 150)))
        assertTrue(FoodLookup.wantsWebLookup(LookupQuery("Coop Magerquark", grams = 150)))
    }

    @Test
    fun cachedAndHistoryProductsWithOtherProductWordsStayWeak() {
        val q = LookupQuery("Apfel", grams = 150)
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Apfel Chips", source = LOOKUP_SOURCE_CACHE, kcal = 356.0)))
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Himbeere Apfel", source = LOOKUP_SOURCE_CACHE, kcal = 58.0)))
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Apfel Chips", source = LOOKUP_SOURCE_HISTORY, kcal = 356.0)))
        assertFalse(FoodLookup.isStrongMatch(q, candidate("Apfelmus", source = LOOKUP_SOURCE_HISTORY, kcal = 250.0)))
        assertTrue(FoodLookup.isStrongMatch(q, candidate("Bio Apfel", source = LOOKUP_SOURCE_CACHE, kcal = 52.0)))
        assertTrue(FoodLookup.isStrongMatch(q, candidate("Apfel 150 g", source = LOOKUP_SOURCE_HISTORY, kcal = 52.0)))
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Magerquark", grams = 150), candidate("Magerquark (Coop)", source = LOOKUP_SOURCE_HISTORY, kcal = 62.0)))
        // A remembered web page still behaves like a web hit (its long title does not make it another food).
        val web = candidate("Magerquark Nährwerte – Migros Online Shop", source = LOOKUP_SOURCE_CACHE, sourceLabel = "web", kcal = 62.0)
        assertTrue(FoodLookup.isStrongMatch(LookupQuery("Magerquark", grams = 150), web))
    }

    @Test
    fun cachedSimilarProductStaysBehindTheEstimate() {
        val q = LookupQuery("Apfel", grams = 150, estPer100 = Per100Estimate(52.0, 0.3, 14.0, 0.2))
        val est = FoodLookup.estimateCandidate(q, "Estimate")!!
        val chips = candidate("Apfel Chips", source = LOOKUP_SOURCE_CACHE, kcal = 356.0)
        val ranked = FoodLookup.rankCandidates(q, listOf(chips, est))
        assertEquals(LOOKUP_SOURCE_ESTIMATE, ranked.first().source)
        assertEquals(52.0, ranked.first().kcal100, 0.01)
        assertTrue(ranked.drop(1).any { it.name == "Apfel Chips" })
        // A plain confirmed apple still wins and hides the estimate.
        val plain = candidate("Apfel", source = LOOKUP_SOURCE_CACHE, kcal = 52.0)
        val strong = FoodLookup.rankCandidates(q, listOf(chips, plain, est))
        assertEquals(LOOKUP_SOURCE_CACHE, strong.first().source)
        assertEquals("Apfel", strong.first().name)
    }

    @Test
    fun applyReviewsCorrectsProblemsWithFixAndKeepsOriginalAsAlternative() {
        val off = LookupCandidate(
            name = "Apfel Chips", source = LOOKUP_SOURCE_OFF, sourceLabel = "Open Food Facts",
            kcal100 = 356.0, protein100 = 2.4, carbs100 = 80.0, fat100 = 3.3
        )
        fun matchOf(chosen: LookupCandidate, desc: String, grams: Int = 150): FoodMatch {
            val base = FoodMatch(
                query = LookupQuery(desc, grams = grams), date = "2026-12-31", meal = "snack", planned = false,
                chosen = chosen, alternatives = emptyList(), grams = grams, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            )
            return FoodLookup.recalc(base, grams, chosen)
        }
        val m = matchOf(off, "Apfel")
        val review = NutritionReview(ok = false, issue = "Chips statt Apfel", fix = Per100Estimate(52.0, 0.3, 14.0, 0.2))
        val out = FoodLookup.applyReviews(listOf(m), listOf(review), "AI", "generic").single()
        assertTrue(out.aiCorrected)
        assertEquals("Chips statt Apfel", out.aiNote)
        assertEquals(LOOKUP_SOURCE_ESTIMATE, out.chosen.source)
        assertEquals("Apfel", out.chosen.name)
        assertEquals(78.0, out.kcal, 0.001)
        assertTrue(out.alternatives.any { it.source == LOOKUP_SOURCE_OFF && it.name == "Apfel Chips" })
        // ok=true leaves a real product untouched, also when a fix is present.
        val okOut = FoodLookup.applyReviews(listOf(m), listOf(NutritionReview(ok = true, fix = Per100Estimate(52.0, 0.3, 14.0, 0.2))), "AI", "generic").single()
        assertEquals(m, okOut)
        // ok=false without fix only adds a note.
        val noteOut = FoodLookup.applyReviews(listOf(m), listOf(NutritionReview(ok = false, issue = "passt nicht")), "AI", "generic").single()
        assertEquals(LOOKUP_SOURCE_OFF, noteOut.chosen.source)
        assertEquals("passt nicht", noteOut.aiNote)
        assertFalse(noteOut.aiCorrected)
        // Missing issue falls back to the generic text; a missing review keeps the item.
        val generic = FoodLookup.applyReviews(listOf(m, m), listOf(NutritionReview(ok = false), null), "AI", "generic")
        assertEquals("generic", generic[0].aiNote)
        assertEquals(m, generic[1])
        // Estimate without fix keeps its values and shows the note.
        val est = LookupCandidate(name = "Apfel", source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "AI", kcal100 = 100.0, protein100 = 1.0, carbs100 = 20.0, fat100 = 0.5)
        val em = matchOf(est, "Apfel")
        val eOut = FoodLookup.applyReviews(listOf(em), listOf(NutritionReview(ok = false, issue = "zu viel")), "AI", "generic").single()
        assertEquals(150.0, eOut.kcal, 0.001)
        assertEquals("zu viel", eOut.aiNote)
        assertFalse(eOut.aiCorrected)
    }
}
