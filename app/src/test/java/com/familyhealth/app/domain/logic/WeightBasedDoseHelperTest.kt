package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class WeightBasedDoseHelperTest {
    private val audit = AuditStamp(1, 1, "test")
    private val child = Person("child", "Anaya", dateOfBirth = "2024-06-01", isChildOverride = true, colorArgb = 1, audit = audit)
    private val adult = child.copy(isChildOverride = false)
    private val plan = MedicationPlan(
        "plan", child.id, medicineId = "med", label = "Paracetamol", doseAmount = 5.0, doseUnit = "ml",
        scheduleType = ScheduleType.AS_NEEDED, startDate = "2026-09-01", doseMgPerKg = 15.0,
        concentrationMgPerMl = 120.0, weightDoseDoctorName = "Patel", weightDoseNoteDate = "2026-08-01", audit = audit,
    )

    @Test fun computeMlFromLatestWeight() {
        val weight = Vital("w", child.id, 1, VitalType.WEIGHT, 10.0, unit = "kg", audit = audit)
        val computed = WeightBasedDoseHelper.compute(plan, requireNotNull(WeightBasedDoseHelper.latestWeightKg(listOf(weight), child.id)))
        assertEquals(150.0, computed!!.doseMg, 0.001)
        assertEquals(1.25, computed.doseMl, 0.001)
        assertTrue(WeightBasedDoseHelper.attributionLine(plan)!!.contains("Dr Patel"))
    }

    @Test fun missingEitherNumericInputDoesNotCompute() {
        assertNull(WeightBasedDoseHelper.compute(plan.copy(concentrationMgPerMl = null), 10.0))
        assertNull(WeightBasedDoseHelper.compute(plan.copy(doseMgPerKg = null), 10.0))
    }

    @Test fun validateDraftRequiresCompleteChildAsNeededFields() {
        WeightBasedDoseHelper.validateDraft(ScheduleType.AS_NEEDED, true, null, null, null, null)
        assertTrue(runCatching {
            WeightBasedDoseHelper.validateDraft(ScheduleType.AS_NEEDED, true, 10.0, null, null, null)
        }.isFailure)
        WeightBasedDoseHelper.validateDraft(
            ScheduleType.AS_NEEDED, true, 10.0, 120.0, "Patel", "2026-08-01",
        )
        assertTrue(runCatching {
            WeightBasedDoseHelper.validateDraft(ScheduleType.DAILY, false, 10.0, 120.0, "Patel", "2026-08-01")
        }.isFailure)
    }

    @Test fun rejectsNonChildPerson() {
        assertFalse(WeightBasedDoseHelper.eligiblePerson(adult))
    }
}
