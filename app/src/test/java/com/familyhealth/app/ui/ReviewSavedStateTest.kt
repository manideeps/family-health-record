package com.familyhealth.app.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Extraction
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.ReviewDraft
import com.familyhealth.app.domain.review.ReviewPresentation
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Review keeps across a configuration change (slice 7 task C): editor edits, the person tick and the visit tick. */
class ReviewSavedStateTest {
    private val stamp = AuditStamp(1, 1, "test")
    private val scope = SaverScope { true }

    private fun draft(extractionId: String = "extraction", personId: String = "person", raw: String = RAW): ReviewDraft {
        val document = HealthDocument(
            "doc", personId, DocumentType.PRESCRIPTION, "Test", "2026-09-16", source = DocumentSource.FILE_PICKER, isBackfill = false,
            status = DocumentStatus.NEEDS_REVIEW, contentHash = "test", pageCount = 1, originalMimeType = "application/pdf",
            originalLocalPath = "/unused", audit = stamp,
        )
        return ReviewDraft(document, Extraction(extractionId, "doc", "test-model", promptVersion = "test", runAt = 1, rawJson = raw, audit = stamp))
    }

    /** The restored value carries the draft JSON merged with the editor object; every row and field is what is compared. */
    private fun ReviewPresentation.sameRows() = copy(correctedJson = "")

    private fun <T> Saver<T, Any>.saved(value: T): Any? = with(this) { scope.save(value) }
    private fun <T> Saver<T, Any>.restored(saved: Any): T? = restore(saved)

    @Test fun theEditorKeyIsTheOneTheMapperWrites() {
        val draft = draft()
        assertTrue(ReviewedExtractionMapper.draftJson(ReviewedExtractionMapper.parse(draft)).contains("\"${ReviewSavedState.EDITOR_KEY}\""))
        assertNotNull(ReviewSavedState.encodeEditor(ReviewedExtractionMapper.parse(draft)))
    }

    @Test fun savedEditsKeepCheckedFlagsAndPartialInputButNeverTheDailyAcknowledgement() {
        val draft = draft()
        val parsed = ReviewedExtractionMapper.parse(draft)
        val edited = parsed.copy(
            medicines = parsed.medicines.map { it.copy(checked = true, dose = "1.", dailyHighAlertAcknowledged = true) },
            labResults = parsed.labResults.map { it.copy(verified = true, value = "3") },
        )
        val restored = ReviewSavedState.restoreEdited(draft, requireNotNull(ReviewSavedState.encodeEditor(edited)))
        requireNotNull(restored)
        assertTrue("checked must be honoured after a restore", restored.medicines.single().checked)
        assertTrue(restored.labResults.single().verified)
        assertEquals("1.", restored.medicines.single().dose)
        assertEquals("3", restored.labResults.single().value)
        assertFalse("the daily acknowledgement is reset, never restored", restored.medicines.single().dailyHighAlertAcknowledged)
        assertEquals(edited.copy(medicines = edited.medicines.map { it.copy(dailyHighAlertAcknowledged = false) }).sameRows(), restored.sameRows())
    }

    @Test fun onlyTheEditorObjectIsSavedNeverTheWholeExtraction() {
        val parsed = ReviewedExtractionMapper.parse(draft())
        val encoded = requireNotNull(ReviewSavedState.encodeEditor(parsed.copy(medicines = parsed.medicines.map { it.copy(dose = "2") })))
        assertFalse(encoded.contains("nameVerbatim"))
        assertFalse(encoded.contains("patientNameMatches"))
        assertTrue(encoded.length < ReviewSavedState.MAX_EDITOR_CHARS)
    }

    @Test fun editsAreRestoredOntoTheCurrentDraftNotAStaleOne() {
        val draft = draft()
        val parsed = ReviewedExtractionMapper.parse(draft)
        val edited = parsed.copy(documentDate = "2026-09-17")
        val restored = ReviewSavedState.restoreEdited(draft, requireNotNull(ReviewSavedState.encodeEditor(edited)))
        assertEquals("2026-09-17", restored?.documentDate)
        assertEquals(draft.extraction.id, restored?.extractionId)
    }

