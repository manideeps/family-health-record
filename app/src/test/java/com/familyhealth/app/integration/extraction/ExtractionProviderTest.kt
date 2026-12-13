package com.familyhealth.app.integration.extraction

import com.familyhealth.app.integration.gemini.ExtractionDocumentType
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.ExtractionPersonContext
import com.familyhealth.app.integration.gemini.GeminiExtractionResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionProviderTest {
    private class Named(private val name: String) : DocumentReader {
        var calls = 0
        override suspend fun extract(input: ExtractionInput): GeminiExtractionResult {
            calls++
            return GeminiExtractionResult("{}", name, null, "v", null, null)
        }
    }

    private val input = ExtractionInput(
        documentId = "d",
        documentType = ExtractionDocumentType.OTHER,
        person = ExtractionPersonContext("Test Person", null, null, null),
        today = "2026-11-03",
        isHandwritten = false,
        text = "text",
    )

    @Test
    fun routingReadsTheProviderAtEachCall() {
        var current = ExtractionProvider.CLAUDE
        val claude = Named("claude")
        val gemini = Named("gemini")
        val router = RoutingDocumentReader({ current }, claude, gemini)

        assertEquals("claude", runBlocking { router.extract(input) }.model)
        current = ExtractionProvider.GEMINI
        assertEquals("gemini", runBlocking { router.extract(input) }.model)
        assertEquals("gemini", runBlocking { router.extract(input) }.model)
        current = ExtractionProvider.CLAUDE
        assertEquals("claude", runBlocking { router.extract(input) }.model)

        assertEquals(2, claude.calls)
        assertEquals(2, gemini.calls)
    }

    @Test
    fun claudeIsReadyWithAKeyAlone() {
        assertTrue(ExtractionProviderStore.isReady(ExtractionProvider.CLAUDE, true, false, false))
        assertTrue(ExtractionProviderStore.isReady(ExtractionProvider.CLAUDE, true, true, true))
        assertFalse(ExtractionProviderStore.isReady(ExtractionProvider.CLAUDE, false, true, true))
        assertFalse(ExtractionProviderStore.isReady(ExtractionProvider.CLAUDE, false, false, false))
    }

    @Test
    fun geminiNeedsAKeyAndTheAttestation() {
        assertTrue(ExtractionProviderStore.isReady(ExtractionProvider.GEMINI, false, true, true))
        assertTrue(ExtractionProviderStore.isReady(ExtractionProvider.GEMINI, true, true, true))
        assertFalse(ExtractionProviderStore.isReady(ExtractionProvider.GEMINI, true, true, false))
        assertFalse(ExtractionProviderStore.isReady(ExtractionProvider.GEMINI, true, false, true))
        assertFalse(ExtractionProviderStore.isReady(ExtractionProvider.GEMINI, true, false, false))
    }

    @Test
    fun providerDefaultsToClaudeForMissingOrUnknownValues() {
        assertEquals(ExtractionProvider.CLAUDE, ExtractionProviderStore.parse(null))
        assertEquals(ExtractionProvider.CLAUDE, ExtractionProviderStore.parse("OTHER"))
        assertEquals(ExtractionProvider.CLAUDE, ExtractionProviderStore.parse("CLAUDE"))
        assertEquals(ExtractionProvider.GEMINI, ExtractionProviderStore.parse("GEMINI"))
    }

    @Test
    fun withNoStoredChoiceAnInstallSetUpForGeminiKeepsGemini() {
        assertEquals(ExtractionProvider.GEMINI, ExtractionProviderStore.defaultFor(claudeKeyPresent = false, geminiReady = true))
        assertEquals(ExtractionProvider.CLAUDE, ExtractionProviderStore.defaultFor(claudeKeyPresent = true, geminiReady = true))
        assertEquals(ExtractionProvider.CLAUDE, ExtractionProviderStore.defaultFor(claudeKeyPresent = false, geminiReady = false))
        assertEquals(ExtractionProvider.CLAUDE, ExtractionProviderStore.defaultFor(claudeKeyPresent = true, geminiReady = false))
    }
}
