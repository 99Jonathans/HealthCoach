package com.example.healthcoach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

object Http {
    val client: OkHttpClient = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).build()

    suspend fun json(req: Request): JsonElement = withContext(Dispatchers.IO) {
        client.newCall(req).execute().use { r ->
            val b = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}: ${b.take(300)}")
            Json.parseToJsonElement(b)
        }
    }

    suspend fun get(url: String, bearer: String): JsonElement =
        json(Request.Builder().url(url).header("Authorization", "Bearer $bearer").build())

    fun form(vararg p: Pair<String, String>): FormBody =
        FormBody.Builder().apply { p.forEach { add(it.first, it.second) } }.build()
}

fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
fun JsonElement?.dbl(): Double? = (this as? JsonPrimitive)?.doubleOrNull
fun JsonElement?.lng(): Long = (this as? JsonPrimitive)?.longOrNull ?: 0L
