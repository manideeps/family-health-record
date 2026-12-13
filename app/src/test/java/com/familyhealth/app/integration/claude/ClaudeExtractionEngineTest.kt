package com.familyhealth.app.integration.claude

import com.familyhealth.app.integration.gemini.ExtractionDocumentType
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.ExtractionPersonContext
import com.familyhealth.app.integration.gemini.ExtractionPrompt
import com.familyhealth.app.integration.gemini.ExtractionSchemas
import com.familyhealth.app.integration.gemini.GeminiCostEstimator
import com.familyhealth.app.integration.gemini.GeminiFailure
import com.familyhealth.app.integration.gemini.GeminiImage
import com.familyhealth.app.integration.gemini.KnownMedicine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ClaudeExtractionEngineTest {
    private class Call(
        val key: CharArray,
        val model: String,
        val prompt: String,
        val images: List<GeminiImage>,
        val effort: Effort,
        val maxTokens: Long,
        val useFallbacks: Boolean,
    )

    private class FakeClient(private val replies: MutableList<ClaudeHttpResult>) : ClaudeApiClient() {
        val calls = mutableListOf<Call>()
        val keyTextsAtCall = mutableListOf<String>()

        override suspend fun generate(
            apiKey: CharArray,
            model: String,
            prompt: String,
            images: List<GeminiImage>,
            effort: Effort,
            maxTokens: Long,
            useFallbacks: Boolean,
        ): ClaudeHttpResult {
            calls += Call(apiKey, model, prompt, images, effort, maxTokens, useFallbacks)
            keyTextsAtCall += apiKey.concatToString()
            // Like the real client, wipe the key it was given.
            apiKey.fill('\u0000')
            return replies.removeAt(0)
        }
    }

    private class FakeSettings(
        var key: String? = "sk-ant-api03-NotARealKey",
        var models: ClaudeModelConfiguration = ClaudeModelConfiguration(),
        var secondOpinion: Boolean = true,
    ) : ClaudeEngineSettings {
        override fun apiKey(): CharArray? = key?.toCharArray()
        override fun modelConfiguration() = models
        override fun secondOpinionEnabled() = secondOpinion
    }

    private val person = ExtractionPersonContext("Test Person", "2015-04-01", "F", "11")
    private val jpeg = GeminiImage("image/jpeg", byteArrayOf(1, 2, 3))

    private fun input(
        handwritten: Boolean,
        text: String? = null,
        type: ExtractionDocumentType = ExtractionDocumentType.PRESCRIPTION,
        strong: Boolean = false,
    ) = ExtractionInput(
        documentId = "doc-1",
        documentType = type,
        person = person,
        today = "2026-11-03",
        isHandwritten = handwritten,
        text = text,
        images = listOf(jpeg),
        knownMedicines = listOf(KnownMedicine("Brand", "Salt", "5 mg", "tablet")),
        strongModel = strong,
    )

    private fun reply(
        text: String,
        requested: String,
        served: String? = requested,
        inTokens: Int? = 1000,
        outTokens: Int? = 500,
    ) = ClaudeHttpResult(text, requested, served, inTokens, outTokens, "end_turn")

    private fun run(engine: ClaudeExtractionEngine, input: ExtractionInput) = runBlocking { engine.extract(input) }

    @Test
    fun printedDocumentUsesPrintedModelWithMediumEffort() {
        val client = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-haiku-5-5")))
        val result = run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = false))

        assertEquals(1, client.calls.size)
        val call = client.calls.single()
        assertEquals("claude-haiku-5-5", call.model)
        assertEquals(Effort.MEDIUM, call.effort)
        assertEquals(32_000L, call.maxTokens)
        assertFalse(call.useFallbacks)
        assertEquals(listOf(jpeg), call.images)
        assertEquals("""{"a":1}""", result.rawJson)
        assertEquals("medical-extraction-v2-claude", result.promptVersion)
        assertNull(result.secondOpinionJson)
    }

    @Test
    fun handwrittenDocumentUsesHandwrittenModelWithHighEffortAndFallbacks() {
        val client = FakeClient(
            mutableListOf(
                reply("""{"a":1}""", "claude-sonnet-5-5"),
                reply("""{"a":1}""", "claude-haiku-5-5"),
            ),
        )
        run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = true))

        val first = client.calls[0]
        assertEquals("claude-sonnet-5-5", first.model)
        assertEquals(Effort.HIGH, first.effort)
        assertTrue(first.useFallbacks)
        val second = client.calls[1]
        assertEquals("claude-haiku-5-5", second.model)
        assertEquals(Effort.MEDIUM, second.effort)
        assertFalse(second.useFallbacks)
    }

    @Test
    fun strongReadOfAPrintedDocumentUsesOpusWithHighEffortAndNoFallbacks() {
        val client = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-opus-5-5")))
        val result = run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = false, strong = true))

        assertEquals(1, client.calls.size)
        val call = client.calls.single()
        assertEquals("claude-opus-5-5", call.model)
        assertEquals(Effort.HIGH, call.effort)
        assertFalse(call.useFallbacks)
        // The model that answered is what gets stored.
        assertEquals("claude-opus-5-5", result.model)
    }

    @Test
    fun strongReadIgnoresConfiguredModelsAndKeepsTheSecondOpinionAsBefore() {
        val settings = FakeSettings(models = ClaudeModelConfiguration("claude-haiku-5-6", "claude-sonnet-5-6"))
        val client = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-opus-5-5"), reply("""{"a":1}""", "claude-haiku-5-6")))
        run(ClaudeExtractionEngine(settings, client), input(handwritten = true, strong = true))

        assertEquals(2, client.calls.size)
        assertEquals("claude-opus-5-5", client.calls[0].model)
        assertEquals(Effort.HIGH, client.calls[0].effort)
        assertFalse(client.calls[0].useFallbacks)
        assertEquals("claude-haiku-5-6", client.calls[1].model)
        assertEquals(Effort.MEDIUM, client.calls[1].effort)
    }

    @Test
    fun strongModelIsAnAllowedClaudeModel() {
        assertTrue(ClaudeModels.isAllowedModelId(ClaudeModels.STRONG))
        assertEquals("claude-opus-5-5", ClaudeModels.STRONG)
    }

    @Test
    fun primaryPlanWithoutStrongIsUnchanged() {
        val models = ClaudeModelConfiguration()
        assertEquals(
            ClaudeExtractionEngine.PrimaryPlan("claude-haiku-5-5", Effort.MEDIUM, useFallbacks = false),
            ClaudeExtractionEngine.primaryPlan(models, input(handwritten = false)),
        )
        assertEquals(
            ClaudeExtractionEngine.PrimaryPlan("claude-sonnet-5-5", Effort.HIGH, useFallbacks = true),
            ClaudeExtractionEngine.primaryPlan(models, input(handwritten = true)),
        )
    }

    @Test
    fun usesConfiguredModels() {
        val settings = FakeSettings(models = ClaudeModelConfiguration("claude-haiku-5-6", "claude-opus-5-1"), secondOpinion = false)
        val client = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-opus-5-1")))
        run(ClaudeExtractionEngine(settings, client), input(handwritten = true))

        assertEquals(1, client.calls.size)
        assertEquals("claude-opus-5-1", client.calls.single().model)
        assertTrue(client.calls.single().useFallbacks)
    }

    @Test
    fun parsesFencedAndChattyJson() {
        val fenced = FakeClient(mutableListOf(reply("```json\n{\"a\":1}\n```", "claude-haiku-5-5")))
        assertEquals("""{"a":1}""", run(ClaudeExtractionEngine(FakeSettings(), fenced), input(false)).rawJson)

        val chatty = FakeClient(mutableListOf(reply("Here you go: {\"a\":2} Hope that helps.", "claude-haiku-5-5")))
        assertEquals("""{"a":2}""", run(ClaudeExtractionEngine(FakeSettings(), chatty), input(false)).rawJson)
    }

    @Test
    fun nonJsonReplyIsAResponseFailureAndIsNotRetried() {
        val client = FakeClient(mutableListOf(reply("I cannot read this.", "claude-haiku-5-5")))
        try {
            run(ClaudeExtractionEngine(FakeSettings(), client), input(false))
            fail("expected a failure")
        } catch (failure: GeminiFailure.Response) {
            assertEquals("Claude's reply was not valid JSON", failure.message)
        }
        assertEquals(1, client.calls.size)
    }

    @Test
    fun missingKeyIsAConfigurationFailureAndNothingIsSent() {
        val client = FakeClient(mutableListOf())
        try {
            run(ClaudeExtractionEngine(FakeSettings(key = null), client), input(false))
            fail("expected a failure")
        } catch (failure: GeminiFailure.Configuration) {
            assertEquals("No Claude API key is configured", failure.message)
        }
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun secondOpinionSumsTokensAndListsDisagreements() {
        val client = FakeClient(
            mutableListOf(
                reply("""{"dose":"5 mg","name":"A"}""", "claude-sonnet-5-5", inTokens = 2000, outTokens = 800),
                reply("""{"dose":"50 mg","name":"A"}""", "claude-haiku-5-5", inTokens = 1500, outTokens = 400),
            ),
        )
        val result = run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = true))

        assertEquals("""{"dose":"5 mg","name":"A"}""", result.rawJson)
        assertEquals("""{"dose":"50 mg","name":"A"}""", result.secondOpinionJson)
        assertEquals(listOf("dose"), result.disagreements)
        assertEquals(3500, result.inputTokens)
        assertEquals(1200, result.outputTokens)
    }

    @Test
    fun secondOpinionIsSkippedWhenDisabledOrPrinted() {
        val disabled = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-sonnet-5-5")))
        run(ClaudeExtractionEngine(FakeSettings(secondOpinion = false), disabled), input(handwritten = true))
        assertEquals(1, disabled.calls.size)

        val printed = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-haiku-5-5")))
        run(ClaudeExtractionEngine(FakeSettings(secondOpinion = true), printed), input(handwritten = false))
        assertEquals(1, printed.calls.size)
    }

    @Test
    fun servedModelIsRecordedAndPriced() {
        val client = FakeClient(
            mutableListOf(reply("""{"a":1}""", requested = "claude-sonnet-5-5", served = "claude-opus-5-1", inTokens = 1000, outTokens = 1000)),
        )
        val result = run(
            ClaudeExtractionEngine(FakeSettings(secondOpinion = false), client),
            input(handwritten = true),
        )

        assertEquals("claude-opus-5-1", result.model)
        assertEquals("claude-opus-5-1", result.modelVersion)
        assertEquals(GeminiCostEstimator.estimateMicros("claude-opus-5-1", 1000, 1000), result.costMicros)
        assertEquals(24_000L, result.costMicros)
    }

    @Test
    fun missingServedModelFallsBackToRequestedModel() {
        val client = FakeClient(mutableListOf(reply("""{"a":1}""", requested = "claude-haiku-5-5", served = null)))
        val result = run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = false))

        assertEquals("claude-haiku-5-5", result.model)
        assertNull(result.modelVersion)
        // 1000 in at 100 and 500 out at 500 micro-USD per 1K tokens.
        assertEquals(100L + 250L, result.costMicros)
    }

    @Test
    fun costSumsBothCallsEachPricedByItsOwnModel() {
        val client = FakeClient(
            mutableListOf(
                reply("""{"a":1}""", "claude-sonnet-5-5", inTokens = 1000, outTokens = 1000),
                reply("""{"a":1}""", "claude-haiku-5-5", inTokens = 1000, outTokens = 1000),
            ),
        )
        val result = run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = true))

        // Sonnet: 2000 + 10000. Haiku: 100 + 500.
        assertEquals(12_000L + 600L, result.costMicros)
    }

    @Test
    fun confidenceAndRegionsComeFromThePrimaryReply() {
        val json = """{"confidence":0.8,"m":{"confidence":0.5,"region":{"page":1,"x":0.1,"y":0.2,"width":0.3,"height":0.4}}}"""
        val client = FakeClient(mutableListOf(reply(json, "claude-haiku-5-5")))
        val result = run(ClaudeExtractionEngine(FakeSettings(), client), input(handwritten = false))

        assertEquals(0.8, result.fieldConfidence["root"]!!, 0.0)
        assertEquals(0.5, result.fieldConfidence["m"]!!, 0.0)
        assertEquals(1, result.fieldRegions.getValue("m").page)
    }

    @Test
    fun everyCallGetsItsOwnKeyCopyAndTheOriginalIsZeroed() {
        val client = FakeClient(
            mutableListOf(
                reply("""{"a":1}""", "claude-sonnet-5-5"),
                reply("""{"a":1}""", "claude-haiku-5-5"),
            ),
        )
        run(ClaudeExtractionEngine(FakeSettings(key = "sk-ant-api03-NotARealKey"), client), input(handwritten = true))

        assertEquals(listOf("sk-ant-api03-NotARealKey", "sk-ant-api03-NotARealKey"), client.keyTextsAtCall)
        assertNotSame(client.calls[0].key, client.calls[1].key)
    }

    @Test
    fun claudePromptContainsBasePromptSchemaAndDocumentText() {
        val client = FakeClient(mutableListOf(reply("""{"a":1}""", "claude-haiku-5-5")))
        val doc = input(handwritten = false, text = "Tab X 5 mg once daily")
        run(ClaudeExtractionEngine(FakeSettings(), client), doc)

        val prompt = client.calls.single().prompt
        assertTrue(prompt.startsWith(ExtractionPrompt.base(doc)))
        val marker = "Return only one JSON object, with no Markdown fence or commentary, that conforms to this JSON Schema:\n"
        assertTrue(prompt.contains(marker + ExtractionSchemas.forType(ExtractionDocumentType.PRESCRIPTION).toString() + "\n"))
        assertTrue(prompt.endsWith("\n--- BEGIN DOCUMENT TEXT ---\nTab X 5 mg once daily\n--- END DOCUMENT TEXT ---"))
    }

    @Test
    fun claudePromptHasNoTextBlockWithoutText() {
        val prompt = ExtractionPrompt.forClaude(input(handwritten = false, text = null))
        assertFalse(prompt.contains("BEGIN DOCUMENT TEXT"))
        assertTrue(prompt.endsWith(ExtractionSchemas.forType(ExtractionDocumentType.PRESCRIPTION).toString() + "\n"))
    }

    @Test
    fun modelConfigurationFallsBackToDefaultsForMissingOrInvalidIds() {
        val defaults = ClaudeModelConfiguration.resolve(null, null)
        assertEquals("claude-haiku-5-5", defaults.printedModel)
        assertEquals("claude-sonnet-5-5", defaults.handwrittenModel)

        val mixed = ClaudeModelConfiguration.resolve("claude-fable-5-1", "claude-opus-5-1")
        assertEquals("claude-haiku-5-5", mixed.printedModel)
        assertEquals("claude-opus-5-1", mixed.handwrittenModel)

        val garbage = ClaudeModelConfiguration.resolve("gemini-2.5-pro", "")
        assertEquals(ClaudeModelConfiguration(), garbage)
    }

    @Test
    fun modelConfigurationRejectsInvalidIds() {
        try {
            ClaudeModelConfiguration("claude-fable-5-1", "claude-sonnet-5-5")
            fail("expected a rejection")
        } catch (expected: IllegalArgumentException) {
        }
        try {
            ClaudeModelConfiguration("claude-haiku-5-5", "gemini-2.5-pro")
            fail("expected a rejection")
        } catch (expected: IllegalArgumentException) {
        }
    }
}
