package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentInboxStateTest {
    private fun state(status: DocumentStatus, code: String? = null) = DocumentInboxState.of(status, code)

    @Test fun nonFailedStatusesMapOneToOne() {
        assertEquals(DocumentInboxState.NotReadYet, state(DocumentStatus.CAPTURED))
        assertEquals(DocumentInboxState.Reading, state(DocumentStatus.EXTRACTING))
        assertEquals(DocumentInboxState.NeedsReview, state(DocumentStatus.NEEDS_REVIEW))
        assertEquals(DocumentInboxState.Saved, state(DocumentStatus.CONFIRMED))
    }

    @Test fun aStoredCodeIsIgnoredUnlessTheDocumentFailed() {
        assertEquals(DocumentInboxState.Reading, state(DocumentStatus.EXTRACTING, "configuration"))
        assertEquals(DocumentInboxState.Saved, state(DocumentStatus.CONFIRMED, "transient_network"))
    }

    @Test fun configurationMeansNoAiKey() {
        assertEquals(DocumentInboxState.Failed(DocumentFailure.NoAiKey), state(DocumentStatus.FAILED, "configuration"))
    }

    @Test fun everyAuthenticationStatusMeansTheKeyWasRejected() {
        listOf("authentication_401", "authentication_403", "authentication_400").forEach { code ->
            assertEquals(code, DocumentInboxState.Failed(DocumentFailure.AiKeyRejected), state(DocumentStatus.FAILED, code))
        }
    }

    @Test fun aTransientNetworkFailureMeansOffline() {
        assertEquals(DocumentInboxState.Failed(DocumentFailure.Offline), state(DocumentStatus.FAILED, "transient_network"))
    }

    @Test fun otherTransientStatusesAndEverythingElseCouldNotBeRead() {
        listOf("transient_503", "transient_429", "transient_500", "invalid_request_400", "invalid_request_404", "prepare_or_response", "something_new", "", null)
            .forEach { code -> assertEquals(code, DocumentInboxState.CouldntRead, state(DocumentStatus.FAILED, code)) }
    }

    @Test fun theNearMissCodesDoNotCountAsKeyProblems() {
        assertEquals(DocumentInboxState.CouldntRead, state(DocumentStatus.FAILED, "authentication"))
        assertEquals(DocumentInboxState.CouldntRead, state(DocumentStatus.FAILED, "configuration_x"))
        assertEquals(DocumentInboxState.CouldntRead, state(DocumentStatus.FAILED, "transient_network_x"))
    }

    @Test fun eachStateOffersItsOneAction() {
        assertEquals(DocumentAction.Read, DocumentInboxState.NotReadYet.action)
        assertEquals(DocumentAction.None, DocumentInboxState.Reading.action)
        assertEquals(DocumentAction.Review, DocumentInboxState.NeedsReview.action)
        assertEquals(DocumentAction.None, DocumentInboxState.Saved.action)
        assertEquals(DocumentAction.Retry, DocumentInboxState.CouldntRead.action)
        assertEquals(DocumentAction.Retry, DocumentInboxState.Failed(DocumentFailure.Offline).action)
        assertEquals(DocumentAction.SetUp, DocumentInboxState.Failed(DocumentFailure.NoAiKey).action)
        assertEquals(DocumentAction.SetUp, DocumentInboxState.Failed(DocumentFailure.AiKeyRejected).action)
    }

    @Test fun onlyReadingAndFailedStatesNeedAttentionInTheInbox() {
        assertTrue(DocumentInboxState.Reading.needsAttention)
        assertTrue(DocumentInboxState.CouldntRead.needsAttention)
        DocumentFailure.entries.forEach { assertTrue(DocumentInboxState.Failed(it).needsAttention) }
        assertFalse(DocumentInboxState.NotReadYet.needsAttention)
        assertFalse(DocumentInboxState.NeedsReview.needsAttention)
        assertFalse(DocumentInboxState.Saved.needsAttention)
    }

    @Test fun aDocumentMapsThroughItsStatusAndStoredCode() {
        val document = HealthDocument(
            id = "d", personId = "p", type = DocumentType.OTHER, title = "t", documentDate = "2026-10-01",
            source = DocumentSource.CAMERA, isBackfill = false, status = DocumentStatus.FAILED, contentHash = "h", pageCount = 1,
            originalMimeType = "image/jpeg", originalLocalPath = "x", audit = AuditStamp(1, 1, "d"), lastErrorCode = "configuration",
        )
        assertEquals(DocumentInboxState.Failed(DocumentFailure.NoAiKey), DocumentInboxState.of(document))
        assertEquals(DocumentInboxState.CouldntRead, DocumentInboxState.of(document.copy(lastErrorCode = null)))
    }
}
