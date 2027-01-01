package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.BuildConfig

/** AI connection settings entered in the app (stored in encrypted Tokens); BuildConfig values are the defaults. */
data class AiSettings(val apiKey: String, val baseUrl: String, val model: String, val imageModel: String = "") {
    val hasKey: Boolean get() = apiKey.isNotBlank()
    /** Image model for the hair try-on; empty uses the provider suggestion. */
    val effectiveImageModel: String get() = imageModel.trim().ifBlank { AiConfig.defaultImageModel(baseUrl) }
    val isCustom: Boolean
        get() = apiKey != BuildConfig.AI_API_KEY || baseUrl != BuildConfig.AI_BASE_URL || model != BuildConfig.AI_MODEL ||
            imageModel.isNotBlank()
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

    /** True when [raw] looks like a usable HTTPS base URL (the app blocks cleartext HTTP). */
    fun isValidBaseUrl(raw: String): Boolean {
        val t = normalizeBaseUrl(raw)
        return t.startsWith("https://", ignoreCase = true) && t.length > 8 && !t.contains(" ") && !t.contains("\n")
    }

    /** Suggested image model for the hair try-on per provider (empty when the provider has none). */
    fun defaultImageModel(baseUrl: String): String {
        val h = baseUrl.lowercase(java.util.Locale.ROOT)
        return when {
            h.contains("api.groq.com") -> ""
            h.contains("api.openai.com") -> "gpt-image-1"
            h.contains("openrouter.ai") -> "google/gemini-2.5-flash-image"
            else -> "gemini-2.5-flash-image"
        }
    }

    fun read(ctx: Context): AiSettings {
        val t = Tokens(ctx)
        return AiSettings(
            apiKey = t.str("ai_key")?.takeIf { it.isNotBlank() } ?: BuildConfig.AI_API_KEY,
            baseUrl = normalizeBaseUrl(t.str("ai_base").orEmpty()),
            model = t.str("ai_model")?.takeIf { it.isNotBlank() } ?: BuildConfig.AI_MODEL,
            imageModel = t.str("ai_image_model").orEmpty().trim()
        )
    }

    /**
     * Stores the settings; blank values fall back to the build defaults. The key is never written to backups.
     * [imageModel] = null keeps the stored image model; an empty string resets it to the provider suggestion.
     */
    fun save(ctx: Context, key: String, baseUrl: String, model: String, imageModel: String? = null) {
        val t = Tokens(ctx)
        t.put("ai_key", key.trim())
        t.put("ai_base", if (baseUrl.isBlank()) "" else normalizeBaseUrl(baseUrl))
        t.put("ai_model", model.trim())
        if (imageModel != null) t.put("ai_image_model", imageModel.trim())
    }

    fun reset(ctx: Context) {
        val t = Tokens(ctx)
        t.put("ai_key", "")
        t.put("ai_base", "")
        t.put("ai_model", "")
        t.put("ai_image_model", "")
    }
}
