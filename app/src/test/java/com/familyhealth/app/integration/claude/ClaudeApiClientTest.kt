package com.familyhealth.app.integration.claude

import com.familyhealth.app.integration.gemini.GeminiFailure
import com.familyhealth.app.integration.gemini.GeminiImage
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ClaudeApiClientTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private val sleeps = mutableListOf<Long>()

    private fun client(maxAttempts: Int = 1) = ClaudeApiClient(
        baseUrl = server.url("/").toString().trimEnd('/'),
        maxAttempts = maxAttempts,
        sleeper = { sleeps += it },
        jitter = { 0 },
    )

    private val jpeg = GeminiImage("image/jpeg", byteArrayOf(1, 2, 3, 4, 5))

    private fun key() = "sk-ant-api03-TestKeyNotReal_123".toCharArray()

    private fun generate(
        client: ClaudeApiClient = client(),
        apiKey: CharArray = key(),
        model: String = "claude-haiku-5-5",
        images: List<GeminiImage> = listOf(jpeg),
        effort: Effort = Effort.MEDIUM,
        useFallbacks: Boolean = false,
    ): ClaudeHttpResult = runBlocking {
        client.generate(apiKey, model, "Read this document.", images, effort, useFallbacks = useFallbacks)
    }

    private fun messageJson(
        content: String = """{"type":"text","text":"{\"ok\":true}"}""",
        stopReason: String = "end_turn",
        model: String = "claude-haiku-5-5",
    ) = """
        {"id":"msg_01","type":"message","role":"assistant","model":"$model","content":[$content],
         "stop_reason":"$stopReason","stop_sequence":null,
         "usage":{"input_tokens":120,"output_tokens":45}}
    """.trimIndent()

    private fun enqueueJson(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setHeader("content-type", "application/json").setBody(body))
    }

    private fun enqueueError(code: Int, type: String, message: String) =
        enqueueJson("""{"type":"error","error":{"type":"$type","message":"$message"}}""", code)

    private fun RecordedRequest.json() = JSONObject(body.readUtf8())

    private inline fun <reified T : GeminiFailure> failureOf(block: () -> Unit): T {
        try {
            block()
        } catch (error: GeminiFailure) {
            assertTrue("Expected ${T::class.simpleName} but was $error", error is T)
            return error as T
        }
        fail("Expected ${T::class.simpleName}")
        throw IllegalStateException()
    }

    // --- Request shape -------------------------------------------------------------------------------------------------

    @Test fun requestGoesToMessagesWithAuthAndVersionHeaders() {
        enqueueJson(messageJson())
        generate()
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/messages", request.requestUrl?.encodedPath)
        assertEquals("sk-ant-api03-TestKeyNotReal_123", request.getHeader("x-api-key"))
        assertNull(request.getHeader("Authorization"))
        assertEquals("2026-10-21", request.getHeader("anthropic-version"))
        assertTrue(request.getHeader("content-type").orEmpty().startsWith("application/json"))
        assertNull(request.getHeader("anthropic-beta"))
    }

    @Test fun bodyCarriesModelMaxTokensTextThenImageAndEffort() {
        enqueueJson(messageJson())
        val png = GeminiImage("image/png", byteArrayOf(9, 8, 7))
        generate(images = listOf(jpeg, png), effort = Effort.HIGH)
        val body = server.takeRequest().json()
        assertEquals("claude-haiku-5-5", body.getString("model"))
        assertEquals(32_000, body.getInt("max_tokens"))
        val messages = body.getJSONArray("messages")
        assertEquals(1, messages.length())
        val message = messages.getJSONObject(0)
        assertEquals("user", message.getString("role"))
        val content = message.getJSONArray("content")
        assertEquals(3, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("Read this document.", content.getJSONObject(0).getString("text"))
        val first = content.getJSONObject(1)
        assertEquals("image", first.getString("type"))
        assertEquals("base64", first.getJSONObject("source").getString("type"))
        assertEquals("image/jpeg", first.getJSONObject("source").getString("media_type"))
        assertArrayEquals(jpeg.bytes, Base64.getDecoder().decode(first.getJSONObject("source").getString("data")))
        val second = content.getJSONObject(2).getJSONObject("source")
        assertEquals("image/png", second.getString("media_type"))
        assertArrayEquals(png.bytes, Base64.getDecoder().decode(second.getString("data")))
        assertEquals("high", body.getJSONObject("output_config").getString("effort"))
    }

    @Test fun bodyHasNoSamplingThinkingFormatOrFallbacksByDefault() {
        enqueueJson(messageJson())
        generate(effort = Effort.LOW)
        val body = server.takeRequest().json()
        assertFalse(body.has("temperature"))
        assertFalse(body.has("top_p"))
        assertFalse(body.has("top_k"))
        assertFalse(body.has("thinking"))
        assertFalse(body.has("fallbacks"))
        assertFalse(body.has("stream"))
        val outputConfig = body.getJSONObject("output_config")
        assertFalse(outputConfig.has("format"))
        assertEquals("low", outputConfig.getString("effort"))
    }

    @Test fun effortLevelsMapToTheirWireNames() {
        for ((effort, wire) in listOf(Effort.LOW to "low", Effort.MEDIUM to "medium", Effort.HIGH to "high")) {
            enqueueJson(messageJson())
            generate(effort = effort)
            assertEquals(wire, server.takeRequest().json().getJSONObject("output_config").getString("effort"))
        }
    }

    @Test fun fallbacksAndBetaHeaderAreSentOnlyWhenRequested() {
        enqueueJson(messageJson())
        generate(model = "claude-sonnet-5-5", useFallbacks = true)
        val request = server.takeRequest()
        assertEquals("server-side-fallback-2026-07-01", request.getHeader("anthropic-beta"))
        val body = request.json()
        assertEquals("default", body.getString("fallbacks"))
        assertEquals("/v1/messages", request.requestUrl?.encodedPath)
        assertFalse(body.has("temperature"))
        assertFalse(body.getJSONObject("output_config").has("format"))
    }

    @Test fun unsupportedImageTypeIsRejectedBeforeAnyRequest() {
        failureOf<GeminiFailure.Configuration> { generate(images = listOf(GeminiImage("image/webp", byteArrayOf(1)))) }
        assertEquals(0, server.requestCount)
    }

    @Test fun modelOutsideTheAllowListIsRejectedBeforeAnyRequestAndKeyIsStillZeroed() {
        val apiKey = key()
        try {
            generate(apiKey = apiKey, model = "claude-fable-5-1")
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(0, server.requestCount)
        assertTrue(apiKey.all { it == '\u0000' })
    }

    @Test fun keyArrayIsZeroedAfterSuccessAndAfterFailure() {
        enqueueJson(messageJson())
        val ok = key()
        generate(apiKey = ok)
        assertTrue(ok.all { it == '\u0000' })

        enqueueError(401, "authentication_error", "invalid x-api-key")
        val bad = key()
        failureOf<GeminiFailure.Authentication> { generate(apiKey = bad) }
        assertTrue(bad.all { it == '\u0000' })
    }

    // --- Response parsing ----------------------------------------------------------------------------------------------

    @Test fun parsesTextSkippingThinkingBlocksAndReadsUsageAndServedModel() {
        enqueueJson(
            messageJson(
                content = """
                    {"type":"thinking","thinking":"reasoning that must be ignored","signature":"sig"},
                    {"type":"text","text":"{\"a\":"},
                    {"type":"text","text":"1}"}
                """.trimIndent(),
                model = "claude-opus-5-1",
            ),
        )
        val result = generate(model = "claude-sonnet-5-5", useFallbacks = true)
        assertEquals("{\"a\":1}", result.text)
        assertEquals("claude-sonnet-5-5", result.requestedModel)
        assertEquals("claude-opus-5-1", result.servedModel)
        assertEquals(120, result.inputTokens)
        assertEquals(45, result.outputTokens)
        assertEquals("end_turn", result.stopReason)
    }

    @Test fun refusalOnHttp200BecomesAResponseFailure() {
        enqueueJson(messageJson(content = "", stopReason = "refusal"))
        val error = failureOf<GeminiFailure.Response> { generate() }
        assertEquals("Claude declined to read this document", error.message)
    }

    @Test fun maxTokensOnHttp200BecomesAResponseFailureEvenWithPartialText() {
        enqueueJson(messageJson(stopReason = "max_tokens"))
        val error = failureOf<GeminiFailure.Response> { generate() }
        assertEquals("Claude's reply was cut off", error.message)
    }

    @Test fun replyWithoutTextBecomesAResponseFailure() {
        enqueueJson(messageJson(content = """{"type":"thinking","thinking":"only thoughts","signature":"sig"}"""))
        failureOf<GeminiFailure.Response> { generate() }
    }

    // --- HTTP failure mapping ------------------------------------------------------------------------------------------

    @Test fun status401And403MapToAuthentication() {
        enqueueError(401, "authentication_error", "invalid x-api-key")
        val unauthorized = failureOf<GeminiFailure.Authentication> { generate() }
        assertEquals(401, unauthorized.status)
        assertEquals("invalid x-api-key", unauthorized.message)

        enqueueError(403, "permission_error", "Your API key does not have permission")
        assertEquals(403, failureOf<GeminiFailure.Authentication> { generate() }.status)
    }

    @Test fun status400And402And404And413MapToInvalidRequestAndAreNotRetried() {
        for (code in listOf(400, 402, 404, 413)) {
            enqueueError(code, "invalid_request_error", "problem $code")
            val error = failureOf<GeminiFailure.InvalidRequest> { generate(client = client(maxAttempts = 3)) }
            assertEquals(code, error.status)
            assertEquals("problem $code", error.message)
        }
        assertEquals(4, server.requestCount)
        assertTrue(sleeps.isEmpty())
    }

    @Test fun anOtherFourXxMapsToInvalidRequest() {
        enqueueError(422, "invalid_request_error", "unprocessable")
        assertEquals(422, failureOf<GeminiFailure.InvalidRequest> { generate() }.status)
    }

    @Test fun status429MapsToTransient() {
        enqueueError(429, "rate_limit_error", "slow down")
        val error = failureOf<GeminiFailure.Transient> { generate() }
        assertEquals(429, error.status)
        assertEquals("slow down", error.message)
    }

    @Test fun status429IsRetriedUpToMaxAttemptsBeforeGivingUp() {
        repeat(2) { enqueueError(429, "rate_limit_error", "slow down") }
        val error = failureOf<GeminiFailure.Transient> { generate(client = client(maxAttempts = 2)) }
        assertEquals(429, error.status)
        assertEquals(2, server.requestCount)
        assertEquals(listOf(1_000L), sleeps)
    }

    @Test fun status529IsRetriedThenSucceeds() {
        enqueueError(529, "overloaded_error", "Overloaded")
        enqueueError(500, "api_error", "oops")
        enqueueJson(messageJson())
        val result = generate(client = client(maxAttempts = 3))
        assertEquals("{\"ok\":true}", result.text)
        assertEquals(3, server.requestCount)
        assertEquals(listOf(1_000L, 2_000L), sleeps)
        // Every attempt carries the same headers and body.
        repeat(3) {
            val request = server.takeRequest()
            assertEquals("sk-ant-api03-TestKeyNotReal_123", request.getHeader("x-api-key"))
            assertEquals("claude-haiku-5-5", request.json().getString("model"))
        }
    }

    @Test fun status409IsRetried() {
        enqueueError(409, "conflict_error", "conflict")
        enqueueJson(messageJson())
        generate(client = client(maxAttempts = 3))
        assertEquals(2, server.requestCount)
    }

    @Test fun retryAfterSecondsAreHonouredAndCapped() {
        server.enqueue(
            MockResponse().setResponseCode(429).setHeader("retry-after", "7").setHeader("content-type", "application/json")
                .setBody("""{"type":"error","error":{"type":"rate_limit_error","message":"slow down"}}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(529).setHeader("retry-after", "120").setHeader("content-type", "application/json")
                .setBody("""{"type":"error","error":{"type":"overloaded_error","message":"busy"}}"""),
        )
        enqueueJson(messageJson())
        generate(client = client(maxAttempts = 3))
        assertEquals(listOf(7_000L, 30_000L), sleeps)
    }

    @Test fun backoffGrowsExponentiallyWithJitterAndIsCapped() {
        val jittered = ClaudeApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            maxAttempts = 5,
            sleeper = { sleeps += it },
            jitter = { max -> max },
        )
        repeat(5) { enqueueError(503, "api_error", "down") }
        failureOf<GeminiFailure.Transient> { generate(client = jittered) }
        assertEquals(listOf(1_250L, 2_500L, 5_000L, 10_000L), sleeps)
    }

    @Test fun status529And500And408MapToTransient() {
        for (code in listOf(529, 500, 503, 408)) {
            enqueueError(code, "overloaded_error", "busy $code")
            // OkHttp itself repeats a request once after a 408, so that status needs a second reply.
            if (code == 408) enqueueError(code, "overloaded_error", "busy $code")
            val error = failureOf<GeminiFailure.Transient> { generate() }
            assertEquals(code, error.status)
            assertEquals("busy $code", error.message)
        }
    }

    @Test fun networkFailureMapsToTransientWithoutStatus() {
        val unreachable = client()
        server.shutdown()
        val error = failureOf<GeminiFailure.Transient> { generate(client = unreachable) }
        assertNull(error.status)
        assertNotNull(error.cause)
    }

    @Test fun networkFailureIsRetriedBeforeGivingUp() {
        val unreachable = client(maxAttempts = 3)
        server.shutdown()
        val error = failureOf<GeminiFailure.Transient> { generate(client = unreachable) }
        assertNull(error.status)
        assertEquals(listOf(1_000L, 2_000L), sleeps)
    }

    @Test fun malformedSuccessBodyBecomesAResponseFailure() {
        enqueueJson("<html>not json</html>")
        failureOf<GeminiFailure.Response> { generate() }
    }

    @Test fun keyWithIllegalHeaderCharactersIsAConfigurationFailureThatDoesNotEchoTheKey() {
        val error = failureOf<GeminiFailure.Configuration> { generate(apiKey = "sk-ant-bad\nkey".toCharArray()) }
        assertFalse(error.message.orEmpty().contains("sk-ant-"))
        assertEquals(0, server.requestCount)
    }

    // --- Models list ---------------------------------------------------------------------------------------------------

    @Test fun listModelsCallsTheFreeEndpointWithLimitOneAndCountsData() {
        enqueueJson("""{"data":[{"type":"model","id":"claude-haiku-5-5"}],"has_more":false}""")
        val apiKey = key()
        val count = runBlocking { client().listModels(apiKey) }
        assertEquals(1, count)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/v1/models", request.requestUrl?.encodedPath)
        assertEquals("1", request.requestUrl?.queryParameter("limit"))
        assertEquals("sk-ant-api03-TestKeyNotReal_123", request.getHeader("x-api-key"))
        assertEquals("2026-10-21", request.getHeader("anthropic-version"))
        assertNull(request.getHeader("anthropic-beta"))
        assertTrue(apiKey.all { it == '\u0000' })
    }

    @Test fun listModelsMapsAuthenticationFailures() {
        enqueueError(401, "authentication_error", "invalid x-api-key")
        failureOf<GeminiFailure.Authentication> { runBlocking { client().listModels(key()) } }
    }

    @Test fun keysAreRedactedFromFailureMessages() {
        enqueueError(401, "authentication_error", "invalid key sk-ant-api03-LeakedKey_abc-123 for this org")
        val error = failureOf<GeminiFailure.Authentication> { generate() }
        assertFalse(error.message.orEmpty().contains("sk-ant-"))
        assertTrue(error.message.orEmpty().contains("[redacted]"))
    }

    @Test fun errorBodyWithoutAMessageFallsBackToTheStatusLine() {
        enqueueJson("not json at all", 400)
        val error = failureOf<GeminiFailure.InvalidRequest> { generate() }
        assertEquals("Claude request failed with HTTP 400", error.message)
    }
}
