package com.example.healthcoach.sync

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Body
import com.example.healthcoach.data.Daily
import com.example.healthcoach.data.HealthDao
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.Workout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToLong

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

internal data class StageMinutes(val asleep: Long, val deep: Long, val rem: Long, val light: Long, val awake: Long)

/**
 * Converts sleep stage durations in seconds to minutes ONCE, so many short stages no longer lose a minute
 * each to truncation. Light, generic "sleeping" and unknown stages count as asleep time.
 */
internal fun sleepStageMinutes(stages: List<Pair<Int, Long>>): StageMinutes {
    var deepSec = 0L; var remSec = 0L; var lightSec = 0L; var awakeSec = 0L
    for ((stage, seconds) in stages) {
        val sec = seconds.coerceAtLeast(0L)
        when (stage) {
            SleepSessionRecord.STAGE_TYPE_DEEP -> deepSec += sec
            SleepSessionRecord.STAGE_TYPE_REM -> remSec += sec
            SleepSessionRecord.STAGE_TYPE_AWAKE,
            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> awakeSec += sec
            else -> lightSec += sec
        }
    }
    fun m(sec: Long): Long = (sec / 60.0).roundToLong()
    val deep = m(deepSec); val rem = m(remSec); val light = m(lightSec); val awake = m(awakeSec)
    return StageMinutes(asleep = deep + rem + light, deep = deep, rem = rem, light = light, awake = awake)
}

/** One sleep session reduced to the fields stored per night; [origin] is the source app/package. */
internal data class SleepSample(
    val origin: String, val endMs: Long,
    val asleep: Long, val deep: Long, val rem: Long, val light: Long, val awake: Long,
    val startMs: Long = 0L
)

/**
 * Picks the ONE main sleep session per local day and source that counts for the night:
 *  - sessions of the same source that overlap in time are treated as one recording (the longest
 *    single session wins, so duplicate or overlapping records are never added together);
 *  - shorter separate sessions such as naps are ignored;
 *  - with several sources (phone + watch) the source with the most asleep minutes wins.
 * Days without a sample are not present in the result.
 */
internal fun mainSleepByDay(samples: List<SleepSample>, zone: ZoneId): Map<LocalDate, SleepSample> {
    val perOrigin = HashMap<LocalDate, HashMap<String, MutableList<SleepSample>>>()
    for (s in samples) {
        val day = Instant.ofEpochMilli(s.endMs).atZone(zone).toLocalDate()
        perOrigin.getOrPut(day) { HashMap() }.getOrPut(s.origin) { ArrayList() } += s
    }
    val out = HashMap<LocalDate, SleepSample>()
    for ((day, origins) in perOrigin) {
        var best: SleepSample? = null
        for (list in origins.values) {
            // Overlapping sessions of one source form one cluster; its longest record represents it.
            val sorted = list.sortedWith(compareBy<SleepSample> { if (it.startMs > 0) it.startMs else it.endMs }.thenBy { it.endMs })
            val clusters = ArrayList<MutableList<SleepSample>>()
            for (s in sorted) {
                val last = clusters.lastOrNull()
                val overlaps = last != null && s.startMs > 0 && last.any { it.startMs > 0 } &&
                    s.startMs < (last.maxOf { maxOf(it.endMs, it.startMs) })
                if (overlaps) last!!.add(s) else clusters.add(mutableListOf(s))
            }
            val originMain = clusters
                .map { c -> c.maxWithOrNull(compareBy<SleepSample> { it.asleep }.thenBy { it.endMs - it.startMs })!! }
                .maxByOrNull { it.asleep } ?: continue
            if (best == null || originMain.asleep > best.asleep) best = originMain
        }
        if (best != null) out[day] = best
    }
    return out
}

/** Main sleep per local day as the stored stage patch (see [mainSleepByDay]). */
internal fun sleepByDayFromSamples(samples: List<SleepSample>, zone: ZoneId): Map<LocalDate, SleepPatch> =
    mainSleepByDay(samples, zone).mapValues { (_, s) -> SleepPatch(s.asleep, s.deep, s.rem, s.light, s.awake) }

/**
 * Bedtime and wake-up clock times per night (minutes of day) from the same main session as
 * [sleepByDayFromSamples]. Nights without a session start time are skipped.
 */
