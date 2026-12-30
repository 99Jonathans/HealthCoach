package com.example.healthcoach.data

import kotlin.math.roundToInt

enum class BmiCategory { UNDERWEIGHT, NORMAL, OVERWEIGHT, OBESE }

/** Body mass index, or null when weight or height is missing or out of range. Height in cm. */
fun bmi(weightKg: Double?, heightCm: Int?): Double? {
    if (weightKg == null || heightCm == null || heightCm !in 100..250) return null
    if (!weightKg.isFinite() || weightKg <= 0.0) return null
    val h = heightCm / 100.0
    val v = weightKg / (h * h)
    return v.takeIf { it.isFinite() }
}

fun bmiCategory(value: Double): BmiCategory = when {
    value < 18.5 -> BmiCategory.UNDERWEIGHT
    value < 25.0 -> BmiCategory.NORMAL
    value < 30.0 -> BmiCategory.OVERWEIGHT
    else -> BmiCategory.OBESE
}

/** Categories of the waist-to-height ratio (WHtR), a simple central-obesity screening value. */
enum class WhtrCategory { LOW, HEALTHY, INCREASED, HIGH }

/** Waist-to-height ratio (both in cm), or null when either value is missing or out of range. */
fun waistToHeightRatio(waistCm: Double?, heightCm: Int?): Double? {
    if (waistCm == null || heightCm == null || heightCm !in 100..250) return null
    if (!waistCm.isFinite() || waistCm !in 30.0..250.0) return null
    return (waistCm / heightCm).takeIf { it.isFinite() }
}

/** WHtR categories: below 0.4 low, below 0.5 healthy, below 0.6 increased, 0.6 and above high. */
fun whtrCategory(ratio: Double): WhtrCategory = when {
    ratio < 0.4 -> WhtrCategory.LOW
    ratio < 0.5 -> WhtrCategory.HEALTHY
    ratio < 0.6 -> WhtrCategory.INCREASED
    else -> WhtrCategory.HIGH
}

/** Lean body mass in kg from weight and body fat percentage, or null when a value is missing or implausible. */
fun leanBodyMassKg(weightKg: Double?, fatPct: Double?): Double? {
    if (weightKg == null || fatPct == null) return null
    if (!weightKg.isFinite() || !fatPct.isFinite()) return null
    if (weightKg !in 20.0..400.0 || fatPct !in 2.0..70.0) return null
    return (weightKg * (1.0 - fatPct / 100.0)).takeIf { it.isFinite() && it > 0.0 }
}

/** Healthy weight range (BMI 18.5 to 24.9) in kg for [heightCm], or null for an invalid height. */
fun healthyWeightRange(heightCm: Int?): ClosedFloatingPointRange<Double>? {
    if (heightCm == null || heightCm !in 100..250) return null
    val h = heightCm / 100.0
    val oneDecimal = { v: Double -> (v * 10).roundToInt() / 10.0 }
    return oneDecimal(18.5 * h * h)..oneDecimal(24.9 * h * h)
}
