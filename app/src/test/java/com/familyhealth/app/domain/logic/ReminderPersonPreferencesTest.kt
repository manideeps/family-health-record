package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ReminderPersonPreferencesTest {
    private val audit = AuditStamp(1, 1, "device")

    private fun reminder(personId: String) = Reminder(
        id = "r-$personId",
        personId = personId,
        kind = ReminderKind.DOSE,
        refId = "plan",
        fireAt = 1,
        message = "Dose",
        audit = audit,
    )

    @Test fun resolveDefaultsMissingKeysToEnabled() {
        val resolved = ReminderPersonPreferences.resolve(listOf("a", "b"), mapOf("a" to false))
        assertTrue(resolved["b"] == true)
        assertFalse(resolved["a"]!!)
    }

    @Test fun filterRemovesDisabledPersonReminders() {
        val reminders = listOf(reminder("wife"), reminder("child"))
        val filtered = ReminderPersonPreferences.filter(
            reminders,
            mapOf("wife" to true, "child" to false),
        )
        assertEquals(listOf("wife"), filtered.map { it.personId })
    }

    @Test fun enabledPersonIdsReturnsOnlyTrueEntries() {
        assertEquals(setOf("me"), ReminderPersonPreferences.enabledPersonIds(mapOf("me" to true, "other" to false)))
    }
}
