package com.example.healthcoach.ai

import com.example.healthcoach.data.Per100Estimate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AiEstimateTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun estimateFromTagPrefersPer100Fields() {
        val j = obj("""{"desc":"Apfel","grams":150,"kcal100":52,"protein100":0.3,"carbs100":14,"fat100":0.2}""")
        val per = AiActions.estimateFromTag(j, 150)!!
        assertEquals(52.0, per.kcal, 0.01)
        assertEquals(0.3, per.protein, 0.01)
        assertEquals(14.0, per.carbs, 0.01)
        assertEquals(0.2, per.fat, 0.01)
    }

    @Test
    fun estimateFromTagConvertsLegacyPortionFields() {
        val j = obj("""{"desc":"Apfel","grams":150,"estKcal":80,"estProtein":0,"estCarbs":20,"estFat":0}""")
        val per = AiActions.estimateFromTag(j, 150)!!
        assertEquals(53.3, per.kcal, 0.01)
        assertEquals(0.0, per.protein, 0.01)
        assertEquals(13.3, per.carbs, 0.01)
        assertEquals(0.0, per.fat, 0.01)
    }

    @Test
    fun estimateFromTagCombinesPartialPer100WithPortionFallback() {
        val j = obj("""{"grams":100,"kcal100":158,"estCarbs":31,"estProtein":6,"estFat":1}""")
        val per = AiActions.estimateFromTag(j, 100)!!
        assertEquals(158.0, per.kcal, 0.01)
        assertEquals(6.0, per.protein, 0.01)
        assertEquals(31.0, per.carbs, 0.01)
        assertEquals(1.0, per.fat, 0.01)
    }

    @Test
    fun estimateFromTagReturnsNullWithoutValues() {
        assertNull(AiActions.estimateFromTag(obj("""{"desc":"Wasser","grams":250}"""), 250))
    }

    @Test
    fun parseEstimateResponseMatchesIdsAndRepairsValues() {
        val raw = """{"items":[{"id":1,"kcal100":165,"protein100":31,"carbs100":0,"fat100":3.6},""" +
            """{"id":0,"kcal100":100,"protein100":26,"carbs100":0,"fat100":17}]}"""
        val out = AiActions.parseEstimateResponse(raw, 2)
        val first = out[0]!!
        assertEquals(257.0, first.kcal, 0.01) // too low stated energy is repaired from the macros
        assertEquals(26.0, first.protein, 0.01)
        assertEquals(17.0, first.fat, 0.01)
        val second = out[1]!!
        assertEquals(165.0, second.kcal, 0.01)
        assertEquals(31.0, second.protein, 0.01)
        assertEquals(3.6, second.fat, 0.01)
    }

    @Test
    fun parseEstimateResponseAcceptsArrayWithoutIdsAndCodeFences() {
        val raw = "Here is the result:\n```json\n[{\"kcal100\":52,\"protein100\":0.3,\"carbs100\":14,\"fat100\":0.2}]\n```"
        val out = AiActions.parseEstimateResponse(raw, 1)
        val per = out.single()!!
        assertEquals(52.0, per.kcal, 0.01)
        assertEquals(14.0, per.carbs, 0.01)
    }

    @Test
    fun parseEstimateResponseToleratesMissingOrBrokenRows() {
        val raw = """{"items":[{"id":0,"food":"Reis","kcal100":130,"protein100":2.7,"carbs100":28,"fat100":0.3}]}"""
        val out = AiActions.parseEstimateResponse(raw, 2)
        assertNotNull(out[0])
        assertNull(out[1])
        assertNull(AiActions.parseEstimateResponse("no json here", 1).single())
        assertEquals(0, AiActions.parseEstimateResponse(raw, 0).size)
        // A row with only zeros is not a usable estimate.
        val zeros = """{"items":[{"id":0,"kcal100":0,"protein100":0,"carbs100":0,"fat100":0}]}"""
        assertNull(AiActions.parseEstimateResponse(zeros, 1).single())
    }

    @Test
    fun scaleDishGramsMatchesNamedTotal() {
        // Ingredients add up to 440 g but the user named 400 g: scale proportionally and keep the total exact.
        val scaled = AiActions.scaleDishGrams(listOf(220, 100, 120), 400)
        assertEquals(400, scaled.sum())
        assertEquals(200, scaled[0])
        assertEquals(91, scaled[1])
        assertEquals(109, scaled[2])
        // Nothing to do when the sum already matches or input is unusable.
        assertEquals(listOf(100, 100), AiActions.scaleDishGrams(listOf(100, 100), 200))
        assertEquals(listOf(100, 100), AiActions.scaleDishGrams(listOf(100, 100), 0))
        assertEquals(emptyList<Int>(), AiActions.scaleDishGrams(emptyList(), 400))
        // Small totals never produce 0 g ingredients.
        val tiny = AiActions.scaleDishGrams(listOf(60, 40), 10)
        assertEquals(10, tiny.sum())
        assertEquals(true, tiny.all { it >= 1 })
        // Impossible total (less than one gram per ingredient) is ignored.
        assertEquals(listOf(10, 20), AiActions.scaleDishGrams(listOf(10, 20), 1))
    }

    @Test
    fun estimatorPromptsContainRulesAndReferenceValues() {
        val sys = NutritionPrompts.ESTIMATOR_SYSTEM
        assertEquals(true, sys.contains("PER 100 g"))
        assertEquals(true, sys.contains("4 x protein100 + 4 x carbs100 + 9 x fat100"))
        assertEquals(true, sys.contains("REFERENCE VALUES per 100 g"))
        assertEquals(true, sys.contains("\"kcal100\""))
        val user = NutritionPrompts.estimatorUser("große Portion Spaghetti Bolognese", """[{"id":0,"food":"Spaghetti"}]""")
        assertEquals(true, user.contains("große Portion Spaghetti Bolognese"))
        assertEquals(true, user.contains("\"food\":\"Spaghetti\""))
        val vision = NutritionPrompts.VISION_ASK
        assertEquals(true, vision.contains("<dish>") && vision.contains("kcal100"))
        val recipe = NutritionPrompts.RECIPE_SYSTEM
        assertEquals(true, recipe.contains("PER SERVING") && recipe.contains("REFERENCE VALUES per 100 g"))
    }

    @Test
    fun promptRulesShareTheSameReferenceTable() {
        val rules = NutritionPrompts.ESTIMATION_RULES
        assertEquals(true, rules.contains(NutritionPrompts.REFERENCE))
        assertEquals(true, rules.contains(NutritionPrompts.PORTIONS))
        assertEquals(true, rules.contains("DRY weight") && rules.contains("COOKED weight"))
    }
}
