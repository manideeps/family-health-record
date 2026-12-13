package com.familyhealth.app.integration.gemini

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiKeyMessagesTest {
    @Test fun developerApiKeysStartWithAizaPrefix() {
        assertTrue(GeminiKeyMessages.looksLikeDeveloperApiKey("AIzaSyDummyNotARealKey"))
        assertFalse(GeminiKeyMessages.looksLikeDeveloperApiKey("AQ.agent-platform-key"))
    }

    @Test fun authenticationExplainsAgentPlatformKeysWithoutRepeatingSecrets() {
        val message = GeminiKeyMessages.describe(
            GeminiFailure.Authentication(403, "API key not valid. AIzaSyDummyNotARealKey"),
            "gemini-3.5-flash-lite",
            "AQ.not-a-studio-key",
        )
        assertTrue(message.contains("Agent Platform"))
        assertFalse(message.contains("AIzaSyDummyNotARealKey"))
        assertTrue(message.contains("[redacted]"))
    }

    @Test fun invalidRequestIncludesModelId() {
        val message = GeminiKeyMessages.describe(
            GeminiFailure.InvalidRequest(400, "model not found"),
            "gemini-3.5-flash-lite",
        )
        assertTrue(message.contains("gemini-3.5-flash-lite"))
        assertTrue(message.contains("model not found"))
    }

    @Test fun responseExplainsAcceptedKeyWithoutUsableJson() {
        val message = GeminiKeyMessages.describe(
            GeminiFailure.Response("Gemini structured output was not valid JSON"),
            "gemini-3.5-flash-lite",
        )
        assertTrue(message.contains("accepted this key"))
        assertFalse(message.contains("AIza"))
    }
}
