package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.GlucoseContext
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.TemperatureUnit
import com.familyhealth.app.domain.model.Visit
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalSource
import com.familyhealth.app.domain.model.VitalType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VitalRulesTest {
    private val person = Person(
        id = "child",
        name = "Sample",
        dateOfBirth = "2020-01-01",
        isChildOverride = true,
        colorArgb = 1,
        audit = AuditStamp(1, 1, "device"),
    )

    @Test fun bpRequiresDiastolicAndOrdering() {
        val vital = VitalRules.preparedForUpsert(
            Vital("v1", person.id, 0L, VitalType.BP, 120.0, 80.0, "mmHg", VitalSource.MANUAL, audit = person.audit),
            person,
        )
        assertEquals(80.0, vital.value2!!, 0.001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun bpRejectsMissingDiastolic() {
        VitalRules.preparedForUpsert(
            Vital("v1", person.id, 0L, VitalType.BP, 120.0, null, "mmHg", VitalSource.MANUAL, audit = person.audit),
            person,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun bpRejectsDiastolicAboveSystolic() {
        VitalRules.preparedForUpsert(
            Vital("v1", person.id, 0L, VitalType.BP, 80.0, 120.0, "mmHg", VitalSource.MANUAL, audit = person.audit),
            person,
        )
    }

    @Test fun tempUsesPersonUnitDefault() {
        assertEquals("F", VitalRules.defaultUnit(VitalType.TEMP, person))
        assertEquals("C", VitalRules.defaultUnit(VitalType.TEMP, person.copy(temperatureUnit = TemperatureUnit.CELSIUS)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun spo2RejectsAbove100() {
        VitalRules.preparedForUpsert(
            Vital("v1", person.id, 0L, VitalType.SPO2, 101.0, unit = "%", audit = person.audit),
            person,
        )
    }

    @Test fun glucoseKeepsItsContextAndOtherTypesDropIt() {
        val glucose = Vital("v1", person.id, 0L, VitalType.GLUCOSE, 96.0, unit = "mg/dL", glucoseContext = GlucoseContext.FASTING, audit = person.audit)
        assertEquals(GlucoseContext.FASTING, VitalRules.preparedForUpsert(glucose, person).glucoseContext)
        assertEquals(null, VitalRules.preparedForUpsert(glucose.copy(glucoseContext = null), person).glucoseContext)

        val weight = Vital("v2", person.id, 0L, VitalType.WEIGHT, 20.0, unit = "kg", glucoseContext = GlucoseContext.RANDOM, audit = person.audit)
        assertEquals(null, VitalRules.preparedForUpsert(weight, person).glucoseContext)
    }

    @Test fun formatSummaryShowsBpPair() {
        val summary = VitalRules.formatSummary(
            Vital("v1", person.id, 0L, VitalType.BP, 118.0, 76.0, "mmHg", audit = person.audit),
        )
        assertEquals("118/76 mmHg", summary)
    }

    private fun weight(visitId: String? = null, documentId: String? = null) =
        Vital("v1", person.id, 0L, VitalType.WEIGHT, 20.0, unit = "kg", visitId = visitId, documentId = documentId, audit = person.audit)

    private fun visit(id: String = "visit1", personId: String = person.id, date: String = "2026-10-12", deleted: Boolean = false) =
        Visit(id, personId, date = date, audit = person.audit.copy(deletedAt = if (deleted) 5L else null))

    private fun document(id: String = "doc1", personId: String = person.id, date: String = "2026-10-12", deleted: Boolean = false) = HealthDocument(
        id = id, personId = personId, type = DocumentType.OTHER, title = "Title $id", documentDate = date,
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "hash",
        pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "x",
        audit = person.audit.copy(deletedAt = if (deleted) 5L else null),
    )

    @Test fun aLinkToThisPersonsVisitOrDocumentIsAccepted() {
        VitalRules.requireValidLinks(weight(visitId = "visit1"), visit(), null)
        VitalRules.requireValidLinks(weight(documentId = "doc1"), null, document())
        VitalRules.requireValidLinks(weight(), null, null)
    }

    @Test fun aLinkToAnotherPersonsVisitOrDocumentIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            VitalRules.requireValidLinks(weight(visitId = "visit1"), visit(personId = "someone-else"), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VitalRules.requireValidLinks(weight(documentId = "doc1"), null, document(personId = "someone-else"))
        }
    }

    @Test fun aLinkToAMissingOrDeletedVisitOrDocumentIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { VitalRules.requireValidLinks(weight(visitId = "visit1"), null, null) }
        assertThrows(IllegalArgumentException::class.java) { VitalRules.requireValidLinks(weight(visitId = "visit1"), visit(deleted = true), null) }
        assertThrows(IllegalArgumentException::class.java) { VitalRules.requireValidLinks(weight(documentId = "doc1"), null, document(deleted = true)) }
        assertThrows(IllegalArgumentException::class.java) { VitalRules.requireValidLinks(weight(visitId = "visit1"), visit(id = "other"), null) }
    }

    @Test fun linkChoicesAreThisPersonsNewestNonDeletedAndCapped() {
        val visits = listOf(
            visit("old", date = "2026-01-01"), visit("new", date = "2026-10-12"), visit("gone", date = "2026-11-01", deleted = true),
            visit("theirs", personId = "someone-else", date = "2026-12-01"),
        ) + (1..10).map { visit("v$it", date = "2026-03-%02d".format(it)) }
        val offered = VitalRules.linkableVisits(visits, person.id)
        assertEquals(VitalRules.LINK_CHOICE_LIMIT, offered.size)
        assertEquals("new", offered.first().id)
        assertEquals(listOf("new"), VitalRules.linkableVisits(visits, person.id, limit = 1).map { it.id })

        val documents = listOf(document("a", date = "2026-02-01"), document("b", date = "2026-05-01"), document("c", deleted = true), document("d", personId = "someone-else"))
        assertEquals(listOf("b", "a"), VitalRules.linkableDocuments(documents, person.id).map { it.id })
    }
}