internal fun sleepTimesFromSamples(samples: List<SleepSample>, zone: ZoneId): Map<LocalDate, Pair<Int, Int>> {
    val out = LinkedHashMap<LocalDate, Pair<Int, Int>>()
    for ((day, s) in mainSleepByDay(samples, zone)) {
        if (s.startMs <= 0L) continue
        val bed = Instant.ofEpochMilli(s.startMs).atZone(zone).toLocalTime()
        val wake = Instant.ofEpochMilli(s.endMs).atZone(zone).toLocalTime()
        out[day] = (bed.hour * 60 + bed.minute) to (wake.hour * 60 + wake.minute)
    }
    return out
}

/** Parses the stored bedtime map `{"2026-12-27":[1380,420]}` (date -> bedtime/wake minutes of day). */
internal fun parseSleepTimesToken(raw: String?): Map<String, Pair<Int, Int>> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, Pair<Int, Int>>()
    Regex("\\\"(\\d{4}-\\d{2}-\\d{2})\\\"\\s*:\\s*\\[(\\d{1,4}),(\\d{1,4})]").findAll(raw).forEach { m ->
        val bed = m.groupValues[2].toIntOrNull() ?: return@forEach
        val wake = m.groupValues[3].toIntOrNull() ?: return@forEach
        if (bed in 0..1439 && wake in 0..1439) out[m.groupValues[1]] = bed to wake
    }
    return out
}

internal fun encodeSleepTimesToken(map: Map<String, Pair<Int, Int>>): String =
    map.toSortedMap().entries.joinToString(",", prefix = "{", postfix = "}") { (k, v) -> "\"$k\":[${v.first},${v.second}]" }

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
/** Result of one Health Connect sync with the status per data type (ok / error / off). */
data class SyncDetail(val days: Int, val parts: Map<String, String>)

