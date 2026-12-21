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
        /** Optional: workouts tracked by the watch. */
        val EXERCISE = setOf(HealthPermission.getReadPermission(ExerciseSessionRecord::class))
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

    private class Sl(var asleep: Long = 0, var deep: Long = 0, var rem: Long = 0, var light: Long = 0, var awake: Long = 0)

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

    /** Workouts recorded by the watch. Stored with negative ids. */
    private suspend fun syncExercise(first: LocalDate, zone: ZoneId) {
        val sessions = readAll<ExerciseSessionRecord>(first.atStartOfDay(zone).toInstant(), Instant.now())
        val rows = sessions.map { s ->
            val agg = client.aggregate(
                AggregateRequest(
                    metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL, HeartRateRecord.BPM_AVG),
                    timeRangeFilter = TimeRangeFilter.between(s.startTime, s.endTime)
                )
            )
            val type = typeName(s.exerciseType)
            Workout(
                id = -abs(s.metadata.id.hashCode().toLong()) - 1,
                date = s.startTime.atZone(zone).toLocalDate().toString(),
                startTs = s.startTime.toEpochMilli(),
                name = s.title?.takeIf { it.isNotBlank() } ?: type,
                type = type,
                durationMin = Duration.between(s.startTime, s.endTime).toMinutes().toInt(),
                distanceKm = 0.0,
                kcal = agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0,
                avgHr = (agg[HeartRateRecord.BPM_AVG] ?: 0L).toDouble(),
                description = s.notes.orEmpty(),
                source = "health_connect"
            )
        }
        dao.upsertWorkouts(rows)
    }

    /** Weight + body fat from Health Connect -> Body rows. A fat reading within 15 min of a weight is merged into it. */
    private suspend fun syncBody(g: Set<String>, days: Int = 120) {
        val to = Instant.now()
        val from = to.minus(Duration.ofDays(days.toLong()))
        val weights = if (P_WEIGHT in g) readAll<WeightRecord>(from, to) else emptyList()
        val fatLeft = (if (P_FAT in g) readAll<BodyFatRecord>(from, to) else emptyList()).toMutableList()

        val rows = mutableListOf<Body>()
        for (w in weights) {
            val near = fatLeft.minByOrNull { abs(Duration.between(it.time, w.time).seconds) }
                ?.takeIf { abs(Duration.between(it.time, w.time).toMinutes()) <= 15 }
            if (near != null) fatLeft.remove(near)
            rows += Body(w.time.toEpochMilli(), w.weight.inKilograms, near?.percentage?.value, null)
        }
        fatLeft.forEach { rows += Body(it.time.toEpochMilli(), null, it.percentage.value, null) }
        dao.upsertBody(rows)
    }

    /** Sleep sessions grouped by the local date they end on (the morning you woke up). */
    private suspend fun sleepByDay(first: LocalDate, zone: ZoneId): Map<LocalDate, Sl> {
        val sleep = HashMap<LocalDate, Sl>()
        for (s in readAll<SleepSessionRecord>(first.minusDays(1).atStartOfDay(zone).toInstant(), Instant.now())) {
            val acc = sleep.getOrPut(s.endTime.atZone(zone).toLocalDate()) { Sl() }
            if (s.stages.isEmpty()) {
                acc.asleep += Duration.between(s.startTime, s.endTime).toMinutes()
                continue
            }
            for (st in s.stages) {
                val m = Duration.between(st.startTime, st.endTime).toMinutes()
                when (st.stage) {
                    SleepSessionRecord.STAGE_TYPE_DEEP -> { acc.deep += m; acc.asleep += m }
                    SleepSessionRecord.STAGE_TYPE_REM -> { acc.rem += m; acc.asleep += m }
                    SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING -> { acc.light += m; acc.asleep += m }
                    SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> acc.awake += m
                    else -> {}
                }
            }
        }
        return sleep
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
    private suspend fun vitalsByDay(g: Set<String>, first: LocalDate, zone: ZoneId): Map<LocalDate, Vitals> {
        val from = first.atStartOfDay(zone).toInstant()
        val to = Instant.now()
        val out = HashMap<LocalDate, Vitals>()
        fun day(t: Instant): LocalDate = t.atZone(zone).toLocalDate()
        if (P_HRV in g) runCatching { readAll<HeartRateVariabilityRmssdRecord>(from, to) }.getOrDefault(emptyList()).forEach { r ->
            if (r.heartRateVariabilityMillis > 0.0 && r.heartRateVariabilityMillis.isFinite())
                out.getOrPut(day(r.time)) { Vitals() }.hrv += r.heartRateVariabilityMillis
        }
        if (P_SPO2 in g) runCatching { readAll<OxygenSaturationRecord>(from, to) }.getOrDefault(emptyList()).forEach { r ->
            val v = r.percentage.value
            if (v > 0.0 && v.isFinite()) out.getOrPut(day(r.time)) { Vitals() }.spo2 += v
        }
        if (P_RESP in g) runCatching { readAll<RespiratoryRateRecord>(from, to) }.getOrDefault(emptyList()).forEach { r ->
            val v = r.rate
            if (v > 0.0 && v.isFinite()) out.getOrPut(day(r.time)) { Vitals() }.resp += v
        }
        if (P_RHR in g) runCatching { readAll<RestingHeartRateRecord>(from, to) }.getOrDefault(emptyList()).forEach { r ->
            if (r.beatsPerMinute > 0) out.getOrPut(day(r.time)) { Vitals() }.rhr += r.beatsPerMinute
        }
        return out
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
            // Each independent source is isolated: one failing source never blocks the others.
            val sleepD = async { runCatching { sleepByDay(first, zone) }.getOrDefault(emptyMap()) }
            val stepsD = async { runCatching { stepsPerDay(first, zone) }.getOrDefault(emptyMap()) }
            val aggD = (0 until days).map { i ->
                val d = today.minusDays(i.toLong())
                d to async {
                    gate.withPermit {
                        runCatching { dayAgg(d) }.getOrElse { DayAgg(0.0, 0, 0, 0) }
                    }
                }
            }
            val exD = if (g.containsAll(EXERCISE)) async { runCatching { syncExercise(first, zone) }.exceptionOrNull() } else null
            val bodyD = if (P_WEIGHT in g || P_FAT in g) async { runCatching { syncBody(g, bodyDays) }.exceptionOrNull() } else null
            val vitalsD: kotlinx.coroutines.Deferred<Map<LocalDate, Vitals>>? =
                if (g.any { it in METRICS }) async { runCatching { vitalsByDay(g, first, zone) }.getOrDefault(emptyMap<LocalDate, Vitals>()) } else null

            val sleep = sleepD.await()
            val steps = stepsD.await()
            val vitals = vitalsD?.await() ?: emptyMap()
            onProgress(ctx.getString(R.string.data_progress_saving))
            for ((d, deferred) in aggD) {
                val a = deferred.await()
                val sl = sleep[d] ?: Sl()
                val v = vitals[d]
                dao.upsertDaily(
                    Daily(
                        date = d.toString(), steps = steps[d] ?: 0L, kcalBurned = a.kcal,
                        avgHr = a.avg, minHr = a.min, maxHr = a.max,
                        sleepMin = sl.asleep, deepMin = sl.deep, remMin = sl.rem, lightMin = sl.light, awakeMin = sl.awake,
                        hrvMs = v?.let { avgPositive(it.hrv) } ?: 0.0,
                        spo2 = v?.let { avgPositive(it.spo2) } ?: 0.0,
                        respRate = v?.let { avgPositive(it.resp) } ?: 0.0,
                        restingHr = v?.rhr?.takeIf { it.isNotEmpty() }?.let { l -> (l.average()).toLong() } ?: 0L
                    )
                )
            }
            onProgress(ctx.getString(R.string.data_progress_workouts_weight))
            exD?.await()?.let { throw it }
            bodyD?.await()?.let { throw it }
            days
        }
    }
}
