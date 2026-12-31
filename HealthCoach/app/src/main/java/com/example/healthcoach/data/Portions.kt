package com.example.healthcoach.data

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Case-insensitive key for matching a food or product name across entries, portions and memories. */
fun foodKey(name: String): String = name.trim().lowercase(Locale.ROOT)

/** Reads the last used grams for [key] from the small JSON map stored in Tokens ("last_grams"). */
fun lastGramsGet(json: String?, key: String): Int? =
    runCatching { Json.parseToJsonElement(json ?: "{}").jsonObject[key]?.jsonPrimitive?.intOrNull }
        .getOrNull()?.takeIf { it in 1..5000 }

/** Stores [grams] for [key] in the JSON map and returns the new JSON string. */
fun lastGramsPut(json: String?, key: String, grams: Int): String {
    val map = runCatching { Json.parseToJsonElement(json ?: "{}").jsonObject.toMutableMap() }
        .getOrDefault(mutableMapOf())
    map[key] = JsonPrimitive(grams.coerceIn(1, 5000))
    return JsonObject(map).toString()
}
