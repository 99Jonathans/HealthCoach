package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BackupTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        clearPrefs()
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
    }

    private fun clearPrefs() {
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun seed() = runBlocking {
        dao.upsertDaily(Daily(date = "2026-12-15", steps = 8000, kcalBurned = 2200.0, avgHr = 62, minHr = 48, maxHr = 120, sleepMin = 450, deepMin = 80, remMin = 100, lightMin = 250, awakeMin = 20))
        dao.upsertBody(listOf(Body(1700000000000L, 82.5, 18.2, null)))
        dao.upsertWorkouts(listOf(Workout(42L, "2026-12-15", 1700000000000L, "Push day", "WeightTraining", 45, 0.0, 320.0, 110.0, "Bench Press: 80x8", "manual", hcId = "hc-42")))
        dao.addFood(Food(date = "2026-12-15", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast", fiber = 8.0, sugar = 12.0, sodium = 450.0))
        dao.addFood(Food(date = "2026-12-15", text = "Apple", kcal = 80.0, protein = 0.0, carbs = 20.0, fat = 0.0, meal = "snack", fiber = 3.0))
        dao.addFood(Food(date = "2026-12-15", text = "Quark", kcal = 140.0, protein = 24.0, carbs = 8.0, fat = 1.0, meal = "snack", grams = 200, planned = true))
        dao.addPortion(Portion(foodKey = "quark", label = "1 cup", grams = 250))
        dao.addWater(WaterEntry(date = "2026-12-15", amountMl = 250, ts = 1700000001000L))
        dao.addReport(Report(weekStart = "2026-12-09", createdTs = 1700000002000L, text = "Weekly summary", kind = "weekly"))
        dao.addCustom(CustomFood(name = "Protein shake", kcal = 200.0, protein = 30.0, carbs = 5.0, fat = 2.0, fiber = 1.0))
        dao.addTemplate(MealTemplate(name = "Usual breakfast", meal = "breakfast", items = "Oats|300|10|54|6|8"))
        val threadId = dao.addThread(ChatThread(title = "New chat", createdTs = 1700000003000L, context = "nutrition"))
        dao.addChat(Chat(role = "user", content = "I ate oats", ts = 1700000004000L, context = "nutrition", threadId = threadId))
        dao.addChat(Chat(role = "assistant", content = "Logged.", ts = 1700000005000L, context = "nutrition", threadId = threadId))
        dao.addRoutine(Routine(name = "Push day", createdTs = 1700000006000L, items = "Bench Press: 80x8, 80x8\nIncline DB Press: 30x10"))
        dao.addFast(Fast(startTs = 1700000007000L, endTs = 1700006000000L, goalMin = 960))
        dao.addFast(Fast(startTs = 1700007000000L, endTs = null, goalMin = 1080))
        val t = Tokens(ctx)
        t.put("profile", "31M, 182 cm, lean bulk")
        t.put("t_kcal", 2600L); t.put("t_protein", 160L); t.put("t_carbs", 280L); t.put("t_fat", 80L)
        t.put("water_goal", 2500L); t.put("weight_goal", 785L); t.put("fast_goal", 960L)
        t.put("rem_meals", 1L); t.put("rem_water", 1L); t.put("rem_wi", 2L)
        t.put("step_goal", 12000L); t.put("sleep_goal", 450L); t.put("height_cm", 182L); t.put("workout_goal", 5L)
        t.put("style_general", "detailed")
        t.put("rem_planned", 1L); t.put("rem_pt", 1000L); t.put("rem_workout", 1L); t.put("rem_wt", 1020L); t.put("rem_wd", 42L)
        t.put("auto_backup", 1L); t.put("auto_backup_keep", 14L); t.put("birth_year", 1995L); t.put("activity_level", 2L)
        t.put("energy_goal", 2L)
        t.put("sex", "m"); t.put("activity", "moderate")
        t.put("recipes_json", "[{\"name\":\"Oats bowl\",\"servings\":2,\"kcal\":350,\"text\":\"Mix oats\"}]")
        t.put("ai_key", "sk-must-not-leave"); t.put("ai_base", "https://ai.example.com"); t.put("ai_model", "custom-model")
    }

    @Test
    fun backupRoundTripKeepsDishes() = runBlocking {
        val dishId = dao.addDish(Dish(date = "2026-12-21", meal = "lunch", name = "Spaghetti Bolognese", grams = 270, createdTs = 1))
        dao.addFood(Food(date = "2026-12-21", text = "Spaghetti", kcal = 430.0, protein = 14.0, carbs = 85.0, fat = 2.0, meal = "lunch", grams = 120, dishId = dishId))
        dao.addFood(Food(date = "2026-12-21", text = "Sauce", kcal = 110.0, protein = 4.0, carbs = 8.0, fat = 6.0, meal = "lunch", grams = 150, dishId = dishId))
        val file = File(ctx.cacheDir, "backup-dishes.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        assertTrue(file.readText().contains("\"schema\":${Backup.SCHEMA}"))
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        Backup.restoreJson(ctx, Uri.fromFile(file))
        val dish = dao.allDishes().single()
        assertEquals("Spaghetti Bolognese", dish.name)
        assertEquals(270, dish.grams)
        assertEquals("lunch", dish.meal)
        val foods = dao.allFood()
        assertEquals(2, foods.size)
        assertTrue(foods.all { it.dishId == dish.id })
    }

    @Test
    fun backupRoundTripKeepsAllTablesAndSettings() = runBlocking {
        seed()
        val file = File(ctx.cacheDir, "backup-roundtrip.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        assertTrue(file.exists() && file.length() > 0)
        val exported = file.readText()
        assertTrue(!exported.contains("sk-must-not-leave") && !exported.contains("ai_key"))

        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        assertEquals(0, dao.allFood().size)

        Backup.restoreJson(ctx, Uri.fromFile(file))

        assertEquals("2026-12-15", dao.allDaily().single().date)
        assertEquals(8000L, dao.allDaily().single().steps)
        assertEquals(82.5, dao.allBody().single().weightKg!!, 0.001)
        assertEquals("manual", dao.allBody().single().source)
        val w = dao.allWorkoutsList().single()
        assertEquals("Push day", w.name); assertEquals("Bench Press: 80x8", w.description)
        assertEquals("hc-42", w.hcId)
        // Structured sets are rebuilt from the description when the backup has none (or older backups).
        assertEquals(listOf(80.0), dao.setsFor(42L).map { it.weightKg })
        assertEquals(listOf(8), dao.setsFor(42L).map { it.reps })
        // An unset autopilot means the default (suggest = 1), not off.
        assertEquals(1L, Tokens(ctx).long("autopilot"))
        val foods = dao.allFood()
        assertEquals(3, foods.size)
        val oats = foods.first { it.text == "Oats" }
        assertEquals(12.0, oats.sugar, 0.001); assertEquals(450.0, oats.sodium, 0.001); assertEquals(8.0, oats.fiber, 0.001)
        assertEquals("breakfast", oats.meal)
        assertEquals(0, oats.grams); assertTrue(!oats.planned)
        val quark = foods.first { it.text == "Quark" }
        assertEquals(200, quark.grams); assertTrue(quark.planned); assertEquals(24.0, quark.protein, 0.001); assertEquals(8.0, quark.carbs, 0.001); assertEquals(1.0, quark.fat, 0.001)
        val portion = dao.allPortions().single()
        assertEquals("quark", portion.foodKey); assertEquals("1 cup", portion.label); assertEquals(250, portion.grams)
        assertEquals(250, dao.allWater().single().amountMl)
        assertEquals("Weekly summary", dao.allReports().single().text)
        assertEquals("Protein shake", dao.allCustom().single().name)
        assertEquals("Usual breakfast", dao.allTemplates().single().name)
        val thread = dao.allThreads().single()
        assertEquals("New chat", thread.title); assertEquals("nutrition", thread.context)
        assertEquals(2, dao.allChats().size)
        assertTrue(dao.allChats().all { it.threadId == thread.id })
        val routine = dao.allRoutines().single()
        assertEquals("Push day", routine.name)
        assertEquals("Bench Press: 80x8, 80x8\nIncline DB Press: 30x10", routine.items)
        val fasts = dao.allFasts()
        assertEquals(2, fasts.size)
        val done = fasts.first { it.endTs != null }
        assertEquals(1700000007000L, done.startTs); assertEquals(1700006000000L, done.endTs); assertEquals(960, done.goalMin)
        val running = fasts.first { it.endTs == null }
        assertEquals(1700007000000L, running.startTs); assertEquals(1080, running.goalMin)

        val t = Tokens(ctx)
        assertEquals("31M, 182 cm, lean bulk", t.str("profile"))
        assertEquals(2600L, t.long("t_kcal")); assertEquals(160L, t.long("t_protein"))
        assertEquals(280L, t.long("t_carbs")); assertEquals(80L, t.long("t_fat"))
        assertEquals(2500L, t.long("water_goal")); assertEquals(785L, t.long("weight_goal")); assertEquals(960L, t.long("fast_goal"))
        assertEquals(1L, t.long("rem_meals")); assertEquals(1L, t.long("rem_water")); assertEquals(2L, t.long("rem_wi"))
        assertEquals("detailed", t.str("style_general"))
        assertEquals(12000L, t.long("step_goal")); assertEquals(450L, t.long("sleep_goal"))
        assertEquals(182L, t.long("height_cm")); assertEquals(5L, t.long("workout_goal"))
        assertEquals(12000, stepGoalSteps(ctx)); assertEquals(450, sleepGoalMinutes(ctx))
        assertEquals(182, heightCentimeters(ctx)); assertEquals(5, workoutGoalSessions(ctx))
        assertEquals(1L, t.long("rem_planned")); assertEquals(1000L, t.long("rem_pt"))
        assertEquals(1L, t.long("rem_workout")); assertEquals(1020L, t.long("rem_wt")); assertEquals(42L, t.long("rem_wd"))
        assertEquals(1L, t.long("auto_backup")); assertEquals(1995L, t.long("birth_year")); assertEquals(2L, t.long("activity_level"))
        assertEquals(2L, t.long("energy_goal")); assertEquals(14L, t.long("auto_backup_keep"))
        assertEquals("m", t.str("sex")); assertEquals("moderate", t.str("activity"))
        assertTrue(t.str("recipes_json")!!.contains("Oats bowl"))
        // The AI key from the backup file is never restored, and must not have been exported.
        assertTrue(t.str("ai_key").isNullOrBlank())
    }

    @Test
    fun backupRestoreSkipsRowsWithInvalidDatesInsteadOfCrashing() = runBlocking {
        val file = File(ctx.cacheDir, "backup-bad-dates.json")
        file.writeText(
            """{"app":"HealthCoach","schema":${Backup.SCHEMA},"exportedAt":1,"profile":"","targets":{},"settings":{},"daily":[{"date":"not-a-date","steps":100},{"date":"2026-12-20","steps":500}],"body":[{"ts":0,"weightKg":80.0},{"ts":1700000000000,"weightKg":82.0}],"workouts":[{"id":1,"date":"bad-date","startTs":1,"name":"Bad","type":"Workout","durationMin":30,"distanceKm":0.0,"kcal":0.0,"avgHr":0.0,"description":"","source":"manual"},{"id":2,"date":"2026-12-20","startTs":1,"name":"Good","type":"Workout","durationMin":30,"distanceKm":0.0,"kcal":0.0,"avgHr":0.0,"description":"Squat: 100x5","source":"manual"}],"water":[{"id":1,"date":"2026-13-40","amountMl":250,"ts":1}],"reports":[],"customFoods":[],"templates":[],"threads":[],"chats":[],"routines":[],"fasts":[],"food":[{"id":1,"date":"oops","text":"Bad food","kcal":100},{"id":2,"date":"2026-12-20","text":"Good food","kcal":200}],"dishes":[{"id":1,"date":"x","meal":"lunch","name":"Bad dish","grams":100,"createdTs":1,"recipe":""}],"measurements":[{"id":1,"date":"bad","ts":1,"waistCm":80.0}]}""".trimIndent()
        )
        Backup.restoreJson(ctx, Uri.fromFile(file))
        assertEquals(listOf("2026-12-20"), dao.allDaily().map { it.date })
        assertEquals(82.0, dao.allBody().single().weightKg!!, 0.001)
        assertEquals(listOf("Good"), dao.allWorkoutsList().map { it.name })
        assertEquals(listOf("Good food"), dao.allFood().map { it.text })
        assertTrue(dao.allWater().isEmpty())
        assertTrue(dao.allDishes().isEmpty())
        assertTrue(dao.allMeasurements().isEmpty())
        // Sets are still derived for the valid workout.
        assertEquals(listOf(5), dao.setsFor(2L).map { it.reps })
    }

    @Test
    fun backupKeepsStructuredWorkoutSetsAndDerivesThemForOldBackups() = runBlocking {
        val id = 77L
        dao.upsertWorkouts(listOf(Workout(id, "2026-12-20", 1L, "Gym", "WeightTraining", 40, 0.0, 0.0, 0.0, "Bench Press: 80x8", "manual")))
        dao.upsertSets(rowsFor(id, listOf(WorkoutExercise("Squat", listOf(SetEntry(100.0, 5), SetEntry(105.0, 3))))))
        val file = File(ctx.cacheDir, "backup-sets.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        assertTrue(file.readText().contains("\"workoutSets\""))
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        Backup.restoreJson(ctx, Uri.fromFile(file))
        // The table rows win over the (different) description text.
        assertEquals(listOf("Squat"), dao.setsFor(id).map { it.exercise }.distinct())
        assertEquals(listOf(5, 3), dao.setsFor(id).map { it.reps })

        // An old backup (schema 15, no workoutSets) derives the sets from the description.
        val old = File(ctx.cacheDir, "backup-old-sets.json")
        old.writeText(
            """{"app":"HealthCoach","schema":15,"exportedAt":1,"profile":"","targets":{},"settings":{},"daily":[],"body":[],"workouts":[{"id":88,"date":"2026-12-20","startTs":1,"name":"Gym","type":"WeightTraining","durationMin":40,"distanceKm":0.0,"kcal":0.0,"avgHr":0.0,"description":"Pull-up: x10, x8","source":"manual"}],"water":[],"reports":[],"customFoods":[],"templates":[],"threads":[],"chats":[],"routines":[],"fasts":[],"food":[]}""".trimIndent()
        )
        Backup.restoreJson(ctx, Uri.fromFile(old))
        assertNotNull(dao.workoutById(88L))
        assertEquals(listOf(10, 8), dao.setsFor(88L).map { it.reps })
        assertEquals(listOf(0.0, 0.0), dao.setsFor(88L).map { it.weightKg })
    }

    @Test
    fun restoreOverwritesChangedGoalsAndClearsHeight() = runBlocking {
        val t = Tokens(ctx)
        t.put("step_goal", 12000L); t.put("sleep_goal", 450L); t.put("height_cm", 182L); t.put("workout_goal", 5L)
        val file = File(ctx.cacheDir, "backup-goals.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))

        // User changes all goals after the backup (and removes the height).
        t.put("step_goal", 8000L); t.put("sleep_goal", 420L); t.put("height_cm", 0L); t.put("workout_goal", 2L)
        assertTrue(heightCentimeters(ctx) == null)

        Backup.restoreJson(ctx, Uri.fromFile(file))
        assertEquals(12000, stepGoalSteps(ctx)); assertEquals(450, sleepGoalMinutes(ctx))
        assertEquals(182, heightCentimeters(ctx)); assertEquals(5, workoutGoalSessions(ctx))

        // A backup with height "not set" (0) clears the height again.
        t.put("height_cm", 0L)
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        t.put("height_cm", 175L)
        Backup.restoreJson(ctx, Uri.fromFile(file))
        assertTrue(heightCentimeters(ctx) == null)
    }

    @Test
    fun oldBackupWithoutGoalsKeepsCurrentGoals() = runBlocking {
        val t = Tokens(ctx)
        t.put("step_goal", 11000L); t.put("sleep_goal", 420L); t.put("height_cm", 178L); t.put("workout_goal", 4L)
        val file = File(ctx.cacheDir, "backup-no-goals.json")
        file.writeText("""{"app":"HealthCoach","schema":8,"exportedAt":1,"profile":"","targets":{"t_kcal":0,"t_protein":0,"t_carbs":0,"t_fat":0},"settings":{"water_goal":2500},"daily":[],"body":[],"workouts":[],"water":[],"reports":[],"customFoods":[],"templates":[],"threads":[],"chats":[],"routines":[],"fasts":[],"food":[]}""".trimIndent())
        Backup.restoreJson(ctx, Uri.fromFile(file))
        assertEquals(11000, stepGoalSteps(ctx)); assertEquals(420, sleepGoalMinutes(ctx))
        assertEquals(178, heightCentimeters(ctx)); assertEquals(4, workoutGoalSessions(ctx))
        assertEquals(2500, waterGoalMl(ctx))
    }

    @Test
    fun oldBackupWithoutSugarSodiumRestoresWithDefaults() = runBlocking {
        val file = File(ctx.cacheDir, "backup-old.json")
        val json = """
            {"app":"HealthCoach","schema":6,"exportedAt":1,"profile":"","targets":{"t_kcal":0,"t_protein":0,"t_carbs":0,"t_fat":0},
             "settings":{},
             "daily":[],"body":[],"workouts":[],"water":[],"reports":[],"customFoods":[],"templates":[],"threads":[],"chats":[],"routines":[],
             "food":[{"id":1,"date":"2026-12-01","text":"Legacy meal","kcal":400,"protein":20,"carbs":40,"fat":10,"fiber":5,"meal":"lunch"}]}
        """.trimIndent()
        file.writeText(json)
        Backup.restoreJson(ctx, Uri.fromFile(file))
        val f = dao.allFood().single()
        assertEquals("Legacy meal", f.text)
        assertEquals(5.0, f.fiber, 0.001)
        assertEquals(0.0, f.sugar, 0.001)
        assertEquals(0.0, f.sodium, 0.001)
        assertEquals(0, f.grams)
        assertEquals(false, f.planned)
    }

    @Test
    fun restoreAppliesZeroSettingsAndKeepsChatPhotoPath() = runBlocking {
        val t = Tokens(ctx)
        t.put("t_kcal", 2000L); t.put("rem_meals", 0L); t.put("weight_goal", 0L)
        val threadId = dao.addThread(ChatThread(title = "Photo chat", createdTs = 1L, context = "nutrition"))
        dao.addChat(Chat(role = "user", content = "Lunch", ts = 2L, context = "nutrition", threadId = threadId, imagePath = "/data/photo.jpg"))
        val file = File(ctx.cacheDir, "backup-zero.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))

        // Simulate settings that are currently switched on before restoring the backup.
        t.put("rem_meals", 1L); t.put("weight_goal", 785L)
        val threadId2 = dao.addThread(ChatThread(title = "Extra chat", createdTs = 3L, context = "general"))
        dao.addChat(Chat(role = "user", content = "Extra", ts = 4L, context = "general", threadId = threadId2))

        Backup.restoreJson(ctx, Uri.fromFile(file))
        assertEquals(0L, t.long("rem_meals"))
        assertEquals(0L, t.long("weight_goal"))
        // Plain JSON backups carry no photo files: restored messages never keep a dangling absolute path.
        assertNull(dao.allChats().first { it.content == "Lunch" }.imagePath)
    }

    @Test
    fun backupKeepsHealthConnectIdsForFoodAndWater() = runBlocking {
        dao.addFood(Food(date = "2026-12-15", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast", hcId = "hc-food-1"))
        dao.addWater(WaterEntry(date = "2026-12-15", amountMl = 250, ts = 1L, hcId = "hc-water-1"))
        val file = File(ctx.cacheDir, "backup-hcid.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        val text = file.readText()
        assertTrue(text.contains("hc-food-1") && text.contains("hc-water-1"))
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        Backup.restoreJson(ctx, Uri.fromFile(file))
        assertEquals("hc-food-1", dao.allFood().single().hcId)
        assertEquals("hc-water-1", dao.allWater().single().hcId)
    }

    @Test
    fun backupJsonDoesNotExportChatImagePathButArchiveDoes() = runBlocking {
        val dir = File(ctx.filesDir, "chat_images").apply { mkdirs() }
        val photo = File(dir, "meal.jpg").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val threadId = dao.addThread(ChatThread(title = "T", createdTs = 1, context = "nutrition"))
        dao.addChat(Chat(role = "user", content = "Lunch", ts = 2, context = "nutrition", threadId = threadId, imagePath = photo.absolutePath))
        val json = File(ctx.cacheDir, "nophoto.json").apply { delete() }
        Backup.exportJson(ctx, Uri.fromFile(json))
        assertTrue(!json.readText().contains(photo.absolutePath))
        val hcb = File(ctx.cacheDir, "withphoto.hcb").apply { delete() }
        Backup.exportAny(ctx, Uri.fromFile(hcb))
        val entries = BackupArchive.readZip(hcb.readBytes())
        assertNotNull(entries)
        assertEquals(1, entries!!.second.size)
    }

    @Test
    fun backupKeepsLookDataAndPhotosAndPlainJsonDropsLookPhotoPaths() = runBlocking {
        val dir = File(ctx.filesDir, LookPhotos.DIR).apply { mkdirs() }
        val photo = File(dir, "face1.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val t = Tokens(ctx)
        t.put(LookProfileStore.KEY, """{"faceShape":"oval","skinType":"oily"}""")
        t.put(LookAnalysisStore.KEY, """[{"id":"a1","date":"2026-12-20","ts":5,"frontPath":"${photo.absolutePath}","sidePath":""}]""")
        t.put(LookAiChatStore.KEY, """[{"role":"user","text":"hi","ts":7}]""")

        // Plain JSON keeps the Look data but never exports dead photo paths.
        val json = File(ctx.cacheDir, "look-nophoto.json").apply { delete() }
        Backup.exportJson(ctx, Uri.fromFile(json))
        val plain = json.readText()
        assertTrue(plain.contains("look_profile"))
        assertFalse(plain.contains(photo.absolutePath))

        // The .hcb archive packs the appearance photo; restore brings data and the file back.
        val hcb = File(ctx.cacheDir, "look-photo.hcb").apply { delete() }
        Backup.exportAny(ctx, Uri.fromFile(hcb))
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        t.clear()
        assertTrue(photo.delete())
        Backup.restoreAny(ctx, Uri.fromFile(hcb), replace = true)
        val after = Tokens(ctx)
        assertTrue(after.str(LookProfileStore.KEY).orEmpty().contains("oval"))
        assertTrue(after.str(LookAiChatStore.KEY).orEmpty().contains("hi"))
        assertTrue(after.str(LookAnalysisStore.KEY).orEmpty().contains(photo.absolutePath))
        assertTrue(photo.isFile)
        assertEquals(3, photo.readBytes().size)

        // Plain JSON restore keeps Look metadata but clears references to missing photos.
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Tokens(ctx).clear()
        photo.delete()
        Backup.restoreAny(ctx, Uri.fromFile(json), replace = true)
        val fromPlain = Tokens(ctx)
        assertTrue(fromPlain.str(LookProfileStore.KEY).orEmpty().contains("oval"))
        val analyses = fromPlain.str(LookAnalysisStore.KEY).orEmpty()
        assertTrue(analyses.contains("a1"))
        assertFalse(analyses.contains(photo.absolutePath))
    }

    @Test
    fun importRecipesJsonDeduplicatesAndKeepsExistingRecipes() = runBlocking {
        Tokens(ctx).put("recipes_json", """[{"name":"Oats bowl","servings":2,"kcal":350,"text":"Mix"}]""")
        val file = File(ctx.cacheDir, "recipes-import.json")
        file.writeText(
            """
            {"app":"HealthCoachRecipes","schema":2,
             "customFoods":[{"name":"Pasta","kcal":350},{"name":"pasta","kcal":350}],
             "templates":[{"name":"Breakfast","meal":"breakfast","items":"Oats|50|5|8|2|2"},{"name":"breakfast","items":"x"},{"name":"Empty","items":""}],
             "savedRecipes":[{"name":"Oats bowl","servings":2},{"name":"New soup","servings":2,"kcal":300,"text":"Boil"},{"name":"new soup","text":"dup"},{"name":"  ","text":"blank"}]}
            """.trimIndent()
        )
        Backup.importRecipesJson(ctx, Uri.fromFile(file))
        assertEquals(1, dao.allCustom().size)
        assertEquals("Pasta", dao.allCustom().single().name)
        assertEquals(1, dao.allTemplates().size)
        val recipes = recipesGet(Tokens(ctx).str("recipes_json"))
        assertEquals(listOf("Oats bowl", "New soup"), recipes.map { it.name })

        // A second import adds nothing and keeps the recipe list untouched.
        Backup.importRecipesJson(ctx, Uri.fromFile(file))
        assertEquals(1, dao.allCustom().size)
        assertEquals(1, dao.allTemplates().size)
        assertEquals(listOf("Oats bowl", "New soup"), recipesGet(Tokens(ctx).str("recipes_json")).map { it.name })
    }

    @Test
    fun newerBackupSchemaIsRejectedWithClearError() = runBlocking {
        val file = File(ctx.cacheDir, "future.json")
        file.writeText("{\"app\":\"HealthCoach\",\"schema\":${Backup.SCHEMA + 1}}")
        try {
            Backup.restoreAny(ctx, Uri.fromFile(file), replace = false)
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("newer", ignoreCase = true))
        }
    }

    @Test
    fun replaceRestoreKeepsAllDeviceLocalSettings() = runBlocking {
        seed()
        val t = Tokens(ctx)
        t.put("watch_folder", "content://watch/root"); t.put("hc_export", 1L); t.put("onboarded", 1L)
        t.put("theme_mode", "dark"); t.put("theme_color", "sunset"); t.put("theme_design", "soft")
        t.put("text_scale", "xlarge"); t.put("text_contrast", "high")
        t.put("rem_sleep", 1L); t.put("rem_st", 1380L); t.put(WellbeingStore.KEY, "[{\"date\":\"2026-12-20\",\"energy\":4,\"mood\":4,\"stress\":2}]")
        t.put("last_meal", "dinner"); t.put("energy_goal", 1L)
        t.put("wf_last", "Imported 1"); t.put("last_grams", "oats=60")
        t.put("energy_goal", 1L); t.put("hc_body_backfill", 1L)
        t.put("ai_image_model", "custom-image-model"); t.put("hc_sync_enabled", 1L)
        val file = File(ctx.cacheDir, "keep-local.json").apply { delete() }
        Backup.exportJson(ctx, Uri.fromFile(file))
        // The image model and sync toggle are device-local: never in the backup file.
        assertFalse(file.readText().contains("custom-image-model"))
        assertFalse(file.readText().contains("hc_sync_enabled"))
        t.put("ai_image_model", "other-image-model"); t.put("hc_sync_enabled", 0L)
        t.put("theme_mode", "light"); t.put("theme_color", "ocean"); t.put("theme_design", "modern")
        t.put("text_scale", "normal"); t.put("text_contrast", "normal")
        t.put("rem_sleep", 0L); t.put("rem_st", 1400L); t.put(WellbeingStore.KEY, "[]")
        t.put("last_meal", "snack"); t.put("watch_folder", "content://watch/new")
        t.put("profile", "changed")
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true)
        val after = Tokens(ctx)
        assertEquals("https://ai.example.com", after.str("ai_base"))
        assertEquals("custom-model", after.str("ai_model"))
        assertEquals("sk-must-not-leave", after.str("ai_key"))
        assertEquals("other-image-model", after.str("ai_image_model"))
        assertEquals(0L, after.long("hc_sync_enabled"))
        assertEquals("content://watch/new", after.str("watch_folder"))
        assertEquals(1L, after.long("hc_export")); assertEquals(1L, after.long("onboarded"))
        assertEquals("light", after.str("theme_mode"))
        assertEquals("ocean", after.str("theme_color")); assertEquals("modern", after.str("theme_design"))
        // Appearance accessibility choices stay device-local too.
        assertEquals("normal", after.str("text_scale")); assertEquals("normal", after.str("text_contrast"))
        // Sleep reminder and wellbeing check-ins belong to the backup data.
        assertEquals(1L, after.long("rem_sleep")); assertEquals(1380L, after.long("rem_st"))
        assertTrue(after.str(WellbeingStore.KEY).orEmpty().contains("2026-12-20"))
        assertEquals("snack", after.str("last_meal"))
        assertEquals("Imported 1", after.str("wf_last")); assertEquals("oats=60", after.str("last_grams"))
        assertEquals(1L, after.long("hc_body_backfill"))
        // Regular (non device-local) settings come from the backup again.
        assertEquals("31M, 182 cm, lean bulk", after.str("profile"))
    }

    @Test
    fun replaceRestoreDeletesExtraDataAndKeepsLocalAiKey() = runBlocking {
        seed()
        val file = File(ctx.cacheDir, "backup-replace.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))

        // After the backup: extra rows, changed profile and a locally entered AI key.
        dao.addFood(Food(date = "2026-12-20", text = "Extra meal", kcal = 500.0, protein = 0.0, carbs = 0.0, fat = 0.0, meal = "dinner"))
        dao.addWater(WaterEntry(date = "2026-12-20", amountMl = 750, ts = 1L))
        val t = Tokens(ctx)
        t.put("profile", "changed")
        t.put("ai_key", "sk-local-key"); t.put("ai_base", "https://local.example.com"); t.put("ai_model", "local-model")
        File(ctx.filesDir, "chat_images").mkdirs()
        File(ctx.filesDir, "chat_images/old.jpg").writeText("x")

        Backup.restoreJson(ctx, Uri.fromFile(file), replace = true)

        val foods = dao.allFood()
        assertEquals(3, foods.size)
        assertTrue(foods.none { it.text == "Extra meal" })
        assertEquals(250, dao.allWater().single().amountMl)
        assertEquals("31M, 182 cm, lean bulk", t.str("profile"))
        assertEquals(1, dao.allThreads().size)
        assertEquals(2, dao.allChats().size)
        assertTrue(!File(ctx.filesDir, "chat_images/old.jpg").exists())
        // Local AI settings survive a replace-restore and are not taken from the backup.
        assertEquals("sk-local-key", t.str("ai_key"))
        assertEquals("https://local.example.com", t.str("ai_base"))
        assertEquals("local-model", t.str("ai_model"))
    }

    @Test
    fun mergeRestoreKeepsExtraData() = runBlocking {
        seed()
        val file = File(ctx.cacheDir, "backup-merge.json")
        file.delete()
        Backup.exportJson(ctx, Uri.fromFile(file))
        dao.addFood(Food(date = "2026-12-20", text = "Extra meal", kcal = 500.0, protein = 0.0, carbs = 0.0, fat = 0.0, meal = "dinner"))
        Backup.restoreJson(ctx, Uri.fromFile(file), replace = false)
        assertEquals(4, dao.allFood().size)
    }

    @Test
    fun wipeAllClearsDataSettingsFilesAndAiKey() = runBlocking {
        seed()
        val img = File(ctx.filesDir, "chat_images/a.jpg").apply { parentFile?.mkdirs(); writeText("x") }
        val f = File(ctx.filesDir, "chat_files/a.txt").apply { parentFile?.mkdirs(); writeText("x") }
        val p = File(ctx.cacheDir, "photos/a.jpg").apply { parentFile?.mkdirs(); writeText("x") }
        Backup.wipeAll(ctx)
        assertTrue(dao.allFood().isEmpty()); assertTrue(dao.allWater().isEmpty()); assertTrue(dao.allWorkoutsList().isEmpty())
        assertTrue(dao.allReports().isEmpty()); assertTrue(dao.allCustom().isEmpty()); assertTrue(dao.allThreads().isEmpty())
        assertTrue(dao.allChats().isEmpty()); assertTrue(dao.allRoutines().isEmpty()); assertTrue(dao.allFasts().isEmpty())
        assertTrue(dao.allPortions().isEmpty()); assertTrue(dao.allBody().isEmpty()); assertTrue(dao.allDaily().isEmpty())
        println("imgExists=" + img.exists())
        assertTrue(!img.exists() && !f.exists() && !p.exists())
        val t = Tokens(ctx)
        assertTrue(t.str("profile") == null && t.str("ai_key") == null && t.long("t_kcal") == 0L)
    }

    @Test
    fun archiveBackupRoundTripIncludesPhotosAndIsDetectedAsZip() = runBlocking {
        seed()
        val bytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 42)
        val photo = File(ctx.filesDir, "chat_images/meal-photo.jpg").apply { parentFile?.mkdirs(); writeBytes(bytes) }
        val threadId = dao.allThreads().single().id
        dao.addChat(Chat(role = "user", content = "Lunch photo", ts = 1700000008000L, context = "nutrition", threadId = threadId, imagePath = photo.absolutePath))
        val file = File(ctx.cacheDir, "backup-archive.hcb")
        file.delete()

        val msg = Backup.exportAny(ctx, Uri.fromFile(file))
        assertTrue(msg.isNotBlank())
        assertTrue(file.exists() && file.length() > 0)
        val raw = file.readBytes()
        assertTrue(BackupArchive.isZip(raw))
        // Deleting the photo and wiping everything must not lose data or the photo.
        photo.delete()
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()

        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = null)

        assertEquals(3, dao.allFood().size)
        val restoredPath = dao.allChats().first { it.content == "Lunch photo" }.imagePath
        assertNotNull(restoredPath)
        val restored = File(restoredPath!!)
        assertTrue(restored.exists())
        assertArrayEquals(bytes, restored.readBytes())
    }

    @Test
    fun encryptedArchiveAsksForPasswordAndRejectsWrongOne() = runBlocking {
        seed()
        Tokens(ctx).put("backup_pw", "s3cret!")
        val file = File(ctx.cacheDir, "backup-locked.hcb")
        file.delete()
        Backup.exportAny(ctx, Uri.fromFile(file))
        // A protected archive is one encrypted envelope (the ZIP with photos is encrypted as a whole).
        val envelope = file.readText()
        assertTrue(BackupCrypto.isEncrypted(envelope))
        assertTrue(!envelope.contains("Oats"))

        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Tokens(ctx).put("backup_pw", "")
        try {
            Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = null)
            fail("expected BackupPasswordRequired")
        } catch (e: BackupPasswordRequired) { /* ask the user for the password */ }
        try {
            Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = "wrong")
            fail("expected wrong password error")
        } catch (e: BackupWrongPassword) { /* the UI asks for the password again */ }

        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = "s3cret!")
        assertEquals(3, dao.allFood().size)
        assertEquals(8000L, dao.allDaily().single().steps)
    }

    @Test
    fun encryptedPlainJsonBackupUsesEnvelopeAndRoundTrips() = runBlocking {
        seed()
        Tokens(ctx).put("backup_pw", "pw-123")
        val file = File(ctx.cacheDir, "backup-locked.json")
        file.delete()
        Backup.exportAny(ctx, Uri.fromFile(file))
        val text = file.readText()
        assertTrue(BackupCrypto.isEncrypted(text))
        assertTrue(!text.contains("Oats"))
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = false, password = "pw-123")
        assertEquals(3, dao.allFood().size)
    }

    @Test
    fun replaceRestoreKeepsBackupFolderAndPassword() = runBlocking {
        seed()
        Tokens(ctx).put("backup_tree", "content://tree/test-backups")
        Tokens(ctx).put("backup_pw", "pw-123")
        val file = File(ctx.cacheDir, "backup-keep.json")
        file.delete()
        Backup.exportAny(ctx, Uri.fromFile(file))
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = "pw-123")
        val t = Tokens(ctx)
        assertEquals("content://tree/test-backups", t.str("backup_tree"))
        assertEquals("pw-123", t.str("backup_pw"))
    }

    @Test
    fun restoreAndWipeClearAiActionLog() = runBlocking {
        seed()
        val file = File(ctx.cacheDir, "backup-actionlog.json")
        file.delete()
        val t = Tokens(ctx)
        t.put("coach_mode", "chat")
        Backup.exportJson(ctx, Uri.fromFile(file))
        // A local AI action log exists before the restore; backups never include it.
        ActionLog.add(t, "water_added", "250 ml", ActionUndo.idsJson(listOf(1L)))
        assertEquals(1, ActionLog.list(t).size)
        // Merge restore clears the old log because restored rows may overwrite its targets.
        Backup.restoreJson(ctx, Uri.fromFile(file), replace = false)
        assertTrue(ActionLog.list(Tokens(ctx)).isEmpty())
        // Replace restore clears it too.
        ActionLog.add(Tokens(ctx), "water_added", "250 ml", ActionUndo.idsJson(listOf(1L)))
        Backup.restoreJson(ctx, Uri.fromFile(file), replace = true)
        assertTrue(ActionLog.list(Tokens(ctx)).isEmpty())
        // Wipe removes the stored log completely.
        ActionLog.add(Tokens(ctx), "water_added", "250 ml", ActionUndo.idsJson(listOf(1L)))
        Backup.wipeAll(ctx)
        assertTrue(ActionLog.list(Tokens(ctx)).isEmpty())
        assertNull(Tokens(ctx).str(ActionLog.KEY))
    }

    @Test
    fun progressPhotoRoundTripsOnlyInHcbArchive() = runBlocking {
        val bytes = byteArrayOf(9, 8, 7, 6, 5, 44)
        val dir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val photo = File(dir, "pp_test.jpg").apply { writeBytes(bytes) }
        dao.addProgressPhoto(ProgressPhoto(date = "2026-12-20", ts = 1700000009000L, path = photo.absolutePath, note = "check-in"))
        val file = File(ctx.cacheDir, "backup-progress.hcb")
        file.delete()
        Backup.exportAny(ctx, Uri.fromFile(file))
        assertTrue(BackupArchive.isZip(file.readBytes()))
        // Plain export carries the photo row only as metadata; it never contains image files.
        val plain = File(ctx.cacheDir, "backup-progress.json")
        plain.delete()
        Backup.exportJson(ctx, Uri.fromFile(plain))
        assertTrue(plain.readText().contains("\"progressPhotos\""))
        // Delete the photo and wipe everything: the .hcb archive must bring row and image back.
        photo.delete()
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = null)
        val restored = dao.allProgressPhotos().single()
        assertEquals("2026-12-20", restored.date)
        assertEquals("check-in", restored.note)
        val restoredFile = File(restored.path)
        assertTrue(restoredFile.exists())
        assertTrue(restoredFile.canonicalPath.startsWith(File(ctx.filesDir, ProgressPhotos.DIR).canonicalPath))
        assertArrayEquals(bytes, restoredFile.readBytes())
        // A plain JSON backup cannot restore progress photos (no image files inside).
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        restoredFile.delete()
        Backup.restoreJson(ctx, Uri.fromFile(plain))
        assertTrue(dao.allProgressPhotos().isEmpty())
    }

    @Test
    fun foreignProgressPhotoPathRestoresIntoProgressFolder() = runBlocking {
        val bytes = byteArrayOf(4, 5, 6, 7)
        val dir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val photo = File(dir, "pp_foreign.jpg").apply { writeBytes(bytes) }
        dao.addProgressPhoto(ProgressPhoto(date = "2026-12-21", ts = 1700000010000L, path = photo.absolutePath, note = "foreign"))
        val archive = File(ctx.cacheDir, "backup-foreign.hcb").also { it.delete() }
        Backup.exportAny(ctx, Uri.fromFile(archive))
        // Simulate an archive from another app id / user profile: its paths are outside this filesDir.
        val (json, entries) = requireNotNull(BackupArchive.readZip(archive.readBytes()))
        val patched = json.replace(photo.absolutePath, "/foreign/profile/progress_photos/pp_foreign.jpg")
        assertTrue(patched != json)
        val rebuilt = BackupArchive.buildZip(patched, entries.map { it.key to it.value })
        archive.writeBytes(rebuilt)
        photo.delete()
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        clearPrefs()
        Backup.restoreAny(ctx, Uri.fromFile(archive), replace = true, password = null)
        val restored = dao.allProgressPhotos().single()
        val restoredFile = File(restored.path)
        assertTrue(restoredFile.exists())
        assertTrue(restoredFile.canonicalPath.startsWith(File(ctx.filesDir, ProgressPhotos.DIR).canonicalPath))
        assertTrue(restoredFile.name.startsWith("r0_"))
        assertArrayEquals(bytes, restoredFile.readBytes())
    }

    @Test
    fun replaceRestoreKeepsAppLockAndPreviewCountsPhotosOnlyInArchives() = runBlocking {
        Tokens(ctx).put("app_lock", 1L)
        val dir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val photo = File(dir, "pp_lock.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        dao.addProgressPhoto(ProgressPhoto(date = "2026-12-20", ts = 1700000009000L, path = photo.absolutePath, note = "x"))
        val archive = File(ctx.cacheDir, "lock-backup.hcb").also { it.delete() }
        Backup.exportAny(ctx, Uri.fromFile(archive))
        val plain = File(ctx.cacheDir, "lock-backup.json").also { it.delete() }
        Backup.exportJson(ctx, Uri.fromFile(plain))
        // Plain JSON has no image files, so its preview must not promise progress photos.
        assertEquals(0, Backup.preview(ctx, Uri.fromFile(plain)).progressPhotos)
        assertEquals(1, Backup.preview(ctx, Uri.fromFile(archive)).progressPhotos)
        // A replace-restore belongs to the backup, but the phone's app lock stays enabled.
        Backup.restoreAny(ctx, Uri.fromFile(archive), replace = true, password = null)
        assertEquals(1L, Tokens(ctx).long("app_lock"))
    }

    @Test
    fun wipeAllRemovesProgressPhotosFolder() = runBlocking {
        val dir = File(ctx.filesDir, ProgressPhotos.DIR).apply { mkdirs() }
        val f = File(dir, "pp_wipe.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertTrue(f.exists())
        Backup.wipeAll(ctx)
        assertTrue(!f.exists())
        assertTrue(!dir.exists())
    }

    @Test
    fun exportFoodCsvIncludesSecondaryFields() = runBlocking {
        dao.addFood(Food(date = "2026-12-15", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast", fiber = 8.0, sugar = 12.0, sodium = 450.0))
        val file = File(ctx.cacheDir, "food.csv")
        val msg = Backup.exportFoodCsv(ctx, Uri.fromFile(file))
        assertNotNull(msg)
        val lines = file.readLines()
        assertTrue(lines[0].contains("sugar_g") && lines[0].contains("sodium_mg"))
        assertTrue(lines[1].contains(",12.0,450.0"))
    }

    @Test
    fun backupIncludesExerciseGoals() = runBlocking {
        seed()
        val t = Tokens(ctx)
        ExerciseGoals.save(t, ExerciseGoals.withGoal(emptyMap(), ExerciseGoal("Bench Press", 80.0, 8, 4)))
        val file = File(ctx.cacheDir, "goals.json").apply { delete() }
        Backup.exportJson(ctx, Uri.fromFile(file))
        t.put(ExerciseGoals.KEY, "[]")
        Backup.restoreAny(ctx, Uri.fromFile(file), replace = false)
        val g = ExerciseGoals.load(Tokens(ctx))["bench press"]
        assertNotNull(g)
        assertEquals(80.0, g?.weightKg ?: 0.0, 0.001)
        assertEquals(8, g?.reps)
        assertEquals(4, g?.sets)
    }
}
