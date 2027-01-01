package com.example.healthcoach.ai

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.R
import com.example.healthcoach.data.*
import com.example.healthcoach.notify.ReminderControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoachAccessTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private lateinit var coach: Coach
    private lateinit var tokens: Tokens
    private val today = LocalDate.now()
    private val zone = ZoneId.systemDefault()

    @After
    fun tearDown() {
        Coach.resetHooks()
        ActionLog.resetHooks()
    }

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        tokens = Tokens(ctx)
        coach = Coach(ctx, AiSettings("test-key", "https://ai.test/v1", "test-model"))
        // Cards in these tests must not trigger an extra review HTTP call.
        Coach.reviewCall = { _, items, _, _ -> items }
    }

    private fun requestJson(req: Request): JsonObject {
        val body = Buffer()
        req.body!!.writeTo(body)
        return Json.parseToJsonElement(body.readUtf8()).jsonObject
    }

    private fun ts(daysAgo: Int): Long =
        today.minusDays(daysAgo.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private suspend fun seedEverything() {
        tokens.put("profile", "Vegetarisch, 34 Jahre, 180 cm, Bürojob")
        tokens.put("coach_facts", "Mag keine Pilze; trainiert Push/Pull/Legs")
        tokens.put("height_cm", 180L)
        dao.addCustom(CustomFood(name = "Eiweißbrei", kcal = 320.0, protein = 28.0, carbs = 35.0, fat = 8.0, fiber = 5.0))
        tokens.put("recipes_json", recipesPut(listOf(SavedRecipe("Chili", 4, 420.0, 35.0, 40.0, 12.0, 9.0, "Hack, Bohnen, Tomaten", 1L))))
        FoodShortcuts.upsert(tokens, FoodShortcut(phrase = "mein shake", name = "Protein Shake", kcal = 260.0, protein = 30.0, carbs = 20.0, fat = 6.0, grams = 400, meal = "snack"))
        dao.addPortion(Portion(foodKey = "haferflocken", label = "Schüssel", grams = 60))
        dao.addCachedProduct(CachedProduct(name = "Skyr Natur", brand = "Migros", source = "web", kcal100 = 63.0, protein100 = 11.0, carbs100 = 4.0, fat100 = 0.2, fiber100 = 0.0, sugar100 = 4.0, sodium100 = 40.0))
        dao.addTemplate(MealTemplate(name = "Frühstück Standard", meal = "breakfast", items = encodeItems(listOf(Food(date = "", text = "Oats", kcal = 220.0, protein = 8.0, carbs = 38.0, fat = 4.0, fiber = 6.0, grams = 60)))))
        dao.addRoutine(Routine(name = "Push Tag", createdTs = 1L, items = "Bench Press: 80x8, 80x8\nTrizeps: 30x12"))
        dao.addMeasurement(Measurement(date = today.minusDays(2).toString(), ts = ts(2), waistCm = 82.5, hipCm = 95.0, armCm = 34.0))
        dao.addWater(WaterEntry(date = today.minusDays(10).toString(), amountMl = 450, ts = ts(10)))
        dao.addFast(Fast(startTs = ts(5), endTs = ts(5) + 16 * 3600_000L, goalMin = 960))
        dao.addPlan(PlanEntry(date = today.minusDays(20).toString(), meal = "dinner", name = "Alter Plan Linsensuppe", kcal = 420.0, protein = 24.0, carbs = 55.0, fat = 10.0))
        dao.addShopping(ShoppingItem(name = "Linsen", amount = "500 g", done = true, createdTs = 1L))
        dao.addReport(Report(weekStart = today.minusDays(14).toString(), createdTs = 5L, text = "Alter Wochenbericht Inhalt", kind = "weekly"))
        TrainingFlags.add(tokens, TrainingFlag(id = "pain-bench-1", date = today.minusDays(3).toString(), exercise = "Bankdrücken", kind = "pain", note = "Schulter zieht", createdTs = 1L))
        WeeklyFocusStore.saveCurrent(tokens, WeeklyFocus(today.minusDays(7).toString(), listOf(FocusItem(FocusKind.PROTEIN_DAYS, 5))))
        MinimumDayStore.save(tokens, setOf(MinAction.MEAL, MinAction.MOVE_10))
        tokens.put("rem_meals", 1L); tokens.put("rem_quiet_enabled", 1L)
        dao.upsertBody(listOf(Body(ts(8), 90.0, null, null, "manual"), Body(ts(2), 81.0, 18.0, 36.0, "manual")))
    }

    @Test
    fun fullPromptContainsSavedCompanionDataAndReadDocs() = runBlocking {
        seedEverything()
        val p = coach.buildSystemPrompt("nutrition", null, actions = true, dataDays = 30, bodyDays = 365)
        listOf(
            "EXTENDED DATA ACCESS", "<read>", "EXTENDED ACTIONS", "log_template", "log_shortcut", "log_recipe",
            "delete_report", "edit_water", "edit_weight", "weekly_focus", "minimum_day", "training_flag",
            "Eiweißbrei", "Chili", "mein shake", "Protein Shake", "haferflocken", "Skyr Natur", "Frühstück Standard",
            "Push Tag", "82.5", "450 ml", "Linsensuppe", "Linsen", "Alter Wochenbericht Inhalt",
            "PROTEIN_DAYS", "MOVE_10", "Bankdrücken",
            "PROFILE, MEMORY, GOALS", "Vegetarisch", "DATA CHECK ISSUES", "weight_jump"
        ).forEach { needle -> assertTrue("Prompt missing: $needle", p.contains(needle)) }
    }

    @Test
    fun chatModeReadToolsDoNotLeakIntoReports() = runBlocking {
        seedEverything()
        val chat = coach.buildSystemPrompt("general", null, actions = false, readTools = true)
        assertTrue(chat.contains("EXTENDED DATA ACCESS"))
        assertTrue(chat.contains("<read>"))
        assertTrue(chat.contains("No data-changing actions exist"))
        assertTrue(chat.contains("Eiweißbrei"))
        assertFalse(chat.contains("<water>{\"ml\":250"))
        val report = coach.buildSystemPrompt("general", null, actions = false, dataDays = 60, bodyDays = 90)
        assertFalse(report.contains("EXTENDED DATA ACCESS"))
        assertFalse(report.contains("<read>"))
        assertFalse(report.contains("Eiweißbrei"))
        assertTrue(report.contains("No data-changing actions exist"))
    }

    @Test
    fun readDataCoversOldRowsAndEverySection() = runBlocking {
        seedEverything()
        val oldFoodId = dao.addFood(Food(date = "2020-01-02", text = "Uraltes Müsli", kcal = 350.0, protein = 12.0, carbs = 55.0, fat = 8.0, meal = "breakfast", fiber = 7.0, sugar = 10.0, sodium = 90.0))
        Repo.addWorkout(ctx, Workout(id = 77L, date = "2020-01-03", startTs = ts(1), name = "Old Push", type = "WeightTraining", durationMin = 50, distanceKm = 0.0, kcal = 250.0, avgHr = 120.0, description = "Bench Press: 80x8", source = "manual"), listOf(WorkoutExercise("Bench Press", listOf(SetEntry(80.0, 8)))))
        val foodRead = coach.readData(Json.parseToJsonElement("""{"what":"food","from":"2020-01-01","to":"2020-01-31"}""").jsonObject, today)
        assertTrue(foodRead.contains("Uraltes Müsli"))
        assertTrue(foodRead.contains("#$oldFoodId"))
        assertTrue(foodRead.contains("fiber7 sugar10 sodium90"))
        val all = coach.readData(Json.parseToJsonElement("""{"what":"all","search":"","limit":500}""").jsonObject, today)
        listOf("FOOD", "WORKOUTS", "WATER", "BODY", "MEASUREMENTS", "DAILY", "MEAL_PLAN", "SHOPPING", "FASTING").forEach {
            assertTrue("all missing $it", all.contains("== $it =="))
        }
        assertTrue(all.contains("Old Push"))
        val workouts = coach.readData(Json.parseToJsonElement("""{"what":"workouts","id":77}""").jsonObject, today)
        assertTrue(workouts.contains("Bench Press: 80x8"))
        val search = coach.readData(Json.parseToJsonElement("""{"what":"food","search":"uraltes"}""").jsonObject, today)
        assertTrue(search.contains("Uraltes Müsli"))
        assertFalse(search.contains("Eiweißbrei"))
        val limited = coach.readData(Json.parseToJsonElement("""{"what":"water","limit":1}""").jsonObject, today)
        assertTrue(limited.contains("450"))
        val recipes = coach.readData(Json.parseToJsonElement("""{"what":"recipes"}""").jsonObject, today)
        assertTrue(recipes.contains("Chili"))
        val reports = coach.readData(Json.parseToJsonElement("""{"what":"reports"}""").jsonObject, today)
        assertTrue(reports.contains("Alter Wochenbericht Inhalt"))
        val settings = coach.readData(Json.parseToJsonElement("""{"what":"settings"}""").jsonObject, today)
        assertTrue(settings.contains("Vegetarisch"))
        assertTrue(settings.contains("height: 180 cm"))
        val flags = coach.readData(Json.parseToJsonElement("""{"what":"flags"}""").jsonObject, today)
        assertTrue(flags.contains("Bankdrücken"))
        val counts = coach.readData(Json.parseToJsonElement("""{"what":"counts"}""").jsonObject, today)
        assertTrue(counts.contains("food="))
        val unknown = coach.readData(Json.parseToJsonElement("""{"what":"nope"}""").jsonObject, today)
        assertTrue(unknown.contains("Unknown section"))
    }

    @Test
    fun replyRunsReadToolLoopAndUpdatesData() = runBlocking {
        seedEverything()
        dao.addFood(Food(date = "2020-01-02", text = "Uraltes Müsli", kcal = 350.0, protein = 12.0, carbs = 55.0, fat = 8.0, meal = "breakfast"))
        val threadId = dao.addThread(ChatThread(title = "Test", createdTs = 1L, context = "general"))
        dao.addChat(Chat(role = "user", content = "Was habe ich am 2. Januar 2020 gegessen?", ts = 1L, context = "general", threadId = threadId))
        val captures = mutableListOf<JsonObject>()
        var calls = 0
        Coach.onlineCheck = { true }
        Coach.httpCall = { req ->
            captures += requestJson(req)
            calls++
            val content = if (calls == 1) {
                """<read>{"what":"food","from":"2020-01-01","to":"2020-01-02"}</read>"""
            } else {
                """Du hast damals Uraltes Müsli gegessen. <water>{"ml":250}</water>"""
            }
            buildJsonObject {
                put("choices", buildJsonArray { add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) }) })
            }
        }
        val answer = coach.reply(threadId, "general", null, "normal")
        assertNotNull(answer)
        assertTrue(answer!!.contains("Uraltes Müsli"))
        // A write after a read based on external data is held until the user confirms it.
        assertEquals(0, dao.waterTotalNow(today.toString()))
        assertFalse(answer.contains("<water>"))
        val pending = PendingAiActionStore.load(tokens)
        assertEquals(1, pending.size)
        assertTrue(pending.single().tag.contains("<water>"))
        val confirmed = coach.applyActions(pending.joinToString("\n") { it.tag }, "confirm", null, confirmSensitive = true)
        assertTrue(confirmed, confirmed.contains(ctx.getString(R.string.data_coach_water_logged, 250)))
        assertEquals(250, dao.waterTotalNow(today.toString()))
        assertFalse(answer.contains("<read>"))
        assertFalse(answer.contains("DATA ACCESS RESULT"))
        val first = captures[0]
        val system = first["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(system.contains("EXTENDED DATA ACCESS"))
        assertEquals(1, Regex("PROFILE, MEMORY, GOALS & REMINDER SETTINGS").findAll(system).count())
        assertFalse(system.contains("Uraltes Müsli"))
        val second = captures[1]
        val msgs = second["messages"]!!.jsonArray
        assertTrue(msgs.last().jsonObject["content"]!!.jsonPrimitive.content.contains("Uraltes Müsli"))
        assertTrue(msgs.last().jsonObject["content"]!!.jsonPrimitive.content.contains("DATA ACCESS RESULT"))
        val saved = dao.recentChat(threadId, 5).first()
        assertEquals("assistant", saved.role)
        assertFalse(saved.content.contains("<read>"))
        assertTrue(saved.content.contains("Uraltes Müsli"))
    }

    @Test
    fun replyReadToolWorksInAnswersOnlyMode() = runBlocking {
        seedEverything()
        dao.addFood(Food(date = "2020-01-02", text = "Altes Brot", kcal = 200.0, protein = 6.0, carbs = 40.0, fat = 2.0, meal = "breakfast"))
        val threadId = dao.addThread(ChatThread(title = "Chat", createdTs = 1L, context = "general"))
        dao.addChat(Chat(role = "user", content = "Was war am 2.1.2020?", ts = 1L, context = "general", threadId = threadId))
        var calls = 0
        Coach.onlineCheck = { true }
        Coach.httpCall = {
            calls++
            val content = if (calls == 1) """<read>{"what":"food","from":"2020-01-01","to":"2020-01-02"}</read>"""
            else """Am 2.1.2020 gab es Altes Brot. <water>{"ml":500}</water>"""
            buildJsonObject { put("choices", buildJsonArray { add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) }) }) }
        }
        val answer = coach.reply(threadId, "general", null, "normal", actionsAllowed = false)
        assertNotNull(answer)
        assertTrue(answer!!.contains("Altes Brot"))
        assertFalse(answer.contains("<water>"))
        assertEquals(0, dao.waterTotalNow(today.toString()))
    }

    @Test
    fun extendedEditsAndDeletesUndoCleanly() = runBlocking {
        // Workout with distance, HR, type + edit + undo
        coach.applyActions("""<workout>{"name":"Lauf","type":"Running","durationMin":30,"distanceKm":5.2,"avgHr":150,"kcal":300}</workout>""", "x", null)
        val w = dao.allWorkoutsList().single()
        assertEquals(5.2, w.distanceKm, 0.001); assertEquals(150.0, w.avgHr, 0.001); assertEquals("Running", w.type)
        coach.applyActions("""<edit_workout>{"id":${w.id},"distanceKm":6.0,"avgHr":148}</edit_workout>""", "x", null)
        assertEquals(6.0, dao.workoutById(w.id)!!.distanceKm, 0.001)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(5.2, dao.workoutById(w.id)!!.distanceKm, 0.001)

        // Water add, edit, delete gate, delete, undo
        coach.applyActions("""<water>{"ml":300}</water>""", "x", null)
        val wid = dao.allWater().single().id
        coach.applyActions("""<edit_water>{"id":$wid,"ml":450}</edit_water>""", "x", null)
        assertEquals(450, dao.waterById(wid)!!.amountMl)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(300, dao.waterById(wid)!!.amountMl)
        var held: List<PendingAiAction>? = null
        val gateOut = coach.applyActions("""<delete_water>{"id":$wid}</delete_water>""", "x", null, onSensitive = { held = it })
        assertTrue(dao.waterById(wid) != null)
        assertEquals(1, held!!.size)
        assertTrue(gateOut.contains(ctx.resources.getQuantityString(R.plurals.data_coach_actions_waiting, 1, 1)))
        coach.applyActions("""<delete_water>{"id":$wid}</delete_water>""", "x", null, confirmSensitive = true)
        assertNull(dao.waterById(wid))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertNotNull(dao.waterById(wid))

        // Weight with muscle, edit ts, undo, delete, HC locked
        coach.applyActions("""<weight>{"kg":82.5,"fat":18.0,"muscle":36.5}</weight>""", "x", null)
        val body = dao.allBody().single()
        assertEquals(36.5, body.muscleKg!!, 0.001)
        coach.applyActions("""<edit_weight>{"ts":${body.ts},"kg":81.8,"muscle":37.0}</edit_weight>""", "x", null)
        assertEquals(81.8, dao.bodyAt(body.ts)!!.weightKg!!, 0.001)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(82.5, dao.bodyAt(body.ts)!!.weightKg!!, 0.001)
        coach.applyActions("""<delete_weight>{"ts":${body.ts}}</delete_weight>""", "x", null, confirmSensitive = true)
        assertTrue(dao.allBody().isEmpty())
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, dao.allBody().size)
        val hcTs = ts(1)
        dao.upsertBody(listOf(Body(hcTs, 80.0, null, null, "health_connect")))
        val hcOut = coach.applyActions("""<delete_weight>{"ts":$hcTs}</delete_weight>""", "x", null, confirmSensitive = true)
        assertTrue(hcOut.contains(ctx.getString(R.string.data_coach_weight_hc_locked)))
        assertNotNull(dao.bodyAt(hcTs))

        // Measurements add, edit, delete + undo
        coach.applyActions("""<measurement>{"waist":82,"hip":95}</measurement>""", "x", null)
        val m = dao.allMeasurements().single()
        coach.applyActions("""<edit_measurement>{"id":${m.id},"waist":81,"arm":34}</edit_measurement>""", "x", null)
        assertEquals(81.0, dao.allMeasurements().single().waistCm, 0.001)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(82.0, dao.allMeasurements().single().waistCm, 0.001)
        coach.applyActions("""<delete_measurement>{"id":${m.id}}</delete_measurement>""", "x", null, confirmSensitive = true)
        assertTrue(dao.allMeasurements().isEmpty())
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, dao.allMeasurements().size)

        // Report delete gate + undo
        dao.addReport(Report(weekStart = "2026-01-05", createdTs = 1L, text = "Bericht Text", kind = "weekly"))
        val rid = dao.allReports().single().id
        var heldReport: List<PendingAiAction>? = null
        coach.applyActions("""<delete_report>{"id":$rid}</delete_report>""", "x", null, onSensitive = { heldReport = it })
        assertNotNull(heldReport)
        coach.applyActions("""<delete_report>{"id":$rid}</delete_report>""", "x", null, confirmSensitive = true)
        assertTrue(dao.allReports().isEmpty())
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Bericht Text", dao.allReports().single().text)
    }

    @Test
    fun savedItemsAndSettingsEditsUpdateAndUndo() = runBlocking {
        // Favorite update via id
        coach.applyActions("""<favorite>{"name":"Shake","kcal":250,"protein":30,"carbs":20,"fat":5}</favorite>""", "x", null)
        val fav = dao.allCustom().single()
        coach.applyActions("""<favorite>{"id":${fav.id},"name":"Shake","kcal":280,"protein":35}</favorite>""", "x", null)
        assertEquals(280.0, dao.allCustom().single().kcal, 0.001); assertEquals(35.0, dao.allCustom().single().protein, 0.001); assertEquals(20.0, dao.allCustom().single().carbs, 0.001)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(250.0, dao.allCustom().single().kcal, 0.001)

        // Template update
        coach.applyActions("""<template>{"name":"T","meal":"breakfast","items":[{"desc":"Oats","kcal":200,"protein":8,"carbs":30,"fat":4}]}</template>""", "x", null)
        val tpl = dao.allTemplates().single()
        coach.applyActions("""<template>{"id":${tpl.id},"name":"T2","meal":"lunch","items":[{"desc":"Rice","kcal":300,"protein":6,"carbs":60,"fat":2}]}</template>""", "x", null)
        assertEquals("T2", dao.allTemplates().single().name); assertTrue(dao.allTemplates().single().items.contains("Rice"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("T", dao.allTemplates().single().name)

        // Routine update
        coach.applyActions("""<routine>{"name":"R","items":"Bench Press: 80x8"}</routine>""", "x", null)
        val r = dao.allRoutines().single()
        coach.applyActions("""<routine>{"id":${r.id},"name":"R2","items":"Squat: 100x5"}</routine>""", "x", null)
        assertEquals("R2", dao.allRoutines().single().name)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("R", dao.allRoutines().single().name)

        // Plan update
        coach.applyActions("""<meal_plan>{"date":"${today.plusDays(1)}","meal":"lunch","name":"Bowl","kcal":500,"protein":35}</meal_plan>""", "x", null)
        val plan = dao.allPlan().single()
        coach.applyActions("""<meal_plan>{"id":${plan.id},"name":"Big Bowl","kcal":650,"servings":2}</meal_plan>""", "x", null)
        assertEquals("Big Bowl", dao.allPlan().single().name); assertEquals(200, dao.allPlan().single().servingsX100)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Bowl", dao.allPlan().single().name)

        // Shopping update, reopen, delete
        coach.applyActions("""<shopping>{"items":["Oats"]}</shopping>""", "x", null)
        val s = dao.allShopping().single()
        coach.applyActions("""<shopping>{"id":${s.id},"name":"Haferflocken","amount":"1 kg"}</shopping>""", "x", null)
        assertEquals("Haferflocken", dao.allShopping().single().name); assertEquals("1 kg", dao.allShopping().single().amount)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Oats", dao.allShopping().single().name)
        coach.applyActions("""<shopping>{"id":${s.id},"done":true}</shopping>""", "x", null)
        coach.applyActions("""<shopping>{"id":${s.id},"done":false}</shopping>""", "x", null)
        assertFalse(dao.allShopping().single().done)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertTrue(dao.allShopping().single().done)
        coach.applyActions("""<shopping>{"delete":true,"id":${s.id}}</shopping>""", "x", null, confirmSensitive = true)
        assertTrue(dao.allShopping().isEmpty())
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, dao.allShopping().size)

        // Goals height + undo
        coach.applyActions("""<set_goals>{"height":181}</set_goals>""", "x", null)
        assertEquals(181L, tokens.long("height_cm"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(0L, tokens.long("height_cm"))

        // Reminder controls + undo restores unset pause/quiet/cap
        coach.applyActions("""<reminder>{"quiet":true,"quiet_start":"21:30","quiet_end":"06:30","daily_cap":5,"pause":true}</reminder>""", "x", null)
        assertTrue(ReminderControls.quietEnabled(tokens))
        assertEquals(21 * 60 + 30, ReminderControls.quietStart(tokens))
        assertEquals(6 * 60 + 30, ReminderControls.quietEnd(tokens))
        assertEquals(5, ReminderControls.dailyCap(tokens))
        assertTrue(ReminderControls.isPaused(tokens))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertFalse(ReminderControls.quietEnabled(tokens))
        assertFalse(tokens.has(ReminderControls.QUIET_START))
        assertFalse(tokens.has(ReminderControls.DAILY_CAP))
        assertFalse(ReminderControls.isPaused(tokens))
        assertEquals(ReminderControls.DEFAULT_DAILY_CAP, ReminderControls.dailyCap(tokens))

        // Fasting start, edit/delete + undo
        coach.applyActions("""<fasting>{"action":"start","goalMin":900}</fasting>""", "x", null)
        val f = dao.allFasts().single()
        coach.applyActions("""<fasting>{"action":"edit","id":${f.id},"goalMin":960}</fasting>""", "x", null)
        assertEquals(960, dao.allFasts().single().goalMin)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(900, dao.allFasts().single().goalMin)
        coach.applyActions("""<fasting>{"action":"delete","id":${f.id}}</fasting>""", "x", null, confirmSensitive = true)
        assertTrue(dao.allFasts().isEmpty())
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, dao.allFasts().size)
    }

    @Test
    fun loggingSavedItemsAndCompanionWritesWork() = runBlocking {
        dao.addTemplate(MealTemplate(name = "Frühstück", meal = "breakfast", items = encodeItems(listOf(
            Food(date = "", text = "Oats", kcal = 220.0, protein = 8.0, carbs = 38.0, fat = 4.0, fiber = 6.0, grams = 60),
            Food(date = "", text = "Skyr", kcal = 120.0, protein = 20.0, carbs = 8.0, fat = 0.0, grams = 180)
        ))))
        FoodShortcuts.upsert(tokens, FoodShortcut(phrase = "mein shake", name = "Protein Shake", kcal = 260.0, protein = 30.0, carbs = 20.0, fat = 6.0, grams = 400, meal = "snack"))
        tokens.put("recipes_json", recipesPut(listOf(SavedRecipe("Chili", 4, 420.0, 35.0, 40.0, 12.0, 9.0, "Rezepttext", 1L))))
        val tplId = dao.allTemplates().single().id
        val out1 = coach.applyActions(
            """<log_template>{"id":$tplId}</log_template><log_shortcut>{"phrase":"mein shake"}</log_shortcut><log_recipe>{"name":"Chili","servings":2}</log_recipe>""",
            "log my usual", null
        )
        val foods = dao.allFood()
        assertEquals(4, foods.size)
        assertEquals(220.0, foods.first { it.text == "Oats" }.kcal, 0.001)
        assertEquals(260.0, foods.first { it.text == "Protein Shake" }.kcal, 0.001)
        assertEquals(840.0, foods.first { it.text == "Chili" }.kcal, 0.001)
        assertFalse(out1.contains("<log_"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(3, dao.allFood().size)

        // <log_dish> now goes through the confirmation queue like <dish>: nothing is saved before the user confirms.
        var bowlItems: List<FoodMatch>? = null
        coach.applyActions("""<log_dish>{"name":"Hausgemachte Bowl","meal":"lunch","ingredients":[{"desc":"Reis","grams":150,"kcal":195,"protein":4,"carbs":42,"fat":0.5},{"desc":"Hähnchen","grams":120,"kcal":198,"protein":37,"carbs":0,"fat":5}]}</log_dish>""", "x", null, onItems = { bowlItems = it })
        assertEquals(0, dao.allFood().count { it.dishId > 0 })
        assertEquals(2, bowlItems!!.size)
        val bowlIds = Repo.addMatchesWithIds(ctx, bowlItems!!)
        ActionLog.add(tokens, "food_added", "Hausgemachte Bowl", ActionUndo.idsJson(bowlIds))
        assertEquals(2, dao.allFood().count { it.dishId > 0 })
        assertEquals("Hausgemachte Bowl", dao.allDishes().single().name)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(0, dao.allFood().count { it.dishId > 0 })

        // Profile + memory + undo
        tokens.put("profile", "Alt")
        coach.applyActions("""<profile>{"text":"Neu, vegan"}</profile>""", "x", null)
        assertEquals("Neu, vegan", tokens.str("profile"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Alt", tokens.str("profile"))
        coach.applyActions("""<memory>{"text":"Allergie: Nüsse"}</memory>""", "x", null)
        assertEquals("Allergie: Nüsse", tokens.str("coach_facts"))
        coach.applyActions("""<memory>{"append":"Mag Tofu"}</memory>""", "x", null)
        assertTrue(tokens.str("coach_facts")!!.contains("Mag Tofu"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Allergie: Nüsse", tokens.str("coach_facts"))
        coach.applyActions("""<memory>{"clear":true}</memory>""", "x", null)
        assertNull(tokens.str("coach_facts"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Allergie: Nüsse", tokens.str("coach_facts"))

        // Recipe save/update/delete
        coach.applyActions("""<recipe>{"name":"Neues Rezept","servings":2,"kcal":500,"protein":30,"carbs":50,"fat":18,"fiber":7,"text":"Text"}</recipe>""", "x", null)
        assertTrue(recipesGet(tokens.str("recipes_json")).any { it.name == "Neues Rezept" })
        coach.applyActions("""<recipe>{"name":"Neues Rezept","kcal":520}</recipe>""", "x", null)
        assertEquals(520.0, recipesGet(tokens.str("recipes_json")).first { it.name == "Neues Rezept" }.kcal, 0.001)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(500.0, recipesGet(tokens.str("recipes_json")).first { it.name == "Neues Rezept" }.kcal, 0.001)
        coach.applyActions("""<recipe>{"delete":true,"name":"Neues Rezept"}</recipe>""", "x", null, confirmSensitive = true)
        assertFalse(recipesGet(tokens.str("recipes_json")).any { it.name == "Neues Rezept" })
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertTrue(recipesGet(tokens.str("recipes_json")).any { it.name == "Neues Rezept" })

        // Shortcut save/update/delete
        coach.applyActions("""<shortcut>{"phrase":"mein quark","name":"Quark","kcal":120,"protein":20,"carbs":8,"fat":1,"grams":200,"meal":"snack"}</shortcut>""", "x", null)
        assertTrue(FoodShortcuts.load(tokens).any { it.phrase == "mein quark" })
        coach.applyActions("""<shortcut>{"phrase":"mein quark","kcal":150}</shortcut>""", "x", null)
        assertEquals(150.0, FoodShortcuts.load(tokens).first { it.phrase == "mein quark" }.kcal, 0.001)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(120.0, FoodShortcuts.load(tokens).first { it.phrase == "mein quark" }.kcal, 0.001)
        coach.applyActions("""<shortcut>{"delete":true,"phrase":"mein quark"}</shortcut>""", "x", null, confirmSensitive = true)
        assertFalse(FoodShortcuts.load(tokens).any { it.phrase == "mein quark" })
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertTrue(FoodShortcuts.load(tokens).any { it.phrase == "mein quark" })

        // Training flag save/delete
        coach.applyActions("""<training_flag>{"kind":"pain","exercise":"Kniebeuge","note":"Knie"}</training_flag>""", "x", null)
        val flag = TrainingFlags.load(tokens).single()
        assertEquals("Kniebeuge", flag.exercise)
        coach.applyActions("""<training_flag>{"delete":true,"id":"${flag.id}"}</training_flag>""", "x", null, confirmSensitive = true)
        assertTrue(TrainingFlags.load(tokens).isEmpty())
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(1, TrainingFlags.load(tokens).size)

        // Weekly focus, minimum day, data check
        coach.applyActions("""<weekly_focus>{"items":[{"kind":"protein_days","target":5},{"kind":"workouts","target":4}]}</weekly_focus>""", "x", null)
        assertEquals(2, WeeklyFocusStore.loadCurrent(tokens)!!.items.size)
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertNull(WeeklyFocusStore.loadCurrent(tokens))
        coach.applyActions("""<weekly_focus>{"clear":true}</weekly_focus>""", "x", null)
        assertNull(WeeklyFocusStore.loadCurrent(tokens))
        coach.applyActions("""<minimum_day>{"actions":["MEAL","SLEEP_6"]}</minimum_day>""", "x", null)
        assertEquals(setOf(MinAction.MEAL, MinAction.SLEEP_6), MinimumDayStore.load(tokens))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals(DEFAULT_MIN_ACTIONS, MinimumDayStore.load(tokens))
        dao.upsertBody(listOf(Body(ts(8), 90.0, null, null), Body(ts(2), 80.0, null, null)))
        val issue = findDataIssues(dao.allBody(), dao.allWorkoutsList(), dao.allFood()).first { it.kind == "weight_jump" }
        coach.applyActions("""<data_check>{"action":"hide","id":"${issue.id}"}</data_check>""", "x", null)
        assertTrue(tokens.str("data_check_hidden")!!.contains(issue.id))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertNull(tokens.str("data_check_hidden"))
        coach.applyActions("""<data_check>{"action":"reset"}</data_check>""", "x", null)
        assertNull(tokens.str("data_check_hidden"))
    }

    @Test
    fun estimatePassUsesUserContextAndMicros() = runBlocking {
        tokens.put("profile", "Vegetarisch, laktosefrei")
        dao.addPortion(Portion(foodKey = "haferflocken", label = "Schüssel", grams = 60))
        dao.addCachedProduct(CachedProduct(name = "Haferdrink", source = "web", kcal100 = 45.0, protein100 = 1.0, carbs100 = 7.0, fat100 = 1.5, fiber100 = 0.8, sugar100 = 4.0, sodium100 = 40.0))
        val q = LookupQuery("Porridge", grams = 250, estPer100 = Per100Estimate(100.0, 4.0, 16.0, 2.5))
        val chosen = FoodLookup.estimateCandidate(q, "Estimate")!!
        val zero = FoodMatch(query = q, date = today.toString(), meal = "breakfast", planned = false, chosen = chosen, alternatives = emptyList(), grams = 250, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)
        val match = FoodLookup.recalc(zero, 250, chosen)
        var userPrompt = ""
        val out = coach.reviewNutrition(listOf(match), "Porridge mit Haferdrink") { payload ->
            userPrompt = payload["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content
            """{"items":[{"id":0,"ok":true,"issue":"","fix":{"kcal100":98,"protein100":4.2,"carbs100":15.5,"fat100":2.8,"fiber100":1.8,"sugar100":4.2,"sodium100":45}}]}"""
        }
        assertTrue(userPrompt.contains("USER CONTEXT"))
        assertTrue(userPrompt.contains("Vegetarisch, laktosefrei"))
        assertTrue(userPrompt.contains("haferflocken"))
        assertTrue(userPrompt.contains("Haferdrink"))
        assertTrue(userPrompt.contains("Confirmed products per 100 g"))
        assertTrue(userPrompt.contains("sodium"))
        assertFalse(userPrompt.contains("Banane"))
        // One-decimal tracking: 1.8 g fiber, 4.2 g sugar and 45 mg sodium per 100 g at 250 g.
        assertEquals(4.5, out[0].fiber, 0.001)
        assertEquals(10.5, out[0].sugar, 0.001)
        assertEquals(112.5, out[0].sodium, 0.001)
        val clamped = NutritionEstimate.sanitizePer100(100.0, 1.0, 10.0, 1.0, sugar = 40.0)!!
        assertTrue(clamped.sugar <= clamped.carbs)
    }

    @Test
    fun fullContextAndReadResultsStayWithinBudget() = runBlocking {
        val foods = (1..300).map { i ->
            Food(
                date = today.minusDays((i % 20).toLong()).toString(),
                text = "Sehr langes Testessen Nummer $i mit vielen Zusatzwoertern fuer den Budgettest",
                kcal = 300.0, protein = 20.0, carbs = 30.0, fat = 10.0, meal = "lunch", grams = 150
            )
        }
        dao.restoreFood(foods)
        dao.restoreWater((1..120).map { i ->
            WaterEntry(date = today.minusDays((i % 15).toLong()).toString(), amountMl = 250, ts = ts(i % 15) + i)
        })
        val context = coach.completeChatContext(today)
        assertTrue(context.length <= CHAT_CONTEXT_BUDGET_CHARS)
        assertTrue(context.contains("PROFILE, MEMORY, GOALS & REMINDER SETTINGS"))
        val tiny = coach.completeChatContext(today, 900)
        assertTrue(tiny.length <= 900)
        val prompt = coach.buildSystemPrompt("general", null, actions = true, dataDays = 30, bodyDays = 365)
        assertEquals(1, Regex("PROFILE, MEMORY, GOALS & REMINDER SETTINGS").findAll(prompt).count())
        val read = coach.readData(Json.parseToJsonElement("""{"what":"food","limit":500}""").jsonObject, today)
        assertTrue(read.length <= READ_RESULT_BUDGET_CHARS)
        assertTrue(read.contains("RESULT SHORTENED"))
        val recipes = coach.readData(Json.parseToJsonElement("""{"what":"recipes","id":1}""").jsonObject, today)
        assertTrue(recipes.contains("no rows"))
    }

    @Test
    fun completeChatContextIncludesLookProfileAndChecks() = runBlocking {
        val faceDesc = "Kurze Haare, leichter Bart, Rötung an den Wangen."
        val physDesc = "Frontale Aufnahme in Jacke, runde Schultern."
        LookProfileStore.save(tokens, LookProfile(faceShape = "oval", skinType = "oily", notes = "mag schlichte Kleidung"))
        LookAnalysisStore.add(tokens, LookAnalysis(
            id = "look1", createdTs = ts(1), date = today.minusDays(1).toString(), frontPath = "/tmp/f.jpg",
            scores = LookScores(70, 60, 80, 50, 90, 60, 70, 80), summary = "Gute Basis.", mogScore = 6.4,
            mogText = "Solide.", visualDescription = faceDesc
        ))
        LookPhysiqueStore.add(tokens, PhysiqueAnalysis(
            id = "phys1", createdTs = ts(0), date = today.toString(), photoPath = "/tmp/p.jpg",
            scores = PhysiqueScores(60, 55, 50, 45, 40, 65, 50, 70), rating = 5.2, ratingText = "Solide.",
            summary = "Solide Basis.", strengths = listOf("Schultern"),
            tips = listOf(LookTip("muscle", "Mehr Volumen", "Progressive Überlastung")), visualDescription = physDesc
        ))
        val context = coach.completeChatContext(today)
        assertTrue(context.contains("LOOK PROFILE & AI PHOTO CHECKS"))
        assertTrue(context.contains("face shape oval"))
        assertTrue(context.contains("mog rating: 6.4/10"))
        assertTrue(context.contains(faceDesc))
        assertTrue(context.contains("physique rating: 5.2/10"))
        assertTrue(context.contains(physDesc))
        assertTrue(context.contains("Mehr Volumen: Progressive Überlastung"))
        assertTrue(context.length <= CHAT_CONTEXT_BUDGET_CHARS)
        // Without Look data the section is omitted instead of wasting prompt budget.
        LookProfileStore.save(tokens, LookProfile())
        LookAnalysisStore.remove(tokens, "look1")
        LookPhysiqueStore.clear(tokens)
        assertFalse(coach.completeChatContext(today).contains("LOOK PROFILE & AI PHOTO CHECKS"))
    }

    @Test
    fun friendlyErrorsAndEnglishDateContextUseRootLocale() {
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            assertEquals(ctx.getString(R.string.data_ai_timeout), coach.friendly(IllegalStateException("Request TIMEOUT")))
            assertEquals(ctx.getString(R.string.data_could_not_read_photo), coach.friendly(IllegalStateException("Could not read the photo")))
            // English weekday names in the prompt stay ASCII even on a Turkish phone (Friday, not Frıday).
            val date = LocalDate.of(2026, 12, 31)
            val promptDates = coach.dateContext(date)
            assertTrue(promptDates.contains("Friday"))
            assertFalse(promptDates.contains("Frıday"))
        } finally {
            java.util.Locale.setDefault(old)
        }
    }

    @Test
    fun appSettingsAreEditableAndUndoable() = runBlocking {
        tokens.put("theme_mode", "system")
        tokens.put("coach_mode", "copilot")
        val result = coach.applyActions(
            """<app_settings>{"theme":"dark","coach_mode":"chat","style":"short","context":"nutrition","autopilot":2,"web_lookup":false}</app_settings>""",
            "x", null
        )
        assertFalse(result.contains("<app_settings>"))
        assertTrue(result.contains(ctx.getString(R.string.data_ai_settings_saved)))
        assertEquals("dark", tokens.str("theme_mode"))
        assertEquals("chat", tokens.str("coach_mode"))
        assertEquals("short", tokens.str("style_nutrition"))
        assertNull(tokens.str("style_general"))
        assertEquals(2L, tokens.long("autopilot"))
        assertEquals(0L, tokens.long("web_lookup"))
        // A partial tag changes only its own field.
        coach.applyActions("""<app_settings>{"style":"detailed"}</app_settings>""", "x", null)
        assertEquals("detailed", tokens.str("style_general"))
        assertEquals("short", tokens.str("style_nutrition"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertNull(tokens.str("style_general"))
        assertEquals("dark", tokens.str("theme_mode"))
        // Undo of the first tag restores everything, including numeric tokens as numbers.
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("system", tokens.str("theme_mode"))
        assertEquals("copilot", tokens.str("coach_mode"))
        assertNull(tokens.str("style_nutrition"))
        assertFalse(tokens.has("autopilot"))
        assertFalse(tokens.has("web_lookup"))
        // Invalid values are ignored without breaking the reply.
        coach.applyActions("""<app_settings>{"theme":"neon","autopilot":9}</app_settings>""", "x", null)
        assertEquals("system", tokens.str("theme_mode"))
        assertFalse(tokens.has("autopilot"))
    }

    @Test
    fun structuredProfileAndDietFieldsAreEditableAndUndoable() = runBlocking {
        tokens.put("profile", "Alt")
        tokens.put("height_cm", 180L)
        coach.applyActions(
            """<profile>{"diet":"vegan","allergies":["Erdnuss","Milch"],"dislikes":"Pilze, Koriander","sex":"f","birth_year":1990,"height_cm":168,"activity_level":3,"energy_goal":0}</profile>""",
            "x", null
        )
        // A tag with only diet fields must not touch the profile free text.
        assertEquals("Alt", tokens.str("profile"))
        assertEquals("vegan", tokens.str("diet_type"))
        assertEquals("Erdnuss, Milch", tokens.str("diet_allergies"))
        assertEquals("Pilze, Koriander", tokens.str("diet_dislikes"))
        assertEquals("f", tokens.str("sex"))
        assertEquals(1990L, tokens.long("birth_year"))
        assertEquals(168L, tokens.long("height_cm"))
        assertEquals(3L, tokens.long("activity_level"))
        assertEquals(0L, tokens.long("energy_goal"))
        val settings = coach.readData(Json.parseToJsonElement("""{"what":"settings"}""").jsonObject, today)
        assertTrue(settings.contains("diet profile"))
        assertTrue(settings.contains("vegan"))
        assertTrue(settings.contains("Erdnuss"))
        assertTrue(settings.contains("theme"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Alt", tokens.str("profile"))
        assertNull(tokens.str("diet_type"))
        assertNull(tokens.str("diet_allergies"))
        assertNull(tokens.str("diet_dislikes"))
        assertNull(tokens.str("sex"))
        assertEquals(0L, tokens.long("birth_year"))
        assertEquals(180L, tokens.long("height_cm"))
        assertFalse(tokens.has("activity_level"))
        // Free text still works and clears with empty text; diet stays until changed.
        coach.applyActions("""<profile>{"text":"Neu, vegan"}</profile>""", "x", null)
        assertEquals("Neu, vegan", tokens.str("profile"))
        coach.applyActions("""<profile>{"text":""}</profile>""", "x", null)
        assertNull(tokens.str("profile"))
        assertNotNull(ActionUndo.undoLast(ctx, tokens))
        assertEquals("Neu, vegan", tokens.str("profile"))
    }

    @Test
    fun dietProfileAppearsInPromptsAndEstimationContext() = runBlocking {
        tokens.put("diet_type", "vegan")
        tokens.put("diet_allergies", "Erdnuss, Milch")
        tokens.put("diet_dislikes", "Pilze")
        val prompt = coach.buildSystemPrompt("nutrition", null, actions = true, dataDays = 30, bodyDays = 365)
        assertTrue(prompt.contains("DIET PROFILE"))
        assertTrue(prompt.contains("vegan"))
        assertTrue(prompt.contains("Erdnuss"))
        assertTrue(prompt.contains("Pilze"))
        assertTrue(prompt.contains("<app_settings>"))
        assertTrue(prompt.contains("activity_level"))
        val est = coach.estimationContext(today)
        assertTrue(est.contains("Diet profile"))
        assertTrue(est.contains("Erdnuss"))
        val context = coach.completeChatContext(today)
        assertTrue(context.contains("diet profile"))
        assertTrue(context.contains("vegan"))
        tokens.remove("diet_type"); tokens.remove("diet_allergies"); tokens.remove("diet_dislikes")
        val plain = coach.buildSystemPrompt("general", null, actions = true)
        assertFalse(plain.contains("DIET PROFILE (respect strictly"))
        assertFalse(coach.estimationContext(today).contains("Diet profile"))
    }

    @Test
    fun promptWeekdayReadDataAndActionTagsUseRootLocaleUnderTurkishLocale() = runBlocking {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val prompt = coach.buildSystemPrompt(
                "general", null, actions = false, nowDate = LocalDate.of(2026, 12, 18)
            )
            assertTrue(prompt.contains("Today is 2026-12-18 (friday)"))
            assertFalse(prompt.contains("fr\u0131day"))

            dao.upsertDaily(Daily(date = "2026-12-18", steps = 5000))
            val read = coach.readData(Json.parseToJsonElement("""{"what":"WELLBEING"}""").jsonObject, today)
            assertTrue(read.contains("== WELLBEING =="))
            assertFalse(read.contains("== WELLBE\u0131NG =="))

            val focus = coach.readData(Json.parseToJsonElement("""{"what":"focus"}""").jsonObject, today)
            assertTrue(focus.contains("current: none"))
            coach.applyActions(
                """<weekly_focus>{"items":[{"kind":"protein_days","target":5}]}</weekly_focus>""", "x", null
            )
            val afterFocus = coach.readData(Json.parseToJsonElement("""{"what":"focus"}""").jsonObject, today)
            assertTrue(afterFocus.contains("protein_days=5"))
            assertFalse(afterFocus.contains("prote\u0131n_days"))

            coach.applyActions("""<minimum_day>{"actions":["meal","move_10"]}</minimum_day>""", "x", null)
            val minDay = coach.readData(Json.parseToJsonElement("""{"what":"min_day"}""").jsonObject, today)
            assertTrue(minDay.contains("MEAL"))
            assertTrue(minDay.contains("MOVE_10"))
        } finally {
            Locale.setDefault(saved)
        }
    }
}
