package com.example.healthcoach.data

import kotlin.math.round
import kotlin.math.roundToInt

/** Nutrition values per 100 g (drinks: per 100 ml). */
data class Per100Estimate(
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
    val fiber: Double = 0.0, val sugar: Double = 0.0, val sodium: Double = 0.0
)

/** Result of the fast AI nutrition review for one confirmation item. */
data class NutritionReview(
    val ok: Boolean,
    /** Short issue note in the user's language (empty when ok). */
    val issue: String = "",
    /** Corrected per-100 g values; null when the review has no usable values. */
    val fix: Per100Estimate? = null
)

/**
 * Deterministic checks and repairs for nutrition estimates from the AI.
 * Models often return calories that do not match their own macros, or macros that add up to more than
 * 100 g per 100 g. These helpers clamp impossible values and recompute the energy from protein, carbs and
 * fat (Atwater factors 4 / 4 / 9 kcal per gram) when the stated energy is missing, clearly too low or
 * physically impossible. Values from real products, labels and the user's history are never changed here.
 */
object NutritionEstimate {
    /** Energy from macros in kcal per 100 g (Atwater: protein 4, carbs 4, fat 9 kcal/g). */
    fun atwaterKcal(protein: Double, carbs: Double, fat: Double): Double =
        4.0 * protein + 4.0 * carbs + 9.0 * fat

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0

    /** Validates and repairs per-100 g values. Returns null when nothing usable is present. */
    fun sanitizePer100(
        kcal: Double, protein: Double, carbs: Double, fat: Double,
        fiber: Double = 0.0, sugar: Double = 0.0, sodium: Double = 0.0
    ): Per100Estimate? {
        if (!kcal.isFinite() || !protein.isFinite() || !carbs.isFinite() || !fat.isFinite()) return null
        var p = protein.coerceIn(0.0, 100.0)
        var c = carbs.coerceIn(0.0, 100.0)
        var f = fat.coerceIn(0.0, 100.0)
        var k = kcal.coerceIn(0.0, 900.0)
        val fib = if (fiber.isFinite()) fiber.coerceIn(0.0, 100.0) else 0.0
        val sug = if (sugar.isFinite()) sugar.coerceIn(0.0, 100.0) else 0.0
        val sod = if (sodium.isFinite()) sodium.coerceIn(0.0, 30000.0) else 0.0
        // Protein + carbs + fat cannot weigh more than 100 g per 100 g: scale them down proportionally.
        val mass = p + c + f
        if (mass > 100.0) {
            val s = 100.0 / mass
            p *= s
            c *= s
            f *= s
        }
        if (k <= 0.0 && p + c + f <= 0.0) return null
        val macroKcal = atwaterKcal(p, c, f)
        if (macroKcal > 0.0) {
            val macroMass = p + c + f
            // Missing or under-reported energy: recompute from macros. Clearly impossible high energy on solid
            // food is corrected too, but drinks with alcohol (few macros, high energy) keep the stated energy.
            val tooHigh = k > macroKcal * 2.2 && macroMass >= 5.0
            if (k <= 0.0 || k < macroKcal * 0.75 || tooHigh) k = macroKcal
        }
        return Per100Estimate(round1(k), round1(p), round1(c), round1(f), round1(fib), round1(sug.coerceAtMost(c)), round1(sod))
    }

    /** Converts portion estimates (e.g. from an AI tag) to per-100 g and repairs them. */
    fun fromPortion(
        grams: Int, kcal: Double, protein: Double, carbs: Double, fat: Double,
        fiber: Double = 0.0, sugar: Double = 0.0, sodium: Double = 0.0
    ): Per100Estimate? {
        if (kcal <= 0.0 && protein <= 0.0 && carbs <= 0.0 && fat <= 0.0) return null
        val g = (grams.takeIf { it > 0 } ?: 100).toDouble()
        val k = 100.0 / g
        return sanitizePer100(
            kcal * k, protein * k, carbs * k, fat * k,
            fiber * k, sugar * k, sodium * k
        )
    }

    /**
     * Merges per-100 g values [primary] with a fallback: a macro field that is 0 in the primary source is
     * filled from the fallback (partial answers), then the result is checked again.
     */
    fun combine(primary: Per100Estimate?, fallback: Per100Estimate?): Per100Estimate? {
        if (primary == null) return fallback?.let {
            sanitizePer100(it.kcal, it.protein, it.carbs, it.fat, it.fiber, it.sugar, it.sodium)
        }
        if (fallback == null) return sanitizePer100(
            primary.kcal, primary.protein, primary.carbs, primary.fat, primary.fiber, primary.sugar, primary.sodium
        )
        val p = if (primary.protein == 0.0 && fallback.protein > 0.0) fallback.protein else primary.protein
        val c = if (primary.carbs == 0.0 && fallback.carbs > 0.0) fallback.carbs else primary.carbs
        val f = if (primary.fat == 0.0 && fallback.fat > 0.0) fallback.fat else primary.fat
        val fib = if (primary.fiber == 0.0 && fallback.fiber > 0.0) fallback.fiber else primary.fiber
        val sug = if (primary.sugar == 0.0 && fallback.sugar > 0.0) fallback.sugar else primary.sugar
        val sod = if (primary.sodium == 0.0 && fallback.sodium > 0.0) fallback.sodium else primary.sodium
        return sanitizePer100(primary.kcal, p, c, f, fib, sug, sod)
    }

    /** Kcal for [grams] from per-100 g energy (one decimal, never negative). */
    fun portionKcal(kcal100: Double, grams: Int): Double = (kcal100 * grams / 100.0).round1().coerceAtLeast(0.0)

    /** Repairs per-serving recipe values: the calorie value must match the macros when they are present. */
    fun fixKcal(kcal: Double, protein: Double, carbs: Double, fat: Double): Double {
        val k = kcal.coerceAtLeast(0.0)
        val p = protein.coerceAtLeast(0.0)
        val c = carbs.coerceAtLeast(0.0)
        val f = fat.coerceAtLeast(0.0)
        if (p + c + f <= 0.0) return k
        val calc = atwaterKcal(p, c, f)
        val mass = p + c + f
        val tooHigh = k > calc * 2.2 && mass >= 5.0
        return if (k <= 0.0 || k < calc * 0.75 || tooHigh) round1(calc) else k
    }
}
