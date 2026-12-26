package com.example.healthcoach.ai

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate

/** Maximum file text sent to the AI in one import request (about 4,000 tokens). */
internal const val IMPORT_AI_MAX_CHARS = 16_000

private const val IMPORT_SYSTEM = """You extract past food and workout history from a file for a health app. Reply with ONLY a JSON array and nothing else ([] when nothing is found). Never invent entries that are not in the file.
Each array element is one of:
{"type":"food","date":"YYYY-MM-DD","meal":"breakfast|lunch|dinner|snack","name":"food or meal name","grams":150,"kcal":0,"protein":0,"carbs":0,"fat":0,"fiber":0,"sugar":0,"sodium":0}
{"type":"workout","date":"YYYY-MM-DD","name":"workout name","durationMin":45,"kcal":0,"description":"Exercise: 80x8, 80x8"}
Rules:
- Dates must be ISO YYYY-MM-DD. Resolve words like "yesterday" or weekday names with TODAY. Skip entries without a date and entries after TODAY.
- Food: kcal, protein, carbs, fat, fiber, sugar (grams) and sodium (mg) are totals for the eaten portion, NOT per 100 g. Convert per-100 g values to the portion when grams are known. Estimate missing portions or single nutrients realistically.
- meal: infer from the text or time when possible, otherwise "snack".
- Workout: description lists exercises with sets like "Bench Press: 80x8, 80x8"; use the numbers from the file. kcal is calories burned or 0.
- Split a day's food into separate entries per food when the file lists them separately; do not merge different foods. If only a day total is given, return one entry named after that total.
- At most 80 entries; if there are more, keep the newest dates.
- Keep names short (max 80 characters). Numeric fields contain numbers only; unknown numbers are 0."""

/**
 * Reads past food and workout entries out of an unknown file (free-form notes, PDF/DOCX text, other
 * exports). Returns the raw model answer; [com.example.healthcoach.data.HistoryImport.parseAiAnswer]
 * turns it into validated entries.
 */
suspend fun Coach.extractHistory(fileName: String, text: String, today: LocalDate = LocalDate.now()): String {
    check(cfg().apiKey.isNotBlank()) { "AI_API_KEY is not set" }
    val src = text.trim().take(IMPORT_AI_MAX_CHARS)
    val payload = buildJsonObject {
        put("model", cfg().model)
        put("temperature", 0.1)
        put("max_tokens", 4000)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", IMPORT_SYSTEM) })
            add(buildJsonObject {
                put("role", "user")
                put("content", "TODAY: $today (${today.dayOfWeek.name.lowercase()}). FILE: ${fileName.take(80)}\nCONTENT:\n$src")
            })
        })
    }
    return completion(payload, Coach.TIMEOUT_CHAT_MS)
}
