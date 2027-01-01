package com.example.healthcoach.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDaily(d: Daily)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertBody(l: List<Body>)
    @Query("DELETE FROM body WHERE ts IN (:tsList)") suspend fun deleteBodies(tsList: List<Long>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertWorkouts(l: List<Workout>)
    @Insert suspend fun addFood(f: Food): Long
    @Insert suspend fun addFoods(l: List<Food>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertFoods(l: List<Food>)
    @Insert suspend fun addChat(c: Chat): Long

    // ---- food ----
    @Update suspend fun updateFood(f: Food)
    @Query("SELECT * FROM food WHERE id = :id") suspend fun foodById(id: Long): Food?
    @Query("DELETE FROM food WHERE id = :id") suspend fun deleteFood(id: Long)
    @Query("UPDATE food SET hcId = :hc WHERE id = :id") suspend fun setFoodHcId(id: Long, hc: String?)
    @Query("DELETE FROM workout WHERE id = :id") suspend fun deleteWorkout(id: Long)
    @Query("DELETE FROM workout WHERE id IN (:ids)") suspend fun deleteWorkouts(ids: List<Long>)
    @Query("SELECT * FROM workout WHERE id = :id") suspend fun workoutById(id: Long): Workout?
    @Query("UPDATE workout SET hcId = :hc WHERE id = :id") suspend fun setWorkoutHcId(id: Long, hc: String?)

    // ---- structured workout sets ----
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSets(l: List<WorkoutSet>)
    @Query("DELETE FROM workout_set WHERE workoutId = :id") suspend fun deleteSetsFor(id: Long)
    @Query("SELECT * FROM workout_set WHERE workoutId = :id ORDER BY exerciseIndex, setIndex") suspend fun setsFor(id: Long): List<WorkoutSet>
    @Query("SELECT * FROM workout_set ORDER BY workoutId, exerciseIndex, setIndex") suspend fun allSets(): List<WorkoutSet>
    @Query("SELECT * FROM workout_set ORDER BY workoutId, exerciseIndex, setIndex") fun allSetsFlow(): Flow<List<WorkoutSet>>
    @Query("DELETE FROM workout_set WHERE workoutId IN (:ids)") suspend fun deleteSetsForWorkouts(ids: List<Long>)

    /** Last 8 distinct eaten foods (by name, planned entries skipped) for quick-add. */
    @Query("SELECT * FROM food WHERE id IN (SELECT MAX(id) FROM food WHERE planned = 0 GROUP BY text) ORDER BY id DESC LIMIT 8")
    fun recentFoods(): Flow<List<Food>>
    @Query("SELECT DISTINCT date FROM food WHERE planned = 0 AND date >= :from") fun foodDays(from: String): Flow<List<String>>

    // ---- body measurements ----
    @Insert suspend fun addMeasurement(m: Measurement): Long
    @Query("SELECT * FROM measurement ORDER BY ts DESC, id DESC") fun measurements(): Flow<List<Measurement>>
    @Query("SELECT * FROM measurement ORDER BY ts ASC, id ASC") suspend fun allMeasurements(): List<Measurement>
    @Query("DELETE FROM measurement WHERE id = :id") suspend fun deleteMeasurement(id: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreMeasurements(l: List<Measurement>)

    // ---- dishes ----
    @Insert suspend fun addDish(d: Dish): Long
    @Update suspend fun updateDish(d: Dish)
    @Query("SELECT * FROM dish WHERE id = :id") suspend fun dishById(id: Long): Dish?
    @Query("SELECT * FROM dish WHERE date = :d ORDER BY id") fun dishesOn(d: String): Flow<List<Dish>>
    @Query("DELETE FROM dish WHERE id = :id") suspend fun deleteDish(id: Long)
    @Query("SELECT * FROM dish") suspend fun allDishes(): List<Dish>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreDishes(l: List<Dish>)
    @Query("SELECT * FROM food WHERE dishId = :id ORDER BY id") suspend fun foodsOfDish(id: Long): List<Food>

    // ---- water ----
    @Insert suspend fun addWater(w: WaterEntry): Long
    @Query("SELECT * FROM water WHERE id = :id") suspend fun waterById(id: Long): WaterEntry?
    @Query("UPDATE water SET hcId = :hc WHERE id = :id") suspend fun setWaterHcId(id: Long, hc: String?)
    @Query("SELECT COALESCE(SUM(amountMl), 0) FROM water WHERE date = :d") fun waterTotal(d: String): Flow<Int>
    @Query("SELECT COALESCE(SUM(amountMl), 0) FROM water WHERE date = :d") suspend fun waterTotalNow(d: String): Int
    @Query("SELECT * FROM water WHERE date >= :from ORDER BY ts") suspend fun waterSince(from: String): List<WaterEntry>
    @Query("SELECT * FROM water WHERE date = :d ORDER BY ts DESC, id DESC LIMIT 1") suspend fun lastWater(d: String): WaterEntry?
    @Query("DELETE FROM water WHERE id = :id") suspend fun deleteWater(id: Long)

    // ---- weekly reports ----
    @Insert suspend fun addReport(r: Report)
    @Query("SELECT * FROM report ORDER BY createdTs DESC") fun reports(): Flow<List<Report>>
    @Query("DELETE FROM report WHERE id = :id") suspend fun deleteReport(id: Long)
    @Query("DELETE FROM report WHERE kind = :kind AND weekStart = :start") suspend fun deleteReportByDay(kind: String, start: String)
    @Query("DELETE FROM report WHERE kind = :kind AND createdTs >= :fromTs") suspend fun deleteReportsSince(kind: String, fromTs: Long)

    @Query("SELECT * FROM daily WHERE date >= :from ORDER BY date DESC") fun dailyFlow(from: String): Flow<List<Daily>>
    @Query("SELECT * FROM daily WHERE date >= :from ORDER BY date ASC") suspend fun dailySince(from: String): List<Daily>
    @Query("SELECT * FROM daily WHERE date >= :from ORDER BY date DESC") fun dailyWindow(from: String): Flow<List<Daily>>
    @Query("SELECT * FROM body ORDER BY ts DESC") fun bodyFlow(): Flow<List<Body>>
    @Query("SELECT * FROM body WHERE ts >= :from ORDER BY ts ASC") suspend fun bodySince(from: Long): List<Body>
    @Query("SELECT * FROM workout WHERE date >= :from ORDER BY startTs DESC") fun workoutsFlow(from: String): Flow<List<Workout>>
    @Query("SELECT * FROM workout WHERE date >= :from ORDER BY startTs ASC") suspend fun workoutsSince(from: String): List<Workout>
    @Query("SELECT * FROM food WHERE date = :d ORDER BY id") fun foodOn(d: String): Flow<List<Food>>
    @Query("SELECT * FROM food WHERE date = :d ORDER BY id") suspend fun foodOnList(d: String): List<Food>
    @Query("SELECT * FROM food WHERE date >= :from ORDER BY id") suspend fun foodSince(from: String): List<Food>
    @Query("SELECT * FROM food WHERE date >= :from ORDER BY id") fun foodSinceFlow(from: String): Flow<List<Food>>
    @Query("SELECT * FROM water WHERE date >= :from ORDER BY ts") fun waterSinceFlow(from: String): Flow<List<WaterEntry>>

    @Query("SELECT * FROM chat WHERE threadId = :thread ORDER BY id") fun chatFlow(thread: Long): Flow<List<Chat>>
    @Query("SELECT * FROM chat WHERE threadId = :thread ORDER BY id DESC LIMIT :n") suspend fun recentChat(thread: Long, n: Int): List<Chat>
    @Query("UPDATE chat SET content = :text WHERE id = :id") suspend fun setChatText(id: Long, text: String)
    @Query("DELETE FROM chat WHERE threadId = :thread AND id >= :fromId") suspend fun deleteChatsFrom(thread: Long, fromId: Long)
    @Query("DELETE FROM chat WHERE threadId = :thread AND id > :afterId") suspend fun deleteChatsAfter(thread: Long, afterId: Long)
    @Query("DELETE FROM chat WHERE threadId = :thread") suspend fun deleteChatsOf(thread: Long)
    @Query("SELECT imagePath FROM chat WHERE threadId = :thread AND imagePath IS NOT NULL") suspend fun imagePathsOf(thread: Long): List<String>
    @Query("SELECT imagePath FROM chat WHERE imagePath IS NOT NULL") suspend fun allImagePaths(): List<String>

    // ---- light COUNT(*) queries for summaries and the AI data check (no full row loads) ----
    @Query("SELECT COUNT(*) FROM chat") suspend fun chatCount(): Int
    @Query("SELECT COUNT(*) FROM chat_thread") suspend fun threadCount(): Int
    @Query("SELECT COUNT(*) FROM food") suspend fun foodCount(): Int
    @Query("SELECT COUNT(*) FROM water") suspend fun waterCount(): Int
    @Query("SELECT COUNT(*) FROM workout") suspend fun workoutCount(): Int
    @Query("SELECT COUNT(*) FROM daily") suspend fun dailyCount(): Int
    @Query("SELECT COUNT(*) FROM body") suspend fun bodyCount(): Int
    @Query("SELECT COUNT(*) FROM measurement") suspend fun measurementCount(): Int
    @Query("SELECT COUNT(*) FROM meal_plan") suspend fun planCount(): Int
    @Query("SELECT COUNT(*) FROM product_cache") suspend fun cachedProductCount(): Int

    // ---- chat threads ----
    @Insert suspend fun addThread(t: ChatThread): Long
    @Query("SELECT * FROM chat_thread WHERE context = :ctx ORDER BY createdTs DESC, id DESC") fun threads(ctx: String): Flow<List<ChatThread>>
    @Query("SELECT * FROM chat_thread WHERE context = :ctx ORDER BY createdTs DESC, id DESC") suspend fun threadsNow(ctx: String): List<ChatThread>
    @Query("SELECT * FROM chat_thread WHERE id = :id") suspend fun threadById(id: Long): ChatThread?
    @Query("UPDATE chat_thread SET title = :title WHERE id = :id") suspend fun renameThread(id: Long, title: String)
    @Query("DELETE FROM chat_thread WHERE id = :id") suspend fun deleteThread(id: Long)
    @Query("DELETE FROM chat_thread") suspend fun clearThreads()
    @Query("DELETE FROM chat WHERE id = :id") suspend fun deleteChat(id: Long)
    @Query("DELETE FROM chat") suspend fun clearChat()
    /** Full-text search inside the messages of one persona (newest hits first); [query] is escaped by the caller. */
    @Query("SELECT * FROM chat WHERE context = :ctx AND content LIKE '%' || :query || '%' ESCAPE '\\' ORDER BY ts DESC, id DESC LIMIT 300")
    suspend fun searchChats(ctx: String, query: String): List<Chat>

    // ---- favorites / templates ----
    @Insert suspend fun addCustom(c: CustomFood): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreCustom(l: List<CustomFood>)
    @Query("SELECT * FROM custom_food ORDER BY favorite DESC, name COLLATE NOCASE") fun customFoods(): Flow<List<CustomFood>>
    @Query("SELECT * FROM custom_food") suspend fun customFoodsNow(): List<CustomFood>
    @Query("DELETE FROM custom_food WHERE id = :id") suspend fun deleteCustom(id: Long)
    @Query("UPDATE custom_food SET favorite = :fav WHERE id = :id") suspend fun setCustomFavorite(id: Long, fav: Boolean)
    @Insert suspend fun addTemplate(t: MealTemplate): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreTemplates(l: List<MealTemplate>)
    @Query("SELECT * FROM meal_template ORDER BY name COLLATE NOCASE") fun templates(): Flow<List<MealTemplate>>
    @Query("DELETE FROM meal_template WHERE id = :id") suspend fun deleteTemplate(id: Long)

    @Query("SELECT id FROM workout WHERE source = 'csv'") suspend fun csvWorkoutIds(): List<Long>

    // ---- workout routines ----
    @Insert suspend fun addRoutine(r: Routine): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreRoutines(l: List<Routine>)
    @Query("SELECT * FROM routine ORDER BY createdTs DESC, id DESC") fun routines(): Flow<List<Routine>>
    @Query("SELECT * FROM routine") suspend fun allRoutines(): List<Routine>
    @Query("DELETE FROM routine WHERE id = :id") suspend fun deleteRoutine(id: Long)
    @Query("UPDATE routine SET name = :name, items = :items WHERE id = :id") suspend fun updateRoutine(id: Long, name: String, items: String)

    // ---- intermittent fasting ----
    @Insert suspend fun addFast(f: Fast): Long
    @Query("SELECT * FROM fast WHERE endTs IS NULL ORDER BY startTs DESC LIMIT 1") fun activeFast(): Flow<Fast?>
    @Query("SELECT * FROM fast WHERE endTs IS NULL ORDER BY startTs DESC LIMIT 1") suspend fun activeFastNow(): Fast?
    @Query("SELECT * FROM fast WHERE endTs IS NOT NULL ORDER BY startTs DESC LIMIT 100") fun fastHistory(): Flow<List<Fast>>
    @Query("UPDATE fast SET endTs = :endTs WHERE id = :id") suspend fun endFast(id: Long, endTs: Long)
    @Query("DELETE FROM fast WHERE id = :id") suspend fun deleteFast(id: Long)
    @Query("SELECT * FROM fast ORDER BY startTs") suspend fun allFasts(): List<Fast>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreFasts(l: List<Fast>)

    // ---- saved household portions ----
    @Insert suspend fun addPortion(p: Portion): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restorePortions(l: List<Portion>)
    @Query("SELECT * FROM portion ORDER BY label COLLATE NOCASE") fun portions(): Flow<List<Portion>>
    @Query("SELECT * FROM portion") suspend fun allPortions(): List<Portion>
    @Query("DELETE FROM portion WHERE id = :id") suspend fun deletePortion(id: Long)

    // ---- weekly meal plan ----
    @Insert suspend fun addPlan(p: PlanEntry): Long
    @Query("SELECT * FROM meal_plan WHERE date >= :from AND date <= :to ORDER BY date, id") fun planBetween(from: String, to: String): Flow<List<PlanEntry>>
    @Query("SELECT * FROM meal_plan ORDER BY date, id") suspend fun allPlan(): List<PlanEntry>
    @Query("DELETE FROM meal_plan WHERE id = :id") suspend fun deletePlan(id: Long)
    @Query("DELETE FROM meal_plan WHERE date >= :from AND date <= :to") suspend fun deletePlanBetween(from: String, to: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restorePlan(l: List<PlanEntry>)

    // ---- shopping list ----
    @Insert suspend fun addShopping(s: ShoppingItem): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertShopping(s: ShoppingItem)
    @Query("SELECT * FROM shopping_item ORDER BY done, createdTs, id") fun shopping(): Flow<List<ShoppingItem>>
    @Query("SELECT * FROM shopping_item") suspend fun allShopping(): List<ShoppingItem>
    @Query("UPDATE shopping_item SET done = :done WHERE id = :id") suspend fun setShoppingDone(id: Long, done: Boolean)
    @Query("DELETE FROM shopping_item WHERE id = :id") suspend fun deleteShopping(id: Long)
    @Query("DELETE FROM shopping_item WHERE done = 1") suspend fun clearDoneShopping()
    @Query("DELETE FROM shopping_item WHERE fromPlan = 1") suspend fun clearPlanShopping()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreShopping(l: List<ShoppingItem>)

    // ---- remembered products (AI food lookup) ----
    @Insert suspend fun addCachedProduct(p: CachedProduct): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreCachedProducts(l: List<CachedProduct>)
    @Query("SELECT * FROM product_cache ORDER BY lastUsedTs DESC") suspend fun allCachedProducts(): List<CachedProduct>
    @Query("DELETE FROM product_cache WHERE id = :id") suspend fun deleteCachedProduct(id: Long)
    @Query("DELETE FROM product_cache") suspend fun clearCachedProducts()
    @Query("SELECT * FROM body WHERE ts = :ts") suspend fun bodyAt(ts: Long): Body?
    @Query("DELETE FROM body WHERE ts = :ts") suspend fun deleteBody(ts: Long)
    @Query("SELECT * FROM product_cache ORDER BY lastUsedTs DESC") fun cachedProducts(): Flow<List<CachedProduct>>

    // ---- optional progress photos (local files) ----
    @Insert suspend fun addProgressPhoto(p: ProgressPhoto): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreProgressPhotos(l: List<ProgressPhoto>)
    @Query("SELECT * FROM progress_photo ORDER BY date DESC, ts DESC, id DESC") fun progressPhotos(): Flow<List<ProgressPhoto>>
    @Query("SELECT * FROM progress_photo ORDER BY date DESC, ts DESC, id DESC") suspend fun allProgressPhotos(): List<ProgressPhoto>
    @Query("UPDATE progress_photo SET date = :date, note = :note WHERE id = :id") suspend fun updateProgressPhoto(id: Long, date: String, note: String): Int
    @Query("DELETE FROM progress_photo WHERE id = :id") suspend fun deleteProgressPhoto(id: Long)
    @Query("DELETE FROM progress_photo") suspend fun clearProgressPhotos()

    // ---- backup / restore ----
    @Query("SELECT * FROM daily") suspend fun allDaily(): List<Daily>
    @Query("SELECT * FROM body") suspend fun allBody(): List<Body>
    @Query("SELECT * FROM workout") suspend fun allWorkoutsList(): List<Workout>
    @Query("SELECT * FROM food ORDER BY id") suspend fun allFood(): List<Food>
    @Query("SELECT * FROM water ORDER BY ts") suspend fun allWater(): List<WaterEntry>
    @Query("SELECT * FROM report") suspend fun allReports(): List<Report>
    @Query("SELECT * FROM custom_food") suspend fun allCustom(): List<CustomFood>
    @Query("SELECT * FROM meal_template") suspend fun allTemplates(): List<MealTemplate>
    @Query("SELECT * FROM chat") suspend fun allChats(): List<Chat>
    @Query("SELECT * FROM chat_thread") suspend fun allThreads(): List<ChatThread>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreThreads(l: List<ChatThread>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreChats(l: List<Chat>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreDaily(l: List<Daily>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreFood(l: List<Food>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreWater(l: List<WaterEntry>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreReports(l: List<Report>)
}
