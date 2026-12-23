package com.example.healthcoach.sync

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.example.healthcoach.R
import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Daily values read in one sync. A null field means "source failed / not read" and keeps the stored value. */
internal data class SleepPatch(val asleep: Long, val deep: Long, val rem: Long, val light: Long, val awake: Long)
internal data class VitalsPatch(val hrv: Double? = null, val spo2: Double? = null, val resp: Double? = null, val rhr: Long? = null)
internal data class DayPatch(
    val date: String,
    val kcalBurned: Double? = null, val avgHr: Long? = null, val minHr: Long? = null, val maxHr: Long? = null,
    val steps: Long? = null, val sleep: SleepPatch? = null, val vitals: VitalsPatch? = null
)

/** Health Connect workout rows in the synced range that no longer exist in Health Connect (deleted there). */
internal fun staleHealthConnectWorkoutIds(existing: List<Workout>, freshIds: Set<Long>, fromDate: String): List<Long> =
    existing.filter { it.source == "health_connect" && it.date >= fromDate && it.id !in freshIds }.map { it.id }

/** One sleep session reduced to the fields stored per night; [origin] is the source app/package. */
internal data class SleepSample(
    val origin: String, val endMs: Long,
    val asleep: Long, val deep: Long, val rem: Long, val light: Long, val awake: Long
)

/**
 * Groups sleep samples by the local day they end on and keeps only ONE data origin per night
 * (the origin with the most asleep minutes). Like steps, this prevents phone + watch apps from
 * double-counting the same night. Days without any sample are not present in the result.
 */
internal fun sleepByDayFromSamples(samples: List<SleepSample>, zone: ZoneId): Map<LocalDate, SleepPatch> {
    val perOrigin = HashMap<LocalDate, HashMap<String, LongArray>>()
    for (s in samples) {
        val day = Instant.ofEpochMilli(s.endMs).atZone(zone).toLocalDate()
        val acc = perOrigin.getOrPut(day) { HashMap() }.getOrPut(s.origin) { LongArray(5) }
        acc[0] += s.asleep; acc[1] += s.deep; acc[2] += s.rem; acc[3] += s.light; acc[4] += s.awake
    }
    return perOrigin.mapValues { (_, origins) ->
        val best = origins.entries.maxWithOrNull(
            compareBy<Map.Entry<String, LongArray>> { it.value[0] }.thenByDescending { it.key }
        )!!.value
        SleepPatch(best[0], best[1], best[2], best[3], best[4])
    }
}

/** A Health Connect exercise session reduced to the fields needed to spot duplicate recordings. */
internal data class HcSession(val startMs: Long, val type: String, val title: String)

/** True when [candidate] looks like an already kept session: same start within ±5 min and same type or title. */
internal fun isDuplicateHcSession(candidate: HcSession, kept: List<HcSession>, windowMs: Long = 5 * 60_000L): Boolean =
    kept.any { k ->
        abs(k.startMs - candidate.startMs) <= windowMs &&
            (k.type == candidate.type || (k.title.isNotBlank() && k.title.equals(candidate.title, ignoreCase = true)))
    }

/** Health Connect body rows in the synced range that no longer exist in Health Connect (deleted there). */
internal fun staleHealthConnectBodyTs(
    existing: List<Body>, freshTs: Set<Long>, fromMs: Long, weightRead: Boolean, fatRead: Boolean
): List<Long> = existing.filter { b ->
    if (b.source != "health_connect" || b.ts < fromMs || b.ts in freshTs) return@filter false
    val hasWeight = b.weightKg != null
    val hasFat = b.fatPct != null
    val weightGone = hasWeight && weightRead
    val fatGone = hasFat && fatRead
    // Delete only when every stored value was read and none of them exists anymore. A row that still
    // holds a value type which was not read (permission or error) is kept, so no unread value is lost.
    (weightGone && (!hasFat || fatGone)) || (fatGone && (!hasWeight || weightGone))
}.map { it.ts }

