package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.BuildConfig

/** AI connection settings entered in the app (stored in encrypted Tokens); BuildConfig values are the defaults. */
data class AiSettings(val apiKey: String, val baseUrl: String, val model: String) {
    val hasKey: Boolean get() = apiKey.isNotBlank()
    val isCustom: Boolean
        get() = apiKey != BuildConfig.AI_API_KEY || baseUrl != BuildConfig.AI_BASE_URL || model != BuildConfig.AI_MODEL
}

object AiConfig {
    /**
     * Normalizes a base URL: trims spaces, removes trailing slashes and a pasted "/chat/completions" suffix,
     * and falls back to the build default when blank.
     */
    fun normalizeBaseUrl(raw: String): String {
        var t = raw.trim()
        if (t.isEmpty()) return BuildConfig.AI_BASE_URL.trimEnd('/')
        val suffix = "/chat/completions"
        while (t.endsWith(suffix, ignoreCase = true)) t = t.dropLast(suffix.length)
        t = t.trimEnd('/')
        return t.ifBlank { BuildConfig.AI_BASE_URL.trimEnd('/') }
    }

    /** True when [raw] looks like a usable http(s) base URL. */
    fun isValidBaseUrl(raw: String): Boolean {
        val t = normalizeBaseUrl(raw)
        val http = t.startsWith("https://", ignoreCase = true) || t.startsWith("http://", ignoreCase = true)
        return http && t.length > 8 && !t.contains(" ") && !t.contains("\n")
    }

    fun read(ctx: Context): AiSettings {
        val t = Tokens(ctx)
        return AiSettings(
            apiKey = t.str("ai_key")?.takeIf { it.isNotBlank() } ?: BuildConfig.AI_API_KEY,
            baseUrl = normalizeBaseUrl(t.str("ai_base").orEmpty()),
            model = t.str("ai_model")?.takeIf { it.isNotBlank() } ?: BuildConfig.AI_MODEL
        )
    }

    /** Stores the settings; blank values fall back to the build defaults. The key is never written to backups. */
    fun save(ctx: Context, key: String, baseUrl: String, model: String) {
        val t = Tokens(ctx)
        t.put("ai_key", key.trim())
        t.put("ai_base", if (baseUrl.isBlank()) "" else normalizeBaseUrl(baseUrl))
        t.put("ai_model", model.trim())
    }

    fun reset(ctx: Context) {
        val t = Tokens(ctx)
        t.put("ai_key", "")
        t.put("ai_base", "")
        t.put("ai_model", "")
    }
}
