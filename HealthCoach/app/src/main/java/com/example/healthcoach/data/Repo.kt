package com.example.healthcoach.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Volume
import androidx.room.withTransaction
import com.example.healthcoach.tile.WaterTileService
import com.example.healthcoach.widget.HealthWidget
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Best-effort export of food + water to Health Connect (only when enabled in Settings and permitted). */
object HcExport {
    val WRITE = setOf(
        HealthPermission.getWritePermission(NutritionRecord::class),
        HealthPermission.getWritePermission(HydrationRecord::class)
    )

    fun enabled(ctx: Context) = Tokens(ctx).long("hc_export") == 1L

    private suspend fun client(ctx: Context): HealthConnectClient? {
        if (!enabled(ctx) || HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE) return null
        val c = HealthConnectClient.getOrCreate(ctx)
        return c.takeIf { it.permissionController.getGrantedPermissions().containsAll(WRITE) }
    }

    /** One-minute window ending now (today) or at noon (past days). */
    private fun span(date: String, ts: Long?): Triple<Instant, Instant, ZoneOffset> {
        val zone = ZoneId.systemDefault()
        val end = if (date == LocalDate.now().toString()) Instant.ofEpochMilli(ts ?: System.currentTimeMillis())
        else LocalDate.parse(date).atTime(12, 0).atZone(zone).toInstant()
        return Triple(end.minusSeconds(60), end, zone.rules.getOffset(end))
    }

    private fun mealType(m: String) = when (m) {
        "breakfast" -> MealType.MEAL_TYPE_BREAKFAST
        "lunch" -> MealType.MEAL_TYPE_LUNCH
        "dinner" -> MealType.MEAL_TYPE_DINNER
        else -> MealType.MEAL_TYPE_SNACK
    }

