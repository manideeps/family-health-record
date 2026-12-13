package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SymptomDiaryRulesTest {
    private val audit = AuditStamp(1, 1, "test")
    private val today = LocalDate.of(2026, 9, 16)

    private fun entry(date: String = "2026-09-16", mdhaq: Double? = null) = SymptomEntry(
        id = "s1",
        personId = "p",
        date = date,
        painScore = 4.0,
        morningStiffnessMinutes = 30,
        fatigue = 3.0,
        patientGlobal = 4.0,
        mdhaqFunctionRaw = mdhaq,
        audit = audit,
    )

    @Test fun preparedEntryComputesRapid3WhenFunctionPresent() {
        val prepared = SymptomDiaryRules.preparedEntry(entry(mdhaq = 6.0), today)
        assertEquals(10.0, prepared.rapid3!!, 0.0001)
    }

    @Test fun preparedEntryRejectsFutureDates() {
        assertThrows(IllegalArgumentException::class.java) {
            SymptomDiaryRules.preparedEntry(entry(date = "2026-09-17"), today)
        }
    }

    @Test fun entryForDateFindsExistingRow() {
        val existing = entry()
        assertEquals(existing, SymptomDiaryRules.entryForDate(listOf(existing), "p", "2026-09-16"))
    }

    @Test fun preparedEntryRejectsJointCountsAboveTwentyEight() {
        assertThrows(IllegalArgumentException::class.java) {
            SymptomDiaryRules.preparedEntry(entry().copy(tenderJointCount = 29), today)
        }
    }
}