/** Merges freshly read values into the stored day; failed sources (null) never wipe existing data. */
internal fun mergeDaily(existing: Daily?, patch: DayPatch): Daily {
    val e = existing ?: Daily(date = patch.date)
    return Daily(
        date = patch.date,
        steps = patch.steps ?: e.steps,
        kcalBurned = patch.kcalBurned ?: e.kcalBurned,
        avgHr = patch.avgHr ?: e.avgHr, minHr = patch.minHr ?: e.minHr, maxHr = patch.maxHr ?: e.maxHr,
        sleepMin = patch.sleep?.asleep ?: e.sleepMin, deepMin = patch.sleep?.deep ?: e.deepMin,
        remMin = patch.sleep?.rem ?: e.remMin, lightMin = patch.sleep?.light ?: e.lightMin,
        awakeMin = patch.sleep?.awake ?: e.awakeMin,
        hrvMs = patch.vitals?.hrv ?: e.hrvMs, spo2 = patch.vitals?.spo2 ?: e.spo2,
        respRate = patch.vitals?.resp ?: e.respRate, restingHr = patch.vitals?.rhr ?: e.restingHr
    )
}

/**
 * Reads everything from Health Connect: Pixel Watch 2 (via the Fitbit app) and the scale app
 * (e.g. Withings -> Health Connect) for weight / body fat.
 */
class HealthConnectSource(private val ctx: Context, private val dao: HealthDao) {
    companion object {
        private val P_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)
        private val P_FAT = HealthPermission.getReadPermission(BodyFatRecord::class)