    /**
     * Writes (or replaces) the NutritionRecord of food row [id] and stores the record id.
     * Safety: the new record is inserted FIRST; the old record is deleted only after the insert succeeded,
     * and the new hcId is stored only on success. A failed request therefore never loses the old link.
     */
    suspend fun pushFood(ctx: Context, dao: HealthDao, id: Long) {
        try {
            val c = client(ctx) ?: return
            val f = dao.foodById(id) ?: return
            if (f.planned) {
                // Planned meals are not eaten yet: remove a previously exported record, if any.
                f.hcId?.let { old ->
                    val removed = runCatching { c.deleteRecords(NutritionRecord::class, listOf(old), emptyList()) }.isSuccess
                    if (removed) dao.setFoodHcId(id, null)
                }
                return
            }
            val (s, e, off) = span(f.date, null)
            val rec = NutritionRecord(
                startTime = s, startZoneOffset = off, endTime = e, endZoneOffset = off,
                energy = Energy.kilocalories(f.kcal.toDouble()), protein = Mass.grams(f.protein.toDouble()),
                totalCarbohydrate = Mass.grams(f.carbs.toDouble()), totalFat = Mass.grams(f.fat.toDouble()),
                dietaryFiber = Mass.grams(f.fiber.toDouble()),
                sugar = Mass.grams(f.sugar.toDouble()), sodium = Mass.milligrams(f.sodium.toDouble()),
                name = f.text, mealType = mealType(f.meal)
            )
            val newId = c.insertRecords(listOf(rec)).recordIdsList.firstOrNull() ?: return
            // Only now remove the previous record; if that fails the new one still exists (no data loss).
            f.hcId?.takeIf { it != newId }?.let { old ->
                runCatching { c.deleteRecords(NutritionRecord::class, listOf(old), emptyList()) }
            }
            dao.setFoodHcId(id, newId)
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { /* best effort */ }
    }

    suspend fun removeFood(ctx: Context, f: Food) {
        try {
            val id = f.hcId ?: return
            client(ctx)?.deleteRecords(NutritionRecord::class, listOf(id), emptyList())
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { }
    }

    /** Inserts the new hydration record first, then deletes the old one and stores the new id on success. */
    suspend fun pushWater(ctx: Context, dao: HealthDao, id: Long, w: WaterEntry) {
        try {
            val c = client(ctx) ?: return
            val oldId = w.hcId ?: dao.waterById(id)?.hcId
            val (s, e, off) = span(w.date, w.ts)
            val rec = HydrationRecord(
                startTime = s, startZoneOffset = off, endTime = e, endZoneOffset = off,
                volume = Volume.milliliters(w.amountMl.toDouble())
            )
            val newId = c.insertRecords(listOf(rec)).recordIdsList.firstOrNull() ?: return
            oldId?.takeIf { it != newId }?.let { old ->
                runCatching { c.deleteRecords(HydrationRecord::class, listOf(old), emptyList()) }
            }
            dao.setWaterHcId(id, newId)
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { }
    }

    suspend fun removeWater(ctx: Context, w: WaterEntry) {
        try {
            val id = w.hcId ?: return
            client(ctx)?.deleteRecords(HydrationRecord::class, listOf(id), emptyList())
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { }
    }

    // ---- optional: write manually logged workouts back to Health Connect ----
    val WRITE_WORKOUTS = setOf(HealthPermission.getWritePermission(ExerciseSessionRecord::class))

    private suspend fun workoutClient(ctx: Context): HealthConnectClient? {
        if (HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE) return null
        val c = HealthConnectClient.getOrCreate(ctx)
        return c.takeIf { it.permissionController.getGrantedPermissions().containsAll(WRITE_WORKOUTS) }
    }

    /** Maps a workout type/name to a Health Connect exercise type (pure helper). */
    fun exerciseTypeFor(w: Workout): Int {
        val key = (w.type + " " + w.name).lowercase(Locale.ROOT)
        return when {
            listOf("weight", "strength", "kraft", "push", "pull", "legs", "gym", "bench", "squat", "deadlift").any { it in key } ->
                ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            listOf("run", "lauf", "jog").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            listOf("walk", "spazier", "gehen").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            listOf("ride", "bike", "rad", "velo").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            listOf("hike", "wander").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
            listOf("hiit", "interval").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
            listOf("yoga").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
            listOf("swim", "schwimm").any { it in key } -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }

    /** Builds the Health Connect session record of a manual workout (pure helper, unit-tested). */
    fun workoutRecord(w: Workout, zone: ZoneId = ZoneId.systemDefault()): ExerciseSessionRecord {
        val start = Instant.ofEpochMilli(w.startTs)
        val end = start.plusSeconds(w.durationMin * 60L)
        return ExerciseSessionRecord(
            startTime = start, startZoneOffset = zone.rules.getOffset(start),
            endTime = end, endZoneOffset = zone.rules.getOffset(end),
            exerciseType = exerciseTypeFor(w), title = w.name.take(80), notes = w.description.take(500)
        )
    }

    /**
     * Keeps the Health Connect record of an edited exported workout in sync: inserts the new record FIRST,
     * deletes the old one afterwards and only then stores the new id. A failed request never loses the old link.
     */
    suspend fun replaceWorkout(ctx: Context, dao: HealthDao, oldHcId: String, w: Workout) {
        try {
            val c = workoutClient(ctx) ?: return
            if (w.source != "manual" || w.durationMin <= 0) {
                val removed = runCatching { c.deleteRecords(ExerciseSessionRecord::class, listOf(oldHcId), emptyList()) }.isSuccess
                if (removed) dao.setWorkoutHcId(w.id, null)
                return
            }
            val newId = c.insertRecords(listOf(workoutRecord(w))).recordIdsList.firstOrNull() ?: return
            if (newId != oldHcId) runCatching { c.deleteRecords(ExerciseSessionRecord::class, listOf(oldHcId), emptyList()) }
            dao.setWorkoutHcId(w.id, newId)
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { /* best effort */ }
    }

    /** Removes the Health Connect session of a deleted exported workout and clears its legacy export marker. */
    suspend fun removeWorkout(ctx: Context, w: Workout) {
        try {
            w.hcId?.let { hc -> workoutClient(ctx)?.deleteRecords(ExerciseSessionRecord::class, listOf(hc), emptyList()) }
            val t = Tokens(ctx)
            val done = t.str("hc_exported_workouts").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }
            if (w.id in done) t.put("hc_exported_workouts", pruneExportedIds(done - w.id).joinToString(","))
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { /* best effort */ }
    }

    /**
     * Writes manual workouts (source "manual", duration > 0) to Health Connect once and stores the record id
     * on the workout row. Returns the number of written sessions, or null when Health Connect or permission is missing.
     */
    suspend fun pushWorkouts(ctx: Context): Int? {
        return try {
            val c = workoutClient(ctx) ?: return null
            val dao = AppDb.get(ctx).dao()
            val t = Tokens(ctx)
            // Legacy marker from older versions (before workout.hcId existed): never export those rows again.
            val done = t.str("hc_exported_workouts").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toMutableSet()
            var count = 0
            for (w in dao.allWorkoutsList()) {
                if (w.source != "manual" || w.durationMin <= 0 || w.hcId != null || w.id in done) continue
                val newId = c.insertRecords(listOf(workoutRecord(w))).recordIdsList.firstOrNull() ?: continue
                dao.setWorkoutHcId(w.id, newId)
                done += w.id
                count++
            }
            // Keep markers for every exported live row: dropping old markers after 500 rows would
            // export those workouts to Health Connect a second time on the next push.
            if (count > 0) t.put("hc_exported_workouts", done.sorted().joinToString(","))
            count
        } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { null }
    }

    /** Keeps the exported-workout id list bounded (oldest entries are dropped, newest [keep] stay). */
    fun pruneExportedIds(ids: List<Long>, keep: Int = 500): List<Long> = ids.takeLast(keep.coerceAtLeast(1))
}

const val DEFAULT_WATER_GOAL = 3000
const val DEFAULT_STEP_GOAL = 10_000
const val DEFAULT_SLEEP_GOAL_MIN = 480
const val DEFAULT_WORKOUT_GOAL = 3
const val DEFAULT_FAST_GOAL_MIN = 960

/** Daily water goal in ml (user setting, default 3000). */
fun waterGoalMl(ctx: Context): Int = Tokens(ctx).long("water_goal").toInt().takeIf { it in 500..10000 } ?: DEFAULT_WATER_GOAL

/** Daily step goal (user setting, default 10,000). */
fun stepGoalSteps(ctx: Context): Int = Tokens(ctx).long("step_goal").toInt().takeIf { it in 1000..50000 } ?: DEFAULT_STEP_GOAL

/** Sleep goal per night in minutes (user setting, default 480 = 8 h). */
fun sleepGoalMinutes(ctx: Context): Int = Tokens(ctx).long("sleep_goal").toInt().takeIf { it in 300..720 } ?: DEFAULT_SLEEP_GOAL_MIN

/** Height in cm (user setting, null = not set; used for BMI). */
fun heightCentimeters(ctx: Context): Int? = Tokens(ctx).long("height_cm").toInt().takeIf { it in 100..250 }

/** Workout sessions per week goal (user setting, default 3). */
fun workoutGoalSessions(ctx: Context): Int = Tokens(ctx).long("workout_goal").toInt().takeIf { it in 1..14 } ?: DEFAULT_WORKOUT_GOAL

/** Fasting goal in minutes (user setting, default 960 = 16:8). */
fun fastGoalMinutes(ctx: Context): Int = Tokens(ctx).long("fast_goal").toInt().takeIf { it in 600..1440 } ?: DEFAULT_FAST_GOAL_MIN

/** Single place for food/water writes: DB + Health Connect export + widget refresh. Used by UI, Coach, tile and widget. */
object Repo {
    suspend fun refreshWidget(ctx: Context) {
        try { HealthWidget().updateAll(ctx) } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { }
        WaterTileService.requestUpdate(ctx)
    }

    /** Workouts that [HcExport.pushWorkouts] would still write (manual, valid duration, not linked or legacy-marked). */
    suspend fun pendingWorkoutCount(ctx: Context): Int {
        val done = Tokens(ctx).str("hc_exported_workouts").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
        return runCatching {
            AppDb.get(ctx).dao().allWorkoutsList().count {
                it.source == "manual" && it.durationMin > 0 && it.hcId == null && it.id !in done
            }
        }.getOrDefault(0)
    }

    /** One decimal for every nutrition value and a safe weight range (0..5000 g) for all writes. */
    private fun Food.cleanForSave(): Food = copy(
        kcal = kcal.dec1(), protein = protein.dec1(), carbs = carbs.dec1(), fat = fat.dec1(),
        fiber = fiber.dec1(), sugar = sugar.dec1(), sodium = sodium.dec1(), grams = grams.coerceIn(0, 5000)
    )

    /** Keeps the dish header in sync with its ingredient rows (weight total, meal, date, delete when empty). */
    private suspend fun syncDish(dao: HealthDao, dishId: Long) {
        if (dishId <= 0L) return
        val dish = dao.dishById(dishId) ?: return
        val items = dao.foodsOfDish(dishId)
        if (items.isEmpty()) dao.deleteDish(dishId)
        else dao.updateDish(
            dish.copy(grams = items.sumOf { it.grams }.coerceIn(0, 5000), meal = items.first().meal, date = items.first().date)
        )
    }

    /** Remembers a manually or barcode-entered standalone food per 100 g for offline lookups (never overwrites a known product). */
    private suspend fun rememberCachedFood(ctx: Context, dao: HealthDao, f: Food) {
        if (f.grams <= 0 || f.kcal <= 0.0 || f.dishId > 0L || f.planned) return
        val name = f.text.trim().take(70)
        if (name.isBlank()) return
        runCatching {
            val exists = dao.allCachedProducts().any { FoodLookup.normalize(it.name) == FoodLookup.normalize(name) }
            if (!exists) {
                val k = 100.0 / f.grams
                FoodLookup.remember(
                    ctx, dao,
                    LookupCandidate(
                        name = name, source = LOOKUP_SOURCE_HISTORY,
                        kcal100 = (f.kcal * k).round1(), protein100 = (f.protein * k).round1(),
                        carbs100 = (f.carbs * k).round1(), fat100 = (f.fat * k).round1(),
                        fiber100 = (f.fiber * k).round1(), sugar100 = (f.sugar * k).round1(),
                        sodium100 = (f.sodium * k).round1(), servingG = f.grams.coerceIn(0, 2000)
                    )
                )
            }
        }
    }

    suspend fun addFood(ctx: Context, f: Food): Long {
        val dao = AppDb.get(ctx).dao()
        val safe = f.cleanForSave()
        val id = dao.addFood(safe)
        syncDish(dao, safe.dishId)
        rememberCachedFood(ctx, dao, safe)
        HcExport.pushFood(ctx, dao, id)
        refreshWidget(ctx)
        return id
    }

    suspend fun updateFood(ctx: Context, f: Food) {
        val dao = AppDb.get(ctx).dao()
        val old = dao.foodById(f.id)
        val safe = f.cleanForSave().copy(hcId = old?.hcId) // keep the Health Connect link
        dao.updateFood(safe)
        // A dish is one unit: a changed meal, planned flag or date applies to every ingredient row of the dish.
        if (safe.dishId > 0L) {
            dao.foodsOfDish(safe.dishId).filter { it.id != safe.id }.forEach { other ->
                if (other.meal != safe.meal || other.planned != safe.planned || other.date != safe.date) {
                    dao.updateFood(other.copy(meal = safe.meal, planned = safe.planned, date = safe.date))
                    HcExport.pushFood(ctx, dao, other.id)
                }
            }
        }
        syncDish(dao, safe.dishId)
        if (old != null && old.dishId != safe.dishId) syncDish(dao, old.dishId)
        HcExport.pushFood(ctx, dao, safe.id)
        refreshWidget(ctx)
    }

    suspend fun deleteFood(ctx: Context, f: Food) {
        val dao = AppDb.get(ctx).dao()
        val old = dao.foodById(f.id) ?: f
        HcExport.removeFood(ctx, old)
        dao.deleteFood(f.id)
        syncDish(dao, old.dishId)
        refreshWidget(ctx)
    }

    /** Replaces the structured sets of [w]; [exercises] = null derives them from the description text. */
    private suspend fun setWorkoutSets(dao: HealthDao, w: Workout, exercises: List<WorkoutExercise>? = null) {
        dao.deleteSetsFor(w.id)
        val rows = rowsFor(w.id, exercises ?: exercisesFromDescription(w.description))
        if (rows.isNotEmpty()) dao.upsertSets(rows)
    }

    /** Writes the current Strong CSV for LiftOff when the automatic export is enabled (no-op otherwise). */
    private suspend fun syncLiftOff(ctx: Context, dao: HealthDao) {
        runCatching {
            LiftOffExport.autoExport(ctx, dao.allWorkoutsList(), dao.allSets().groupBy { it.workoutId })
        }
    }

    /** Adds a local workout row and its structured sets atomically. Health Connect write-back stays explicit, as for food. */
    suspend fun addWorkout(ctx: Context, w: Workout, exercises: List<WorkoutExercise>? = null) {
        val db = AppDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            dao.upsertWorkouts(listOf(w))
            setWorkoutSets(dao, w, exercises)
        }
        refreshWidget(ctx)
        syncLiftOff(ctx, dao)
    }

    /** Updates a workout and its structured sets atomically, and keeps its exported Health Connect record in sync. */
    suspend fun updateWorkout(ctx: Context, w: Workout, exercises: List<WorkoutExercise>? = null) {
        val db = AppDb.get(ctx)
        val dao = db.dao()
        val merged = db.withTransaction {
            val old = dao.workoutById(w.id)
            val next = w.copy(hcId = old?.hcId)
            dao.upsertWorkouts(listOf(next))
            setWorkoutSets(dao, next, exercises)
            next
        }
        merged.hcId?.let { oldHc -> HcExport.replaceWorkout(ctx, dao, oldHc, merged) }
        refreshWidget(ctx)
        syncLiftOff(ctx, dao)
    }

    /** Deletes a workout and its structured sets and removes its exported Health Connect record (if any). */
    suspend fun deleteWorkout(ctx: Context, w: Workout) {
        val db = AppDb.get(ctx)
        val dao = db.dao()
        val old = dao.workoutById(w.id) ?: w
        HcExport.removeWorkout(ctx, old)
        db.withTransaction {
            dao.deleteWorkout(w.id)
            dao.deleteSetsFor(w.id)
        }
        refreshWidget(ctx)
        syncLiftOff(ctx, dao)
    }

    /**
     * Restores an undone deleted workout as a local row; HC export happens later. [sets] restores the
     * exact structured sets of the snapshot, an empty list derives them from the description.
     */
    suspend fun restoreWorkout(ctx: Context, w: Workout, sets: List<WorkoutSet> = emptyList()) {
        val db = AppDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            dao.upsertWorkouts(listOf(w.copy(hcId = null)))
            if (sets.isNotEmpty()) {
                dao.deleteSetsFor(w.id)
                dao.upsertSets(sets.map { it.copy(id = 0, workoutId = w.id) })
            } else setWorkoutSets(dao, w, null)
        }
        syncLiftOff(ctx, dao)
    }

    /** Writes imported workouts (CSV, shared files) and refreshes their structured sets atomically from the descriptions. */
    suspend fun saveWorkouts(ctx: Context, workouts: List<Workout>) {
        if (workouts.isEmpty()) return
        val db = AppDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            dao.upsertWorkouts(workouts)
            workouts.forEach { w -> setWorkoutSets(dao, w, null) }
        }
        runCatching { LiftOffExport.autoExport(ctx, dao.allWorkoutsList(), dao.allSets().groupBy { it.workoutId }) }
        refreshWidget(ctx)
    }

    /** Writes imported food entries (CSV, shared files). Health Connect export stays explicit, as for workouts. */
    suspend fun saveFoods(ctx: Context, foods: List<Food>) {
        if (foods.isEmpty()) return
        AppDb.get(ctx).dao().upsertFoods(foods.map { it.cleanForSave() })
        refreshWidget(ctx)
    }

    // ---- transaction-safe helpers for HistoryImport (DB only; HC/LiftOff/widget run after the commit) ----
    internal suspend fun deleteFoodRow(ctx: Context, f: Food) {
        val dao = AppDb.get(ctx).dao()
        val old = dao.foodById(f.id) ?: f
        dao.deleteFood(f.id)
        syncDish(dao, old.dishId)
    }

    internal suspend fun deleteWorkoutRow(ctx: Context, w: Workout) {
        val dao = AppDb.get(ctx).dao()
        dao.deleteWorkout(w.id)
        dao.deleteSetsFor(w.id)
    }

    internal suspend fun saveFoodsRows(ctx: Context, foods: List<Food>) {
        if (foods.isEmpty()) return
        AppDb.get(ctx).dao().upsertFoods(foods.map { it.cleanForSave() })
    }

    internal suspend fun saveWorkoutsRows(ctx: Context, workouts: List<Workout>) {
        if (workouts.isEmpty()) return
        val dao = AppDb.get(ctx).dao()
        dao.upsertWorkouts(workouts)
        workouts.forEach { w -> setWorkoutSets(dao, w, null) }
    }

    /** Side effects after a committed history import (Health Connect records of replaced rows, widget, LiftOff CSV). */
    internal suspend fun afterImport(
        ctx: Context, removedFoods: List<Food>, removedWorkouts: List<Workout>, addedWorkouts: Int
    ) {
        removedFoods.forEach { runCatching { HcExport.removeFood(ctx, it) } }
        removedWorkouts.forEach { runCatching { HcExport.removeWorkout(ctx, it) } }
        refreshWidget(ctx)
        if (addedWorkouts > 0) {
            val dao = AppDb.get(ctx).dao()
            syncLiftOff(ctx, dao)
        }
    }

    /**
     * Saves confirmed AI food items. Items that share a non-blank [FoodMatch.dishKey] become one dish
     * ([Dish] row plus ingredient rows with `dishId`). Every confirmed product is remembered for later lookups.
     * Returns the number of saved food rows.
     */
    suspend fun addMatches(ctx: Context, matches: List<FoodMatch>): Int = addMatchesWithIds(ctx, matches).size

    /** Saves matches like [addMatches] and returns the created food row ids (in input order). */
    suspend fun addMatchesWithIds(ctx: Context, matches: List<FoodMatch>): List<Long> {
        if (matches.isEmpty()) return emptyList()
        val dao = AppDb.get(ctx).dao()
        val dishIds = HashMap<String, Long>()
        val ids = ArrayList<Long>(matches.size)
        for (m in matches) {
            val meal = normalizeMeal(m.meal) ?: m.meal
            var dishId = 0L
            if (m.dishKey.isNotBlank()) {
                dishId = dishIds.getOrPut(m.dishKey) {
                    dao.addDish(
                        Dish(
                            date = m.date, meal = meal, name = m.dishName.ifBlank { m.displayName }.trim().take(70),
                            grams = 0, createdTs = System.currentTimeMillis()
                        )
                    )
                }
            }
            val id = addFood(
                ctx,
                Food(
                    date = m.date, text = m.displayName, kcal = m.kcal, protein = m.protein, carbs = m.carbs, fat = m.fat,
                    fiber = m.fiber, sugar = m.sugar, sodium = m.sodium, meal = meal, grams = m.grams,
                    planned = m.planned, dishId = dishId
                )
            )
            ids += id
            FoodLookup.remember(ctx, dao, m.chosen)
        }
        for (id in dishIds.values) {
            val grams = dao.foodsOfDish(id).sumOf { it.grams }
            dao.dishById(id)?.let { dao.updateDish(it.copy(grams = grams)) }
        }
        return ids
    }

    /** Restores an undo-snapshotted food row, keeps its dish header in sync and exports it again. */
    suspend fun restoreFoodSnapshot(ctx: Context, f: Food) {
        val dao = AppDb.get(ctx).dao()
        val dishId = f.dishId.takeIf { it > 0 && dao.dishById(it) != null } ?: 0L
        val restored = f.copy(hcId = null, dishId = dishId)
        val id = if (restored.id > 0) {
            dao.restoreFood(listOf(restored))
            restored.id
        } else dao.addFood(restored)
        syncDish(dao, dishId)
        HcExport.pushFood(ctx, dao, id)
        refreshWidget(ctx)
    }

    suspend fun addWater(ctx: Context, ml: Int, date: String = LocalDate.now().toString()): Long {
        val dao = AppDb.get(ctx).dao()
        val ts = if (date == LocalDate.now().toString()) System.currentTimeMillis()
        else LocalDate.parse(date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val w = WaterEntry(date = date, amountMl = ml, ts = ts)
        val id = dao.addWater(w)
        HcExport.pushWater(ctx, dao, id, w)
        refreshWidget(ctx)
        return id
    }

    /** Deletes exactly the water row with [id] (Undo of one specific add), including its HC export. */
    suspend fun undoWaterById(ctx: Context, id: Long): Boolean {
        val dao = AppDb.get(ctx).dao()
        val row = dao.waterById(id) ?: return false
        HcExport.removeWater(ctx, row)
        dao.deleteWater(row.id)
        refreshWidget(ctx)
        return true
    }

    suspend fun undoWater(ctx: Context, date: String = LocalDate.now().toString()): Boolean {
        val dao = AppDb.get(ctx).dao()
        val last = dao.lastWater(date) ?: return false
        HcExport.removeWater(ctx, last)
        dao.deleteWater(last.id)
        refreshWidget(ctx)
        return true
    }

    /** Re-adds a deleted water entry with a fresh id and exports it to Health Connect again. */
    suspend fun restoreWater(ctx: Context, w: WaterEntry) {
        val dao = AppDb.get(ctx).dao()
        val copy = w.copy(id = 0, hcId = null)
        val id = dao.addWater(copy)
        HcExport.pushWater(ctx, dao, id, copy.copy(id = id))
        refreshWidget(ctx)
    }

    /** Updates an existing water entry (amount/date) and keeps its Health Connect link in sync. */
    suspend fun updateWater(ctx: Context, w: WaterEntry) {
        val dao = AppDb.get(ctx).dao()
        val old = dao.waterById(w.id)
        val merged = w.copy(hcId = old?.hcId)
        dao.restoreWater(listOf(merged))
        HcExport.pushWater(ctx, dao, merged.id, merged)
        refreshWidget(ctx)
    }

    /** Deletes one water entry and removes its exported Health Connect record. */
    suspend fun deleteWater(ctx: Context, w: WaterEntry) {
        val dao = AppDb.get(ctx).dao()
        val old = dao.waterById(w.id) ?: w
        HcExport.removeWater(ctx, old)
        dao.deleteWater(old.id)
        refreshWidget(ctx)
    }
}
