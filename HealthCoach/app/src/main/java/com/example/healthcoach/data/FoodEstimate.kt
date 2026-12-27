package com.example.healthcoach.data

/** Portion nutrition estimated by the AI for a manual food entry. */
data class FoodEstimate(
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
    val fiber: Double = 0.0, val sugar: Double = 0.0, val sodium: Double = 0.0
)