        /** Needed for the dashboard: sleep, heart rate, steps, calories. */
        val REQUIRED = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
        )
        private val P_EXERCISE = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        private val P_DISTANCE = HealthPermission.getReadPermission(DistanceRecord::class)
        /** Optional: workouts tracked by the watch (incl. distance). */
        val EXERCISE = setOf(P_EXERCISE, P_DISTANCE)
        /** Optional: weight and body fat (replaces the Withings cloud API). */
        val BODY = setOf(P_WEIGHT, P_FAT)
        private val P_HRV = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        private val P_SPO2 = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
        private val P_RESP = HealthPermission.getReadPermission(RespiratoryRateRecord::class)
        private val P_RHR = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        /** Optional recovery values: HRV, blood oxygen, respiratory rate, resting heart rate. */
        val METRICS = setOf(P_HRV, P_SPO2, P_RESP, P_RHR)
        /** What the permission dialog asks for. */
        val CORE = REQUIRED + EXERCISE + BODY + METRICS
        val BACKGROUND = setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
    }

    fun available() = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE
    private val client by lazy { HealthConnectClient.getOrCreate(ctx) }

    suspend fun granted(): Set<String> =
        if (available()) client.permissionController.getGrantedPermissions() else emptySet()

    /** Reads all records of type T in the range, following pagination. */
    private suspend inline fun <reified T : Record> readAll(from: Instant, to: Instant, pageSize: Int = 1000): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val r = client.readRecords(
                ReadRecordsRequest(T::class, TimeRangeFilter.between(from, to), pageSize = pageSize, pageToken = token)
            )
            out += r.records
            token = r.pageToken?.takeIf { it.isNotEmpty() }
        } while (token != null)
        return out
    }

    /**
     * Steps per local day WITHOUT double counting: records are grouped by data origin (app/package)
     * and, for each day, only the origin with the most steps is used (phone + watch are never summed).
     */
    private suspend fun stepsPerDay(first: LocalDate, zone: ZoneId): Map<LocalDate, Long> {
        val perOrigin = HashMap<Pair<LocalDate, String>, Long>()
        for (r in readAll<StepsRecord>(first.atStartOfDay(zone).toInstant(), Instant.now(), pageSize = 5000)) {
            val key = r.startTime.atZone(zone).toLocalDate() to r.metadata.dataOrigin.packageName
            perOrigin[key] = (perOrigin[key] ?: 0L) + r.count
        }
        return perOrigin.entries
            .groupBy({ it.key.first }, { it.value })
            .mapValues { (_, v) -> v.maxOrNull() ?: 0L }
    }

    private fun typeName(t: Int): String = when (t) {
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "WeightTraining"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "Run"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "Walk"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "Ride"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "Hike"
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "Yoga"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "Swim"
        else -> "Workout"
    }

    /** Workouts recorded by the watch. Stored with negative ids. Sessions already written back from a
     * manual workout (same start time within ±15 minutes and a similar name) are skipped so sync and
     * write-back never create duplicates. */
    private suspend fun syncExercise(first: LocalDate, zone: ZoneId, readDistance: Boolean = true) {
        val manualWorkouts = runCatching { dao.allWorkoutsList().filter { it.source == "manual" } }.getOrDefault(emptyList())
        val kept = ArrayList<HcSession>()
        val sessions = readAll<ExerciseSessionRecord>(first.atStartOfDay(zone).toInstant(), Instant.now())
            .sortedBy { it.startTime }
            .filter { s ->
                val start = s.startTime.toEpochMilli()
                val sessionName = s.title?.takeIf { it.isNotBlank() } ?: typeName(s.exerciseType)
                if (com.example.healthcoach.ai.AiActions.findSimilarWorkout(manualWorkouts, sessionName, start, sessionName) != null) return@filter false
                // Multiple apps can record the same session (watch + phone): keep only the first one.
                val row = HcSession(start, typeName(s.exerciseType), s.title.orEmpty())
                if (isDuplicateHcSession(row, kept)) return@filter false
                kept += row
                true
            }
        val rows = sessions.map { s ->
            val metrics = buildSet {
                add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
                add(HeartRateRecord.BPM_AVG)
                if (readDistance) add(DistanceRecord.DISTANCE_TOTAL)
            }
            val agg = client.aggregate(AggregateRequest(metrics = metrics, timeRangeFilter = TimeRangeFilter.between(s.startTime, s.endTime)))
            val type = typeName(s.exerciseType)
            Workout(
                id = -abs(s.metadata.id.hashCode().toLong()) - 1,
                date = s.startTime.atZone(zone).toLocalDate().toString(),
                startTs = s.startTime.toEpochMilli(),
                name = s.title?.takeIf { it.isNotBlank() } ?: type,
                type = type,
                durationMin = Duration.between(s.startTime, s.endTime).toMinutes().toInt(),
                distanceKm = if (readDistance) runCatching { agg[DistanceRecord.DISTANCE_TOTAL]?.inKilometers ?: 0.0 }.getOrDefault(0.0) else 0.0,
                kcal = agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0,
                avgHr = (agg[HeartRateRecord.BPM_AVG] ?: 0L).toDouble(),
                description = s.notes.orEmpty(),
                source = "health_connect"
            )
        }
        dao.upsertWorkouts(rows)
        // Sessions deleted in Health Connect (or now covered by a manual workout) must not stay in the diary.
        val stale = staleHealthConnectWorkoutIds(dao.workoutsSince(first.toString()), rows.map { it.id }.toSet(), first.toString())
        if (stale.isNotEmpty()) {
            dao.deleteSetsForWorkouts(stale)
            dao.deleteWorkouts(stale)
        }
    }

    /** Weight + body fat from Health Connect -> Body rows. A fat reading within 15 min of a weight is merged into it. */
    private suspend fun syncBody(g: Set<String>, days: Int = 120) {
        val to = Instant.now()
        val from = to.minus(Duration.ofDays(days.toLong()))
        var weightErr: Throwable? = null
        var fatErr: Throwable? = null
        val weights: List<WeightRecord> = if (P_WEIGHT in g) try { readAll(from, to) } catch (e: Exception) { weightErr = e; emptyList() } else emptyList()
        val fats: List<BodyFatRecord> = if (P_FAT in g) try { readAll(from, to) } catch (e: Exception) { fatErr = e; emptyList() } else emptyList()
        val weightRead = P_WEIGHT in g && weightErr == null
        val fatRead = P_FAT in g && fatErr == null
        val fatLeft = fats.toMutableList()

        val rows = mutableListOf<Body>()
        for (w in weights) {
            val near = fatLeft.minByOrNull { abs(Duration.between(it.time, w.time).seconds) }
                ?.takeIf { abs(Duration.between(it.time, w.time).toMinutes()) <= 15 }
            if (near != null) fatLeft.remove(near)
            val ts = w.time.toEpochMilli()
            val existing = runCatching { dao.bodyAt(ts) }.getOrNull()
            rows += Body(ts, w.weight.inKilograms, near?.percentage?.value ?: existing?.fatPct, existing?.muscleKg, source = "health_connect")
        }
        fatLeft.forEach { r ->
            val ts = r.time.toEpochMilli()
            val existing = runCatching { dao.bodyAt(ts) }.getOrNull()
            rows += Body(ts, existing?.weightKg, r.percentage.value, existing?.muscleKg, source = "health_connect")
        }
        dao.upsertBody(rows)
        // Readings deleted in Health Connect must disappear from the diary. Only rows synced from Health Connect
        // are removed, and only for value types that were read without error.
        val fromMs = from.toEpochMilli()
        val stale = staleHealthConnectBodyTs(dao.bodySince(fromMs), rows.map { it.ts }.toSet(), fromMs, weightRead, fatRead)
        if (stale.isNotEmpty()) dao.deleteBodies(stale)
        // Keep the previous contract: a failed read is reported after the other data has been saved.
        weightErr?.let { throw it }
        fatErr?.let { throw it }
    }

    /** Sleep sessions grouped by the local date they end on (the morning you woke up), one origin per night. */
    private suspend fun sleepByDay(first: LocalDate, zone: ZoneId): Map<LocalDate, SleepPatch> {
        val samples = ArrayList<SleepSample>()
        for (s in readAll<SleepSessionRecord>(first.minusDays(1).atStartOfDay(zone).toInstant(), Instant.now())) {
            var asleep = 0L; var deep = 0L; var rem = 0L; var light = 0L; var awake = 0L
            if (s.stages.isEmpty()) {
                asleep = Duration.between(s.startTime, s.endTime).toMinutes()
            } else {
                for (st in s.stages) {
                    val m = Duration.between(st.startTime, st.endTime).toMinutes()
                    when (st.stage) {
                        SleepSessionRecord.STAGE_TYPE_DEEP -> { deep += m; asleep += m }
                        SleepSessionRecord.STAGE_TYPE_REM -> { rem += m; asleep += m }
                        SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING -> { light += m; asleep += m }
                        SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> awake += m
                        else -> {}
                    }
                }
            }
            samples += SleepSample(s.metadata.dataOrigin.packageName, s.endTime.toEpochMilli(), asleep, deep, rem, light, awake)
        }
        return sleepByDayFromSamples(samples, zone)
    }

    private class DayAgg(val kcal: Double, val avg: Long, val min: Long, val max: Long)

    /** Raw recovery readings of one local day (averaged before they are stored in Daily). */
    private class Vitals {
        val hrv = mutableListOf<Double>()
        val spo2 = mutableListOf<Double>()
        val resp = mutableListOf<Double>()
        val rhr = mutableListOf<Long>()
    }

    /** Average of positive values, 0 when there is none (pure helper, unit-tested). */
    private fun avgPositive(values: List<Double>): Double {
        val v = values.filter { it > 0.0 && it.isFinite() }
        return if (v.isEmpty()) 0.0 else v.average()
    }

    /**
     * Recovery values per local day. Every record type is optional: missing permissions or errors
     * simply leave that metric at 0 and never break the rest of the sync.
     */
    private class VitalsResult(
        val map: Map<LocalDate, Vitals>, val hrvOk: Boolean, val spo2Ok: Boolean, val respOk: Boolean, val rhrOk: Boolean
    )

    private suspend fun vitalsByDay(g: Set<String>, first: LocalDate, zone: ZoneId): VitalsResult {
        val from = first.atStartOfDay(zone).toInstant()
        val to = Instant.now()
        val out = HashMap<LocalDate, Vitals>()
        fun day(t: Instant): LocalDate = t.atZone(zone).toLocalDate()
        var hrvOk = false; var spo2Ok = false; var respOk = false; var rhrOk = false
        if (P_HRV in g) hrvOk = runCatching {
            readAll<HeartRateVariabilityRmssdRecord>(from, to).forEach { r ->
                if (r.heartRateVariabilityMillis > 0.0 && r.heartRateVariabilityMillis.isFinite())
                    out.getOrPut(day(r.time)) { Vitals() }.hrv += r.heartRateVariabilityMillis
            }
        }.isSuccess
        if (P_SPO2 in g) spo2Ok = runCatching {
            readAll<OxygenSaturationRecord>(from, to).forEach { r ->
                val v = r.percentage.value
                if (v > 0.0 && v.isFinite()) out.getOrPut(day(r.time)) { Vitals() }.spo2 += v
            }
        }.isSuccess
        if (P_RESP in g) respOk = runCatching {
            readAll<RespiratoryRateRecord>(from, to).forEach { r ->
                val v = r.rate
                if (v > 0.0 && v.isFinite()) out.getOrPut(day(r.time)) { Vitals() }.resp += v
            }
        }.isSuccess
        if (P_RHR in g) rhrOk = runCatching {
            readAll<RestingHeartRateRecord>(from, to).forEach { r ->
                if (r.beatsPerMinute > 0) out.getOrPut(day(r.time)) { Vitals() }.rhr += r.beatsPerMinute
            }
        }.isSuccess
        return VitalsResult(out, hrvOk, spo2Ok, respOk, rhrOk)
    }

    /** Calories + heart rate of one day. Steps are NOT aggregated here (see stepsPerDay). */
    private suspend fun dayAgg(d: LocalDate): DayAgg {
        val agg = client.aggregate(
            AggregateRequest(
                metrics = setOf(
                    TotalCaloriesBurnedRecord.ENERGY_TOTAL,
                    HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX
                ),
                timeRangeFilter = TimeRangeFilter.between(d.atStartOfDay(), d.plusDays(1).atStartOfDay())
            )
        )
        return DayAgg(
            agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0,
            agg[HeartRateRecord.BPM_AVG] ?: 0L, agg[HeartRateRecord.BPM_MIN] ?: 0L, agg[HeartRateRecord.BPM_MAX] ?: 0L
        )
    }

    /**
     * Reads the independent record types in parallel (sleep, steps, per-day aggregates with at most 6 in flight,
     * workouts, weight/body fat). Returns the number of days written. Workout/body failures are rethrown only
     * after the daily data has been saved.
     */
    suspend fun sync(days: Int = 14, bodyDays: Int = 14, onProgress: (String) -> Unit = {}): Int {
        check(available()) { ctx.getString(R.string.data_hc_unavailable) }
        val g = granted()
        check(g.containsAll(REQUIRED)) { ctx.getString(R.string.data_hc_permissions_not_granted) }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val first = today.minusDays(days - 1L)

        return coroutineScope {
            onProgress(ctx.getString(R.string.data_progress_reading))
            val gate = Semaphore(6)
            // Each independent source is isolated: one failing source never blocks the others and
            // never overwrites stored values with zeros (null = keep the stored value).
            val sleepD = async { runCatching { sleepByDay(first, zone) }.getOrNull() }
            val stepsD = async { runCatching { stepsPerDay(first, zone) }.getOrNull() }
            val aggD = (0 until days).map { i ->
                val d = today.minusDays(i.toLong())
                d to async {
                    gate.withPermit {
                        runCatching { dayAgg(d) }.getOrNull()
                    }
                }
            }
            val exD = if (P_EXERCISE in g) async {
                runCatching { syncExercise(first, zone, readDistance = P_DISTANCE in g) }.exceptionOrNull()
            } else null
            val bodyD = if (P_WEIGHT in g || P_FAT in g) async { runCatching { syncBody(g, bodyDays) }.exceptionOrNull() } else null
            val vitalsD: kotlinx.coroutines.Deferred<VitalsResult?>? =
                if (g.any { it in METRICS }) async { runCatching { vitalsByDay(g, first, zone) }.getOrNull() } else null

            val sleep = sleepD.await()
            val steps = stepsD.await()
            val vitals = vitalsD?.await()
            val existing = runCatching { dao.dailySince(first.toString()).associateBy { it.date } }
                .getOrDefault(emptyMap<String, Daily>())
            onProgress(ctx.getString(R.string.data_progress_saving))
            for ((d, deferred) in aggD) {
                val a = deferred.await()
                val v = vitals?.map?.get(d)
                val patch = DayPatch(
                    date = d.toString(),
                    kcalBurned = a?.kcal, avgHr = a?.avg, minHr = a?.min, maxHr = a?.max,
                    // A successful steps read with no record for this day means 0 (clears stale values);
                    // a failed read keeps the stored value.
                    steps = steps?.let { it[d] ?: 0L },
                    // Same for sleep: a successful sleep read without a session clears the stored night.
                    sleep = sleep?.let { sp -> sp[d] ?: SleepPatch(0, 0, 0, 0, 0) },
                    vitals = vitals?.let { vr ->
                        VitalsPatch(
                            hrv = if (vr.hrvOk) avgPositive(v?.hrv ?: emptyList()) else null,
                            spo2 = if (vr.spo2Ok) avgPositive(v?.spo2 ?: emptyList()) else null,
                            resp = if (vr.respOk) avgPositive(v?.resp ?: emptyList()) else null,
                            rhr = if (vr.rhrOk) (v?.rhr?.takeIf { it.isNotEmpty() }?.let { l -> l.average().toLong() } ?: 0L) else null
                        )
                    }
                )
                dao.upsertDaily(mergeDaily(existing[d.toString()], patch))
            }
            onProgress(ctx.getString(R.string.data_progress_workouts_weight))
            exD?.await()?.let { throw it }
            bodyD?.await()?.let { throw it }
            days
        }
    }
}
