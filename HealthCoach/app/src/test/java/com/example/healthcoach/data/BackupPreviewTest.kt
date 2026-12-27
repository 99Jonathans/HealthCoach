package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class BackupPreviewTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        AutoBackup.folder(ctx).listFiles()?.forEach { it.delete() }
    }

    private fun seed() = runBlocking {
        dao.upsertDaily(Daily(date = "2026-12-20", steps = 7000, sleepMin = 450))
        dao.upsertBody(listOf(Body(1700000000000L, 82.0, 18.0, null)))
        dao.upsertWorkouts(listOf(Workout(10L, "2026-12-20", 1700000001000L, "Push", "Workout", 45, 0.0, 300.0, 0.0, "Bench Press: 80x8", "manual")))
        dao.addFood(Food(date = "2026-12-20", text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast"))
        dao.addFood(Food(date = "2026-12-20", text = "Apple", kcal = 80.0, protein = 0.0, carbs = 20.0, fat = 0.0, meal = "snack"))
        dao.addWater(WaterEntry(date = "2026-12-20", amountMl = 500, ts = 1700000002000L))
        dao.addReport(Report(weekStart = "2026-12-14", createdTs = 1700000003000L, text = "Weekly", kind = "weekly"))
        dao.addRoutine(Routine(name = "Push", createdTs = 1L, items = "Bench Press: 80x8"))
        dao.addCustom(CustomFood(name = "Shake", kcal = 200.0, protein = 30.0, carbs = 5.0, fat = 2.0))
        val threadId = dao.addThread(ChatThread(title = "Chat", createdTs = 1L, context = "nutrition"))
        dao.addChat(Chat(role = "user", content = "Hello", ts = 2L, context = "nutrition", threadId = threadId))
        dao.addChat(Chat(role = "assistant", content = "Hi", ts = 3L, context = "nutrition", threadId = threadId))
        dao.addPlan(PlanEntry(date = "2026-12-21", meal = "lunch", name = "Rice", kcal = 200.0, protein = 4.0, carbs = 44.0, fat = 1.0))
        dao.addShopping(ShoppingItem(name = "Rice", amount = "500 g"))
        dao.addFast(Fast(startTs = 1700000004000L, goalMin = 960))
        dao.addMeasurement(Measurement(date = "2026-12-20", ts = 1700000005000L, waistCm = 80.0))
        dao.addCachedProduct(CachedProduct(name = "Oats", kcal100 = 370.0, protein100 = 13.0, carbs100 = 60.0, fat100 = 7.0))
        dao.addTemplate(MealTemplate(name = "Breakfast", meal = "breakfast", items = "Oats|300|10|54|6|8"))
        dao.addPortion(Portion(foodKey = "oats", label = "1 bowl", grams = 60))
        val dishId = dao.addDish(Dish(date = "2026-12-20", meal = "lunch", name = "Bowl", grams = 200))
        dao.addFood(Food(date = "2026-12-20", text = "Rice", kcal = 200.0, protein = 4.0, carbs = 44.0, fat = 1.0, meal = "lunch", dishId = dishId))
    }

    @Test
    fun previewCountsRowsFromPlainJsonWithoutWritingToDatabase() = runBlocking {
        seed()
        val file = File(ctx.cacheDir, "preview-plain.json").apply { delete() }
        Backup.exportJson(ctx, Uri.fromFile(file))
        val before = listOf(
            dao.allDaily().size, dao.allBody().size, dao.allWorkoutsList().size, dao.allFood().size,
            dao.allWater().size, dao.allReports().size, dao.allChats().size, dao.allThreads().size,
            dao.allPlan().size, dao.allShopping().size, dao.allRoutines().size, dao.allCustom().size
        )
        val p = Backup.preview(ctx, Uri.fromFile(file))
        val after = listOf(
            dao.allDaily().size, dao.allBody().size, dao.allWorkoutsList().size, dao.allFood().size,
            dao.allWater().size, dao.allReports().size, dao.allChats().size, dao.allThreads().size,
            dao.allPlan().size, dao.allShopping().size, dao.allRoutines().size, dao.allCustom().size
        )
        assertEquals(before, after)
        assertEquals(Backup.SCHEMA, p.schema)
        assertTrue(p.exportedAt > 0L)
        assertEquals(1, p.body)
        assertEquals(1, p.workouts)
        assertEquals(3, p.food)
        assertEquals(1, p.water)
        assertEquals(2, p.chats)
        assertEquals(1, p.mealPlan)
        assertEquals(1, p.shopping)
        assertEquals(0, p.photos)
        assertFalse(p.isEncrypted)
        assertFalse(p.isArchive)
    }

    @Test
    fun previewOfEncryptedFileRequiresTheRightPassword() = runBlocking {
        seed()
        Tokens(ctx).put("backup_pw", "pw-42")
        val file = File(ctx.cacheDir, "preview-locked.json").apply { delete() }
        Backup.exportAny(ctx, Uri.fromFile(file))
        try {
            Backup.preview(ctx, Uri.fromFile(file))
            fail("expected BackupPasswordRequired")
        } catch (e: BackupPasswordRequired) { /* expected */ }
        try {
            Backup.preview(ctx, Uri.fromFile(file), "wrong")
            fail("expected BackupWrongPassword")
        } catch (e: BackupWrongPassword) { /* expected */ }
        val p = Backup.preview(ctx, Uri.fromFile(file), "pw-42")
        assertTrue(p.isEncrypted)
        assertFalse(p.isArchive)
        assertEquals(3, p.food)
    }

    @Test
    fun previewOfArchiveCountsPhotoFiles() = runBlocking {
        seed()
        val photo = File(ctx.filesDir, "chat_images/meal.jpg").apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        val threadId = dao.allThreads().single().id
        dao.addChat(Chat(role = "user", content = "Lunch", ts = 10L, context = "nutrition", threadId = threadId, imagePath = photo.absolutePath))
        val file = File(ctx.cacheDir, "preview-archive.hcb").apply { delete() }
        Backup.exportAny(ctx, Uri.fromFile(file))
        val p = Backup.preview(ctx, Uri.fromFile(file))
        assertTrue(p.isArchive)
        assertFalse(p.isEncrypted)
        assertEquals(1, p.photos)
        assertEquals(3, p.chats)
        assertEquals(3, p.food)
    }

    @Test
    fun previewOfLocalAutoBackupUsesTheDeviceKey() = runBlocking {
        seed()
        AutoBackup.run(ctx)
        val file = AutoBackup.latest(ctx)!!
        val p = Backup.preview(ctx, Uri.fromFile(file))
        assertTrue(p.isEncrypted)
        assertFalse(p.isArchive)
        assertEquals(3, p.food)
        assertEquals(2, p.chats)
    }

    @Test
    fun previewOfLocalFileWithUserPasswordFallsBackToStoredPassword() = runBlocking {
        seed()
        Tokens(ctx).put("backup_pw", "pw-local")
        AutoBackup.run(ctx)
        val file = AutoBackup.latest(ctx)!!
        val p = Backup.preview(ctx, Uri.fromFile(file), password = null)
        assertTrue(p.isEncrypted)
        assertEquals(3, p.food)
    }

    @Test
    fun previewRejectsNewerSchemaAndMalformedJson() = runBlocking {
        val newer = File(ctx.cacheDir, "preview-future.json").apply {
            writeText("{\"app\":\"HealthCoach\",\"schema\":${Backup.SCHEMA + 1}}")
        }
        try {
            Backup.preview(ctx, Uri.fromFile(newer))
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("newer", ignoreCase = true))
        }
        val broken = File(ctx.cacheDir, "preview-broken.json").apply { writeText("not json at all") }
        try {
            Backup.preview(ctx, Uri.fromFile(broken))
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.isNotBlank())
        }
        val foreign = File(ctx.cacheDir, "preview-foreign.json").apply { writeText("{\"app\":\"Other\"}") }
        try {
            Backup.preview(ctx, Uri.fromFile(foreign))
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Health Coach backup"))
        }
        val badShape = File(ctx.cacheDir, "preview-bad-shape.json").apply {
            writeText("{\"app\":\"HealthCoach\",\"schema\":16,\"food\":{\"oops\":1}}")
        }
        try {
            Backup.preview(ctx, Uri.fromFile(badShape))
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Health Coach backup"))
        }
    }

    @Test
    fun malformedArrayShapeDoesNotWipeOnReplaceRestore() = runBlocking {
        seed()
        val file = File(ctx.cacheDir, "bad-shape-replace.json").apply {
            writeText("{\"app\":\"HealthCoach\",\"schema\":16,\"food\":{\"oops\":1}}")
        }
        try {
            Backup.restoreAny(ctx, Uri.fromFile(file), replace = true)
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Health Coach backup"))
        }
        assertEquals(3, dao.allFood().size)
    }
}
