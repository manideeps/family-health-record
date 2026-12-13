package com.familyhealth.app.integration.gemini

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Extraction
import com.familyhealth.app.domain.model.ExtractionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class GeminiCostEstimatorTest {
    @Test
    fun estimatesPositiveMicros() {
        assertTrue(GeminiCostEstimator.estimateMicros("gemini-3.5-flash-lite", 1000, 500) > 0)
    }

    @Test
    fun geminiRatesAreUnchanged() {
        // 1000 in at 150 and 1000 out at 600; the pro tier is 250 / 1000.
        assertEquals(750L, GeminiCostEstimator.estimateMicros("gemini-3.5-flash-lite", 1000, 1000))
        assertEquals(1250L, GeminiCostEstimator.estimateMicros("gemini-2.5-pro", 1000, 1000))
    }

    @Test
    fun claudeRatesFollowTheModelFamily() {
        assertEquals(600L, GeminiCostEstimator.estimateMicros("claude-haiku-5-5", 1000, 1000))
        assertEquals(12_000L, GeminiCostEstimator.estimateMicros("claude-sonnet-5-5", 1000, 1000))
        assertEquals(24_000L, GeminiCostEstimator.estimateMicros("claude-opus-5-1", 1000, 1000))
        // An unknown Claude id is priced like Opus.
        assertEquals(24_000L, GeminiCostEstimator.estimateMicros("claude-newmodel-1", 1000, 1000))
    }

    @Test
    fun sumsMonthToDate() {
        val audit = AuditStamp(1, 1, "device")
        val month = YearMonth.of(2026, 9)
        val runAt = month.atDay(10).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val total = GeminiCostEstimator.monthToDateMicros(
            listOf(
                Extraction("e1", "d1", "gemini-3.5-flash-lite", null, "v1", runAt, 1000, 200, 500L, "{}", null, emptyMap(), ExtractionStatus.DRAFT, null, emptyList(), audit),
            ),
            month,
        )
        assertEquals(500L, total)
    }
}
