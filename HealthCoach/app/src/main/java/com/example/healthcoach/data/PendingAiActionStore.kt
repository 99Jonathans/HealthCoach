package com.example.healthcoach.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A destructive or stopping action the AI proposed. It is applied only after the user confirms it. */
data class PendingAiAction(val tag: String, val summary: String)

/**
 * Durable queue for AI actions that delete or stop existing data. The queue lives in the encrypted token
 * store and is cleared on confirm, dismiss, restore and wipe. Nothing is deleted before the user confirms.
 */
object PendingAiActionStore {
    const val KEY = "pending_ai_actions"
    const val MAX = 20

    fun load(tokens: Tokens): List<PendingAiAction> = runCatching {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        Json.parseToJsonElement(raw).jsonArray.mapNotNull { e ->
            runCatching {
                val o = e.jsonObject
                val tag = o["tag"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val summary = o["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (tag.isBlank()) null else PendingAiAction(tag, summary)
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun save(tokens: Tokens, items: List<PendingAiAction>) {
        if (items.isEmpty()) {
            clear(tokens)
            return
        }
        tokens.put(KEY, buildJsonArray { items.takeLast(MAX).forEach { add(actionJson(it)) } }.toString())
    }

    fun append(tokens: Tokens, items: List<PendingAiAction>) {
        if (items.isNotEmpty()) save(tokens, load(tokens) + items)
    }

    fun clear(tokens: Tokens) {
        tokens.put(KEY, "[]")
    }

    private fun actionJson(a: PendingAiAction): JsonObject = buildJsonObject {
        put("tag", a.tag); put("summary", a.summary)
    }
}
