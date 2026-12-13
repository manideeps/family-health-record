package com.familyhealth.app.integration.claude

import com.familyhealth.app.integration.gemini.GeminiFailure

class ClaudeKeyVerifier(private val client: ClaudeApiClient) {
    /**
     * Validates key access with the free models-list call (limit 1), through the same client and base URL as real requests.
     * It proves Anthropic accepts the key; it cannot prove the organization has credit, which only shows on a billed call.
     */
    suspend fun verify(apiKey: CharArray) {
        client.listModels(apiKey)
    }
}

object ClaudeKeyMessages {
    private val KEY_PATTERN = Regex("sk-ant-[A-Za-z0-9_-]+")
    private val BILLING_HINTS = listOf("credit", "billing", "spend limit", "spending limit", "usage limit")

    fun looksLikeAnthropicKey(value: String): Boolean = value.trim().startsWith("sk-ant-")

    fun describe(error: Exception): String {
        val detail = sanitize(error.message.orEmpty())
        return when (error) {
            is GeminiFailure.Authentication ->
                "Anthropic rejected this API key. Create one in the Claude Console (platform.claude.com) under API keys."
            is GeminiFailure.InvalidRequest ->
                if (isBillingProblem(error)) {
                    "This Claude Console organization has no credit. " +
                        "On a Max plan, claim the monthly API credits in claude.ai Settings → Billing."
                } else {
                    "Anthropic rejected the request.${if (detail.isNotBlank()) " $detail" else ""}"
                }
            is GeminiFailure.Transient ->
                "Could not reach Anthropic. Check your connection and try again."
            is GeminiFailure.Response ->
                "Anthropic accepted the request, but the reply was not usable. ${detail.ifBlank { "Try again." }}".trim()
            else -> "Could not verify the key. Check your connection and try again."
        }
    }

    /** True for 402 and for a 400 whose text is about credit or billing (Anthropic reports an empty balance as a 400). */
    fun isBillingProblem(error: Exception): Boolean {
        if (error !is GeminiFailure.InvalidRequest) return false
        if (error.status == 402) return true
        val text = error.message.orEmpty().lowercase()
        return BILLING_HINTS.any { it in text }
    }

    /** Removes anything shaped like an Anthropic key. Use for every message that can reach the UI or a log. */
    fun redact(message: String): String = message.replace(KEY_PATTERN, "[redacted]")

    fun sanitize(message: String): String = redact(message).replace('\n', ' ').take(180)
}
