package com.example.healthcoach.data

/** Portion nutrition estimated by the AI for a manual food entry. */
data class FoodEstimate(
    val kcal: Int, val protein: Int, val carbs: Int, val fat: Int,
    val fiber: Int = 0, val sugar: Int = 0, val sodium: Int = 0
)
