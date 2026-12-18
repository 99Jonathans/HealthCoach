package com.example.healthcoach.data

import kotlin.math.roundToInt

enum class BmiCategory { UNDERWEIGHT, NORMAL, OVERWEIGHT, OBESE }

/** Body mass index, or null when weight or height is missing or out of range. Height in cm. */
fun bmi(weightKg: Double?, heightCm: Int?): Double? {
    if (weightKg == null || heightCm == null || heightCm !in 100..250 || weightKg <= 0.0) return null
    val h = heightCm / 100.0
    return weightKg / (h * h)
}

fun bmiCategory(value: Double): BmiCategory = when {
    value < 18.5 -> BmiCategory.UNDERWEIGHT
    value < 25.0 -> BmiCategory.NORMAL
    value < 30.0 -> BmiCategory.OVERWEIGHT
    else -> BmiCategory.OBESE
}

/** Healthy weight range (BMI 18.5 to 24.9) in kg for [heightCm], or null for an invalid height. */
fun healthyWeightRange(heightCm: Int?): ClosedFloatingPointRange<Double>? {
    if (heightCm == null || heightCm !in 100..250) return null
    val h = heightCm / 100.0
    val oneDecimal = { v: Double -> (v * 10).roundToInt() / 10.0 }
    return oneDecimal(18.5 * h * h)..oneDecimal(24.9 * h * h)
}
