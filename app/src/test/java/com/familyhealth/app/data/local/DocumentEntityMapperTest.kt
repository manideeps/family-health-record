package com.familyhealth.app.data.local

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The failure reason survives a Room round trip and ordinary saves, and never outlives the FAILED status. */
class DocumentEntityMapperTest {
    private val syncJson = Json { encodeDefaults = true }

    private fun document(status: DocumentStatus, code: String? = null) = HealthDocument(
        id = "d1", personId = "p1", type = DocumentType.LAB_REPORT, title = "Report", documentDate = "2026-10-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = status, contentHash = "h", pageCount = 1,
        originalMimeType = "application/pdf", originalLocalPath = "/tmp/x.pdf", audit = AuditStamp(1, 2, "device"),
        lastErrorCode = code,
    )

    @Test fun aFailedDocumentKeepsItsCodeThroughTheEntity() {
        val entity = document(DocumentStatus.FAILED, "configuration").entity()
        assertEquals("configuration", entity.lastErrorCode)
        assertEquals("configuration", entity.domain().lastErrorCode)
    }

    @Test fun savingAReadFailedDocumentAgainPreservesTheCode() {
        // The repository reads a row, copies it (a metadata or page edit changes other fields) and writes it back.
        val stored = document(DocumentStatus.FAILED, "transient_network").entity().domain()
        val edited = stored.copy(title = "Renamed", tags = listOf("kidney"))
        assertEquals("transient_network", edited.entity().lastErrorCode)
    }

    @Test fun anyStatusChangeAwayFromFailedDropsTheCode() {
        val failed = document(DocumentStatus.FAILED, "authentication_401")
        listOf(DocumentStatus.CAPTURED, DocumentStatus.EXTRACTING, DocumentStatus.NEEDS_REVIEW, DocumentStatus.CONFIRMED).forEach { next ->
            assertNull("$next", failed.copy(status = next).entity().lastErrorCode)
        }
    }

    @Test fun aDocumentWithoutAFailureStoresNull() {
        assertNull(document(DocumentStatus.CAPTURED).entity().lastErrorCode)
        assertNull(document(DocumentStatus.FAILED).entity().lastErrorCode)
        assertNull(document(DocumentStatus.FAILED).entity().domain().lastErrorCode)
    }

    @Test fun theCodeIsDeviceLocalAndNeverSynced() {
        val json = syncJson.encodeToString(document(DocumentStatus.FAILED, "configuration"))
        assertFalse(json, json.contains("lastErrorCode"))
        assertFalse(json, json.contains("configuration"))
    }
}
