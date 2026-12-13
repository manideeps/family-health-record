package com.familyhealth.app.integration.gemini

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GeminiKeyVerifier(private val client: GeminiApiClient) {
    /** Validates key access with a tiny call. It cannot prove that billing is enabled. */
    suspend fun verify(apiKey: CharArray, model: String = GeminiModelConfiguration.DEFAULT_PRINTED_MODEL) {
        val request = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", "Reply with the word ok.") })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0)
                put("maxOutputTokens", 64)
            })
        }
        client.generate(apiKey, model, request.toString(), requireStructuredJson = false)
    }
}

object GeminiKeyMessages {
    fun looksLikeDeveloperApiKey(value: String): Boolean = value.trim().startsWith("AIza")

    fun describe(error: Exception, model: String, pastedKey: String = ""): String {
        val detail = sanitize(error.message.orEmpty())
        return when (error) {
            is GeminiFailure.Authentication -> {
                val prefix = if (pastedKey.isNotBlank() && !looksLikeDeveloperApiKey(pastedKey)) {
                    "This key is not a Google AI Studio Gemini Developer API key. Agent Platform and Vertex keys are rejected here."
                } else {
                    "Google rejected this Gemini Developer API key. Enable Generative Language API in AI Studio and check key restrictions."
                }
                listOf(prefix, detail.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" ")
            }
            is GeminiFailure.InvalidRequest ->
                "Google rejected the request for $model.${if (detail.isNotBlank()) " $detail" else ""}"
            is GeminiFailure.Response ->
                "Google accepted this key, but the model reply was not usable JSON. Try Verify and save again."
            else -> error.message?.takeIf { it.isNotBlank() } ?: "Could not verify the key. Check your connection and model names."
        }
    }

    fun sanitize(message: String): String =
        message.replace(Regex("AIza[\\w-]{8,}"), "[redacted]").replace('\n', ' ').take(180)
}

