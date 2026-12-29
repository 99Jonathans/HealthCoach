package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import com.example.healthcoach.Targets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Fixed numeric facts for one report period. All values are calculated locally from stored rows. */
data class ReportPeriodStats(
    val from: LocalDate,
    val to: LocalDate,
    val days: Int,
    val loggedDays: Int,
    val avgKcal: Int?,
    val avgProtein: Int?,
    val proteinGoalDays: Int?,
    val waterLoggedDays: Int,
    val avgWaterMl: Int?,
    val waterGoalDays: Int?,
    val sleepNights: Int,
    val avgSleepMin: Long?,
    val stepDays: Int,
    val avgSteps: Long?,
    val workoutCount: Int,
    val workoutMinutes: Int,
    val weightReadings: Int,
    val weightFirstKg: Double?,
    val weightLastKg: Double?,
    val weightChangeKg: Double?
)

/** Deterministic report sheet: current period, previous period and a 90-day body-weight context. */
data class ReportFacts(
    val kind: String,
    val current: ReportPeriodStats,
    val previous: ReportPeriodStats,
    val targets: Targets,
    val waterGoalMl: Int,
    val sleepGoalMin: Long,
    val workoutGoal: Int,
    val weightGoalKg: Double?,
    val bodyContextFrom: LocalDate,
    val bodyContextTo: LocalDate,
    val bodyReadings: Int,
    val bodyFirstKg: Double?,
    val bodyFirstDate: LocalDate?,
    val bodyLastKg: Double?,
    val bodyLastDate: LocalDate?,
    val bodyChangeKg: Double?
)

/**
 * Builds and renders the fixed-facts part of weekly and monthly reports.
 *
 * Weekly uses the last 7 days ending today (inclusive) and compares them with the 7 days before.
 * Monthly uses the last 30 days and compares them with the 30 days before. Weight context uses up to
 * 90 days. Planned food is ignored. [build] is pure (apart from the default time zone) and testable;
 * [render] adds Android string resources only.
 */
object LocalReports {
    const val WEEKLY = "weekly"
    const val MONTHLY = "monthly"

