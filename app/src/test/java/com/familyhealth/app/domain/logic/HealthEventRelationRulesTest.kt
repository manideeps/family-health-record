package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.model.HealthEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthEventRelationRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun event(id: String, personId: String, related: String? = null) =
        HealthEvent(id, personId, "Event $id", HealthEventType.OTHER, "2025-01-01", relatedEventId = related, audit = audit)

    @Test
    fun allowsSamePersonAndCrossPersonRelations() {
        val first = event("a", "person")
        val second = event("b", "person", "a")
        val baby = event("baby", "child", "a")
        HealthEventRelationRules.validateRelation(second, "a", listOf(first, second, baby))
        HealthEventRelationRules.validateRelation(baby, "a", listOf(first, second, baby))
        assertEquals(HealthEventRelationScope.SAME_PERSON, HealthEventRelationRules.scope(second, first))
        assertEquals(HealthEventRelationScope.OTHER_PERSON, HealthEventRelationRules.scope(baby, first))
    }

    @Test
    fun rejectsSelfAndUnknownRelations() {
        val first = event("a", "person")
        assertTrue(runCatching { HealthEventRelationRules.validateRelation(first, "a", listOf(first)) }.isFailure)
        assertTrue(runCatching { HealthEventRelationRules.validateRelation(first, "missing", listOf(first)) }.isFailure)
    }

    @Test
    fun groupsCandidatesByOwnerScope() {
        val mother = event("delivery", "mother")
        val baby = event("birth", "baby")
        val surgery = event("surgery", "mother")
        val (samePerson, otherPerson) = HealthEventRelationRules.candidateGroups(mother, listOf(mother, baby, surgery))
        assertEquals(listOf("surgery"), samePerson.map(HealthEvent::id))
        assertEquals(listOf("birth"), otherPerson.map(HealthEvent::id))
    }
}
