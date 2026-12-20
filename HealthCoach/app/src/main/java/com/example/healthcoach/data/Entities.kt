package com.example.healthcoach.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "daily")
data class Daily(
    @PrimaryKey val date: String, // yyyy-MM-dd
    val steps: Long = 0, val kcalBurned: Double = 0.0,
    val avgHr: Long = 0, val minHr: Long = 0, val maxHr: Long = 0,
    val sleepMin: Long = 0, val deepMin: Long = 0, val remMin: Long = 0,
    val lightMin: Long = 0, val awakeMin: Long = 0
)

@Entity(tableName = "body")
data class Body(@PrimaryKey val ts: Long, val weightKg: Double?, val fatPct: Double?, val muscleKg: Double?)

@Entity(tableName = "workout")
data class Workout(
    @PrimaryKey val id: Long, val date: String, val startTs: Long, val name: String, val type: String,
    val durationMin: Int, val distanceKm: Double, val kcal: Double, val avgHr: Double, val description: String,
    /** "health_connect", "csv", "manual" (or legacy "strava") */
    val source: String = "strava"
)

@Entity(tableName = "food")
data class Food(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val text: String,
    val kcal: Int, val protein: Int, val carbs: Int, val fat: Int,
    /** breakfast | lunch | dinner | snack */
    val meal: String = "snack",
    val fiber: Int = 0,
    /** optional secondary nutrients: sugar in g, sodium in mg */
    val sugar: Int = 0,
    val sodium: Int = 0,
    /** id of the NutritionRecord written to Health Connect (export), null if not exported */
    val hcId: String? = null,
    /** eaten amount in grams (0 = unknown); shown in the diary and used for suggestions */
    val grams: Int = 0,
    /** planned but not eaten yet: does not count toward day totals */
    val planned: Boolean = false
)

@Entity(tableName = "chat")
data class Chat(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val role: String, val content: String, val ts: Long,
    /** general | nutrition | training | health - every coach persona has its own thread */
    val context: String = "general",
    /** conversation this message belongs to */
    val threadId: Long = 0,
    /** absolute path of an attached (downscaled) photo, or null */
    val imagePath: String? = null
)

/** One conversation inside a coach persona (several per persona, ChatGPT-style). */
@Entity(tableName = "chat_thread")
data class ChatThread(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val createdTs: Long, val context: String
)

@Entity(tableName = "water")
data class WaterEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val amountMl: Int, val ts: Long,
    val hcId: String? = null
)

@Entity(tableName = "report")
data class Report(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val weekStart: String, val createdTs: Long, val text: String,
    /** daily | weekly | monthly */
    val kind: String = "weekly"
)

/** Workout routine / template: set of exercises that can be started with one tap. */
@Entity(tableName = "routine")
data class Routine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdTs: Long, val items: String
)

/** Favorite / custom foods ("My foods"). */
@Entity(tableName = "custom_food")
data class CustomFood(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String,
    val kcal: Int, val protein: Int, val carbs: Int, val fat: Int, val fiber: Int = 0, val favorite: Boolean = true
)

/** Quick-log meal template ("usual breakfast"); [items] = lines "name|kcal|protein|carbs|fat|fiber". */
@Entity(tableName = "meal_template")
data class MealTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val meal: String, val items: String
)

/** Saved household portion for a food or product, e.g. "1 slice" = 45 g. */
@Entity(tableName = "portion")
data class Portion(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** lower-case food/product name, see foodKey() */
    val foodKey: String,
    val label: String,
    val grams: Int
)

/** One intermittent fasting session. [endTs] is null while the fast is running. */
@Entity(tableName = "fast")
data class Fast(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTs: Long,
    val endTs: Long? = null,
    /** fasting goal in minutes, e.g. 960 = 16:8 */
    val goalMin: Int = 960
)
