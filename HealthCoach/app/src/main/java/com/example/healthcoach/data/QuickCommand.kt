package com.example.healthcoach.data

import java.time.LocalDate

/**
 * Result of parsing a one-line quick command from the chat/quick command field.
 * [route]: "water" (log [amount] ml), "weight" (log [kgValue] kg), "weekly_report" / "monthly_report"
 * (generate and store the report), "undo" (undo the last AI action), "fast_start" / "fast_end"
 * (intermittent fasting), "coach" (send [prompt] to the AI), or "empty" when nothing usable was typed.
 */
data class ParsedQuickCommand(
    val route: String, val prompt: String = "", val amount: Int = 0, val kgValue: Double = 0.0,
    val date: String? = null
)

/**
 * Lightweight local router for common one-line commands (no AI call, works offline):
 * "250 ml water" / "water 250" / "+500ml", "weight 82.5" / "82.5 kg", "plan tomorrow",
 * "weekly review" / "monthly report" (reports), "undo", "fast start" / "fast end",
 * "bench 80x8" and free text (-> coach).
 */
object QuickCommand {
    private val waterMl = Regex("""^\+?\s*(\d{1,4})\s*(ml|milliliter|millilitres?)?\s*(water|wasser)?$""", RegexOption.IGNORE_CASE)
    private val waterCmd = Regex("""^(water|wasser)\s*\+?\s*(\d{1,4})\s*(ml)?$""", RegexOption.IGNORE_CASE)
    private val weightKg = Regex("""^(\d{2,3}(?:[.,]\d{1,2})?)\s*(kg)?$""")
    private val weightCmd = Regex("""^(weight|gewicht)\s*[:=]?\s*(\d{2,3}(?:[.,]\d{1,2})?)\s*(kg)?$""", RegexOption.IGNORE_CASE)

    private val weeklyReports = setOf(
        "weekly review", "weekly report", "wochenrückblick", "wochenrueckblick", "wochenbericht", "wochenreport"
    )
    private val monthlyReports = setOf(
        "monthly review", "monthly report", "monatsrückblick", "monatsrueckblick", "monatsbericht", "monatsreport"
    )
    private val undos = setOf("undo", "undo last", "rückgängig", "rueckgaengig")
    private val fastStarts = setOf(
        "fast start", "start fast", "start fasting", "fasten start", "fasten starten", "fasten beginnen"
    )
    private val fastEnds = setOf(
        "fast end", "end fast", "end fasting", "fasten ende", "fasten beenden", "fasten enden"
    )

    fun parse(input: String, today: LocalDate = LocalDate.now()): ParsedQuickCommand {
        val raw = input.trim()
        if (raw.isEmpty()) return ParsedQuickCommand("empty")
        // Short commands ignore case, repeated spaces and trailing punctuation ("Weekly review!").
        val low = raw.lowercase().replace(Regex("\\s+"), " ").trimEnd('?', '!', '.').trim()

        // Local actions that need no AI call: reports, undo, fasting.
        if (low in weeklyReports) return ParsedQuickCommand("weekly_report")
        if (low in monthlyReports) return ParsedQuickCommand("monthly_report")
        if (low in undos) return ParsedQuickCommand("undo")
        if (low in fastStarts) return ParsedQuickCommand("fast_start")
        if (low in fastEnds) return ParsedQuickCommand("fast_end")

        // "plan tomorrow" / "plan my day" -> explicit coach intent.
        if (Regex("""^(plan|plane)\b.*""").matches(low)) {
            val prompt = if (low.contains("tomorrow") || low.contains("morgen")) "Plan my meals and workout for tomorrow (${today.plusDays(1)})."
            else "Plan my day: meals for my remaining macros, water and today's workout."
            return ParsedQuickCommand("coach", prompt)
        }
        // "bench 80x8" or "squat 100x5, 100x5" -> coach log parser.
        if (Regex("""^[a-zäöüßA-ZÄÖÜ][\w äöüß\-]{2,}\s+\d{1,3}\s*[x×]\s*\d{1,2}.*""").containsMatchIn(raw)) {
            return ParsedQuickCommand("coach", raw)
        }
        weightCmd.matchEntire(raw)?.let { m ->
            val kg = m.groupValues[2].replace(',', '.').toDoubleOrNull()
            if (kg != null && kg in 20.0..400.0) return ParsedQuickCommand("weight", kgValue = kg)
        }
        waterCmd.matchEntire(raw)?.let { m ->
            val ml = m.groupValues[2].toIntOrNull()
            if (ml != null && ml in 10..5000) return ParsedQuickCommand("water", amount = ml)
        }
        // Plain number: 3 digits or "250 ml" -> water, decimal like "82.5" or "82,5 kg" -> weight.
        waterMl.matchEntire(low)?.let { m ->
            val isExplicitWater = m.groupValues[2].isNotBlank() || m.groupValues[3].isNotBlank()
            val ml = m.groupValues[1].toIntOrNull()
            if (ml != null && isExplicitWater && ml in 10..5000) return ParsedQuickCommand("water", amount = ml)
            // A bare integer 50..5000 is treated as water (common quick entry: "250").
            if (ml != null && !isExplicitWater && raw.length <= 4 && !raw.contains('.') && !raw.contains(',') && ml in 50..5000) {
                return ParsedQuickCommand("water", amount = ml)
            }
        }
        weightKg.matchEntire(raw)?.let { m ->
            val hasDecimal = m.groupValues[1].contains('.') || m.groupValues[1].contains(',') || m.groupValues[2].isNotBlank()
            val kg = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (hasDecimal && kg != null && kg in 20.0..400.0) return ParsedQuickCommand("weight", kgValue = kg)
        }
        return ParsedQuickCommand("coach", raw)
    }
}
