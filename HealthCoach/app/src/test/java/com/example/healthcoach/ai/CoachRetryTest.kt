package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.AiSettings
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.FoodLookup
import com.example.healthcoach.data.FoodMatch
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.HttpError
import com.example.healthcoach.data.LOOKUP_SOURCE_ESTIMATE
import com.example.healthcoach.data.LookupCandidate
import com.example.healthcoach.data.NutritionReview
import com.example.healthcoach.data.Per100Estimate
import com.example.healthcoach.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

/** Retry/backoff for 429/5xx, stream fallback and parallel food lookups. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachRetryTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private var threadId: Long = 0L
    private val delays = mutableListOf<Long>()
    private val httpCalls = AtomicInteger(0)
    private val responses = ArrayDeque<() -> JsonElement>()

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
        threadId = runBlocking(Dispatchers.IO) {
            val id = dao.addThread(com.example.healthcoach.data.ChatThread(title = "T", createdTs = 1, context = "general"))
            dao.addChat(Chat(role = "user", content = "hi", ts = 2, context = "general", threadId = id))
            id
        }
        delays.clear()
        httpCalls.set(0)
        responses.clear()
        Coach.onlineCheck = { true }
        Coach.retrySleeper = { delays += it }
        Coach.httpCall = { req ->
            httpCalls.incrementAndGet()
            (responses.removeFirstOrNull() ?: error("unexpected HTTP call to ${req.url}")).invoke()
        }
        Coach.lookupCall = { _, _, q, date, meal, planned ->
            FoodMatch(
                query = q, date = date, meal = meal, planned = planned,
                chosen = LookupCandidate(
                    name = q.desc, source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "Estimate",
                    kcal100 = 100.0, protein100 = 10.0, carbs100 = 10.0, fat100 = 1.0
                ),
                alternatives = emptyList(), grams = q.grams.coerceAtLeast(1), kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            ).let { FoodLookup.recalc(it, it.grams, it.chosen) }
        }
        // The fast nutrition review is a separate call; these tests count only reply HTTP calls.
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    @After
    fun tearDown() {
        Coach.resetHooks()
    }

    private fun ok(text: String, finish: String? = "stop"): () -> JsonElement = {
        buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject {
                    put("message", buildJsonObject { put("content", text) })
                    if (finish != null) put("finish_reason", finish)
                })
            })
        }
    }

    private fun webSourceLookup(): suspend (Context, HealthDao, com.example.healthcoach.data.LookupQuery, String, String, Boolean) -> FoodMatch =
        { _, _, q, date, meal, planned ->
            val c = LookupCandidate(
                name = q.desc, source = com.example.healthcoach.data.LOOKUP_SOURCE_WEB, sourceLabel = "web",
                kcal100 = 100.0, protein100 = 10.0, carbs100 = 10.0, fat100 = 1.0
            )
            val base = FoodMatch(
                query = q, date = date, meal = meal, planned = planned, chosen = c, alternatives = emptyList(),
                grams = q.grams.coerceAtLeast(1), kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            )
            FoodLookup.recalc(base, base.grams, c)
        }

    private fun fail(e: Exception): () -> JsonElement = { throw e }

    private suspend fun reply(stream: Boolean = false): String? =
        coach.reply(threadId, "general", null, "normal", onDelta = if (stream) { _ -> } else null)

    private suspend fun lastAssistant(): String = dao.recentChat(threadId, 10).first().content

    @Test
    fun serverErrorIsRetriedAndSucceeds() = runBlocking {
        responses += fail(HttpError(500, "busy"))
        responses += ok("Hello")
        assertEquals("Hello", reply())
        assertEquals(2, httpCalls.get())
        assertEquals(listOf(800L), delays)
    }

    @Test
    fun rateLimitHonoursRetryAfterHeader() = runBlocking {
        responses += fail(HttpError(429, "slow down", 3))
        responses += ok("Hello")
        assertEquals("Hello", reply())
        assertEquals(2, httpCalls.get())
        assertEquals(listOf(3000L), delays)
    }

    @Test
    fun threeFailedAttemptsShowFriendlyServiceError() = runBlocking {
        repeat(3) { responses += fail(HttpError(503, "down")) }
        assertNull(reply())
        assertEquals(3, httpCalls.get())
        assertEquals(listOf(800L, 1600L), delays)
        assertTrue(lastAssistant().contains(ctx.getString(R.string.data_ai_service_trouble)))
    }

    @Test
    fun authErrorsAndOfflineAreNotRetried() = runBlocking {
        responses += fail(HttpError(401, "bad key"))
        assertNull(reply())
        assertEquals(1, httpCalls.get())
        assertTrue(delays.isEmpty())
        assertTrue(lastAssistant().contains(ctx.getString(R.string.data_ai_bad_key)))

        Coach.onlineCheck = { false }
        httpCalls.set(0)
        assertNull(reply())
        assertEquals(0, httpCalls.get())
        assertTrue(delays.isEmpty())
        assertFalse(lastAssistant().contains("HTTP"))
    }

    @Test
    fun retryDelayIsCappedExponentialBackoff() {
        assertEquals(800L, coach.retryDelayMs(HttpError(500, "x"), 1))
        assertEquals(1600L, coach.retryDelayMs(HttpError(500, "x"), 2))
        assertEquals(5000L, coach.retryDelayMs(HttpError(429, "x", 5), 1))
        assertEquals(8000L, coach.retryDelayMs(HttpError(429, "x", 60), 1))
        assertEquals(800L, coach.retryDelayMs(HttpError(429, "x", 0), 1))
        assertEquals(800L, coach.retryDelayMs(HttpError(429, "x"), 1))
    }

    @Test
    fun streamServerErrorFallsBackToCompletion() = runBlocking {
        Coach.streamOverride = { _, _ -> throw HttpError(502, "bad gateway") }
        responses += ok("Fallback answer")
        assertEquals("Fallback answer", reply(stream = true))
        assertEquals(1, httpCalls.get())
    }

    @Test
    fun streamRateLimitFallsBackToRetryingCompletion() = runBlocking {
        Coach.streamOverride = { _, _ -> throw HttpError(429, "slow", 1) }
        responses += fail(HttpError(503, "busy"))
        responses += ok("Second try")
        assertEquals("Second try", reply(stream = true))
        assertEquals(2, httpCalls.get())
        assertEquals(listOf(800L), delays)
    }

    @Test
    fun partialStreamIsNotRestartedByFallback() = runBlocking {
        Coach.streamOverride = { _, onDelta ->
            onDelta("Par")
            throw HttpError(500, "cut")
        }
        assertNull(reply(stream = true))
        assertEquals(0, httpCalls.get())
        assertTrue(lastAssistant().contains(ctx.getString(R.string.data_ai_service_trouble)))
    }

    @Test
    fun streamNonHttpFailureFallsBackToCompletion() = runBlocking {
        Coach.streamOverride = { _, _ -> throw IOException("empty stream") }
        responses += ok("Plain answer")
        assertEquals("Plain answer", reply(stream = true))
        assertEquals(1, httpCalls.get())
    }

    @Test
    fun lookupsRunInParallelUpToFourAndKeepOrder() = runBlocking {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        Coach.lookupCall = { _, _, q, date, meal, planned ->
            val n = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, n) }
            delay(80)
            active.decrementAndGet()
            Texture.lookup(q, date, meal, planned)
        }
        var got: List<FoodMatch>? = null
        val tags = (1..4).joinToString("\n") { i ->
            "<item>{\"desc\":\"Food $i\",\"grams\":${i * 50},\"estKcal\":100,\"estProtein\":10,\"estCarbs\":10,\"estFat\":1}</item>"
        }
        val out = coach.applyActions(tags, "four foods", null, onItems = { got = it })
        assertFalse(out.contains("<item>"))
        val items = got!!
        assertEquals(listOf("Food 1", "Food 2", "Food 3", "Food 4"), items.map { it.displayName })
        assertEquals(listOf(50, 100, 150, 200), items.map { it.grams })
        assertEquals(4, maxActive.get())
        assertTrue(items.all { it.kcal > 0 })
    }

    @Test
    fun dishTotalWeightScalesAfterParallelLookupAndKeepsOrder() = runBlocking {
        var got: List<FoodMatch>? = null
        val raw = "<dish>{\"name\":\"Bowl\",\"grams\":400,\"meal\":\"lunch\",\"ingredients\":[" +
            "{\"desc\":\"Rice\",\"grams\":200,\"estKcal\":130,\"estProtein\":3,\"estCarbs\":28,\"estFat\":0}," +
            "{\"desc\":\"Chicken\",\"grams\":300,\"estKcal\":165,\"estProtein\":31,\"estCarbs\":0,\"estFat\":4}]}</dish>"
        coach.applyActions(raw, "bowl", null, onItems = { got = it })
        val items = got!!
        assertEquals(listOf("Rice", "Chicken"), items.map { it.displayName })
        assertEquals(400, items.sumOf { it.grams })
        assertEquals(1, items.map { it.dishKey }.distinct().size)
        assertTrue(items.all { it.dishKey.isNotBlank() && it.dishName == "Bowl" })
    }

    @Test
    fun noLookupHappensForPlainAnswer() = runBlocking {
        val calls = AtomicInteger(0)
        Coach.lookupCall = { _, _, _, _, _, _ -> calls.incrementAndGet(); error("should not be called") }
        httpCalls.set(0)
        responses += ok("Just an answer")
        assertEquals("Just an answer", reply())
        assertEquals(0, calls.get())
    }

    @Test
    fun truncatedDishReplyIsRetriedWithMoreTokensAndShowsCard() = runBlocking {
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req ->
            httpCalls.incrementAndGet()
            val b = okio.Buffer()
            req.body?.writeTo(b)
            bodies += b.readUtf8()
            (responses.removeFirstOrNull() ?: error("unexpected HTTP call")).invoke()
        }
        Coach.lookupCall = webSourceLookup()
        val cut = "Hier ist deine Mahlzeit.\n<dish>{\"name\":\"Bowl\",\"meal\":\"lunch\",\"ingredients\":[" +
            "{\"desc\":\"Reis\",\"grams\":150,\"kcal100\":130,\"protein100\":3,\"carbs100\":28,\"fat100\":0.3}," +
            "{\"desc\":\"H\u00E4hnchen"
        val good = "Hier ist deine Mahlzeit.\n<dish>{\"name\":\"Bowl\",\"meal\":\"lunch\",\"ingredients\":[" +
            "{\"desc\":\"Reis\",\"grams\":150,\"kcal100\":130,\"protein100\":3,\"carbs100\":28,\"fat100\":0.3}," +
            "{\"desc\":\"H\u00E4hnchen\",\"grams\":120,\"kcal100\":165,\"protein100\":31,\"carbs100\":0,\"fat100\":3.6}]}</dish>"
        responses += ok(cut, finish = "length")
        responses += ok(good)
        var got: List<FoodMatch>? = null
        val out = coach.reply(threadId, "nutrition", null, "normal", onItems = { got = it })
        assertEquals(2, httpCalls.get())
        val items = got!!
        assertEquals(listOf("Reis", "H\u00E4hnchen"), items.map { it.displayName })
        assertTrue(items.all { it.dishName == "Bowl" && it.dishKey.isNotBlank() })
        assertTrue(out!!.contains("ready for confirmation"))
        assertFalse(out.contains("<dish>"))
        // First call had the normal budget; the retry asks for more tokens and for complete tags.
        assertTrue(bodies[0].contains("\"max_tokens\":2000"))
        assertTrue(bodies[1].contains("\"max_tokens\":3200"))
        assertTrue(bodies[1].contains("cut off"))
    }

    @Test
    fun unreadableFoodTagAfterRetriesShowsWarningInsteadOfSilence() = runBlocking {
        responses += ok("Ich trage es ein.\n<item>{kaputt}</item>")
        responses += ok("Ich trage es ein.\n<item>{kaputt}</item>")
        responses += ok("Ich trage es ein.\n<item>{kaputt}</item>")
        var got: List<FoodMatch>? = null
        val out = coach.reply(threadId, "nutrition", null, "normal", onItems = { got = it })
        assertNull(got)
        assertEquals(3, httpCalls.get())
        assertTrue(out!!.contains(ctx.getString(R.string.data_coach_food_tag_unreadable)))
        assertFalse(out.contains("<item>"))
    }

    @Test
    fun legacyFoodTagIsRetriedAsItemTag() = runBlocking {
        Coach.lookupCall = webSourceLookup()
        responses += ok("Fr\u00FChst\u00FCck.\n<food>{\"desc\":\"Oats\",\"grams\":80,\"kcal100\":380,\"protein100\":13,\"carbs100\":67,\"fat100\":7}</food>")
        responses += ok("Fr\u00FChst\u00FCck.\n```json\n<item>{\"desc\":\"Oats\",\"grams\":80,\"kcal100\":380,\"protein100\":13,\"carbs100\":67,\"fat100\":7,}</item>\n```")
        var got: List<FoodMatch>? = null
        val out = coach.reply(threadId, "nutrition", null, "normal", onItems = { got = it })
        assertEquals(2, httpCalls.get())
        assertEquals("Oats", got!!.single().displayName)
        assertEquals(80, got!!.single().grams)
        assertFalse(out!!.contains("<food>"))
        assertFalse(out.contains("<item>"))
    }

    @Test
    fun codeFenceAndTrailingCommaFoodTagNeedsNoRetry() = runBlocking {
        Coach.lookupCall = webSourceLookup()
        val raw = "Fertig.\n```json\n<item>{\"desc\":\"Apfel\",\"grams\":150,\"kcal100\":52,\"protein100\":0.3,\"carbs100\":14,\"fat100\":0.2,}</item>\n```"
        responses += ok(raw)
        var got: List<FoodMatch>? = null
        coach.reply(threadId, "nutrition", null, "normal", onItems = { got = it })
        assertEquals(1, httpCalls.get())
        assertEquals("Apfel", got!!.single().displayName)
        assertEquals(150, got!!.single().grams)
    }

    @Test
    fun streamedTruncatedFoodTagIsRetried() = runBlocking {
        var calls = 0
        Coach.streamOverride = { _, onDelta ->
            calls++
            if (calls == 1) "Klar.\n<item>{\"desc\":\"Apfel\",\"grams\":150" else {
                val full = "Klar.\n<item>{\"desc\":\"Apfel\",\"grams\":150,\"kcal100\":52,\"protein100\":0.3,\"carbs100\":14,\"fat100\":0.2}</item>"
                onDelta(full)
                full
            }
        }
        Coach.lookupCall = webSourceLookup()
        var got: List<FoodMatch>? = null
        val out = coach.reply(threadId, "nutrition", null, "normal", onDelta = { }, onItems = { got = it })
        assertEquals(2, calls)
        assertEquals(0, httpCalls.get())
        assertEquals("Apfel", got!!.single().displayName)
        assertTrue(out!!.contains("confirm it in the card"))
    }

    @Test
    fun gemini25FlashOnGoogleDisablesThinkingAndOtherModelsDoNot() {
        val google = "https://generativelanguage.googleapis.com/v1beta/openai"
        val payload = buildJsonObject { put("model", "gemini-2.5-flash") }
        val flash = Coach(ctx, AiSettings("k", google, "gemini-2.5-flash")).tunedPayload(payload)
        assertEquals("none", flash["reasoning_effort"].toString().trim('"'))
        val lite = Coach(ctx, AiSettings("k", google, "gemini-2.5-flash-lite")).tunedPayload(payload)
        assertEquals("none", lite["reasoning_effort"].toString().trim('"'))
        assertNull(Coach(ctx, AiSettings("k", google, "gemini-2.5-pro")).tunedPayload(payload)["reasoning_effort"])
        assertNull(Coach(ctx, AiSettings("k", google, "gemini-3-flash")).tunedPayload(payload)["reasoning_effort"])
        assertNull(Coach(ctx, AiSettings("k", "https://api.openai.com/v1", "gemini-2.5-flash")).tunedPayload(payload)["reasoning_effort"])
        // OpenRouter routes the same model to Google, so thinking is switched off there too.
        assertEquals("none", Coach(ctx, AiSettings("k", "https://openrouter.ai/api/v1", "gemini-2.5-flash")).tunedPayload(payload)["reasoning_effort"].toString().trim('"'))
        // An explicit setting from a caller is never overwritten.
        val explicit = buildJsonObject { put("reasoning_effort", "low") }
        assertEquals("low", Coach(ctx, AiSettings("k", google, "gemini-2.5-flash")).tunedPayload(explicit)["reasoning_effort"].toString().trim('"'))
    }

    @Test
    fun gemini25FlashRequestBodySendsNoThinking() = runBlocking {
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req ->
            httpCalls.incrementAndGet()
            val b = okio.Buffer()
            req.body?.writeTo(b)
            bodies += b.readUtf8()
            (responses.removeFirstOrNull() ?: error("unexpected HTTP call")).invoke()
        }
        val g = Coach(ctx, AiSettings("test-key", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"))
        responses += ok("Hallo")
        assertEquals("Hallo", g.reply(threadId, "general", null, "normal"))
        assertTrue(bodies.single().contains("\"reasoning_effort\":\"none\""))
        assertTrue(bodies.single().contains("\"max_tokens\":2000"))
    }

    @Test
    fun finishReasonLengthWithoutFoodRetriesOnce() = runBlocking {
        responses += ok("Ein halber Satz", finish = "length")
        responses += ok("Ein ganzer Satz.")
        assertEquals("Ein ganzer Satz.", reply())
        assertEquals(2, httpCalls.get())
    }

    @Test
    fun tolerantFoodTagCaseAttributesAndMissingCloseShowCardWithoutRetry() = runBlocking {
        Coach.lookupCall = webSourceLookup()
        val raw = "Notiert.\n<DISH meal=\"lunch\">{\"name\":\"Bowl\",\"ingredients\":[{\"desc\":\"Reis\",\"grams\":150}]}</DISH>\n<item grams=\"120\">{\"desc\":\"Apfel\"}"
        responses += ok(raw)
        var got: List<FoodMatch>? = null
        val out = coach.reply(threadId, "nutrition", null, "normal", onItems = { got = it })
        assertEquals(1, httpCalls.get())
        val items = got!!
        assertEquals(listOf("Reis", "Apfel"), items.map { it.displayName })
        assertEquals("Bowl", items.first().dishName)
        assertTrue(out!!.contains("ready for confirmation"))
        assertFalse(out.contains("<DISH>") || out.contains("<item"))
    }

    @Test
    fun claimedFoodLogWithoutTagIsRetriedWithMissingTagInstruction() = runBlocking {
        Coach.lookupCall = webSourceLookup()
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req ->
            httpCalls.incrementAndGet()
            val b = okio.Buffer()
            req.body?.writeTo(b)
            bodies += b.readUtf8()
            (responses.removeFirstOrNull() ?: error("unexpected HTTP call")).invoke()
        }
        responses += ok("Ich habe deinen Apfel mit 150 g eingetragen.")
        responses += ok("Erledigt.\n<item>{\"desc\":\"Apfel\",\"grams\":150,\"kcal100\":52,\"protein100\":0.3,\"carbs100\":14,\"fat100\":0.2}</item>")
        var got: List<FoodMatch>? = null
        val out = coach.ask("Ich hatte einen Apfel", "nutrition", threadId, onItems = { got = it })
        assertEquals(2, httpCalls.get())
        assertEquals("Apfel", got!!.single().displayName)
        assertTrue(bodies[1].contains("contained no food tag"))
        assertFalse(out!!.contains("eingetragen"))
    }

    @Test
    fun missingFoodTagAfterRetriesShowsWarningInsteadOfSilence() = runBlocking {
        responses += ok("Ich habe deinen Apfel mit 150 g eingetragen.")
        responses += ok("Ich habe deinen Apfel mit 150 g eingetragen.")
        responses += ok("Ich habe deinen Apfel mit 150 g eingetragen.")
        var got: List<FoodMatch>? = null
        val out = coach.ask("Ich hatte einen Apfel", "nutrition", threadId, onItems = { got = it })
        assertNull(got)
        assertEquals(3, httpCalls.get())
        assertTrue(out!!.contains(ctx.getString(R.string.data_coach_food_tag_unreadable)))
        assertFalse(out.contains("<item>"))
    }

    @Test
    fun brokenFoodTagGetsSecondRetryWithEvenMoreTokens() = runBlocking {
        val bodies = mutableListOf<String>()
        Coach.httpCall = { req ->
            httpCalls.incrementAndGet()
            val b = okio.Buffer()
            req.body?.writeTo(b)
            bodies += b.readUtf8()
            (responses.removeFirstOrNull() ?: error("unexpected HTTP call")).invoke()
        }
        Coach.lookupCall = webSourceLookup()
        responses += ok("Klar.\n<item>{\"desc\":\"Apfel\"")
        responses += ok("Klar.\n<item>{\"desc\":\"Apfel\"")
        responses += ok("Klar.\n<item>{\"desc\":\"Apfel\",\"grams\":150,\"kcal100\":52,\"protein100\":0.3,\"carbs100\":14,\"fat100\":0.2}</item>")
        var got: List<FoodMatch>? = null
        coach.ask("Ich hatte einen Apfel", "nutrition", threadId, onItems = { got = it })
        assertEquals(3, httpCalls.get())
        assertEquals("Apfel", got!!.single().displayName)
        assertTrue(bodies[1].contains("\"max_tokens\":3200"))
        assertTrue(bodies[2].contains("\"max_tokens\":4000"))
        assertTrue(bodies[2].contains("incomplete or invalid food tag"))
    }

    @Test
    fun applyActionsReviewsAllItemsBeforeShowingTheCard() = runBlocking {
        var reviewedDesc: List<String> = emptyList()
        Coach.lookupCall = webSourceLookup()
        Coach.reviewCall = { _, items, _, _ ->
            reviewedDesc = items.map { it.query.desc }
            items.mapIndexed { i, m ->
                if (i == 0) FoodLookup.applyReviews(
                    listOf(m), listOf(NutritionReview(ok = false, issue = "Falsches Produkt", fix = Per100Estimate(52.0, 0.3, 14.0, 0.2))),
                    "AI", "generic"
                ).single() else m
            }
        }
        val raw = "<item>{\"desc\":\"Apfel\",\"grams\":150}</item>\n" +
            "<log_dish>{\"name\":\"Bowl\",\"grams\":200,\"ingredients\":[{\"desc\":\"Reis\",\"grams\":200,\"kcal100\":130,\"protein100\":3,\"carbs100\":28,\"fat100\":0.3}]}</log_dish>"
        var got: List<FoodMatch>? = null
        coach.applyActions(raw, "Apfel und Bowl", null, onItems = { got = it })
        // One review call covers every hit of the reply, including <log_dish> ingredients.
        assertEquals(listOf("Apfel", "Reis"), reviewedDesc)
        val items = got!!
        assertTrue(items[0].aiCorrected)
        assertEquals("Falsches Produkt", items[0].aiNote)
        assertEquals(52.0, items[0].chosen.kcal100, 0.01)
        // <log_dish> ingredients are estimate items from their own values; they go through the review too.
        assertEquals(LOOKUP_SOURCE_ESTIMATE, items[1].chosen.source)
        assertEquals("Bowl", items[1].dishName)
    }

    /** Minimal estimate match for fake lookups (same math as FoodLookup.recalc). */
    private object Texture {
        fun lookup(
            q: com.example.healthcoach.data.LookupQuery, date: String, meal: String, planned: Boolean
        ): FoodMatch {
            val chosen = LookupCandidate(
                name = q.desc, source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = "Estimate",
                kcal100 = 100.0, protein100 = 10.0, carbs100 = 10.0, fat100 = 1.0
            )
            val base = FoodMatch(
                query = q, date = date, meal = meal, planned = planned, chosen = chosen, alternatives = emptyList(),
                grams = q.grams.coerceAtLeast(1), kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
            )
            return FoodLookup.recalc(base, base.grams, chosen)
        }
    }
}
