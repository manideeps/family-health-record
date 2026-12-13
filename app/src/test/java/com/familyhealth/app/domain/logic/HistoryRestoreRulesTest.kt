package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class HistoryRestoreRulesTest {
    private val wholeRow = "{\"id\":\"v1\",\"personId\":\"p\",\"value1\":70.0,\"audit\":{\"createdAt\":1,\"updatedAt\":2,\"updatedBy\":\"d\",\"hlc\":9}}"

    private fun entry(
        sequence: Long,
        type: String = "Vital",
        id: String = "v1",
        operation: String = "UPSERT",
        patch: String = wholeRow,
    ) = AuditEntry(sequence, type, id, operation, patch, sequence * 1_000L, "phone-a", "Phone A")

    @Test
    fun whitelistIsExactlyTheWholeRowTypes() {
        assertEquals(
            setOf(
                "Vital", "LabResult", "LabReport", "MedicalOrder", "Allergy", "Condition", "Doctor", "Facility",
                "HealthEvent", "Visit", "Bill", "Person", "Immunization", "SymptomEntry",
            ),
            HistoryRestoreRules.restorableTypes,
        )
    }

    @Test
    fun derivedAndRegeneratedTypesAreNeverRestorable() {
        listOf(
            "AppMeta", "LabRangeNotice", "InventoryEvent", "InventoryItem", "DoseEvent", "Reminder",
            "MedicationPlan", "Document", "DocumentPage", "Extraction", "Medicine", "Appointment", "StandingOrder",
        ).forEach { type ->
            assertFalse(type, HistoryRestoreRules.isRestorableType(type))
            assertEquals(type, HistoryRestoreRules.NOT_RESTORABLE_TYPE, HistoryRestoreRules.refusalFor(type, "UPSERT", wholeRow))
        }
    }

    @Test
    fun aWholeRowUpsertOfAListedTypeIsRestorable() {
        HistoryRestoreRules.restorableTypes.forEach { type ->
            assertNull(type, HistoryRestoreRules.refusalFor(type, "UPSERT", wholeRow))
        }
    }

    @Test
    fun aDeleteIsRefusedEvenWhenItHoldsTheWholeRow() {
        assertEquals(HistoryRestoreRules.NOT_AN_EDIT, HistoryRestoreRules.refusalFor("Vital", "DELETE", wholeRow))
        assertEquals(HistoryRestoreRules.NOT_AN_EDIT, HistoryRestoreRules.refusalFor("Allergy", "DELETE", "{\"deletedAt\":123}"))
    }

    @Test
    fun aPartialOrUnreadablePatchIsRefused() {
        assertEquals(HistoryRestoreRules.PARTIAL_CHANGE, HistoryRestoreRules.refusalFor("Bill", "UPSERT", "{\"insuranceClaimStatus\":\"SETTLED\"}"))
        assertEquals(HistoryRestoreRules.PARTIAL_CHANGE, HistoryRestoreRules.refusalFor("Bill", "UPSERT", "{\"id\":\"b\"}"))
        assertEquals(HistoryRestoreRules.PARTIAL_CHANGE, HistoryRestoreRules.refusalFor("Bill", "UPSERT", "not json"))
        assertEquals(HistoryRestoreRules.PARTIAL_CHANGE, HistoryRestoreRules.refusalFor("Bill", "UPSERT", ""))
        assertEquals(HistoryRestoreRules.PARTIAL_CHANGE, HistoryRestoreRules.refusalFor("Bill", "UPSERT", "[1,2]"))
    }

    @Test
    fun theNewestVersionIsNotOffered() {
        val older = entry(1)
        val newest = entry(2)
        assertTrue(HistoryRestoreRules.isOffered(older, newest))
        assertFalse(HistoryRestoreRules.isOffered(newest, newest))
    }

    @Test
    fun nothingIsOfferedWhenTheRecordWasRemovedAfterwards() {
        val removal = entry(3, operation = "DELETE")
        assertFalse(HistoryRestoreRules.isOffered(entry(1), removal))
        assertFalse(HistoryRestoreRules.isOffered(entry(2), removal))
    }

    @Test
    fun aRemovalEntryAndAPartialEntryAreNeverOffered() {
        val newest = entry(5)
        assertFalse(HistoryRestoreRules.isOffered(entry(1, operation = "DELETE"), newest))
        assertFalse(HistoryRestoreRules.isOffered(entry(2, patch = "{\"state\":\"DONE\"}"), newest))
        assertFalse(HistoryRestoreRules.isOffered(entry(3, type = "MedicationPlan"), entry(5, type = "MedicationPlan")))
    }

    @Test
    fun historyRowsCarryTheSequenceAndOnlyOlderVersionsAreRestorable() {
        val rows = AuditHistory.forEntity(listOf(entry(1), entry(2), entry(3)), "Vital", "v1", ZoneId.of("UTC"))
        assertEquals(listOf(3L, 2L, 1L), rows.map { it.sequence })
        assertEquals(listOf(false, true, true), rows.map { it.restorable })
    }

    @Test
    fun historyRowsOfAnUnlistedTypeOrAfterARemovalOfferNothing() {
        val plan = AuditHistory.forEntity(listOf(entry(1, type = "MedicationPlan", id = "p"), entry(2, type = "MedicationPlan", id = "p")), "MedicationPlan", "p", ZoneId.of("UTC"))
        assertTrue(plan.none { it.restorable })
        val removed = AuditHistory.forEntity(listOf(entry(1), entry(2, operation = "DELETE")), "Vital", "v1", ZoneId.of("UTC"))
        assertTrue(removed.none { it.restorable })
        val household = AuditHistory.recentHousehold(listOf(entry(1), entry(2)), zone = ZoneId.of("UTC"))
        assertTrue(household.none { it.restorable })
    }
}
