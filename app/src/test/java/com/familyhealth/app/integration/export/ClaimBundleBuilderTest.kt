package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ClaimBundleBuilderTest {
    @get:Rule val temporary = TemporaryFolder()
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun person(id: String) = Person(id, id, dateOfBirth = "2000-01-01", colorArgb = 0L, audit = audit)

    private fun event(id: String, personId: String) =
        HealthEvent(id, personId, "Hospital stay", HealthEventType.HOSPITAL_STAY, "2025-02-01", audit = audit)

    private fun document(
        id: String,
        personId: String,
        eventId: String?,
        type: DocumentType,
        status: DocumentStatus = DocumentStatus.CONFIRMED,
        date: String = "2025-02-02",
    ): HealthDocument {
        val original = temporary.newFile("$id.pdf").apply { writeText("Original $id") }
        return HealthDocument(
            id, personId, type, id, date, episodeId = eventId, source = DocumentSource.FILE_PICKER,
            isBackfill = false, status = status, contentHash = id, pageCount = 1,
            originalMimeType = "application/pdf", originalLocalPath = original.absolutePath, audit = audit,
        )
    }

    @Test
    fun mergesOnlyConfirmedClaimDocumentsInDateOrder() {
        val billDoc = document("bill", "person", "stay", DocumentType.BILL)
        val rx = document("rx", "person", "stay", DocumentType.PRESCRIPTION, date = "2025-02-03")
        val lab = document("lab", "person", "stay", DocumentType.LAB_REPORT, date = "2025-02-04")
        val otherPerson = document("other", "other", "stay", DocumentType.BILL)
        val state = HealthState(
            people = listOf(person("person"), person("other")),
            events = listOf(event("stay", "person")),
            documents = listOf(lab, rx, billDoc, otherPerson),
            bills = listOf(
                Bill("b1", "person", billDoc.id, "2025-02-02", amount = 1200.0, currency = "INR", category = BillCategory.HOSPITAL, episodeId = "stay", audit = audit),
            ),
        )
        val export = ClaimBundleBuilder.build(state, "stay")
        assertEquals(listOf("bill", "rx", "lab"), export.entries.map { it.document.id })
        assertEquals(1200.0, export.entries.first().bill?.amount)
    }

    @Test
    fun rejectsWhenAnyClaimDocumentIsStillUnconfirmed() {
        val confirmed = document("bill", "person", "stay", DocumentType.BILL)
        val pending = document("rx", "person", "stay", DocumentType.PRESCRIPTION, status = DocumentStatus.NEEDS_REVIEW)
        val state = HealthState(
            people = listOf(person("person")),
            events = listOf(event("stay", "person")),
            documents = listOf(confirmed, pending),
        )
        assertTrue(runCatching { ClaimBundleBuilder.build(state, "stay") }.isFailure)
    }

    @Test
    fun rejectsWhenOriginalIsMissing() {
        val doc = document("bill", "person", "stay", DocumentType.BILL)
        File(doc.originalLocalPath).delete()
        val state = HealthState(
            people = listOf(person("person")),
            events = listOf(event("stay", "person")),
            documents = listOf(doc),
        )
        assertTrue(runCatching { ClaimBundleBuilder.build(state, "stay") }.isFailure)
    }

    @Test
    fun billsCsvIncludesLinkedRows() {
        val billDoc = document("bill", "person", "stay", DocumentType.BILL)
        val export = ClaimBundleExport(
            event = event("stay", "person"),
            person = person("person"),
            entries = listOf(ClaimBundleDocumentEntry(billDoc, null)),
            bills = listOf(
                Bill("b1", "person", billDoc.id, "2025-02-02", amount = 500.0, currency = "INR", category = BillCategory.PHARMACY, insuranceClaimStatus = ClaimStatus.TO_CLAIM, episodeId = "stay", audit = audit),
            ),
            generatedAt = 1,
            isSample = false,
        )
        val csv = ClaimBundleBuilder.billsCsv(export)
        assertTrue(csv.contains("TO_CLAIM"))
        assertTrue(csv.contains("500.0"))
    }

    @Test
    fun billsCsvCarriesFacilityCategoryAndLineItems() {
        val billDoc = document("bill", "person", "stay", DocumentType.BILL)
        val deleted = audit.copy(deletedAt = 9L)
        val export = ClaimBundleExport(
            event = event("stay", "person"),
            person = person("person"),
            entries = listOf(ClaimBundleDocumentEntry(billDoc, null)),
            bills = listOf(
                Bill("b1", "person", billDoc.id, "2025-02-02", facilityId = "f1", amount = 500.0, currency = "INR", category = BillCategory.PHARMACY, insuranceClaimStatus = ClaimStatus.TO_CLAIM, episodeId = "stay", audit = audit),
                Bill("b2", "person", "other-doc", "2025-02-03", amount = 1.0, category = BillCategory.OTHER, audit = deleted),
            ),
            generatedAt = 1,
            isSample = false,
            facilities = listOf(Facility("f1", "Main Pharmacy", FacilityType.PHARMACY, audit = audit)),
            billLineItems = listOf(
                BillLineItem("l2", "b1", 1, "Syrup", null, audit),
                BillLineItem("l1", "b1", 0, "Tablets", 120.5, audit),
                BillLineItem("l3", "b1", 2, "Gone", 9.0, deleted),
            ),
        )
        val lines = ClaimBundleBuilder.billsCsv(export).trim().split("\r\n")
        assertEquals(
            "\"date\",\"person\",\"facility\",\"category\",\"amount\",\"currency\",\"claim_status\",\"line_items\",\"document_id\",\"bill_id\"",
            lines[0],
        )
        assertEquals(2, lines.size)
        assertEquals(
            "\"2025-02-02\",\"person\",\"Main Pharmacy\",\"PHARMACY\",\"500.0\",\"INR\",\"TO_CLAIM\",\"Tablets: 120.5; Syrup\",\"bill\",\"b1\"",
            lines[1],
        )
    }

    @Test
    fun billsCsvGuardsEveryTextCellAgainstFormulaInjection() {
        val billDoc = document("bill", "person", "stay", DocumentType.BILL)
        val export = ClaimBundleExport(
            event = event("stay", "person"),
            person = Person("person", "=HYPERLINK(\"x\")", dateOfBirth = "2000-01-01", colorArgb = 0L, audit = audit),
            entries = listOf(ClaimBundleDocumentEntry(billDoc, null)),
            bills = listOf(
                Bill("b1", "person", billDoc.id, "2025-02-02", facilityId = "f1", amount = 5.0, category = BillCategory.OTHER, episodeId = "stay", audit = audit),
            ),
            generatedAt = 1,
            isSample = false,
            facilities = listOf(Facility("f1", "+cmd|calc", FacilityType.OTHER, audit = audit)),
            billLineItems = listOf(BillLineItem("l1", "b1", 0, "@SUM(A1)", 2.0, audit)),
        )
        val csv = ClaimBundleBuilder.billsCsv(export)
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"x\"\")\""))
        assertTrue(csv.contains("\"'+cmd|calc\""))
        assertTrue(csv.contains("\"'@SUM(A1): 2.0\""))
    }
}
