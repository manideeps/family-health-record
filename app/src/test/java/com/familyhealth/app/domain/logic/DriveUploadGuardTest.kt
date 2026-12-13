package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DriveUploadGuardTest {
    @get:Rule val folder = TemporaryFolder()

    private val audit = AuditStamp(1L, 1L, "device")
    private val original = "/files/documents/doc-1/original.pdf"
    private val searchable = "/files/documents/doc-1/searchable.pdf"
    private val document = HealthDocument(
        id = "doc-1", personId = "p", type = DocumentType.OTHER, title = "T", documentDate = "2026-01-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "h",
        pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = original, audit = audit,
    )

    @Test fun `a document captured here uploads from its original`() {
        assertTrue(DriveUploadGuard.canUpload(document) { it == original })
    }

    @Test fun `a path string from another phone is not a file here so nothing uploads`() {
        assertFalse(DriveUploadGuard.canUpload(document) { false })
        assertFalse(DriveUploadGuard.canUpload(document.copy(searchablePdfPath = searchable)) { false })
    }

    @Test fun `the searchable pdf alone is enough when it is here`() {
        val withPdf = document.copy(searchablePdfPath = searchable)
        assertTrue(DriveUploadGuard.canUpload(withPdf) { it == searchable })
    }

    @Test fun `a searchable path that is not a file here falls back to the original`() {
        val withPdf = document.copy(searchablePdfPath = searchable)
        assertTrue(DriveUploadGuard.canUpload(withPdf) { it == original })
        assertFalse(DriveUploadGuard.canUpload(withPdf) { it == "/somewhere/else" })
    }

    @Test fun `a non blank path is not enough, the default check is File isFile`() {
        val real = folder.newFile("original.pdf")
        assertTrue(DriveUploadGuard.canUpload(document.copy(originalLocalPath = real.absolutePath)))
        assertFalse("A directory is not a file", DriveUploadGuard.canUpload(document.copy(originalLocalPath = folder.root.absolutePath)))
        assertFalse(DriveUploadGuard.canUpload(document.copy(originalLocalPath = File(folder.root, "missing.pdf").absolutePath)))
    }
}
