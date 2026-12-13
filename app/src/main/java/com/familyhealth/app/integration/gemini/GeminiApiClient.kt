package com.familyhealth.app.integration.gemini

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class GeminiApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val maxAttempts: Int = 3,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val jitter: (Long) -> Long = { max -> if (max <= 0) 0 else Random.nextLong(max + 1) },
) {
    init {
        require(maxAttempts in 1..5)
    }

    suspend fun generate(
        apiKey: CharArray,
        model: String,
        requestJson: String,
        requireStructuredJson: Boolean = true,
    ): GeminiHttpResult {
        require(GeminiModelConfiguration.isStableModelId(model)) { "A stable explicit model id is required" }
        val key = apiKey.concatToString()
        try {
            var attempt = 0
            while (true) {
                attempt += 1
                val request = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .header("x-goog-api-key", key)
                    .header("Content-Type", JSON_MEDIA_TYPE.toString())
                    .post(requestJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                val response = try {
                    httpClient.newCall(request).await()
                } catch (error: IOException) {
                    if (attempt < maxAttempts) {
                        sleeper(backoffMillis(attempt))
                        continue
                    }
                    throw GeminiFailure.Transient(null, "Gemini network request failed", error)
                }

                response.use {
                    val body = it.body?.string().orEmpty()
                    if (it.isSuccessful) return parseSuccess(body, model, requireStructuredJson)
                    val message = parseErrorMessage(body) ?: "Gemini request failed with HTTP ${it.code}"
                    when {
                        GeminiRetryPolicy.shouldRetry(it.code) && attempt < maxAttempts -> {
                            sleeper(retryDelayMillis(it, attempt))
                        }
                        GeminiRetryPolicy.shouldRetry(it.code) ->
                            throw GeminiFailure.Transient(it.code, message)
                        it.code == 400 -> throw GeminiFailure.InvalidRequest(it.code, message)
                        it.code == 401 || it.code == 403 -> throw GeminiFailure.Authentication(it.code, message)
                        else -> throw GeminiFailure.InvalidRequest(it.code, message)
                    }
                }
            }
        } finally {
            apiKey.fill('\u0000')
        }
    }

    private fun parseSuccess(body: String, requestedModel: String, requireStructuredJson: Boolean): GeminiHttpResult {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw GeminiFailure.Response("Gemini returned malformed JSON") }
        val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw GeminiFailure.Response("Gemini returned no extraction candidate")
        val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray
        val visible = parts?.let(GeminiStructuredOutput::visibleText).orEmpty()
        val raw = if (requireStructuredJson) {
            if (parts == null) throw GeminiFailure.Response("Gemini candidate has no content")
            GeminiStructuredOutput.jsonPayload(visible)
                ?: throw GeminiFailure.Response("Gemini structured output was not valid JSON")
        } else {
            visible.ifBlank { "{}" }
        }

        val usage = root["usageMetadata"]?.jsonObject
        return GeminiHttpResult(
            rawJson = raw,
            requestedModel = requestedModel,
            modelVersion = root["modelVersion"]?.jsonPrimitive?.content,
            inputTokens = usage?.get("promptTokenCount")?.jsonPrimitive?.content?.toIntOrNull(),
            outputTokens = usage?.get("candidatesTokenCount")?.jsonPrimitive?.content?.toIntOrNull(),
        )
    }

    private fun parseErrorMessage(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject
            ?.get("message")?.jsonPrimitive?.content
    }.getOrNull()

    private fun retryDelayMillis(response: Response, attempt: Int): Long {
        val retryAfterSeconds = response.header("Retry-After")?.toLongOrNull()
        if (retryAfterSeconds != null) return min(retryAfterSeconds * 1_000, MAX_BACKOFF_MS)
        return backoffMillis(attempt)
    }

    private fun backoffMillis(attempt: Int): Long {
        val base = min(1_000L shl (attempt - 1), MAX_BACKOFF_MS)
        return base + jitter(base / 4)
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val MAX_BACKOFF_MS = 30_000L
    }
}

internal object GeminiRetryPolicy {
    fun shouldRetry(status: Int): Boolean = status == 429 || status in 500..599
}

data class GeminiHttpResult(
    val rawJson: String,
    val requestedModel: String,
    val modelVersion: String?,
    val inputTokens: Int?,
    val outputTokens: Int?,
)

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response)
            else response.close()
        }
    })
}
