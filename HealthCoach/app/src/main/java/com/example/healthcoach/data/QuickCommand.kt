package com.example.healthcoach.data

import java.time.LocalDate
import java.util.Locale

/**
 * Result of parsing a one-line quick command from the chat/quick command field.
 * [route]: "water" (log [amount] ml), "weight" (log [kgValue] kg), "weekly_report" / "monthly_report"
 * (generate and store the report), "undo" (undo the last AI action), "fast_start" / "fast_end"
 * (intermittent fasting), "shortcut" (log the saved [shortcutId]), "local_query" (answer offline from
 * local data), "coach" (send [prompt] to the AI), or "empty" when nothing usable was typed.
 */
data class ParsedQuickCommand(
    val route: String, val prompt: String = "", val amount: Int = 0, val kgValue: Double = 0.0,
    val date: String? = null, val shortcutId: Long = 0L, val shortcutName: String = ""
)

/**
 * Lightweight local router for common one-line commands (no AI call, works offline):
 * "250 ml water" / "water 250" / "+500ml", "weight 82.5" / "82.5 kg", "plan tomorrow",
 * "weekly review" / "monthly report" (reports), "undo", "fast start" / "fast end",
 * saved food shortcuts ("my shake"), offline data questions ("when did I last eat pizza?",
 * "how is my bench press trending?"), "bench 80x8" and free text (-> coach).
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
    // Only these exact short commands are turned into a fixed planning prompt (no greedy prefix match).
    private val planDayCommands = setOf(
        "plan", "plan day", "plan my day", "plan today", "plane", "plane meinen tag", "plane heute", "plan meinen tag", "plane tag"
    )
    private val planTomorrowCommands = setOf(
        "plan tomorrow", "plan for tomorrow", "plan my day tomorrow", "plane morgen", "plan morgen", "plane fuer morgen", "plane für morgen"
    )

    // Offline questions about the user's own data; LocalQuery answers them without a network call.
    private val localQuestions = listOf(
        Regex("""^(when did i last\s+(eat|drink|have|log|track)\b.*|wann habe ich zuletzt\b.*)""", RegexOption.IGNORE_CASE),
        Regex("""^(how is my\s+.+\s+trending\b.*|wie entwickelt sich\b.*)""", RegexOption.IGNORE_CASE),
        Regex("""^((how much|what is my)\s+)?(water today|wasser heute)\b.*""", RegexOption.IGNORE_CASE),
        Regex("""^((how many|what)\s+)?(workouts?\s+(this|the)\s+week|training\s+diese\s+woche)\b.*""", RegexOption.IGNORE_CASE),
        Regex("""^(what did i eat yesterday\b.*|was habe ich gestern gegessen\b.*)""", RegexOption.IGNORE_CASE)
    )

    fun parse(
        input: String, today: LocalDate = LocalDate.now(), shortcuts: List<FoodShortcut> = emptyList()
    ): ParsedQuickCommand {
        val raw = input.trim()
        if (raw.isEmpty()) return ParsedQuickCommand("empty")
        // Short commands ignore case, repeated spaces and trailing punctuation ("Weekly review!").
        val low = raw.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trimEnd('?', '!', '.').trim()

        // Local actions that need no AI call: reports, undo, fasting.
        if (low in weeklyReports) return ParsedQuickCommand("weekly_report")
        if (low in monthlyReports) return ParsedQuickCommand("monthly_report")
        if (low in undos) return ParsedQuickCommand("undo")
        if (low in fastStarts) return ParsedQuickCommand("fast_start")
        if (low in fastEnds) return ParsedQuickCommand("fast_end")

        // Personal saved foods take priority over the AI, e.g. "my shake".
        FoodShortcuts.find(shortcuts, raw)?.let { s ->
            return ParsedQuickCommand("shortcut", shortcutId = s.id, shortcutName = s.name)
        }

        // Offline answers from local data (last food, exercise trend, water, workouts, yesterday).
        if (localQuestions.any { it.matches(low) }) return ParsedQuickCommand("local_query", raw)

        // Only exact short commands are rewritten; sentences like "Plan my week" or "Plan a high-protein
        // dinner" stay with the coach as written so their real intent is answered instead of a fixed prompt.
        if (low in planTomorrowCommands) {
            return ParsedQuickCommand("coach", "Plan my meals and workout for tomorrow (${today.plusDays(1)}).")
        }
        if (low in planDayCommands) {
            return ParsedQuickCommand("coach", "Plan my day: meals for my remaining macros, water and today's workout.")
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
            // A bare integer 100..5000 is treated as water (common quick entry: "250"). Smaller bare
            // numbers like "82" are ambiguous (82 ml or 82 kg?), so they go to the coach as typed.
            if (ml != null && !isExplicitWater && raw.length <= 4 && !raw.contains('.') && !raw.contains(',') && ml in 100..5000) {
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
