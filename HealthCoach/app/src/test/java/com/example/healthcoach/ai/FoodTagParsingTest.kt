package com.example.healthcoach.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tolerant reading of AI food tags: a cut-off or slightly malformed tag must not silently lose the card. */
class FoodTagParsingTest {
    private fun text(o: JsonObject, key: String): String = o[key].toString().trim('"')

    @Test
    fun parsesPlainCodeFenceAndSurroundingText() {
        assertEquals("Apfel", text(AiActions.parseTagObject("""{"desc":"Apfel","grams":150}""")!!, "desc"))
        assertEquals("Apfel", text(AiActions.parseTagObject("```json\n{\"desc\":\"Apfel\",\"grams\":150}\n```")!!, "desc"))
        assertEquals("Apfel", text(AiActions.parseTagObject("Hier: {\"desc\":\"Apfel\",\"grams\":150} fertig.")!!, "desc"))
        assertEquals("Bowl", text(AiActions.parseTagObject("{\"name\":\"Bowl\",\"ingredients\":[{\"desc\":\"Reis\"}]}")!!, "name"))
    }

    @Test
    fun repairsTrailingCommaButRejectsTruncatedOrUnreadableJson() {
        val repaired = AiActions.parseTagObject("""{"desc":"Apfel","grams":150,}""")
        assertNotNull(repaired)
        assertEquals("150", repaired!!["grams"].toString())
        assertNull(AiActions.parseTagObject("""{"desc":"Apfel","ingredients":[{"desc":"Reis""""))
        assertNull(AiActions.parseTagObject("""{"desc":"Apfel","grams":}"""))
        assertNull(AiActions.parseTagObject("not json"))
        assertNull(AiActions.parseTagObject(""))
    }

    @Test
    fun foodIngredientsAcceptsArrayObjectStringAndStringList() {
        val obj = buildJsonObject {
            put("ingredients", JsonObject(mapOf("desc" to JsonPrimitive("Reis"), "grams" to JsonPrimitive(150))))
        }
        assertEquals(1, AiActions.foodIngredients(obj).size)
        assertEquals("Reis", text(AiActions.foodIngredients(obj).single(), "desc"))

        val jsonString = buildJsonObject { put("ingredients", """[{"desc":"Reis","grams":100},{"desc":"Soße","grams":50}]""") }
        assertEquals(listOf("Reis", "Soße"), AiActions.foodIngredients(jsonString).map { text(it, "desc") })

        val plain = buildJsonObject { put("items", JsonArray(listOf(JsonPrimitive("150 g Joghurt"), JsonPrimitive("Apfel")))) }
        assertEquals(listOf("150 g Joghurt", "Apfel"), AiActions.foodIngredients(plain).map { text(it, "desc") })

        val alias = buildJsonObject { put("foods", JsonArray(listOf(JsonObject(mapOf("desc" to JsonPrimitive("Toast")))))) }
        assertEquals(1, AiActions.foodIngredients(alias).size)
        assertTrue(AiActions.foodIngredients(buildJsonObject { put("name", "Bowl") }).isEmpty())
    }

    @Test
    fun foodTagNeedsRetryOnlyForBrokenOrLegacyFoodTags() {
        assertFalse(AiActions.foodTagNeedsRetry("Just text"))
        assertFalse(AiActions.foodTagNeedsRetry("Ok\n<item>{\"desc\":\"Apfel\"}</item>"))
        assertFalse(AiActions.foodTagNeedsRetry("Ok\n<dish>{\"name\":\"Bowl\",\"ingredients\":[]}</dish>"))
        assertFalse(AiActions.foodTagNeedsRetry("Ok\n<log_dish>{\"name\":\"Bowl\",\"ingredients\":[]}</log_dish>"))
        assertTrue(AiActions.foodTagNeedsRetry("Ok\n<dish>{\"name\":\"Bowl\",\"ingredients\":[{\"desc\":\"Reis\""))
        assertTrue(AiActions.foodTagNeedsRetry("Ok\n<item>{broken}</item>"))
        assertTrue(AiActions.foodTagNeedsRetry("Ok\n<food>{\"desc\":\"Apfel\"}</food>"))
        assertTrue(AiActions.foodTagNeedsRetry("Ok\n<log_dish>{\"name\":\"Bowl\""))
        // A valid tag plus an unfinished second tag needs a retry too.
        assertTrue(AiActions.foodTagNeedsRetry("<item>{\"desc\":\"Apfel\"}</item>\n<item>{\"desc\":\"Birne\""))
        // Closing tag without an opening tag is not a food tag to retry for.
        assertFalse(AiActions.foodTagNeedsRetry("Siehe </item> im Text"))
    }

    @Test
    fun normalizesCaseAttributesAndMissingClosingTag() {
        val upper = "Super.\n<DISH>{\"name\":\"Bowl\",\"ingredients\":[]}</DISH>"
        assertFalse(AiActions.foodTagNeedsRetry(upper))
        val norm = AiActions.normalizeFoodTags(upper)
        assertTrue(norm.startsWith("Super.\n<dish>"))
        assertTrue(norm.contains("</dish>"))
        val attrs = "Ok\n<item grams=\"150\">{\"desc\":\"Apfel\"}</item>"
        assertFalse(AiActions.foodTagNeedsRetry(attrs))
        assertTrue(AiActions.normalizeFoodTags(attrs).contains("<item>{\"desc\":\"Apfel\"}</item>"))
        // Missing closing tag with complete JSON is repaired; a following tag keeps working.
        val unclosed = "Notiert.\n<item>{\"desc\":\"Apfel\"}\n<item>{\"desc\":\"Birne\"}</item>"
        assertFalse(AiActions.foodTagNeedsRetry(unclosed))
        val fixed = AiActions.normalizeFoodTags(unclosed)
        assertTrue(fixed.contains("<item>{\"desc\":\"Apfel\"}</item>"))
        assertTrue(fixed.contains("<item>{\"desc\":\"Birne\"}</item>"))
        // Truncated JSON stays broken so the retry/warning still triggers.
        val cut = "Ok\n<item>{\"desc\":\"Apfel\",\"grams\":"
        assertTrue(AiActions.foodTagNeedsRetry(cut))
        assertTrue(AiActions.hasUnreadableFoodTag(cut))
        assertFalse(AiActions.hasUnreadableFoodTag(upper))
    }

    @Test
    fun missingFoodTagRetryDetectsClaimedLogWithoutTag() {
        assertTrue(AiActions.missingFoodTagNeedsRetry("Ich habe deinen Apfel mit 150 g eingetragen.", "Ich hatte einen Apfel"))
        assertTrue(AiActions.missingFoodTagNeedsRetry("Logged your oats in your diary.", "I ate 60 g oats"))
        assertFalse(AiActions.missingFoodTagNeedsRetry("Wie viele Gramm waren es?", "Ich hatte einen Apfel"))
        assertFalse(AiActions.missingFoodTagNeedsRetry("Notiert.\n<item>{\"desc\":\"Apfel\"}</item>", "Ich hatte einen Apfel"))
        assertFalse(AiActions.missingFoodTagNeedsRetry("Alles klar, dein Profil ist gespeichert.", "Ändere mein Profil"))
    }

    @Test
    fun reviewResponseParserHandlesOkIssueAndFix() {
        val raw = """{"items":[
            {"id":0,"ok":true,"issue":"","fix":{"kcal100":52,"protein100":0.3,"carbs100":14,"fat100":0.2}},
            {"id":1,"ok":"false","issue":"Chips statt Apfel","fix":"{\"kcal100\":356,\"protein100\":2.4,\"carbs100\":80,\"fat100\":3.3}"},
            {"id":2,"ok":false,"issue":"Portion zu groß"},
            {"id":3,"ok":true}
        ]}"""
        val r = AiActions.parseReviewResponse(raw, 4)
        assertTrue(r[0]!!.ok)
        assertEquals(52.0, r[0]!!.fix!!.kcal, 0.001)
        assertFalse(r[1]!!.ok)
        assertEquals("Chips statt Apfel", r[1]!!.issue)
        assertEquals(356.0, r[1]!!.fix!!.kcal, 0.001)
        assertFalse(r[2]!!.ok)
        assertNull(r[2]!!.fix)
        assertTrue(r[3]!!.ok)
        assertNull(r[3]!!.fix)
        // Garbage and missing rows stay null.
        assertTrue(AiActions.parseReviewResponse("sorry", 2).all { it == null })
        assertNull(AiActions.parseReviewResponse("""{"items":[{"id":0,"ok":true}]}""", 2)[1])
    }
}