    fun build(
        kind: String,
        daily: List<Daily>,
        workouts: List<Workout>,
        food: List<Food>,
        water: List<WaterEntry>,
        body: List<Body>,
        targets: Targets,
        waterGoalMl: Int,
        sleepGoalMin: Long,
        workoutGoal: Int,
        today: LocalDate,
        weightGoalKg: Double? = null,
        zone: ZoneId = ZoneId.systemDefault()
    ): ReportFacts {
        val monthly = kind == MONTHLY
        val days = if (monthly) 30 else 7
        val currentFrom = today.minusDays((days - 1).toLong())
        val current = periodStats(
            currentFrom, today, days, daily, workouts, food, water, body, targets, waterGoalMl, zone
        )
        val previousTo = currentFrom.minusDays(1)
        val previousFrom = previousTo.minusDays((days - 1).toLong())
        val previous = periodStats(
            previousFrom, previousTo, days, daily, workouts, food, water, body, targets, waterGoalMl, zone
        )
        val bodyFrom = today.minusDays(89)
        val bodyRows = body
            .filter { it.weightKg != null }
            .map { it to Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
            .filter { (_, d) -> !d.isBefore(bodyFrom) && !d.isAfter(today) }
            .sortedBy { (row, _) -> row.ts }
        val weights = bodyRows.mapNotNull { (row, _) -> row.weightKg }
        return ReportFacts(
            kind = if (monthly) MONTHLY else WEEKLY,
            current = current,
            previous = previous,
            targets = targets,
            waterGoalMl = waterGoalMl,
            sleepGoalMin = sleepGoalMin,
            workoutGoal = workoutGoal,
            weightGoalKg = weightGoalKg,
            bodyContextFrom = bodyFrom,
            bodyContextTo = today,
            bodyReadings = weights.size,
            bodyFirstKg = weights.firstOrNull(),
            bodyFirstDate = bodyRows.firstOrNull()?.second,
            bodyLastKg = weights.lastOrNull(),
            bodyLastDate = bodyRows.lastOrNull()?.second,
            bodyChangeKg = if (weights.size >= 2) changeKg(weights.first(), weights.last()) else null
        )
    }

    private fun periodStats(
        from: LocalDate, to: LocalDate, days: Int,
        daily: List<Daily>, workouts: List<Workout>, food: List<Food>, water: List<WaterEntry>, body: List<Body>,
        targets: Targets, waterGoalMl: Int, zone: ZoneId
    ): ReportPeriodStats {
        val fromS = from.toString()
        val toS = to.toString()
        fun inRange(d: String) = d >= fromS && d <= toS

        val eaten = food.filter { inRange(it.date) && !it.planned }
        val byDay = eaten.groupBy { it.date }
        val loggedDays = byDay.size
        val avgKcal = if (byDay.isEmpty()) null
        else (byDay.values.sumOf { l -> l.sumOf { it.kcal } }.toDouble() / byDay.size).roundToInt()
        val avgProtein = if (byDay.isEmpty()) null
        else (byDay.values.sumOf { l -> l.sumOf { it.protein } }.toDouble() / byDay.size).roundToInt()
        val proteinGoalDays = if (targets.protein > 0) {
            byDay.values.count { l -> l.sumOf { it.protein } >= targets.protein }
        } else null

        val waterByDay = water.filter { inRange(it.date) }.groupBy { it.date }
        val avgWater = if (waterByDay.isEmpty()) null
        else (waterByDay.values.sumOf { l -> l.sumOf { it.amountMl } }.toDouble() / waterByDay.size).roundToInt()
        val waterGoalDays = if (waterGoalMl > 0) {
            waterByDay.values.count { l -> l.sumOf { it.amountMl } >= waterGoalMl }
        } else null

        val sleepDays = daily.filter { inRange(it.date) && it.sleepMin > 0 }
        val avgSleep = if (sleepDays.isEmpty()) null
        else (sleepDays.sumOf { it.sleepMin }.toDouble() / sleepDays.size).roundToLong()

        val stepDays = daily.filter { inRange(it.date) && it.steps > 0 }
        val avgSteps = if (stepDays.isEmpty()) null
        else (stepDays.sumOf { it.steps }.toDouble() / stepDays.size).roundToLong()

        val periodWorkouts = workouts.filter { inRange(it.date) }

        val weights = body
            .filter { it.weightKg != null }
            .map { it to Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
            .filter { (_, d) -> !d.isBefore(from) && !d.isAfter(to) }
            .sortedBy { (row, _) -> row.ts }
            .mapNotNull { (row, _) -> row.weightKg }
        return ReportPeriodStats(
            from = from, to = to, days = days,
            loggedDays = loggedDays, avgKcal = avgKcal, avgProtein = avgProtein, proteinGoalDays = proteinGoalDays,
            waterLoggedDays = waterByDay.size, avgWaterMl = avgWater, waterGoalDays = waterGoalDays,
            sleepNights = sleepDays.size, avgSleepMin = avgSleep,
            stepDays = stepDays.size, avgSteps = avgSteps,
            workoutCount = periodWorkouts.size, workoutMinutes = periodWorkouts.sumOf { it.durationMin.coerceAtLeast(0) },
            weightReadings = weights.size,
            weightFirstKg = weights.firstOrNull(), weightLastKg = weights.lastOrNull(),
            weightChangeKg = if (weights.size >= 2) changeKg(weights.first(), weights.last()) else null
        )
    }

    private fun changeKg(first: Double, last: Double): Double = ((last - first) * 10).roundToInt() / 10.0

    private fun sleepText(min: Long): String = "${min / 60}h${(min % 60).toString().padStart(2, '0')}"
    private fun kg(v: Double): String = String.format(Locale.getDefault(), "%.1f", v)
    private fun signedKg(v: Double): String = if (v > 0) String.format(Locale.getDefault(), "+%.1f", v) else String.format(Locale.getDefault(), "%.1f", v)
    private fun signedInt(v: Int): String = if (v > 0) "+$v" else v.toString()
    private fun signedLong(v: Long): String = if (v > 0) "+$v" else v.toString()

    /** Renders the fixed facts in the app language. The AI interpretation is appended by the caller. */
    fun render(ctx: Context, facts: ReportFacts): String {
        val sb = StringBuilder()
        val c = facts.current
        val p = facts.previous
        sb.appendLine(ctx.getString(R.string.report_facts_title))
        sb.appendLine(
            ctx.getString(
                if (facts.kind == MONTHLY) R.string.report_facts_monthly_heading else R.string.report_facts_weekly_heading,
                c.from.toString(), c.to.toString()
            )
        )
        val targetsText = if (facts.targets.kcal > 0 || facts.targets.protein > 0) {
            ctx.getString(R.string.report_facts_targets_value, facts.targets.kcal, facts.targets.protein)
        } else ctx.getString(R.string.report_facts_targets_none)
        sb.appendLine(ctx.getString(R.string.report_facts_targets, targetsText))
        val weightGoal = facts.weightGoalKg?.let {
            ctx.getString(R.string.report_facts_goal_weight_suffix, kg(it))
        }.orEmpty()
        sb.appendLine(
            ctx.getString(
                R.string.report_facts_goals,
                facts.waterGoalMl, sleepText(facts.sleepGoalMin), facts.workoutGoal, weightGoal
            )
        )
        sb.appendLine()
        appendPeriod(ctx, sb, ctx.getString(R.string.report_facts_current_period, c.from.toString(), c.to.toString()), c, facts)
        sb.appendLine()
        appendPeriod(ctx, sb, ctx.getString(R.string.report_facts_previous_period, p.from.toString(), p.to.toString()), p, facts)
        sb.appendLine()
        appendComparison(ctx, sb, facts)
        sb.appendLine()
        appendBodyContext(ctx, sb, facts)
        sb.appendLine()
        appendMissing(ctx, sb, facts)
        return sb.toString().trimEnd()
    }

    private fun appendPeriod(
        ctx: Context, sb: StringBuilder, heading: String, s: ReportPeriodStats, facts: ReportFacts
    ) {
        sb.appendLine(heading)
        sb.appendLine(ctx.getString(R.string.report_facts_food_logged, s.loggedDays, s.days))
        if (s.avgKcal != null) sb.appendLine(ctx.getString(R.string.report_facts_avg_kcal, s.avgKcal))
        else sb.appendLine(ctx.getString(R.string.report_facts_no_kcal))
        if (s.avgProtein != null) sb.appendLine(ctx.getString(R.string.report_facts_avg_protein, s.avgProtein))
        else sb.appendLine(ctx.getString(R.string.report_facts_no_protein))
        if (s.proteinGoalDays != null) {
            sb.appendLine(ctx.getString(R.string.report_facts_protein_goal, s.proteinGoalDays, s.loggedDays))
        } else sb.appendLine(ctx.getString(R.string.report_facts_no_protein_target))
        if (s.avgWaterMl != null) {
            sb.appendLine(ctx.getString(R.string.report_facts_water, s.avgWaterMl, s.waterLoggedDays, facts.waterGoalMl))
            if (s.waterGoalDays != null) sb.appendLine(ctx.getString(R.string.report_facts_water_goal, s.waterGoalDays))
        } else sb.appendLine(ctx.getString(R.string.report_facts_no_water))
        if (s.avgSleepMin != null) {
            sb.appendLine(
                ctx.getString(
                    R.string.report_facts_sleep, sleepText(s.avgSleepMin), s.sleepNights, sleepText(facts.sleepGoalMin)
                )
            )
        } else sb.appendLine(ctx.getString(R.string.report_facts_no_sleep))
        if (s.avgSteps != null) {
            sb.appendLine(ctx.getString(R.string.report_facts_steps, s.avgSteps, s.stepDays))
        } else sb.appendLine(ctx.getString(R.string.report_facts_no_steps))
        sb.appendLine(ctx.getString(R.string.report_facts_workouts, s.workoutCount, s.workoutMinutes))
        when {
            s.weightReadings >= 2 && s.weightFirstKg != null && s.weightLastKg != null && s.weightChangeKg != null ->
                sb.appendLine(
                    ctx.getString(
                        R.string.report_facts_weight,
                        kg(s.weightFirstKg), kg(s.weightLastKg), signedKg(s.weightChangeKg), s.weightReadings
                    )
                )
            s.weightReadings == 1 && s.weightFirstKg != null ->
                sb.appendLine(ctx.getString(R.string.report_facts_weight_single, kg(s.weightFirstKg), s.weightReadings))
            else -> sb.appendLine(ctx.getString(R.string.report_facts_no_weight))
        }
    }

    private fun appendComparison(ctx: Context, sb: StringBuilder, facts: ReportFacts) {
        val c = facts.current
        val p = facts.previous
        sb.appendLine(ctx.getString(R.string.report_facts_comparison_title))
        if (c.avgKcal != null && p.avgKcal != null) {
            sb.appendLine(
                ctx.getString(
                    R.string.report_facts_cmp_kcal, c.avgKcal, p.avgKcal, signedInt(c.avgKcal - p.avgKcal)
                )
            )
        }
        if (c.avgProtein != null && p.avgProtein != null) {
            sb.appendLine(
                ctx.getString(
                    R.string.report_facts_cmp_protein, c.avgProtein, p.avgProtein, signedInt(c.avgProtein - p.avgProtein)
                )
            )
        }
        if (c.avgWaterMl != null && p.avgWaterMl != null) {
            sb.appendLine(
                ctx.getString(
                    R.string.report_facts_cmp_water, c.avgWaterMl, p.avgWaterMl, signedInt(c.avgWaterMl - p.avgWaterMl)
                )
            )
        }
        if (c.avgSleepMin != null && p.avgSleepMin != null) {
            sb.appendLine(
                ctx.getString(
                    R.string.report_facts_cmp_sleep, sleepText(c.avgSleepMin), sleepText(p.avgSleepMin),
                    signedLong(c.avgSleepMin - p.avgSleepMin)
                )
            )
        }
        if (c.weightChangeKg != null && p.weightChangeKg != null) {
            sb.appendLine(
                ctx.getString(
                    R.string.report_facts_cmp_weight, signedKg(c.weightChangeKg), signedKg(p.weightChangeKg),
                    signedKg(c.weightChangeKg - p.weightChangeKg)
                )
            )
        }
        sb.appendLine(
            ctx.getString(
                R.string.report_facts_cmp_workouts, c.workoutCount, p.workoutCount, c.workoutMinutes, p.workoutMinutes,
                signedInt(c.workoutCount - p.workoutCount), signedInt(c.workoutMinutes - p.workoutMinutes)
            )
        )
    }

    private fun appendBodyContext(ctx: Context, sb: StringBuilder, facts: ReportFacts) {
        sb.appendLine(
            ctx.getString(
                R.string.report_facts_body_heading, facts.bodyContextFrom.toString(), facts.bodyContextTo.toString()
            )
        )
        when {
            facts.bodyReadings >= 2 && facts.bodyFirstKg != null && facts.bodyLastKg != null && facts.bodyChangeKg != null ->
                sb.appendLine(
                    ctx.getString(
                        R.string.report_facts_body_change,
                        kg(facts.bodyFirstKg), kg(facts.bodyLastKg),
                        facts.bodyFirstDate?.toString().orEmpty(), facts.bodyLastDate?.toString().orEmpty(),
                        signedKg(facts.bodyChangeKg), facts.bodyReadings
                    )
                )
            facts.bodyReadings == 1 && facts.bodyFirstKg != null ->
                sb.appendLine(
                    ctx.getString(
                        R.string.report_facts_body_single, kg(facts.bodyFirstKg), facts.bodyFirstDate?.toString().orEmpty()
                    )
                )
            else -> sb.appendLine(ctx.getString(R.string.report_facts_body_none))
        }
    }

    private fun appendMissing(ctx: Context, sb: StringBuilder, facts: ReportFacts) {
        val c = facts.current
        val p = facts.previous
        val missing = mutableListOf<String>()
        if (c.loggedDays == 0) missing += ctx.getString(R.string.report_facts_missing_food)
        if (facts.targets.kcal <= 0 || facts.targets.protein <= 0) missing += ctx.getString(R.string.report_facts_missing_targets)
        if (c.avgWaterMl == null) missing += ctx.getString(R.string.report_facts_missing_water)
        if (c.avgSleepMin == null) missing += ctx.getString(R.string.report_facts_missing_sleep)
        if (c.avgSteps == null) missing += ctx.getString(R.string.report_facts_missing_steps)
        if (c.workoutCount == 0) missing += ctx.getString(R.string.report_facts_missing_workouts)
        if (c.weightReadings == 0) missing += ctx.getString(R.string.report_facts_missing_weight)
        val previousEmpty = p.loggedDays == 0 && p.waterLoggedDays == 0 && p.sleepNights == 0 &&
            p.stepDays == 0 && p.workoutCount == 0 && p.weightReadings == 0
        if (previousEmpty) missing += ctx.getString(R.string.report_facts_missing_previous)
        sb.appendLine(ctx.getString(R.string.report_facts_missing_title))
        if (missing.isEmpty()) sb.appendLine(ctx.getString(R.string.report_facts_missing_none))
        else missing.forEach { sb.appendLine("- $it") }
    }
}
