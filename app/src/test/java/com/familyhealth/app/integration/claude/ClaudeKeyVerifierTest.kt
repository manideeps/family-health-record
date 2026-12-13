package com.familyhealth.app.integration.claude

import com.familyhealth.app.integration.gemini.GeminiFailure
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ClaudeKeyVerifierTest {
    private lateinit var server: MockWebServer
    private lateinit var verifier: ClaudeKeyVerifier

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        verifier = ClaudeKeyVerifier(ClaudeApiClient(baseUrl = server.url("/").toString().trimEnd('/'), maxAttempts = 1))
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun key() = "sk-ant-api03-TestKeyNotReal_123".toCharArray()

    private fun enqueue(code: Int, body: String) {
        server.enqueue(MockResponse().setResponseCode(code).setHeader("content-type", "application/json").setBody(body))
    }

    @Test fun verifyCallsTheFreeModelsListWithLimitOne() {
        enqueue(
            200,
            """{"data":[{"type":"model","id":"claude-haiku-5-5","display_name":"Haiku","created_at":"2026-01-01T00:00:00Z"}],
               |"has_more":false,"first_id":"claude-haiku-5-5","last_id":"claude-haiku-5-5"}""".trimMargin(),
        )
        val apiKey = key()
        runBlocking { verifier.verify(apiKey) }
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/v1/models", request.requestUrl?.encodedPath)
        assertEquals("1", request.requestUrl?.queryParameter("limit"))
        assertEquals("sk-ant-api03-TestKeyNotReal_123", request.getHeader("x-api-key"))
        assertNull(request.getHeader("Authorization"))
        assertEquals("2026-10-21", request.getHeader("anthropic-version"))
        assertNull(request.getHeader("anthropic-beta"))
        assertTrue(apiKey.all { it == '\u0000' })
    }

    @Test fun rejectedKeyMapsToAuthentication() {
        enqueue(401, """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""")
        try {
            runBlocking { verifier.verify(key()) }
            fail("Expected Authentication")
        } catch (error: GeminiFailure.Authentication) {
            assertEquals(401, error.status)
        }
    }

    @Test fun overloadedServiceMapsToTransient() {
        enqueue(529, """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""")
        try {
            runBlocking { verifier.verify(key()) }
            fail("Expected Transient")
        } catch (error: GeminiFailure.Transient) {
            assertEquals(529, error.status)
        }
    }
}

class ClaudeModelsTest {
    @Test fun defaultsAreAllowedAndFallbackRouting() {
        assertEquals("claude-haiku-5-5", ClaudeModels.DEFAULT_PRINTED)
        assertEquals("claude-sonnet-5-5", ClaudeModels.DEFAULT_HANDWRITTEN)
        assertTrue(ClaudeModels.isAllowedModelId(ClaudeModels.DEFAULT_PRINTED))
        assertTrue(ClaudeModels.isAllowedModelId(ClaudeModels.DEFAULT_HANDWRITTEN))
        assertFalse(ClaudeModels.usesFallbacks(ClaudeModels.DEFAULT_PRINTED))
        assertTrue(ClaudeModels.usesFallbacks(ClaudeModels.DEFAULT_HANDWRITTEN))
        assertTrue(ClaudeModels.usesFallbacks("claude-opus-5-1"))
    }

    @Test fun onlyHaikuSonnetAndOpusIdsAreAllowed() {
        listOf("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-4-1", "claude-sonnet-4-5-20250929", "claude-haiku-5-5-20261001")
            .forEach { assertTrue(it, ClaudeModels.isAllowedModelId(it)) }
        listOf(
            "claude-fable-5-1", "claude-mythos-1", "claude-haiku-", "claude-haiku", "Claude-Haiku-5-5", "claude-haiku-5-5\n",
            " claude-haiku-5-5", "claude-haiku-5 5", "gemini-3.5-flash-lite", "", "claude-haiku-" + "a".repeat(41),
            "claude-sonnet-5-5/../x", "x-claude-opus-5",
        ).forEach { assertFalse(it, ClaudeModels.isAllowedModelId(it)) }
    }

    @Test fun fallbacksAreNotUsedForOtherIds() {
        assertFalse(ClaudeModels.usesFallbacks("claude-fable-5-1"))
        assertFalse(ClaudeModels.usesFallbacks("claude-haiku-5-5"))
        assertFalse(ClaudeModels.usesFallbacks("gpt-5"))
    }
}

class ClaudeKeyMessagesTest {
    @Test fun authenticationPointsToTheConsole() {
        val message = ClaudeKeyMessages.describe(GeminiFailure.Authentication(401, "invalid x-api-key"))
        assertEquals(
            "Anthropic rejected this API key. Create one in the Claude Console (platform.claude.com) under API keys.",
            message,
        )
    }

    @Test fun status402AndCreditTextExplainTheEmptyOrganization() {
        val expected = "This Claude Console organization has no credit. " +
            "On a Max plan, claim the monthly API credits in claude.ai Settings → Billing."
        assertEquals(expected, ClaudeKeyMessages.describe(GeminiFailure.InvalidRequest(402, "payment required")))
        assertEquals(
            expected,
            ClaudeKeyMessages.describe(
                GeminiFailure.InvalidRequest(400, "Your credit balance is too low to access the Anthropic API."),
            ),
        )
    }

    @Test fun otherInvalidRequestsKeepTheirDetail() {
        val message = ClaudeKeyMessages.describe(GeminiFailure.InvalidRequest(400, "max_tokens is too large"))
        assertTrue(message.contains("max_tokens is too large"))
        assertFalse(message.contains("no credit"))
    }

    @Test fun transientSaysConnection() {
        val message = ClaudeKeyMessages.describe(GeminiFailure.Transient(529, "Overloaded"))
        assertTrue(message.contains("connection"))
    }

    @Test fun describeNeverRepeatsKeys() {
        val message = ClaudeKeyMessages.describe(
            GeminiFailure.InvalidRequest(400, "bad request near sk-ant-api03-LeakedKey_abc-123 here"),
        )
        assertFalse(message.contains("sk-ant-"))
        assertTrue(message.contains("[redacted]"))
    }

    @Test fun sanitizeRedactsKeysFlattensNewlinesAndTruncates() {
        val raw = "line one sk-ant-api03-AbC_d-e1\nline two " + "x".repeat(400)
        val clean = ClaudeKeyMessages.sanitize(raw)
        assertFalse(clean.contains("sk-ant-"))
        assertFalse(clean.contains('\n'))
        assertEquals(180, clean.length)
        assertEquals("a [redacted] b", ClaudeKeyMessages.redact("a sk-ant-oat01-Zz_9-x b"))
    }

    @Test fun anthropicKeysAreRecognisedByPrefix() {
        assertTrue(ClaudeKeyMessages.looksLikeAnthropicKey("  sk-ant-api03-abc"))
        assertFalse(ClaudeKeyMessages.looksLikeAnthropicKey("AIzaSyDummy"))
    }
}
