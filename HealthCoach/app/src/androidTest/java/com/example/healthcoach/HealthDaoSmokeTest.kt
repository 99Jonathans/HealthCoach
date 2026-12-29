package com.example.healthcoach

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.WaterEntry
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** On-device smoke test of the Room schema in memory (no real app database is touched). */
@RunWith(AndroidJUnit4::class)
class HealthDaoSmokeTest {
    private lateinit var db: AppDb
    private lateinit var dao: HealthDao

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDb::class.java).allowMainThreadQueries().build()
        dao = db.dao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun foodWaterAndWorkoutRoundTrip() = runBlocking {
        val today = "2026-12-23"
        val foodId = dao.addFood(
            Food(date = today, text = "Oats", kcal = 300.0, protein = 10.0, carbs = 54.0, fat = 6.0, meal = "breakfast", grams = 80)
        )
        dao.addWater(WaterEntry(date = today, amountMl = 250, ts = 1L))
        dao.upsertWorkouts(
            listOf(
                Workout(
                    id = 7L, date = today, startTs = 1L, name = "Push day", type = "WeightTraining",
                    durationMin = 45, distanceKm = 0.0, kcal = 0.0, avgHr = 0.0, description = "", source = "manual"
                )
            )
        )
        assertEquals("Oats", dao.foodById(foodId)?.text)
        assertEquals(250, dao.waterTotalNow(today))
        assertNull(dao.workoutById(7L)?.hcId)
        dao.setWorkoutHcId(7L, "hc-1")
        assertEquals("hc-1", dao.workoutById(7L)?.hcId)
        dao.deleteWorkouts(listOf(7L))
        assertNull(dao.workoutById(7L))
    }
}
