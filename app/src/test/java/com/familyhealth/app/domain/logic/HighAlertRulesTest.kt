package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HighAlertRulesTest {
    private val audit = AuditStamp(1, 1, "device")

    private fun medicine(salt: String, brand: String? = null) =
        Medicine("m", brandName = brand, salt = salt, strength = "2.5 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun plan(type: ScheduleType, days: List<Int> = emptyList()) = MedicationPlan(
        "p", "person", medicineId = "m", label = "Recorded label", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = type, times = listOf("20:00"), daysOfWeek = days, startDate = "2026-11-02", audit = audit,
    )

    @Test fun matchesBySaltWholeWordIgnoringCaseAndBrand() {
        assertTrue(HighAlertRules.isHighAlert(medicine("Methotrexate")))
        assertTrue(HighAlertRules.isHighAlert(medicine("methotrexate sodium", brand = "Folitrax")))
        assertTrue(HighAlertRules.isHighAlert(medicine("METHOTREXATE (as sodium)")))
    }

    @Test fun ignoresBrandOrLabelWithoutTheSaltAndUnrelatedSalts() {
        assertFalse(HighAlertRules.isHighAlert(medicine("Folic acid", brand = "Folitrax-like name")))
        assertFalse(HighAlertRules.isHighAlert(medicine("Hydroxychloroquine")))
        assertFalse(HighAlertRules.isHighAlert(medicine("notmethotrexate")))
        assertFalse(HighAlertRules.isHighAlert(null))
    }

    @Test fun scheduledDaysForWeeklyAndRestrictedDailyPlans() {
        assertEquals(listOf(1), HighAlertRules.scheduledDays(plan(ScheduleType.WEEKLY, listOf(1))))
        assertEquals(listOf(1, 4), HighAlertRules.scheduledDays(plan(ScheduleType.WEEKLY, listOf(4, 1, 4, 9))))
        assertEquals(listOf(2, 3, 4, 5, 6, 7), HighAlertRules.scheduledDays(plan(ScheduleType.DAILY, listOf(2, 3, 4, 5, 6, 7))))
        assertEquals(emptyList<Int>(), HighAlertRules.scheduledDays(plan(ScheduleType.DAILY)))
        assertEquals(emptyList<Int>(), HighAlertRules.scheduledDays(plan(ScheduleType.DAILY, (1..7).toList())))
    }

    @Test fun reviewRowUsesTheEffectiveSaltThatWillBeStored() {
        assertEquals("Folic acid", HighAlertRules.effectiveSalt("Folic acid", "Methotrexate 7.5"))
        assertEquals("Methotrexate 7.5", HighAlertRules.effectiveSalt("", "Methotrexate 7.5"))
        assertEquals("Methotrexate 7.5", HighAlertRules.effectiveSalt("   ", "Methotrexate 7.5"))
        assertTrue(HighAlertRules.isHighAlertReviewRow("Methotrexate", "Folitrax"))
        assertTrue(HighAlertRules.isHighAlertReviewRow("", "Methotrexate 7.5"))
        assertFalse(HighAlertRules.isHighAlertReviewRow("Folic acid", "Methotrexate 7.5"))
        assertFalse(HighAlertRules.isHighAlertReviewRow("", "Folitrax"))
    }

    @Test fun nameSayingHighAlertWithADifferentSaltIsFlaggedAsAMismatch() {
        assertTrue(HighAlertRules.nameSaysHighAlertButSaltDoesNot("Folic acid", "Methotrexate 7.5"))
        assertFalse(HighAlertRules.nameSaysHighAlertButSaltDoesNot("", "Methotrexate 7.5"))
        assertFalse(HighAlertRules.nameSaysHighAlertButSaltDoesNot("Methotrexate", "Methotrexate 7.5"))
        assertFalse(HighAlertRules.nameSaysHighAlertButSaltDoesNot("Folic acid", "Folitrax"))
        assertFalse(HighAlertRules.nameSaysHighAlertButSaltDoesNot("Folic acid", ""))
    }

    @Test fun dailyMethotrexateIsFlaggedButWeeklyIsNot() {
        val mtx = medicine("Methotrexate")
        assertTrue(HighAlertRules.isDailyHighAlert(plan(ScheduleType.DAILY), mtx))
        assertFalse(HighAlertRules.isDailyHighAlert(plan(ScheduleType.WEEKLY, listOf(1)), mtx))
        assertFalse(HighAlertRules.isDailyHighAlert(plan(ScheduleType.DAILY, listOf(1)), mtx))
        assertFalse(HighAlertRules.isDailyHighAlert(plan(ScheduleType.DAILY), medicine("Folic acid")))
    }
}
