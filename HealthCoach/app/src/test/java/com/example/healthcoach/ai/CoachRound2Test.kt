package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Round 2: long-term memory, read retry, confirmation gates, allergy guard, small talk and provider payloads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachRound2Test {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        Tokens(ctx)
        coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        Coach.onlineCheck = { true }
        Coach.retrySleeper = { }
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
        ActionLog.resetHooks()
    }

    private fun bodyOf(req: Request): String {
        val b = Buffer()
        req.body?.writeTo(b)
        return b.readUtf8()
    }

    private fun okJson(text: String, finish: String? = "stop"): () -> JsonElement = {
        buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject {
                    put("message", buildJsonObject { put("content", text) })
                    if (finish != null) put("finish_reason", finish)
                })
            })
            put("usage", buildJsonObject { put("total_tokens", 123) })
        }
    }

    @Test
    fun longThreadKeepsEarlyFactsAndForgetRemovesThem() = runBlocking {
        val tid = dao.addThread(ChatThread(title = "Memory", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "Merke: Allergie Nüsse", ts = 1, context = "general", threadId = tid))
        for (i in 1..58) {
            dao.addChat(Chat(role = "user", content = "Frage $i zu Training und Ernährung", ts = 2L + i * 2, context = "general", threadId = tid))
            dao.addChat(Chat(role = "assistant", content = "Antwort $i mit Details", ts = 3L + i * 2, context = "general", threadId = tid))
        }
        dao.addChat(Chat(role = "user", content = "Fasse zusammen, was du über mich weißt.", ts = 1000, context = "general", threadId = tid))
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req -> bodies += bodyOf(req); okJson("Alles klar.")() }
        assertEquals("Alles klar.", coach.reply(tid, "general", null, "normal"))
        assertTrue(bodies[0].contains("Nüsse"))
        assertTrue(bodies[0].contains("EARLIER CONVERSATION MEMORY"))
        assertEquals(123L, Tokens(ctx).long("ai_last_tokens"))

        // "Forget" hides all messages up to now from the coach context.
        val newest = dao.recentChat(tid, 1).first().id
        Tokens(ctx).put("thread_mem_reset_$tid", newest)
        dao.addChat(Chat(role = "user", content = "Und was noch?", ts = 2000, context = "general", threadId = tid))
        bodies.clear()
        assertEquals("Alles klar.", coach.reply(tid, "general", null, "normal"))
        assertFalse(bodies[0].contains("Nüsse"))
        assertFalse(bodies[0].contains("EARLIER CONVERSATION MEMORY"))
    }

    @Test
    fun retryAfterReadKeepsToolResultsAndAllowsAnotherRead() = runBlocking {
        dao.addFood(Food(date = LocalDate.now().toString(), text = "Testapfel", kcal = 95.0, protein = 0.5, carbs = 25.0, fat = 0.3, meal = "snack"))
        val tid = dao.addThread(ChatThread(title = "Read", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "Wie viel habe ich heute gegessen?", ts = 1, context = "general", threadId = tid))
        val bodies = mutableListOf<String>()
        var calls = 0
        Coach.httpCall = { req ->
            bodies += bodyOf(req)
            calls++
            when (calls) {
                1 -> okJson("<read>{\"what\":\"food\"}</read>")()
                2 -> okJson("Kurz: <item>{kaputt</item>")()
                3 -> okJson("<read>{\"what\":\"water\"}</read>")()
                else -> okJson("Fertig.")()
            }
        }
        assertEquals("Fertig.", coach.reply(tid, "general", null, "normal"))
        assertEquals(4, calls)
        val last = bodies[3]
        assertTrue(last.contains("Testapfel"))
        assertTrue(last.contains("DATA ACCESS RESULT"))
        assertTrue(Regex("DATA ACCESS RESULT").findAll(last).count() >= 2)
    }

    @Test
    fun sensitiveSettingsNeedConfirmationAndUntrustedContentCannotChangeThem() = runBlocking {
        var held: List<PendingAiAction>? = null
        val out = coach.applyActions("""<set_goals>{"water":4200}</set_goals>""", "x", null, onSensitive = { held = it })
        assertFalse(out.contains("<set_goals>"))
        assertNotNull(held)
        assertEquals(1, held!!.size)
        assertTrue(held!!.single().summary.contains("water=4200"))
        assertEquals(0L, Tokens(ctx).long("water_goal"))
        // Confirming the held tag applies the change.
        coach.applyActions(held!!.single().tag, "", null, confirmSensitive = true)
        assertEquals(4200L, Tokens(ctx).long("water_goal"))

        // Memory, profile or settings tags from attached content are dropped even before confirmation.
        val before = Tokens(ctx).str("coach_facts").orEmpty()
        val blocked = coach.applyActions("""<memory>{"text":"Böse"}</memory>""", "x", null, untrustedContext = true)
        assertTrue(blocked.contains(ctx.getString(R.string.coach2_untrusted_action_blocked)))
        assertEquals(before, Tokens(ctx).str("coach_facts").orEmpty())
    }

    @Test
    fun allergyGuardSkipsConflictingRecipeAndLogsRecipeSugarSodium() = runBlocking {
        val t = Tokens(ctx)
        t.put(DietProfileStore.ALLERGIES_KEY, "Erdnuss")
        t.put("recipes_json", recipesPut(listOf(
            SavedRecipe(name = "Erdnuss-Chili", kcal = 400.0, protein = 20.0, carbs = 30.0, fat = 20.0, fiber = 8.0, sugar = 6.0, sodium = 500.0),
            SavedRecipe(name = "Haferbrei", kcal = 350.0, protein = 15.0, carbs = 55.0, fat = 8.0, fiber = 9.0, sugar = 12.0, sodium = 80.0)
        )))
        val before = dao.allFood().size
        val out = coach.applyActions("""<log_recipe>{"name":"Erdnuss-Chili","servings":1}</log_recipe>""", "x", null)
        assertTrue(out.contains(ctx.getString(R.string.coach2_diet_conflict_skipped, "Erdnuss-Chili")))
        assertEquals(before, dao.allFood().size)

        coach.applyActions("""<log_recipe>{"name":"Haferbrei","servings":1}</log_recipe>""", "x", null)
        val logged = dao.allFood().single()
        assertEquals("Haferbrei", logged.text)
        assertEquals(12.0, logged.sugar, 0.001)
        assertEquals(80.0, logged.sodium, 0.001)
    }

    @Test
    fun actionTagsAreCappedPerReply() = runBlocking {
        val raw = (1..45).joinToString("\n") { i -> """<shopping>{"items":["Item $i"]}</shopping>""" }
        val out = coach.applyActions(raw, "x", null)
        assertEquals(40, dao.allShopping().size)
        assertTrue(out.contains(ctx.getString(R.string.coach2_too_many_actions, 40)))
    }

    @Test
    fun wellbeingIsInPromptAndReadData() = runBlocking {
        WellbeingStore.save(Tokens(ctx), energy = 4, mood = 5, stress = 2, date = LocalDate.now())
        val prompt = coach.buildSystemPrompt("general", null, actions = true, dataDays = 7, bodyDays = 30, readTools = true)
        assertTrue(prompt.contains("WELLBEING CHECK-INS"))
        assertTrue(prompt.contains("energy 4/5, mood 5/5, stress 2/5"))
        val read = coach.readData(Json.parseToJsonElement("""{"what":"wellbeing"}""").jsonObject, LocalDate.now())
        assertTrue(read.contains("energy 4/5, mood 5/5, stress 2/5"))
    }

    @Test
    fun oldChatPhotoCanBeReattachedByReadAttachment() = runBlocking {
        val tid = dao.addThread(ChatThread(title = "Foto", createdTs = 1, context = "general"))
        val msgId = dao.addChat(Chat(role = "user", content = "📷 Foto", ts = 1, context = "general", threadId = tid, imagePath = "/tmp/meal.jpg"))
        val q = Json.parseToJsonElement("""{"what":"attachment","id":$msgId}""").jsonObject
        assertEquals(listOf("/tmp/meal.jpg"), coach.attachmentImages(q))
        val other = Json.parseToJsonElement("""{"what":"food","id":3}""").jsonObject
        assertTrue(coach.attachmentImages(other).isEmpty())
    }

    @Test
    fun smallTalkUsesLightPromptAndReasoningModelsUseMaxCompletionTokens() = runBlocking {
        assertTrue(isSmallTalk("Hallo"))
        assertTrue(isSmallTalk("Danke!"))
        assertFalse(isSmallTalk("Hallo, was soll ich heute essen?"))
        val tid = dao.addThread(ChatThread(title = "Hallo", createdTs = 1, context = "general"))
        dao.addChat(Chat(role = "user", content = "Hallo", ts = 2, context = "general", threadId = tid))
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req -> bodies += bodyOf(req); okJson("Hi!")() }
        val reasoningCoach = Coach(ctx, AiSettings("k", "https://ai.test/v1", "gpt-5-mini"))
        assertEquals("Hi!", reasoningCoach.reply(tid, "general", null, "normal"))
        assertFalse(bodies[0].contains("FOOD LOG"))
        assertTrue(bodies[0].contains("\"max_completion_tokens\""))
        assertFalse(bodies[0].contains("\"temperature\""))
    }
}
