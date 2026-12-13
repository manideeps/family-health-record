package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeekdayCheckRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val mtx = medicine("m-mtx", "Methotrexate")
    private val hcq = medicine("m-hcq", "Hydroxychloroquine")
    private val medicines = listOf(mtx, hcq).associateBy { it.id }

    private fun medicine(id: String, salt: String) =
        Medicine(id, salt = salt, strength = "2.5 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun plan(
        id: String, medicine: Medicine, type: ScheduleType = ScheduleType.WEEKLY, days: List<Int> = listOf(2), active: Boolean = true,
    ) = MedicationPlan(
        id, "person", medicineId = medicine.id, label = "Label", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = type, times = listOf("20:00"), daysOfWeek = days, startDate = "2026-11-02", active = active, audit = audit,
    )

    @Test fun aWeeklyHighAlertPlanNotYetConfirmedAsksOnce() {
        val items = WeekdayCheckRules.plansNeedingCheck(listOf(plan("p1", mtx)), medicines, emptySet())
        assertEquals(listOf("p1"), items.map { it.plan.id })
        assertEquals(listOf(2), items.single().days)
        assertEquals("p1:2", items.single().key)

        val afterConfirm = WeekdayCheckRules.plansNeedingCheck(listOf(plan("p1", mtx)), medicines, setOf("p1:2"))
        assertTrue(afterConfirm.isEmpty())
    }

    @Test fun changingTheDaysAsksAgain() {
        val confirmed = setOf(WeekdayCheckRules.confirmationKey("p1", listOf(2)))
        assertTrue(WeekdayCheckRules.plansNeedingCheck(listOf(plan("p1", mtx, days = listOf(2))), medicines, confirmed).isEmpty())
        val moved = WeekdayCheckRules.plansNeedingCheck(listOf(plan("p1", mtx, days = listOf(3))), medicines, confirmed)
        assertEquals("p1:3", moved.single().key)
    }

    @Test fun theKeyIgnoresDayOrderDuplicatesAndOutOfRangeDays() {
        assertEquals("p1:1,4", WeekdayCheckRules.confirmationKey("p1", listOf(4, 1, 4, 9)))
        val twoDays = plan("p1", mtx, days = listOf(4, 1))
        assertTrue(WeekdayCheckRules.plansNeedingCheck(listOf(twoDays), medicines, setOf("p1:1,4")).isEmpty())
    }

    @Test fun aMedicineThatIsNotHighAlertNeverAsks() {
        val plans = listOf(plan("p1", hcq), plan("p2", hcq, ScheduleType.DAILY, listOf(1, 2)))
        assertTrue(WeekdayCheckRules.plansNeedingCheck(plans, medicines, emptySet()).isEmpty())
    }

    @Test fun aDailyHighAlertPlanIsNotAskedHereBecauseItHasItsOwnWarning() {
        val everyDay = plan("p1", mtx, ScheduleType.DAILY, days = emptyList())
        val allSeven = plan("p2", mtx, ScheduleType.DAILY, days = (1..7).toList())
        assertTrue(WeekdayCheckRules.plansNeedingCheck(listOf(everyDay, allSeven), medicines, emptySet()).isEmpty())
    }

    @Test fun aWeeklyPlanWithoutAnyDayHasNothingToConfirm() {
        assertTrue(WeekdayCheckRules.plansNeedingCheck(listOf(plan("p1", mtx, days = emptyList())), medicines, emptySet()).isEmpty())
    }

    @Test fun stoppedPlansAndPlansWithAnUnknownMedicineNeverAsk() {
        val stopped = plan("p1", mtx, active = false)
        val orphan = plan("p2", mtx).copy(medicineId = "missing")
        assertTrue(WeekdayCheckRules.plansNeedingCheck(listOf(stopped, orphan), medicines, emptySet()).isEmpty())
    }

    @Test fun eachUnconfirmedPlanGetsItsOwnItem() {
        val plans = listOf(plan("p1", mtx), plan("p2", mtx, days = listOf(1)), plan("p3", hcq))
        val items = WeekdayCheckRules.plansNeedingCheck(plans, medicines, setOf("p1:2"))
        assertEquals(listOf("p2"), items.map { it.plan.id })
    }
}
