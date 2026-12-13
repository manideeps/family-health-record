package com.familyhealth.app.integration.gemini

import com.familyhealth.app.domain.model.Extraction
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** Rough Gemini cost from token counts (micro-USD). Settings display only; not billing authority. */
object GeminiCostEstimator {
    private const val DEFAULT_INPUT_MICROS_PER_1K = 150L
    private const val DEFAULT_OUTPUT_MICROS_PER_1K = 600L

    // Claude rates in micro-USD per 1K tokens. Unknown Claude ids are priced like Opus, to over- rather than under-estimate.
    private const val CLAUDE_HAIKU_IN = 100L
    private const val CLAUDE_HAIKU_OUT = 500L
    private const val CLAUDE_SONNET_IN = 2000L
    private const val CLAUDE_SONNET_OUT = 10000L
    private const val CLAUDE_OPUS_IN = 4000L
    private const val CLAUDE_OPUS_OUT = 20000L

    fun estimateMicros(model: String, inputTokens: Int, outputTokens: Int): Long {
        val isClaude = model.startsWith("claude-")
        val inputRate = when {
            isClaude -> claudeRates(model).first
            model.contains("pro", ignoreCase = true) -> 250L
            else -> DEFAULT_INPUT_MICROS_PER_1K
        }
        val outputRate = when {
            isClaude -> claudeRates(model).second
            model.contains("pro", ignoreCase = true) -> 1000L
            else -> DEFAULT_OUTPUT_MICROS_PER_1K
        }
        val input = (inputTokens.coerceAtLeast(0).toLong() * inputRate + 999) / 1000
        val output = (outputTokens.coerceAtLeast(0).toLong() * outputRate + 999) / 1000
        return input + output
    }

    private fun claudeRates(model: String): Pair<Long, Long> = when {
        model.startsWith("claude-haiku-") -> CLAUDE_HAIKU_IN to CLAUDE_HAIKU_OUT
        model.startsWith("claude-sonnet-") -> CLAUDE_SONNET_IN to CLAUDE_SONNET_OUT
        else -> CLAUDE_OPUS_IN to CLAUDE_OPUS_OUT
    }

    fun monthToDateMicros(extractions: List<Extraction>, month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): Long =
        extractions.filter { row ->
            val instant = Instant.ofEpochMilli(row.runAt)
            YearMonth.from(instant.atZone(zone)) == month
        }.sumOf { row ->
            row.costMicros ?: estimateMicros(row.model, row.inputTokens, row.outputTokens)
        }

    fun formatUsd(micros: Long): String = String.format(java.util.Locale.US, "$%.2f", micros / 1_000_000.0)
}
