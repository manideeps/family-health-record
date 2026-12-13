package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class LabPanelSuggestionsTest {
    private val audit = AuditStamp(1, 1, "device")
    private val catalog = listOf(
        LabTest("HB", displayName = "Haemoglobin", category = "Haematology"),
        LabTest("RBC", displayName = "Red blood cell count", category = "Haematology"),
        LabTest("WBC", displayName = "Total leucocyte count", category = "Haematology"),
        LabTest("PLT", displayName = "Platelet count", category = "Haematology"),
        LabTest("NEUT", displayName = "Neutrophils", category = "Haematology"),
        LabTest("LYMPH", displayName = "Lymphocytes", category = "Haematology"),
        LabTest("ESR", displayName = "Erythrocyte sedimentation rate", category = "Inflammation"),
        LabTest(
            "CBC", displayName = "Complete blood count", category = "Panel",
            valueType = LabValueType.TEXT, isPanel = true,
            panelMembers = listOf("HB", "RBC", "WBC", "PLT", "NEUT", "LYMPH"), chartable = false,
        ),
    )

    private fun order(id: String, code: String, appointmentId: String = "appt") = MedicalOrder(
        id = id,
        appointmentId = appointmentId,
        personId = "person",
        kind = OrderKind.LAB_TEST,
        labTestCode = code,
        freeText = code,
        audit = audit,
    )

    @Test fun proposalsSuggestWhenMostMembersAlreadyListed() {
        val orders = listOf("HB", "RBC", "WBC", "PLT", "NEUT").mapIndexed { index, code -> order("o$index", code) }
        val proposals = LabPanelSuggestions.proposals("appt", orders, catalog)
        assertEquals(1, proposals.size)
        assertEquals("CBC", proposals.first().panelCode)
        assertEquals("CBC: 5 of 6", proposals.first().summary.substringBefore(" parts"))
    }

    @Test fun proposalsSkipWhenPanelAlreadyPresent() {
        val orders = listOf(order("panel", "CBC"), order("extra", "ESR"))
        assertTrue(LabPanelSuggestions.proposals("appt", orders, catalog).isEmpty())
    }

    @Test fun suggestForTextsRequiresTwoMatchingMembers() {
        assertTrue(LabPanelSuggestions.suggestForTexts(listOf("HB", "RBC", "WBC", "PLT", "NEUT"), catalog).isNotEmpty())
        assertTrue(LabPanelSuggestions.suggestForTexts(listOf("HB", "ESR"), catalog).isEmpty())
    }

    @Test fun consolidateTextsReplacesMemberLinesWithPanelCode() {
        val consolidated = LabPanelSuggestions.consolidateTexts(
            listOf("HB", "RBC", "WBC", "PLT", "NEUT", "ESR"),
            "CBC",
            catalog,
        )
        assertEquals(listOf("CBC", "ESR"), consolidated)
    }

    @Test fun attachOrderIdIsStable() {
        assertEquals(
            LabPanelSuggestions.attachOrderId("CBC", "appt"),
            LabPanelSuggestions.attachOrderId("CBC", "appt"),
        )
    }
}
