package com.familyhealth.app.integration.extraction

import androidx.work.Data
import androidx.work.WorkInfo
import com.familyhealth.app.integration.gemini.ExtractionDocumentType
import com.familyhealth.app.integration.gemini.ExtractionEngine
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.ExtractionPersonContext
import com.familyhealth.app.integration.gemini.GeminiModelConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrongReadTest {
    private fun input(handwritten: Boolean, strong: Boolean = false) = ExtractionInput(
        documentId = "doc-1",
        documentType = ExtractionDocumentType.OTHER,
        person = ExtractionPersonContext("Test Person", null, null, null),
        today = "2026-12-13",
        isHandwritten = handwritten,
        text = "text",
        strongModel = strong,
    )

    private val gemini = GeminiModelConfiguration("gemini-3.5-flash-lite", "gemini-2.5-pro")

    @Test
    fun strongModelFollowsTheProvider() {
        assertEquals("claude-opus-5-5", StrongRead.modelFor(ExtractionProvider.CLAUDE, gemini))
        assertEquals("gemini-2.5-pro", StrongRead.modelFor(ExtractionProvider.GEMINI, gemini))
        val custom = GeminiModelConfiguration("gemini-3.5-flash-lite", "gemini-3.0-pro")
        assertEquals("gemini-3.0-pro", StrongRead.modelFor(ExtractionProvider.GEMINI, custom))
    }

    @Test
    fun theActionIsHiddenWhenTheLatestReadingAlreadyUsedTheStrongModel() {
        assertTrue(StrongRead.isWorthOffering("claude-sonnet-5-5", "claude-opus-5-5"))
        assertTrue(StrongRead.isWorthOffering("gemini-3.5-flash-lite", "gemini-2.5-pro"))
        assertFalse(StrongRead.isWorthOffering("claude-opus-5-5", "claude-opus-5-5"))
        assertFalse(StrongRead.isWorthOffering("gemini-2.5-pro", "gemini-2.5-pro"))
        // No strong model available (no provider ready): nothing to offer.
        assertFalse(StrongRead.isWorthOffering("claude-sonnet-5-5", null))
    }

    @Test
    fun geminiStrongUsesTheHandwrittenModelForEveryPageType() {
        assertEquals("gemini-3.5-flash-lite", ExtractionEngine.primaryModel(gemini, input(handwritten = false)))
        assertEquals("gemini-2.5-pro", ExtractionEngine.primaryModel(gemini, input(handwritten = true)))
        assertEquals("gemini-2.5-pro", ExtractionEngine.primaryModel(gemini, input(handwritten = false, strong = true)))
        assertEquals("gemini-2.5-pro", ExtractionEngine.primaryModel(gemini, input(handwritten = true, strong = true)))
    }

    @Test
    fun workInputCarriesTheStrongRequestIntoTheExtractionInput() {
        val strongData = StrongRead.inputData(strong = true, documentId = "doc-1")
        assertEquals("doc-1", strongData.getString(ExtractionWorker.KEY_DOCUMENT_ID))
        assertTrue(StrongRead.isRequested(strongData))
        assertTrue(StrongRead.applyTo(input(handwritten = false), strongData).strongModel)

        val plainData = StrongRead.inputData(strong = false, documentId = "doc-1")
        assertEquals("doc-1", plainData.getString(ExtractionWorker.KEY_DOCUMENT_ID))
        assertFalse(StrongRead.isRequested(plainData))
        assertFalse(StrongRead.applyTo(input(handwritten = false), plainData).strongModel)

        // Work enqueued before this feature has no flag at all.
        assertFalse(StrongRead.isRequested(Data.EMPTY))
        assertFalse(StrongRead.applyTo(input(handwritten = true), Data.EMPTY).strongModel)
    }

    @Test
    fun anUnfinishedEarlierRunBlocksAStrongRequest() {
        assertTrue(StrongRead.isPending(listOf(WorkInfo.State.ENQUEUED)))
        assertTrue(StrongRead.isPending(listOf(WorkInfo.State.RUNNING)))
        assertTrue(StrongRead.isPending(listOf(WorkInfo.State.BLOCKED)))
        assertTrue(StrongRead.isPending(listOf(WorkInfo.State.SUCCEEDED, WorkInfo.State.ENQUEUED)))
        assertFalse(StrongRead.isPending(emptyList()))
        assertFalse(StrongRead.isPending(listOf(WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED, WorkInfo.State.CANCELLED)))
    }
}
