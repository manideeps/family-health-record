package com.familyhealth.app.integration.claude

import com.familyhealth.app.integration.gemini.GeminiFailure
import com.familyhealth.app.integration.gemini.GeminiImage
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** How hard Claude should think. Sent as `output_config.effort`; models default to adaptive thinking. */
enum class Effort { LOW, MEDIUM, HIGH }

data class ClaudeHttpResult(
    val text: String,
    val requestedModel: String,
    /** The model that actually answered. Differs from [requestedModel] when a server-side fallback was used. */
    val servedModel: String?,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val stopReason: String?,
)

object ClaudeModels {
    const val DEFAULT_PRINTED = "claude-haiku-5-5"
    const val DEFAULT_HANDWRITTEN = "claude-sonnet-5-5"

    /** The strongest allowed model, used by "Read again with stronger model". */
    const val STRONG = "claude-opus-5-5"

    // Haiku, Sonnet and Opus only. Fable and Mythos have different data-retention terms and are deliberately excluded.
    private val ALLOWED = Regex("claude-(haiku|sonnet|opus)-[0-9a-z-]{1,40}")
    private val FALLBACK_CAPABLE = Regex("claude-(sonnet|opus)-[0-9a-z-]{1,40}")

    fun isAllowedModelId(id: String): Boolean = ALLOWED.matches(id)

    /** Server-side fallbacks are sent for Sonnet and Opus only. */
    fun usesFallbacks(id: String): Boolean = FALLBACK_CAPABLE.matches(id)
}

/**
 * Calls the Claude Messages API over plain HTTP (OkHttp + kotlinx.serialization; the official SDK was dropped for its APK size).
 *
 * Structured outputs are deliberately not used (the extraction schemas exceed Claude's limits); the caller asks for JSON in the
 * prompt and parses the text. Failures are mapped onto [GeminiFailure] so the existing extraction pipeline can treat both providers alike:
 * 401/403 -> Authentication; other 4xx (including a 400 that is really a credit or spend-limit error) -> InvalidRequest, never retried;
 * 408/409/429/5xx/529 and network errors -> Transient, after up to [maxAttempts] attempts.
 */
