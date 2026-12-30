package com.example.healthcoach.data

import kotlin.math.roundToInt

/** Activity levels with common TDEE multipliers. */
enum class ActivityLevel(val factor: Double) {
    SEDENTARY(1.2), LIGHT(1.375), MODERATE(1.55), ACTIVE(1.725), VERY_ACTIVE(1.9);

    companion object {
        fun fromIndex(i: Int): ActivityLevel = entries.getOrElse(i) { MODERATE }
    }
}

/** Calorie adjustment for the goal. */
enum class EnergyGoal(val deltaKcal: Int) { LOSE(-300), MAINTAIN(0), GAIN(200) }

/** Input for the target calculator. [sex] is "m" or "f". */
data class EnergyInput(
    val sex: String, val age: Int, val heightCm: Int, val weightKg: Double,
    val activity: ActivityLevel = ActivityLevel.MODERATE, val goal: EnergyGoal = EnergyGoal.MAINTAIN
)

/** Calculated energy and macro targets per day. */
data class EnergyResult(
    val bmr: Int, val tdee: Int,
    val kcal: Int, val protein: Int, val carbs: Int, val fat: Int, val fiber: Int
)

/** Pure Mifflin-St Jeor calculator with simple macro targets (protein 1.8 g/kg, fat 25 %, rest carbs). */
object EnergyProfile {
    const val MIN_AGE = 14
    const val MAX_AGE = 99
    const val MIN_HEIGHT = 120
    const val MAX_HEIGHT = 230
    const val MIN_WEIGHT = 30.0
    const val MAX_WEIGHT = 350.0
    const val MIN_KCAL = 1200
    const val PROTEIN_PER_KG = 1.8
    const val FAT_SHARE = 0.25
    const val FIBER_G = 30

    fun validSex(sex: String): Boolean = sex == "m" || sex == "f"
    fun validAge(age: Int): Boolean = age in MIN_AGE..MAX_AGE
    fun validHeight(heightCm: Int): Boolean = heightCm in MIN_HEIGHT..MAX_HEIGHT
    fun validWeight(weightKg: Double): Boolean = weightKg.isFinite() && weightKg in MIN_WEIGHT..MAX_WEIGHT

    /** Basal metabolic rate (Mifflin-St Jeor), kcal per day. */
    fun bmr(sex: String, age: Int, heightCm: Int, weightKg: Double): Int {
        val base = 10.0 * weightKg + 6.25 * heightCm - 5.0 * age
        val value = if (sex == "f") base - 161.0 else base + 5.0
        return value.roundToInt().coerceAtLeast(0)
    }

    /** Total daily energy expenditure. */
    fun tdee(bmr: Int, activity: ActivityLevel): Int = (bmr * activity.factor).roundToInt()

    /** Suggested targets, or null when an input is out of range. */
    fun suggest(input: EnergyInput): EnergyResult? {
        if (!validSex(input.sex) || !validAge(input.age) || !validHeight(input.heightCm) || !validWeight(input.weightKg)) return null
        val b = bmr(input.sex, input.age, input.heightCm, input.weightKg)
        val t = tdee(b, input.activity)
        val kcal = (t + input.goal.deltaKcal).coerceAtLeast(MIN_KCAL)
        var protein = (PROTEIN_PER_KG * input.weightKg).roundToInt().coerceIn(80, 300)
        // Macro calories must never exceed the calorie target (e.g. 160 kg at the 1200 kcal floor).
        protein = protein.coerceAtMost(kcal / 4)
        var fat = (kcal * FAT_SHARE / 9.0).roundToInt().coerceAtLeast(0)
        val fatRoom = ((kcal - protein * 4).coerceAtLeast(0)) / 9
        if (fat > fatRoom) fat = fatRoom
        val carbs = ((kcal - protein * 4 - fat * 9) / 4.0).roundToInt().coerceAtLeast(0)
        return EnergyResult(bmr = b, tdee = t, kcal = kcal, protein = protein, carbs = carbs, fat = fat, fiber = FIBER_G)
    }

    /** Age from birth year for [year], or null when the year is implausible. */
    fun ageFromBirthYear(birthYear: Long, year: Int): Int? =
        if (birthYear in 1900..year.toLong()) (year - birthYear).toInt() else null

    fun birthYearFromAge(age: Int, year: Int): Long = (year - age).toLong()
}