    @Test fun theEditedSaverRoundTripsAndFallsBackForAnotherExtractionOrGarbage() {
        val draft = draft()
        val fallback = ReviewedExtractionMapper.parse(draft)
        val saver = reviewEditedSaver(draft, fallback)
        assertNull("nothing edited means nothing saved", saver.saved(fallback))

        val edited = fallback.copy(medicines = fallback.medicines.map { it.copy(dose = "1.", checked = true) })
        val saved = requireNotNull(saver.saved(edited))
        assertEquals(edited.sameRows(), saver.restored(saved)?.sameRows())

        val other = draft(extractionId = "another")
        val otherFallback = ReviewedExtractionMapper.parse(other)
        assertEquals("edits for a different extraction are discarded", otherFallback, reviewEditedSaver(other, otherFallback).restored(saved))
        assertEquals(fallback, saver.restored("not a list"))
        assertEquals(fallback, saver.restored(arrayListOf("extraction", "{broken")))
    }

    @Test fun theEditedSaverAppliesTheSafetyFinishStep() {
        val draft = draft()
        val fallback = ReviewedExtractionMapper.parse(draft)
        val saver = reviewEditedSaver(draft, fallback) { it.copy(documentDate = "finished") }
        val saved = requireNotNull(saver.saved(fallback.copy(medicines = fallback.medicines.map { it.copy(dose = "9") })))
        assertEquals("finished", saver.restored(saved)?.documentDate)
    }

    @Test fun personCheckedSurvivesAConfigurationChange() {
        val saver = reviewPersonCheckedSaver("extraction", "person", token = "token-1")
        assertEquals(true, saver.restored(requireNotNull(saver.saved(true))))
        assertEquals(false, saver.restored(requireNotNull(saver.saved(false))))
    }

    @Test fun personCheckedIsNotRestoredAfterProcessDeathOrForAnotherDocumentOrOwner() {
        val saved = requireNotNull(reviewPersonCheckedSaver("extraction", "person", token = "token-1").saved(true))
        assertEquals("another process", false, reviewPersonCheckedSaver("extraction", "person", token = "token-2").restored(saved))
        assertEquals("another extraction", false, reviewPersonCheckedSaver("other", "person", token = "token-1").restored(saved))
        assertEquals("another owner", false, reviewPersonCheckedSaver("extraction", "someone-else", token = "token-1").restored(saved))
        assertEquals("no owner", false, reviewPersonCheckedSaver("extraction", null, token = "token-1").restored(saved))
        assertEquals("not a saved value", false, reviewPersonCheckedSaver("extraction", "person", token = "token-1").restored("true"))
    }

    @Test fun theProcessTokenChangesWhenAProcessIsSimulatedToDie() {
        val before = ReviewSavedState.processToken
        val saved = requireNotNull(reviewPersonCheckedSaver("extraction", "person").saved(true))
        assertEquals(true, reviewPersonCheckedSaver("extraction", "person").restored(saved))
        ReviewSavedState.simulateNewProcessForTest()
        assertTrue(before != ReviewSavedState.processToken)
        assertEquals(false, reviewPersonCheckedSaver("extraction", "person").restored(saved))
    }

    @Test fun visitCheckedIsKeyedToTheExtraction() {
        val saved = requireNotNull(reviewVisitCheckedSaver("extraction").saved(true))
        assertEquals(true, reviewVisitCheckedSaver("extraction").restored(saved))
        assertEquals(false, reviewVisitCheckedSaver("other").restored(saved))
    }

    @Test fun anExitChoiceIsSavedByName() {
        val saver = enumNameSaver<Direction>()
        assertEquals(Direction.Down, saver.restored(requireNotNull(saver.saved(Direction.Down))))
        assertNull(saver.saved(null))
        assertNull(saver.restored("Sideways"))
    }

    private enum class Direction { Up, Down }

    private companion object {
        const val RAW = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[{"nameVerbatim":"Tab Calpol","brand":"Calpol","salt":"Paracetamol","strength":"500 mg","doseAmount":1,"doseUnit":"tablet","frequencyCode":"BD","timesOfDay":["08:00","20:00"],"confidence":0.55}],"results":[{"testNameVerbatim":"ALT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9}]}"""
    }
}