open class ClaudeApiClient(
    private val baseUrl: String = "https://api.anthropic.com",
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val maxAttempts: Int = 3,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val jitter: (Long) -> Long = { max -> if (max <= 0) 0 else Random.nextLong(max + 1) },
) {
    private val json = Json { ignoreUnknownKeys = true }

    init {
        require(maxAttempts in 1..5)
    }

    // Open only so that engine tests can substitute a fake; the behaviour is unchanged.
    open suspend fun generate(
        apiKey: CharArray,
        model: String,
        prompt: String,
        images: List<GeminiImage>,
        effort: Effort,
        maxTokens: Long = 32_000,
        useFallbacks: Boolean,
    ): ClaudeHttpResult {
        try {
            require(ClaudeModels.isAllowedModelId(model)) { "A supported Claude model id is required" }
            val bodyJson = withContext(Dispatchers.Default) {
                buildBody(model, prompt, images, effort, maxTokens, useFallbacks)
            }
            val reply = send(apiKey) { key ->
                val builder = baseRequest("/v1/messages", key)
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                // Server-side fallback is a beta: a header plus a top-level `fallbacks` field.
                if (useFallbacks) builder.header("anthropic-beta", FALLBACK_BETA)
                builder.build()
            }
            return parseMessage(reply, model)
        } finally {
            apiKey.fill('\u0000')
        }
    }

    /** Free models-list call (limit 1). It proves the key is accepted; it cannot prove the organization has credit. */
    suspend fun listModels(apiKey: CharArray): Int {
        try {
            val reply = send(apiKey) { key -> baseRequest("/v1/models?limit=1", key).get().build() }
            val root = parseObject(reply) ?: throw GeminiFailure.Response(UNREADABLE_REPLY)
            return (root["data"] as? JsonArray)?.size ?: throw GeminiFailure.Response(UNREADABLE_REPLY)
        } finally {
            apiKey.fill('\u0000')
        }
    }

    private fun baseRequest(path: String, key: String): Request.Builder = try {
        Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header("x-api-key", key)
            .header("anthropic-version", ANTHROPIC_VERSION)
            .header("content-type", "application/json")
    } catch (error: IllegalArgumentException) {
        // OkHttp's own message would quote the offending header value, which is the key.
        throw GeminiFailure.Configuration("The Claude API key contains characters that cannot be sent")
    }

    /** Runs the request with retries and returns the body of the first successful reply. */
    private suspend fun send(apiKey: CharArray, buildRequest: (String) -> Request): String {
        val key = apiKey.concatToString()
        var attempt = 0
        while (true) {
            attempt += 1
            val request = buildRequest(key)
            val response = try {
                httpClient.newCall(request).await()
            } catch (error: IOException) {
                if (attempt < maxAttempts) {
                    sleeper(backoffMillis(attempt))
                    continue
                }
                throw GeminiFailure.Transient(null, "Claude network request failed", error)
            }
            response.use {
                val body = withContext(Dispatchers.IO) {
                    try {
                        it.body?.string().orEmpty()
                    } catch (error: IOException) {
                        null
                    }
                }
                if (body == null) {
                    // The connection dropped while the reply was being read.
                    if (attempt >= maxAttempts) throw GeminiFailure.Transient(null, "Claude network request failed")
                    sleeper(backoffMillis(attempt))
                } else if (it.isSuccessful) {
                    return body
                } else {
                    val status = it.code
                    val message = ClaudeKeyMessages.redact(parseErrorMessage(body) ?: "Claude request failed with HTTP $status")
                    when {
                        status == 401 || status == 403 -> throw GeminiFailure.Authentication(status, message)
                        isRetryable(status) && attempt < maxAttempts -> sleeper(retryDelayMillis(it, attempt))
                        isRetryable(status) -> throw GeminiFailure.Transient(status, message)
                        // 400 can be a credit or spend-limit error, so no other 4xx is retried.
                        else -> throw GeminiFailure.InvalidRequest(status, message)
                    }
                }
            }
        }
    }

    private fun isRetryable(status: Int): Boolean =
        status == 408 || status == 409 || status == 429 || status in 500..599

    private fun buildBody(
        model: String,
        prompt: String,
        images: List<GeminiImage>,
        effort: Effort,
        maxTokens: Long,
        useFallbacks: Boolean,
    ): String {
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            putJsonArray("messages") {
                add(
                    buildJsonObject {
                        put("role", "user")
                        put(
                            "content",
                            buildJsonArray {
                                add(buildJsonObject { put("type", "text"); put("text", prompt) })
                                images.forEach { add(imageBlock(it)) }
                            },
                        )
                    },
                )
            }
            putJsonObject("output_config") { put("effort", effort.wireName()) }
            if (useFallbacks) put("fallbacks", "default")
        }
        return json.encodeToString(JsonObject.serializer(), body)
    }

    private fun imageBlock(image: GeminiImage): JsonObject {
        val mediaType = when (image.mimeType.lowercase()) {
            "image/jpeg", "image/jpg" -> "image/jpeg"
            "image/png" -> "image/png"
            else -> throw GeminiFailure.Configuration("Claude can read JPEG and PNG images only")
        }
        return buildJsonObject {
            put("type", "image")
            putJsonObject("source") {
                put("type", "base64")
                put("media_type", mediaType)
                put("data", Base64.getEncoder().encodeToString(image.bytes))
            }
        }
    }

    private fun Effort.wireName(): String = when (this) {
        Effort.LOW -> "low"
        Effort.MEDIUM -> "medium"
        Effort.HIGH -> "high"
    }

    private fun parseMessage(body: String, requestedModel: String): ClaudeHttpResult {
        val root = parseObject(body) ?: throw GeminiFailure.Response(UNREADABLE_REPLY)
        val stopReason = root.string("stop_reason")
        when (stopReason) {
            "refusal" -> throw GeminiFailure.Response("Claude declined to read this document")
            "max_tokens" -> throw GeminiFailure.Response("Claude's reply was cut off")
        }
        // Thinking (and any other) blocks are ignored; only text blocks carry the reply.
        val text = (root["content"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it.string("type") == "text" }
            .joinToString("") { it.string("text").orEmpty() }
        if (text.isBlank()) throw GeminiFailure.Response("Claude returned no text")
        val usage = root["usage"] as? JsonObject
        return ClaudeHttpResult(
            text = text,
            requestedModel = requestedModel,
            servedModel = root.string("model"),
            inputTokens = (usage?.get("input_tokens") as? JsonPrimitive)?.intOrNull,
            outputTokens = (usage?.get("output_tokens") as? JsonPrimitive)?.intOrNull,
            stopReason = stopReason,
        )
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** Reads `error.message` from the API's JSON error body; never falls back to the raw body. */
    private fun parseErrorMessage(body: String): String? =
        (parseObject(body)?.get("error") as? JsonObject)?.string("message")?.takeIf { it.isNotBlank() }

    private fun retryDelayMillis(response: Response, attempt: Int): Long {
        val retryAfterSeconds = response.header("retry-after")?.trim()?.toLongOrNull()
        if (retryAfterSeconds != null && retryAfterSeconds >= 0) return min(retryAfterSeconds * 1_000, MAX_BACKOFF_MS)
        return backoffMillis(attempt)
    }

    private fun backoffMillis(attempt: Int): Long {
        val base = min(1_000L shl (attempt - 1), MAX_BACKOFF_MS)
        return base + jitter(base / 4)
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
        const val ANTHROPIC_VERSION = "2026-10-21"
        const val FALLBACK_BETA = "server-side-fallback-2026-07-01"
        const val MAX_BACKOFF_MS = 30_000L
        const val UNREADABLE_REPLY = "Claude returned a reply this app could not read"

        // Sonnet with high effort can think for minutes before the first byte, so the read and call limits are generous.
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(5, TimeUnit.MINUTES)
            .callTimeout(6, TimeUnit.MINUTES)
            .build()
    }
}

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
