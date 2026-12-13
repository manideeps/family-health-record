package com.familyhealth.app.integration.claude

import com.familyhealth.app.integration.extraction.DocumentReader
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.ExtractionJsonPostProcessor
import com.familyhealth.app.integration.gemini.ExtractionPrompt
import com.familyhealth.app.integration.gemini.GeminiCostEstimator
import com.familyhealth.app.integration.gemini.GeminiExtractionResult
import com.familyhealth.app.integration.gemini.GeminiFailure
import com.familyhealth.app.integration.gemini.GeminiStructuredOutput

/**
 * Reads a document with Claude. Mirrors the Gemini engine, but the schema travels in the prompt and the reply is parsed
 * from text. It never retries: the client already retries transient failures, and the worker decides about the rest.
 */
class ClaudeExtractionEngine(
    private val settings: ClaudeEngineSettings,
    private val client: ClaudeApiClient,
) : DocumentReader {
    override suspend fun extract(input: ExtractionInput): GeminiExtractionResult {
        val apiKey = settings.apiKey()
            ?: throw GeminiFailure.Configuration("No Claude API key is configured")
        try {
            val models = settings.modelConfiguration()
            val prompt = ExtractionPrompt.forClaude(input)
            val plan = primaryPlan(models, input)
            val primary = call(apiKey, plan.model, prompt, input, plan.effort, plan.useFallbacks)

            var inputTokens = primary.result.inputTokens ?: 0
            var outputTokens = primary.result.outputTokens ?: 0
            var costMicros = primary.costMicros()
            var secondOpinionJson: String? = null
            var disagreements = emptyList<String>()
            if (input.isHandwritten && settings.secondOpinionEnabled()) {
                val second = call(apiKey, models.printedModel, prompt, input, Effort.MEDIUM, ClaudeModels.usesFallbacks(models.printedModel))
                secondOpinionJson = second.json
                disagreements = ExtractionJsonPostProcessor.disagreements(primary.json, second.json)
                inputTokens += second.result.inputTokens ?: 0
                outputTokens += second.result.outputTokens ?: 0
                costMicros += second.costMicros()
            }
            return GeminiExtractionResult(
                rawJson = primary.json,
                model = primary.servedOrRequested(),
                modelVersion = primary.result.servedModel,
                promptVersion = PROMPT_VERSION,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                costMicros = costMicros,
                fieldConfidence = ExtractionJsonPostProcessor.fieldConfidenceMap(primary.json),
                secondOpinionJson = secondOpinionJson,
                disagreements = disagreements,
                fieldRegions = ExtractionJsonPostProcessor.fieldRegions(primary.json),
            )
        } finally {
            apiKey.fill('\u0000')
        }
    }

    private suspend fun call(
        apiKey: CharArray,
        model: String,
        prompt: String,
        input: ExtractionInput,
        effort: Effort,
        useFallbacks: Boolean,
    ): Reply {
        // The client zeroes the key it is given, so every call gets its own copy.
        val result = client.generate(
            apiKey = apiKey.copyOf(),
            model = model,
            prompt = prompt,
            images = input.images,
            effort = effort,
            maxTokens = MAX_TOKENS,
            useFallbacks = useFallbacks,
        )
        val json = GeminiStructuredOutput.jsonPayload(result.text)
            ?: throw GeminiFailure.Response("Claude's reply was not valid JSON")
        return Reply(result, json)
    }

    private class Reply(val result: ClaudeHttpResult, val json: String) {
        fun servedOrRequested(): String = result.servedModel ?: result.requestedModel

        fun costMicros(): Long =
            GeminiCostEstimator.estimateMicros(servedOrRequested(), result.inputTokens ?: 0, result.outputTokens ?: 0)
    }

    /** Which model, how hard it thinks, and whether the server may quietly swap it, for the primary read. */
    data class PrimaryPlan(val model: String, val effort: Effort, val useFallbacks: Boolean)

    companion object {
        /**
         * A stronger-model read always uses [ClaudeModels.STRONG] with high effort and no server-side fallbacks, so it is never
         * quietly downgraded. Otherwise handwritten pages get the handwritten model at high effort and the rest the printed one.
         */
        fun primaryPlan(models: ClaudeModelConfiguration, input: ExtractionInput): PrimaryPlan = when {
            input.strongModel -> PrimaryPlan(ClaudeModels.STRONG, Effort.HIGH, useFallbacks = false)
            input.isHandwritten -> PrimaryPlan(models.handwrittenModel, Effort.HIGH, ClaudeModels.usesFallbacks(models.handwrittenModel))
            else -> PrimaryPlan(models.printedModel, Effort.MEDIUM, ClaudeModels.usesFallbacks(models.printedModel))
        }

        // Same prompt and schema as Gemini's "medical-extraction-v2" (row regions, 1-based pages).
        const val PROMPT_VERSION = "medical-extraction-v2-claude"
        const val MAX_TOKENS = 32_000L
    }
}
