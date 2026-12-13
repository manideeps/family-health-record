package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OrderFulfilmentTest {
    private val audit = AuditStamp(1, 1, "test")
    private val catalog = listOf(
        LabTest("HB", displayName = "Haemoglobin", category = "Haematology", canonicalUnit = "g/dL"),
        LabTest("RBC", displayName = "Red blood cell count", category = "Haematology"),
        LabTest("WBC", displayName = "Total leucocyte count", category = "Haematology"),
        LabTest("PLT", displayName = "Platelet count", category = "Haematology"),
        LabTest("NEUT", displayName = "Neutrophils", category = "Haematology"),
        LabTest("LYMPH", displayName = "Lymphocytes", category = "Haematology"),
        LabTest("CRP", displayName = "C-reactive protein", category = "Inflammation", canonicalUnit = "mg/L"),
        LabTest(
            "CBC", displayName = "Complete blood count", category = "Panel",
            valueType = LabValueType.TEXT, isPanel = true,
            panelMembers = listOf("HB", "RBC", "WBC", "PLT", "NEUT", "LYMPH"), chartable = false,
        ),
        LabTest(
            "LFT", displayName = "Liver function tests", category = "Panel",
            valueType = LabValueType.TEXT, isPanel = true,
            panelMembers = listOf("ALT", "AST"), chartable = false,
        ),
    )

    private fun appointment(id: String, personId: String, date: String, sourceVisitId: String? = null) = Appointment(
        id, personId, date = date, sourceVisitId = sourceVisitId, audit = audit,
    )

    private fun order(
        id: String,
        appointmentId: String,
        personId: String,
        code: String? = null,
        text: String = code ?: "Test",
        sourceDocumentId: String? = null,
    ) = MedicalOrder(
        id, appointmentId, personId, OrderKind.LAB_TEST, code, text, audit = audit, sourceDocumentId = sourceDocumentId,
    )

    private fun document(id: String, personId: String, date: String) = HealthDocument(
        id, personId, DocumentType.VISIT_SHEET, "Visit", date,
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED,
        contentHash = id, pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/tmp/$id", audit = audit,
    )

    private fun visit(id: String, personId: String, date: String) = Visit(
        id, personId, date = date, documentIds = emptyList(), audit = audit,
    )

    @Test fun panelCoverageRequiresSeventyPercent() {
        val partial = OrderFulfilment.matchCoverage("CBC", catalog, setOf("HB", "RBC", "WBC", "PLT"))
        assertNull(partial)
        val match = OrderFulfilment.matchCoverage("CBC", catalog, setOf("HB", "RBC", "WBC", "PLT", "NEUT"))
        assertNotNull(match)
        assertEquals("CBC: 5 of 6", match!!.summary)
        assertNull(OrderFulfilment.matchCoverage("CBC", catalog, setOf("HB", "RBC", "WBC")))
    }

    @Test fun exactCodeMatchesSingleAnalyteOrder() {
        val match = OrderFulfilment.matchCoverage("CRP", catalog, setOf("CRP", "ESR"))
        assertEquals("CRP", match?.summary)
    }

    @Test fun suggestRequiresSampleAfterSourceVisitAndAppointmentWindow() {
        val personId = "person"
        val appt = appointment("appt", personId, "2026-10-14", sourceVisitId = "visit")
        val sourceDoc = document("source-doc", personId, "2026-09-16")
        val pending = order("order-cbc", "appt", personId, "CBC", "CBC", sourceDocumentId = "source-doc")
        val context = OrderFulfilmentContext(
            personId = personId,
            sampleDate = LocalDate.parse("2026-10-05"),
            resultCodes = setOf("HB", "RBC", "WBC", "PLT", "NEUT", "LYMPH"),
            orders = listOf(pending),
            appointments = listOf(appt),
            catalog = catalog,
            documents = mapOf(sourceDoc.id to sourceDoc),
            visits = mapOf("visit" to visit("visit", personId, "2026-09-16")),
        )
        val eligible = OrderFulfilment.suggest(context).single()
        assertTrue(eligible.eligible)
        assertEquals("CBC: 6 of 6", eligible.match.summary)

        val tooEarly = context.copy(sampleDate = LocalDate.parse("2026-09-16"))
        assertFalse(OrderFulfilment.suggest(tooEarly).single().eligible)

        val outsideWindow = context.copy(sampleDate = LocalDate.parse("2026-08-01"))
        assertFalse(OrderFulfilment.suggest(outsideWindow).single().eligible)
    }

    @Test fun suggestIgnoresOtherPatientsAndCompletedOrders() {
        val personId = "person"
        val appt = appointment("appt", personId, "2026-10-14", sourceVisitId = "visit")
        val done = order("done", "appt", personId, "CRP", "CRP").copy(
            status = OrderStatus.DONE, sourceDocumentId = "source-doc",
        )
        val otherPerson = order("other", "appt", "other", "CRP", "CRP", sourceDocumentId = "source-doc")
        val context = OrderFulfilmentContext(
            personId = personId,
            sampleDate = LocalDate.parse("2026-10-05"),
            resultCodes = setOf("CRP"),
            orders = listOf(done, otherPerson, order("pending", "appt", personId, "CRP", "CRP", sourceDocumentId = "source-doc")),
            appointments = listOf(appt),
            catalog = catalog,
            documents = mapOf("source-doc" to document("source-doc", personId, "2026-09-16")),
            visits = mapOf("visit" to visit("visit", personId, "2026-09-16")),
        )
        assertEquals(1, OrderFulfilment.suggest(context).size)
        assertEquals("pending", OrderFulfilment.suggest(context).single().order.id)
    }

    @Test fun resolveOrderCodeUsesCatalogAliases() {
        assertEquals("CBC", OrderFulfilment.resolveOrderCode(order("o", "a", "p", text = "Complete blood count"), catalog))
        assertEquals("LFT", OrderFulfilment.resolveOrderCode(order("o", "a", "p", text = "LFT"), catalog))
    }
}