class HealthConnectSource(private val ctx: Context, private val dao: HealthDao) {
    companion object {
        private val P_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)
        private val P_FAT = HealthPermission.getReadPermission(BodyFatRecord::class)
        private val P_SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
        private val P_STEPS = HealthPermission.getReadPermission(StepsRecord::class)
        private val P_TOTAL = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
        private val P_HR = HealthPermission.getReadPermission(HeartRateRecord::class)
        private val P_ACTIVE = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)

        /** Needed for the dashboard: sleep, heart rate, steps, calories. */
        val REQUIRED = setOf(P_SLEEP, P_HR, P_STEPS, P_TOTAL)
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
        /** Optional active calories: used for workout sessions instead of total calories (no basal rate). */
        val ACTIVE = setOf(P_ACTIVE)
        /** Needed for backfills older than 30 days (90-day trends, one year of body history). */
        val HISTORY = setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
        /** What the permission dialog asks for. */
        val CORE = REQUIRED + EXERCISE + BODY + METRICS + ACTIVE + HISTORY
        val BACKGROUND = setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)

        /** Detailed body permissions (weight, fat) so a second body permission gets its own backfill. */
        fun bodyTypesOf(g: Set<String>): Set<String> = buildSet {
            if (P_WEIGHT in g) add("weight")
            if (P_FAT in g) add("fat")
        }

        /** Data groups covered by the granted permissions; used to backfill only newly granted groups. */
        fun typesOf(g: Set<String>): Set<String> = buildSet {
            if (P_SLEEP in g) add("sleep")
            if (P_STEPS in g) add("steps")
            if (P_TOTAL in g) add("calories")
            if (P_HR in g) add("heart")
            if (P_EXERCISE in g) add("workouts")
            if (P_WEIGHT in g || P_FAT in g) add("body")
            if (g.any { it in METRICS }) add("vitals")
        }
    }

    fun available() = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE
    private val client by lazy { HealthConnectClient.getOrCreate(ctx) }

    /** Optional source (watch/phone app package) chosen by the user; null/"all" reads every source. */
    private val selectedSource: String? by lazy {
        Tokens(ctx).str("hc_source")?.trim()?.takeIf { it.isNotEmpty() && it != "all" }
    }
    private val originFilter: Set<DataOrigin> by lazy {
        selectedSource?.let { setOf(DataOrigin(it)) } ?: emptySet()
    }
    /** Data origins seen during this sync (before filtering), used for the source picker in the UI. */
    private val seenOrigins: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val discoveredOrigins: Set<String> get() = seenOrigins.toSet()
    /** Origin with the most steps per local day; used as the single source for daily calorie/heart aggregates. */
    private val dayStepOrigins = ConcurrentHashMap<LocalDate, String>()
    /** Bedtimes/wake times of the last sleep read (date of waking -> minutes of day). */
    @Volatile var sleepTimes: Map<LocalDate, Pair<Int, Int>> = emptyMap()
        private set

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
            for (rec in r.records) {
                val pkg = runCatching { rec.metadata.dataOrigin.packageName }.getOrNull() ?: continue
                seenOrigins += pkg
                // The source choice only filters steps (and the per-day aggregates derived from them).
                // Sleep, body, workouts and vitals from other sources must never be hidden or deleted.
                out += rec
            }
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
            val pkg = r.metadata.dataOrigin.packageName
            if (selectedSource != null && selectedSource != pkg) continue
            val key = r.startTime.atZone(zone).toLocalDate() to pkg
            perOrigin[key] = (perOrigin[key] ?: 0L) + r.count
        }
        val out = LinkedHashMap<LocalDate, Long>()
        perOrigin.entries.groupBy { it.key.first }.forEach { (day, entries) ->
            val top = entries.maxByOrNull { it.value }
            if (top != null) {
                out[day] = top.value
                dayStepOrigins[day] = top.key.second
            }
        }
        return out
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
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "Pilates"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "Rowing"
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "Elliptical"
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> "Dance"
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> "Tennis"
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> "Soccer"
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> "Basketball"
        ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING -> "Climbing"
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> "Stretch"
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> "Calisthenics"
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> "Martial Arts"
        else -> "Workout"
    }

    /** Workouts recorded by the watch. Stored with negative ids. Sessions already written back from a
     * manual workout (same start time within ±15 minutes and a similar name) are skipped so sync and
     * write-back never create duplicates. */
    private suspend fun syncExercise(
        first: LocalDate, zone: ZoneId, readDistance: Boolean = true, readActive: Boolean = false, readHeart: Boolean = true
    ) {
        val manualWorkouts = runCatching { dao.allWorkoutsList().filter { it.source == "manual" } }.getOrDefault(emptyList())
        // Stored rows are kept for metrics whose permission is missing, so revoking HR/distance/calories
        // never replaces saved workout values with zeros.
        val existingById = runCatching {
            dao.workoutsSince(first.toString()).filter { it.source == "health_connect" }.associateBy { it.id }
        }.getOrDefault(emptyMap())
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
                // Active calories only: total calories would include the basal metabolic rate of the session.
                if (readActive) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
                if (readHeart) add(HeartRateRecord.BPM_AVG)
                if (readDistance) add(DistanceRecord.DISTANCE_TOTAL)
            }
            // Session metrics come from the same app/device that recorded the session (never mixed across origins).
            val sessionOrigin = setOf(s.metadata.dataOrigin)
            // Only permitted metrics are requested; an aggregate error keeps the stored value below.
            val agg = if (metrics.isEmpty()) null else runCatching {
                client.aggregate(AggregateRequest(metrics, TimeRangeFilter.between(s.startTime, s.endTime), sessionOrigin))
            }.getOrNull()
            val type = typeName(s.exerciseType)
            val id = -abs(s.metadata.id.hashCode().toLong()) - 1
            val old: Workout? = existingById[id]
            Workout(
                id = id,
                date = s.startTime.atZone(zone).toLocalDate().toString(),
                startTs = s.startTime.toEpochMilli(),
                name = s.title?.takeIf { it.isNotBlank() } ?: type,
                type = type,
                durationMin = Duration.between(s.startTime, s.endTime).toMinutes().toInt(),
                distanceKm = if (readDistance && agg != null) {
                    runCatching { agg[DistanceRecord.DISTANCE_TOTAL]?.inKilometers ?: 0.0 }.getOrDefault(0.0)
                } else old?.distanceKm ?: 0.0,
                kcal = if (readActive && agg != null) agg[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories ?: 0.0 else old?.kcal ?: 0.0,
                avgHr = if (readHeart && agg != null) (agg[HeartRateRecord.BPM_AVG] ?: 0L).toDouble() else old?.avgHr ?: 0.0,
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
        // Rows written back by HcBodyExport stay manual rows (source label, data-check protection).
        val exported = runCatching {
            Tokens(ctx).str("hc_exported_body").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
        }.getOrDefault(emptySet())
        var weightErr: Throwable? = null
        var fatErr: Throwable? = null
        val weights: List<WeightRecord> = if (P_WEIGHT in g) try { readAll(from, to) } catch (e: Exception) { weightErr = e; emptyList() } else emptyList()
        val fats: List<BodyFatRecord> = if (P_FAT in g) try { readAll(from, to) } catch (e: Exception) { fatErr = e; emptyList() } else emptyList()
        val weightRead = P_WEIGHT in g && weightErr == null
        val fatRead = P_FAT in g && fatErr == null
        val fatLeft = fats.toMutableList()

        val rows = mutableListOf<Body>()
        for (w in weights) {
            val ts = w.time.toEpochMilli()
            // Values exported by this app stay manual rows; deleted manual rows are never re-imported.
            if (ts in exported) continue
            val near = fatLeft.minByOrNull { abs(Duration.between(it.time, w.time).seconds) }
                ?.takeIf { abs(Duration.between(it.time, w.time).toMinutes()) <= 15 }
            if (near != null) fatLeft.remove(near)
            val existing = runCatching { dao.bodyAt(ts) }.getOrNull()
            // When body fat was read successfully, a missing reading means it was deleted in Health Connect.
            val fatValue = if (fatRead) near?.percentage?.value else existing?.fatPct
            rows += Body(ts, w.weight.inKilograms, fatValue, existing?.muscleKg, source = "health_connect")
        }
        fatLeft.forEach { r ->
            val ts = r.time.toEpochMilli()
            if (ts in exported) return@forEach
            val existing = runCatching { dao.bodyAt(ts) }.getOrNull()
            // Symmetrically: a successful weight read without a matching weight clears the old weight.
            val weightValue = if (weightRead) null else existing?.weightKg
            if (weightValue == null && r.percentage.value <= 0.0) return@forEach
            rows += Body(ts, weightValue, r.percentage.value, existing?.muscleKg, source = "health_connect")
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
                val m = sleepStageMinutes(s.stages.map { it.stage to Duration.between(it.startTime, it.endTime).seconds })
                asleep = m.asleep; deep = m.deep; rem = m.rem; light = m.light; awake = m.awake
            }
            samples += SleepSample(
                origin = s.metadata.dataOrigin.packageName, endMs = s.endTime.toEpochMilli(),
                asleep = asleep, deep = deep, rem = rem, light = light, awake = awake,
                startMs = s.startTime.toEpochMilli()
            )
        }
        sleepTimes = sleepTimesFromSamples(samples, zone)
        return sleepByDayFromSamples(samples, zone)
    }

    private class DayAgg(val kcal: Double?, val avg: Long?, val min: Long?, val max: Long?)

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

    /** Calories + heart rate of one day from one source (only the permitted metric types). Steps are NOT aggregated here. */
    private suspend fun dayAgg(d: LocalDate, g: Set<String>, origin: Set<DataOrigin>): DayAgg {
        val canKcal = P_TOTAL in g
        val canHr = P_HR in g
        val metrics = buildSet {
            if (canKcal) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
            if (canHr) {
                add(HeartRateRecord.BPM_AVG); add(HeartRateRecord.BPM_MIN); add(HeartRateRecord.BPM_MAX)
            }
        }
        if (metrics.isEmpty()) return DayAgg(null, null, null, null)
        val agg = client.aggregate(
            AggregateRequest(metrics, TimeRangeFilter.between(d.atStartOfDay(), d.plusDays(1).atStartOfDay()), origin)
        )
        return DayAgg(
            kcal = if (canKcal) agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0 else null,
            avg = if (canHr) agg[HeartRateRecord.BPM_AVG] ?: 0L else null,
            min = if (canHr) agg[HeartRateRecord.BPM_MIN] ?: 0L else null,
            max = if (canHr) agg[HeartRateRecord.BPM_MAX] ?: 0L else null
        )
    }

    /** Merges fresh bedtime/wake times into the stored map; nights cleared in Health Connect are removed. */
    private fun mergeSleepTimes(tokens: Tokens, fresh: Map<LocalDate, Pair<Int, Int>>, first: LocalDate, today: LocalDate) {
        val old = parseSleepTimesToken(tokens.str("sleep_times"))
        val keepFrom = today.minusDays(120).toString()
        val out = LinkedHashMap<String, Pair<Int, Int>>()
        old.forEach { (k, v) -> if (k >= keepFrom && k <= today.toString()) out[k] = v }
        var d = first
        while (!d.isAfter(today)) {
            val key = d.toString()
            val t = fresh[d]
            if (t != null) out[key] = t else out.remove(key)
            d = d.plusDays(1)
        }
        tokens.put("sleep_times", encodeSleepTimesToken(out))
    }

    /**
     * Reads the permitted record types in parallel (sleep, steps, per-day aggregates with at most 6 in flight,
     * workouts, weight/body fat, recovery values). Every data type is optional: missing permissions skip that
     * type instead of blocking the whole sync. Returns the number of days written. Workout/body failures are
     * rethrown only after the daily data has been saved.
     */
    suspend fun sync(days: Int = 14, bodyDays: Int = 14, onProgress: (String) -> Unit = {}): Int =
        syncDetailed(days, bodyDays, onProgress).days

    /** Same as [sync] but also reports the status per data type (sleep, steps, calories, heart, ...). */
    suspend fun syncDetailed(days: Int = 14, bodyDays: Int = 14, onProgress: (String) -> Unit = {}): SyncDetail {
        check(available()) { ctx.getString(R.string.data_hc_unavailable) }
        val g = granted()
        // Partial permissions are supported: at least one readable data type (not just history) must be allowed.
        check(CORE.any { it in g && it !in HISTORY }) { ctx.getString(R.string.data_hc_permissions_not_granted) }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val first = today.minusDays(days - 1L)
        dayStepOrigins.clear()
        val parts = LinkedHashMap<String, String>()

        return coroutineScope {
            onProgress(ctx.getString(R.string.data_progress_reading))
            val gate = Semaphore(6)
            val canSleep = P_SLEEP in g
            val canSteps = P_STEPS in g
            val canKcal = P_TOTAL in g
            val canHr = P_HR in g
            val canAgg = canKcal || canHr
            val canExercise = P_EXERCISE in g
            val canBody = P_WEIGHT in g || P_FAT in g
            val canVitals = g.any { it in METRICS }

            // Each independent source is isolated: one failing source never blocks the others and
            // never overwrites stored values with zeros (null = keep the stored value).
            val sleepD = if (canSleep) async { runCatching { sleepByDay(first, zone) } } else null
            val stepsD = if (canSteps) async { runCatching { stepsPerDay(first, zone) } } else null
            val exD = if (canExercise) async {
                runCatching {
                    syncExercise(first, zone, readDistance = P_DISTANCE in g, readActive = P_ACTIVE in g, readHeart = canHr)
                }
            } else null
            val bodyD = if (canBody) async { runCatching { syncBody(g, bodyDays) } } else null
            val vitalsD = if (canVitals) async { runCatching { vitalsByDay(g, first, zone) } } else null

            val sleepR = sleepD?.await()
            val sleep = sleepR?.getOrNull()
            if (sleep != null) mergeSleepTimes(Tokens(ctx), sleepTimes, first, today)
            parts["sleep"] = when { !canSleep -> "off"; sleep != null -> "ok"; else -> "error" }
            // Steps must be known first: each day's aggregate picks its origin from the main step source.
            val stepsR = stepsD?.await()
            val steps = stepsR?.getOrNull()
            parts["steps"] = when { !canSteps -> "off"; steps != null -> "ok"; else -> "error" }
            val aggD = if (canAgg) (0 until days).map { i ->
                val d = today.minusDays(i.toLong())
                d to async {
                    gate.withPermit {
                        // Use the day's main step source when "all" is selected, so phone + watch are not summed.
                        val origin = if (selectedSource == null) dayStepOrigins[d]?.let { setOf(DataOrigin(it)) } ?: originFilter else originFilter
                        runCatching { dayAgg(d, g, origin) }
                    }
                }
            } else emptyList()
            val aggVals = aggD.map { it.second.await() }
            val vitalsR = vitalsD?.await()
            val vitals = vitalsR?.getOrNull()
            val existing = runCatching { dao.dailySince(first.toString()).associateBy { it.date } }
                .getOrDefault(emptyMap<String, Daily>())
            onProgress(ctx.getString(R.string.data_progress_saving))
            var kcalError = false
            var hrError = false
            aggD.forEachIndexed { i, (d, _) ->
                val r = aggVals.getOrNull(i)
                if (r != null && r.isFailure) {
                    if (canKcal) kcalError = true
                    if (canHr) hrError = true
                }
                val a = r?.getOrNull()
                val v = vitals?.map?.get(d)
                val patch = DayPatch(
                    date = d.toString(),
                    kcalBurned = if (canKcal) a?.kcal else null,
                    avgHr = if (canHr) a?.avg else null, minHr = if (canHr) a?.min else null, maxHr = if (canHr) a?.max else null,
                    // A successful steps read with no record for this day means 0 (clears stale values);
                    // a failed or missing permission keeps the stored value.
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
            parts["calories"] = when { !canKcal -> "off"; kcalError -> "error"; else -> "ok" }
            parts["heart"] = when { !canHr -> "off"; hrError -> "error"; else -> "ok" }
            parts["vitals"] = when { !canVitals -> "off"; vitals != null -> "ok"; else -> "error" }
            onProgress(ctx.getString(R.string.data_progress_workouts_weight))
            val exErr = exD?.await()?.exceptionOrNull()
            parts["workouts"] = when { !canExercise -> "off"; exErr == null -> "ok"; else -> "error" }
            val bodyErr = bodyD?.await()?.exceptionOrNull()
            parts["body"] = when { !canBody -> "off"; bodyErr == null -> "ok"; else -> "error" }
            exErr?.let { throw it }
            bodyErr?.let { throw it }
            SyncDetail(days, parts)
        }
    }
}

/**
 * Best-effort export of manual body values (weight, body fat) to Health Connect.
 * Every exported timestamp is stored in Tokens so the same value is never written twice.
 */
object HcBodyExport {
    val WRITE = setOf(
        HealthPermission.getWritePermission(WeightRecord::class),
        HealthPermission.getWritePermission(BodyFatRecord::class)
    )

    /** Writes manual weight / body fat rows that were not sent yet. Returns the count, or null when nothing was written. */
    suspend fun push(ctx: Context): Int? {
        try {
            if (HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE) return null
            val c = HealthConnectClient.getOrCreate(ctx)
            val granted = c.permissionController.getGrantedPermissions()
            if (WRITE.none { it in granted }) return null
            val canWeight = HealthPermission.getWritePermission(WeightRecord::class) in granted
            val canFat = HealthPermission.getWritePermission(BodyFatRecord::class) in granted
            val t = Tokens(ctx)
            val done = t.str("hc_exported_body").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
            val allBody = runCatching { AppDb.get(ctx).dao().allBody() }.getOrDefault(emptyList())
            val newDone = done.toMutableSet()
            // Markers for deleted manual rows stay too: syncBody skips exported timestamps, so a deleted
            // weight cannot come back from Health Connect through the next sync.
            val rows = allBody.filter { it.source == "manual" && it.ts !in done }.sortedBy { it.ts }
            if (rows.isEmpty()) return null
            val zone = ZoneId.systemDefault()
            var count = 0
            for (b in rows) {
                val instant = Instant.ofEpochMilli(b.ts)
                val offset = zone.rules.getOffset(instant)
                var wrote = false
                b.weightKg?.takeIf { canWeight && it in 20.0..400.0 }?.let { kg ->
                    val rec = WeightRecord(time = instant, zoneOffset = offset, weight = Mass.kilograms(kg))
                    if (runCatching { c.insertRecords(listOf(rec)) }.isSuccess) { wrote = true; count++ }
                }
                b.fatPct?.takeIf { canFat && it in 2.0..70.0 }?.let { pct ->
                    val rec = BodyFatRecord(time = instant, zoneOffset = offset, percentage = Percentage(pct))
                    if (runCatching { c.insertRecords(listOf(rec)) }.isSuccess) { wrote = true; count++ }
                }
                if (wrote) newDone += b.ts
            }
            // Keep markers for every live manual row (no count cap): old rows are never exported a second time.
            if (newDone.isNotEmpty()) t.put("hc_exported_body", newDone.sorted().joinToString(","))
            else t.remove("hc_exported_body")
            return count
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
    }
}
