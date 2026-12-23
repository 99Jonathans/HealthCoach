package com.example.healthcoach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Non-2xx answer from an HTTP API; [retryAfterSec] is the Retry-After header in seconds when present. */
class HttpError(val code: Int, val body: String, val retryAfterSec: Long? = null) : IOException("HTTP $code: ${body.take(300)}")

/** Request tag: per-call overall timeout in milliseconds (lets quick calls and long reports differ). */
data class CallTimeout(val ms: Long)

object Http {
    /** Non-streaming requests (Open Food Facts, AI labels/recipes/reports, tests): bounded overall time. */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(100, TimeUnit.SECONDS)
        .build()

    /** SSE streaming: no overall call timeout (answers may take minutes), only connect/read/write bounds. */
    val streamClient: OkHttpClient = client.newBuilder()
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val taggedClients = java.util.concurrent.ConcurrentHashMap<Long, OkHttpClient>()

    /** Client matching the request's [CallTimeout] tag (clamped read timeout), or the shared default client. */
    private fun clientFor(req: Request): OkHttpClient {
        val ms = req.tag(CallTimeout::class.java)?.ms?.takeIf { it in 5_000L..600_000L } ?: return client
        return taggedClients.getOrPut(ms) {
            client.newBuilder()
                .callTimeout(ms, TimeUnit.MILLISECONDS)
                .readTimeout(minOf(ms, 120_000L), TimeUnit.MILLISECONDS)
                .build()
        }
    }

    suspend fun json(req: Request): JsonElement = withContext(Dispatchers.IO) {
        clientFor(req).newCall(req).execute().use { r ->
            val b = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw HttpError(r.code, b, r.header("Retry-After")?.trim()?.toLongOrNull())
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
