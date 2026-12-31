package com.example.healthcoach.data

import java.util.Locale
import kotlin.math.abs

/**
 * Number helpers for the decimal tracking.
 *
 * Nutrition values are stored with one decimal place (0.1 g / 0.1 kcal / 0.1 mg). Body values
 * (weight, body fat, muscle, measurements) keep up to two decimals. Storage and calculations use
 * full precision and only round to the tracked precision; the text helpers trim trailing zeros
 * ("23.5", "24") and follow the phone locale (decimal comma in German).
 */

/** Per-thread formatter cache that rebuilds when the default locale changes (in-app language switch). */
private class FmtCache {
    private var locale: Locale? = null
    private var one: java.text.DecimalFormat? = null
    private var two: java.text.DecimalFormat? = null

    private fun ensure(loc: Locale) {
        if (loc == locale && one != null && two != null) return
        locale = loc
        one = java.text.DecimalFormat("0.#", java.text.DecimalFormatSymbols.getInstance(loc))
        two = java.text.DecimalFormat("0.##", java.text.DecimalFormatSymbols.getInstance(loc))
    }

    fun one(): java.text.DecimalFormat {
        ensure(Locale.getDefault())
        return one!!
    }

    fun two(): java.text.DecimalFormat {
        ensure(Locale.getDefault())
        return two!!
    }
}

private val FMT = ThreadLocal.withInitial { FmtCache() }

/** Rounds a nutrition value to one decimal place (0.1). */
fun Double.round1(): Double = Math.round(this * 10.0) / 10.0

/** Rounds a body value (kg, %, cm) to two decimal places. */
fun Double.round2(): Double = Math.round(this * 100.0) / 100.0

/** Text of a nutrition value with up to one decimal ("23.5", "24"). */
fun Double.fmt1(): String = if (abs(this) < 0.05) "0" else FMT.get()!!.one().format(round1())

/** Text of a body value with up to two decimals ("82.45", "82.5", "82"). */
fun Double.fmt2(): String = if (abs(this) < 0.005) "0" else FMT.get()!!.two().format(round2())

/** Signed one-decimal text with typographic minus ("+1.5", "−0.5", "±0"); follows the phone locale. */
fun Double.signedFmt1(): String {
    val r = round1()
    return when {
        r > 0.0 -> "+" + fmt1()
        r < 0.0 -> "−" + (-this).fmt1()
        else -> "±0"
    }
}

/** Parses user input like "82,5", "82.5" or " 1.234,5" into a finite number, or null. */
fun parseDecimal(raw: String): Double? {
    val t = raw.trim().replace(" ", "").replace('\u00A0', ' ')
    if (t.isEmpty()) return null
    // German style "1.234,5" -> thousands dots, decimal comma; English style "1,234.5" -> thousands commas.
    val normalized = when {
        t.contains(',') && t.contains('.') -> if (t.lastIndexOf(',') > t.lastIndexOf('.')) t.replace(".", "").replace(',', '.') else t.replace(",", "")
        t.count { it == ',' } == 1 -> t.replace(',', '.')
        t.count { it == '.' } == 1 -> t
        t.contains(',') || t.contains('.') -> t.replace(".", "").replace(',', '.')
        else -> t
    }
    return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** Plain input text for a decimal field (dot separator, up to two decimals, trailing zeros trimmed). */
fun Double.input2(): String = FMT.get()!!.two().format(round2()).let { s ->
    // Input fields always store with a dot so the value can be re-parsed in every locale.
    if (s.contains(',')) s.replace(',', '.') else s
}

/** Plain input text with up to one decimal. */
fun Double.input1(): String = FMT.get()!!.one().format(round1()).let { s -> if (s.contains(',')) s.replace(',', '.') else s }

/** Compact locale-independent text for AI prompts and stored template lines ("23.5", "24"). */
fun Double.pnum(): String {
    val r = round1()
    if (abs(r) < 0.05) return "0"
    return if (abs(r - Math.round(r).toDouble()) < 0.0001) Math.round(r).toString() else String.format(Locale.US, "%.1f", r)
}

/** Non-negative one-decimal nutrition value (clamped at 0). */
fun Double.dec1(): Double = round1().coerceAtLeast(0.0)
