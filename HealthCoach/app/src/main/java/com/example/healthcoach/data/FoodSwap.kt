package com.example.healthcoach.data

/**
 * Replaces the product of an already logged diary entry while keeping its place: same id, date,
 * meal (unless [meal] is a valid meal), planned flag, dish link and Health Connect link.
 * Macros and grams come from the new product; negative values are clamped and values rounded to
 * the tracked one decimal place. A blank [name] keeps the old text.
 */
fun swappedFood(
    old: Food,
    name: String,
    kcal: Double,
    protein: Double,
    carbs: Double,
    fat: Double,
    fiber: Double = 0.0,
    sugar: Double = 0.0,
    sodium: Double = 0.0,
    grams: Int = old.grams,
    meal: String = old.meal,
    planned: Boolean = old.planned
): Food = old.copy(
    text = name.trim().ifBlank { old.text },
    kcal = kcal.round1().coerceAtLeast(0.0),
    protein = protein.round1().coerceAtLeast(0.0),
    carbs = carbs.round1().coerceAtLeast(0.0),
    fat = fat.round1().coerceAtLeast(0.0),
    fiber = fiber.round1().coerceAtLeast(0.0),
    sugar = sugar.round1().coerceAtLeast(0.0),
    sodium = sodium.round1().coerceAtLeast(0.0),
    grams = grams.coerceIn(0, 5000),
    meal = normalizeMeal(meal) ?: old.meal,
    planned = planned
)
