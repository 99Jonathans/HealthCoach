package com.example.healthcoach.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "daily")
data class Daily(
    @PrimaryKey val date: String, // yyyy-MM-dd
    val steps: Long = 0, val kcalBurned: Double = 0.0,
    val avgHr: Long = 0, val minHr: Long = 0, val maxHr: Long = 0,
    val sleepMin: Long = 0, val deepMin: Long = 0, val remMin: Long = 0,
    val lightMin: Long = 0, val awakeMin: Long = 0,
    /** overnight HRV (RMSSD) in ms from Health Connect, 0 = not available */
    val hrvMs: Double = 0.0,
    /** blood oxygen in percent, 0 = not available */
    val spo2: Double = 0.0,
    /** breathing rate per minute, 0 = not available */
    val respRate: Double = 0.0,
    /** resting heart rate in bpm, 0 = not available */
    val restingHr: Long = 0
)

@Entity(tableName = "body")
data class Body(
    @PrimaryKey val ts: Long, val weightKg: Double?, val fatPct: Double?, val muscleKg: Double?,
    /** "health_connect" for rows synced from Health Connect, "manual" for values entered in the app */
    val source: String = "manual"
)

@Entity(tableName = "workout", indices = [Index("date"), Index("startTs")])
data class Workout(
    @PrimaryKey val id: Long, val date: String, val startTs: Long, val name: String, val type: String,
    val durationMin: Int, val distanceKm: Double, val kcal: Double, val avgHr: Double, val description: String,
    /** "health_connect", "csv", "liftoff", "manual" (or legacy "strava") */
    val source: String = "manual",
    /** id of the ExerciseSessionRecord written to Health Connect (export), null if not exported */
    val hcId: String? = null
)

/** One structured set of a workout ([workoutId] = [Workout.id]); bodyweight sets have weightKg = 0. */
@Entity(tableName = "workout_set", indices = [Index("workoutId")])
data class WorkoutSet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutId: Long,
    val exercise: String,
    /** 0-based order of the exercise inside the workout */
    val exerciseIndex: Int,
    /** 0-based order of the set inside the exercise */
    val setIndex: Int,
    val weightKg: Double = 0.0,
    val reps: Int = 0,
    /** optional perceived exertion of this set (6..10, 0.5 steps), null = not set */
    val rpe: Double? = null,
    /** warm-up sets are stored and shown but do not count for volume, PRs or muscle balance */
    val warmup: Boolean = false
)

@Entity(tableName = "food", indices = [Index("date"), Index("dishId")])
data class Food(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val text: String,
    /** tracked with one decimal place (0.1 kcal / 0.1 g / 0.1 mg) */
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
    /** breakfast | lunch | dinner | snack */
    val meal: String = "snack",
    val fiber: Double = 0.0,
    /** optional secondary nutrients: sugar in g, sodium in mg */
    val sugar: Double = 0.0,
    val sodium: Double = 0.0,
    /** id of the NutritionRecord written to Health Connect (export), null if not exported */
    val hcId: String? = null,
    /** eaten amount in grams (0 = unknown); shown in the diary and used for suggestions */
    val grams: Int = 0,
    /** planned but not eaten yet: does not count toward day totals */
    val planned: Boolean = false,
    /** id of the dish this entry belongs to (0 = standalone food) */
    val dishId: Long = 0
)

/** A composed dish (e.g. "Spaghetti Bolognese"): its ingredients are regular [Food] rows with [Food.dishId] = [Dish.id]. */
@Entity(tableName = "dish", indices = [Index("date")])
data class Dish(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, val meal: String, val name: String,
    /** total weight of all ingredients in grams (0 = unknown) */
    val grams: Int = 0,
    val createdTs: Long = 0,
    /** saved recipe this dish came from, "" otherwise */
    val recipe: String = ""
)

@Entity(tableName = "chat", indices = [Index("threadId")])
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
@Entity(tableName = "chat_thread", indices = [Index("context")])
data class ChatThread(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val createdTs: Long, val context: String
)

@Entity(tableName = "water", indices = [Index("date")])
data class WaterEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val amountMl: Int, val ts: Long,
    val hcId: String? = null
)

@Entity(tableName = "report", indices = [Index("weekStart", "kind")])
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
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double, val fiber: Double = 0.0, val favorite: Boolean = true,
    @ColumnInfo(defaultValue = "0.0") val sugar: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val sodium: Double = 0.0
)

/** Quick-log meal template ("usual breakfast"); [items] = lines "name|kcal|protein|carbs|fat|fiber". */
@Entity(tableName = "meal_template")
data class MealTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val meal: String, val items: String
)

/** Saved household portion for a food or product, e.g. "1 slice" = 45 g. */
@Entity(tableName = "portion", indices = [Index("foodKey")])
data class Portion(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** lower-case food/product name, see foodKey() */
    val foodKey: String,
    val label: String,
    val grams: Int
)

/** One entry of the weekly meal plan: a planned meal on a date, optionally copied from a saved recipe. */
@Entity(tableName = "meal_plan", indices = [Index("date")])
data class PlanEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, val meal: String, val name: String,
    /** servings x 100 (100 = 1 portion, 50 = ½ portion) */
    val servingsX100: Int = 100,
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double, val fiber: Double = 0.0,
    val grams: Int = 0,
    /** saved recipe this entry came from, "" for other foods */
    val recipe: String = "",
    /** recipe ingredient text used to build the shopping list */
    val ingredients: String = "",
    @ColumnInfo(defaultValue = "0.0") val sugar: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val sodium: Double = 0.0
)

/** Checkable shopping list item, built from the meal plan or added by hand. */
@Entity(tableName = "shopping_item", indices = [Index("done")])
data class ShoppingItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val amount: String = "", val done: Boolean = false,
    val createdTs: Long = 0, val fromPlan: Boolean = false
)

/** Remembered product from a confirmed AI food item (brand, store, per-100 g values) for future lookups. */
@Entity(tableName = "product_cache", indices = [Index("lastUsedTs")])
data class CachedProduct(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val brand: String = "", val store: String = "", val source: String = "",
    val kcal100: Double, val protein100: Double, val carbs100: Double, val fat100: Double,
    val fiber100: Double = 0.0, val sugar100: Double = 0.0, val sodium100: Double = 0.0,
    val servingG: Int = 0, val lastUsedTs: Long = 0
)

/** Body measurements in cm (0 = not measured that day): waist, hip, chest, neck, upper arm. */
@Entity(tableName = "measurement", indices = [Index("date")])
data class Measurement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, val ts: Long,
    val waistCm: Double = 0.0, val hipCm: Double = 0.0, val chestCm: Double = 0.0,
    val neckCm: Double = 0.0, val armCm: Double = 0.0
)

/** Optional progress photo (e.g. body check-in). The file lives in app-private filesDir/progress_photos and is backed up only in .hcb archives (encrypted when a backup password is set). */
@Entity(tableName = "progress_photo", indices = [Index("date")])
data class ProgressPhoto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val ts: Long,
    val path: String,
    val note: String = ""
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
