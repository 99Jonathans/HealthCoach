package com.example.healthcoach

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Backup
import com.example.healthcoach.data.Chat
import com.example.healthcoach.data.ChatThread
import com.example.healthcoach.data.Dish
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.Workout
import com.example.healthcoach.data.WorkoutSet
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * On-device backup/restore round-trips through the real ContentResolver, Room database and encrypted
 * token store: export a plain JSON backup and an encrypted .hcb archive, wipe the app, restore and
 * verify core data. Complements the Robolectric BackupTest with the real Android file and Keystore paths.
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreInstrumentedTest {
    private lateinit var ctx: Context
    private lateinit var dao: HealthDao
    private val tempFiles = mutableListOf<File>()
    private lateinit var photoFile: File
    private val photoBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Tokens(ctx).clear()
        ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit()
        runBlocking { AppDb.get(ctx).clearAllTables() }
        dao = AppDb.get(ctx).dao()
        Tokens(ctx).put("onboarded", 1L)
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
    }

    @After
    fun tearDown() {
        tempFiles.forEach { runCatching { it.delete() } }
        runCatching { photoFile.delete() }
        ctx.getSharedPreferences("live_workout", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun seed() {
        val day = "2027-01-01"
        val dishId = dao.addDish(Dish(date = day, meal = "lunch", name = "Rice bowl", grams = 250, createdTs = 10L))
        dao.addFood(Food(date = day, text = "Rice", kcal = 260.0, protein = 5.4, carbs = 56.0, fat = 0.6, meal = "lunch", grams = 200, dishId = dishId))
        dao.addFood(Food(date = day, text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast", grams = 80, fiber = 8.0))
        dao.addWater(WaterEntry(date = day, amountMl = 500, ts = 1_700_000_001_000L))
        dao.upsertWorkouts(
            listOf(
                Workout(
                    id = 77L, date = day, startTs = 1_700_000_002_000L, name = "Push day", type = "WeightTraining",
                    durationMin = 50, distanceKm = 0.0, kcal = 320.0, avgHr = 112.0, description = "Bench Press", source = "manual"
                )
            )
        )
        dao.upsertSets(listOf(WorkoutSet(workoutId = 77L, exercise = "Bench Press", exerciseIndex = 0, setIndex = 0, weightKg = 80.0, reps = 8)))
        val threadId = dao.addThread(ChatThread(title = "Nutrition", createdTs = 1_700_000_003_000L, context = "nutrition"))
        val dir = File(ctx.filesDir, "chat_images").apply { mkdirs() }
        photoFile = File(dir, "restore_test_photo.jpg")
        photoFile.writeBytes(photoBytes)
        dao.addChat(Chat(role = "user", content = "Lunch photo", ts = 1_700_000_004_000L, context = "nutrition", threadId = threadId, imagePath = photoFile.absolutePath))
        Tokens(ctx).put("profile", "Integration profile")
        Tokens(ctx).put("t_kcal", 2400L)
        Tokens(ctx).put("water_goal", 2200L)
    }

    private suspend fun assertCoreDataRestored() {
        val foods = dao.allFood()
        assertEquals(2, foods.size)
        val oats = foods.first { it.text == "Oats" }
        assertEquals("Oats", oats.text)
        assertEquals(300.0, oats.kcal, 0.001)
        assertEquals(80, oats.grams)
        assertTrue(oats.fiber == 8.0)
        val rice = foods.first { it.text == "Rice" }
        assertTrue("Dish link must survive restore", rice.dishId > 0)
        assertEquals("Rice bowl", dao.allDishes().single().name)
        val workout = dao.allWorkoutsList().single()
        assertEquals("Push day", workout.name)
        assertEquals(50, workout.durationMin)
        val sets = dao.setsFor(workout.id)
        assertEquals(1, sets.size)
        assertEquals("Bench Press", sets.single().exercise)
        assertEquals(80.0, sets.single().weightKg, 0.001)
        assertEquals(8, sets.single().reps)
        assertEquals(500, dao.waterTotalNow("2027-01-01"))
        val tokens = Tokens(ctx)
        assertEquals("Integration profile", tokens.str("profile"))
        assertEquals(2400L, tokens.long("t_kcal"))
        assertEquals(2200L, tokens.long("water_goal"))
    }

    private fun tempFile(prefix: String, suffix: String): File =
        File(ctx.cacheDir, "$prefix-${System.nanoTime()}$suffix").also { tempFiles += it }

    @Test
    fun jsonBackupRestoresCoreDataAfterWipe() = runBlocking {
        seed()
        val file = tempFile("hc-json", ".json")
        Backup.exportJson(ctx, Uri.fromFile(file))
        assertTrue("JSON export must write a file", file.length() > 0)
        assertTrue(file.readText().contains("\"Oats\""))

        Backup.wipeAll(ctx, includeBackups = false)
        assertTrue(dao.allFood().isEmpty())
        assertFalse(dao.allWorkoutsList().isNotEmpty())

        val message = Backup.restoreJson(ctx, Uri.fromFile(file), replace = true)
        assertTrue(message.isNotBlank())
        assertCoreDataRestored()
    }

    @Test
    fun encryptedHcbArchiveRestoresCoreDataAndPhoto() = runBlocking {
        seed()
        Tokens(ctx).put("backup_pw", "integration-secret")
        val file = tempFile("hc-archive", ".hcb")
        Backup.exportAny(ctx, Uri.fromFile(file))
        assertTrue("Archive export must write a file", file.length() > 0)

        Backup.wipeAll(ctx, includeBackups = false)
        assertTrue(dao.allFood().isEmpty())
        assertFalse("Wipe must remove chat photos", photoFile.exists())

        val preview = Backup.preview(ctx, Uri.fromFile(file), "integration-secret")
        assertTrue(preview.isArchive)
        assertTrue(preview.isEncrypted)
        assertEquals(2, preview.food)
        assertEquals(1, preview.workouts)

        Backup.restoreAny(ctx, Uri.fromFile(file), replace = true, password = "integration-secret")
        assertCoreDataRestored()
        val chat = dao.allChats().single()
        assertNotNull("Restored chat must keep its photo path", chat.imagePath)
        val restored = File(chat.imagePath!!)
        assertTrue("Restored photo file must exist", restored.isFile)
        assertArrayEquals(photoBytes, restored.readBytes())
    }
}
