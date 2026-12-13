package com.familyhealth.app.integration.reminder

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.ui.design.Formatters
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** DESIGN-V3 P-5 / R-6: the dose notification copy, on the JVM with plain English strings. */
class ReminderCopyTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone: ZoneId = ZoneOffset.UTC

    /** English stand-ins for strings_notifications.xml and plurals.xml. */
    private val text = object : ReminderCopyText {
        override fun title(person: String, medicine: String) = "$person · $medicine"
        override fun doseLine(quantity: String, time: String) = "$quantity · $time"
        override fun medicineDue() = "Medicine due"
        override fun quantity(amount: Double, unit: String): String {
            val number = Formatters.amount(amount)
            return if (unit == "tablet") (if (amount == 1.0) "1 tablet" else "$number tablets") else "$number $unit"
        }
        override fun weeklyOn(weekdays: String) = "Once a week · $weekdays only"
        override fun daysOnly(weekdays: String) = "$weekdays only"
        override fun everyDay() = "Every day — check this is intended"
        override fun checkSchedule() = "High-alert medicine · check the schedule"
    }

    private val meera = Person("person", "Meera Rao", dateOfBirth = "1990-01-01", colorArgb = 0xFF2E7D6BL, audit = audit)

    private fun medicine(salt: String, strength: String, brand: String? = null) =
        Medicine("m", brandName = brand, salt = salt, strength = strength, form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun plan(type: ScheduleType, days: List<Int> = emptyList(), amount: Double = 1.0, label: String = "Recorded label") = MedicationPlan(
        "p", "person", medicineId = "m", label = label, doseAmount = amount, doseUnit = "tablet",
        scheduleType = type, times = listOf("20:00"), daysOfWeek = days, startDate = "2026-11-02", audit = audit,
    )

    /** Tuesday 3 Nov 2026, 20:00 UTC. */
    private val tuesdayEvening = LocalDateTime.of(2026, 11, 3, 20, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun dose(
        plan: MedicationPlan,
        medicine: Medicine?,
        person: Person? = meera,
        is24Hour: Boolean = false,
        amount: Double = plan.doseAmount,
    ) = ReminderCopyBuilder.dose(person, plan, medicine, tuesdayEvening, amount, zone, Locale.ENGLISH, is24Hour, text)

    @Test fun anOrdinaryDailyDoseHasNoHighAlertLine() {
        val copy = dose(plan(ScheduleType.DAILY), medicine("Folic acid", "5 mg"))
        assertEquals("Meera Rao · Folic acid 5 mg", copy.title)
        assertEquals("1 tablet · 8:00 pm", copy.collapsed)
        assertEquals("1 tablet · 8:00 pm", copy.expanded)
    }

    @Test fun aWeeklyMethotrexateDoseNamesTheWeekdayInWords() {
        val copy = dose(plan(ScheduleType.WEEKLY, listOf(2), amount = 6.0), medicine("Methotrexate", "2.5 mg"))
        assertEquals("Meera Rao · Methotrexate 2.5 mg", copy.title)
        assertEquals("6 tablets · 8:00 pm\nOnce a week · Tuesdays only", copy.expanded)
        // The collapsed line carries the weekday too, so it is visible without expanding.
        assertEquals("6 tablets · 8:00 pm · Once a week · Tuesdays only", copy.collapsed)
    }

    @Test fun methotrexateIsRecognisedBySaltEvenUnderABrandName() {
        val copy = dose(plan(ScheduleType.WEEKLY, listOf(1)), medicine("methotrexate sodium", "15 mg", brand = "Folitrax"))
        assertEquals("Meera Rao · Folitrax 15 mg", copy.title)
        assertTrue(copy.expanded.endsWith("Once a week · Mondays only"))
    }

    @Test fun aDailyMethotrexatePlanIsAWarningNotRoutine() {
        val copy = dose(plan(ScheduleType.DAILY), medicine("Methotrexate", "2.5 mg"))
        assertEquals("1 tablet · 8:00 pm\nEvery day — check this is intended", copy.expanded)
        assertTrue(copy.collapsed.contains("Every day — check this is intended"))
    }

    @Test fun aRestrictedDailyMethotrexatePlanListsItsDays() {
        val copy = dose(plan(ScheduleType.DAILY, listOf(1, 4)), medicine("Methotrexate", "2.5 mg"))
        assertTrue(copy.expanded.endsWith("Mondays and Thursdays only"))
    }

    @Test fun aHighAlertPlanWithoutWeekdaysAsksToCheckTheSchedule() {
        val everyThree = plan(ScheduleType.EVERY_N_DAYS).copy(everyNDays = 3)
        val copy = dose(everyThree, medicine("Methotrexate", "2.5 mg"))
        assertTrue(copy.expanded.endsWith("High-alert medicine · check the schedule"))
    }

    @Test fun aMissingMedicineFallsBackToThePlanLabelAndIsNotJudgedHighAlert() {
        val copy = dose(plan(ScheduleType.WEEKLY, listOf(2), label = "Methotrexate 2.5 mg"), medicine = null)
        assertEquals("Meera Rao · Methotrexate 2.5 mg", copy.title)
        assertFalse(copy.expanded.contains("\n"))
    }

    @Test fun aMissingPersonDropsTheNamePrefix() {
        val copy = dose(plan(ScheduleType.DAILY), medicine("Folic acid", "5 mg"), person = null)
        assertEquals("Folic acid 5 mg", copy.title)
    }

    @Test fun aNicknameIsPreferredToTheFullName() {
        val copy = dose(plan(ScheduleType.DAILY), medicine("Folic acid", "5 mg"), person = meera.copy(nickname = "Meu"))
        assertEquals("Meu · Folic acid 5 mg", copy.title)
    }

    @Test fun nothingToNameStillGivesAGenericTitle() {
        val copy = dose(plan(ScheduleType.DAILY, label = " "), medicine = null, person = null)
        assertEquals("Medicine due", copy.title)
    }

    @Test fun strengthAlreadyInTheNameIsNotRepeated() {
        assertEquals("Crocin 500 mg", ReminderCopyBuilder.medicineTitle(medicine("Paracetamol", "500 mg", brand = "Crocin 500 mg")))
        assertEquals("Paracetamol", ReminderCopyBuilder.medicineTitle(medicine("paracetamol", " ")))
    }

    @Test fun timeFollowsTheSystemTwelveOrTwentyFourHourSetting() {
        val folic = medicine("Folic acid", "5 mg")
        assertEquals("1 tablet · 8:00 pm", dose(plan(ScheduleType.DAILY), folic, is24Hour = false).collapsed)
        assertEquals("1 tablet · 20:00", dose(plan(ScheduleType.DAILY), folic, is24Hour = true).collapsed)
    }

    @Test fun theTimeIsThatOfTheDoseSlotInTheGivenZone() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val copy = ReminderCopyBuilder.dose(meera, plan(ScheduleType.DAILY), medicine("Folic acid", "5 mg"), tuesdayEvening, 1.0, kolkata, Locale.ENGLISH, true, text)
        assertEquals("1 tablet · 01:30", copy.collapsed)
    }

    @Test fun aTaperStepAmountOverridesThePlanBaseAmount() {
        val copy = dose(plan(ScheduleType.DAILY), medicine("Prednisolone", "5 mg"), amount = 2.5)
        assertEquals("2.5 tablets · 8:00 pm", copy.collapsed)
    }

    @Test fun eachReminderAndActionGetsItsOwnPendingIntentRequestCode() {
        val ids = listOf("dose-a", "dose-b", "dose-c")
        val slots = listOf("open", ReminderIntents.ACTION_TAKEN, ReminderIntents.ACTION_SKIPPED, ReminderIntents.ACTION_SNOOZE, "fire")
        val codes = ids.flatMap { id -> slots.map { ReminderAlarmScheduler.requestCode(id, it) } }
        assertEquals(codes.size, codes.toSet().size)
        assertTrue(codes.all { it >= 0 })
        assertEquals(ReminderAlarmScheduler.requestCode("dose-a", "open"), ReminderAlarmScheduler.requestCode("dose-a", "open"))
        assertNotEquals(ReminderAlarmScheduler.requestCode("dose-a", "open"), ReminderAlarmScheduler.requestCode("family_health_doses_summary", "open"))
    }
}
